package io.github.codfish789.unilogin.core.isolation;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.SecurityPolicies;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.game.ClientboundDeleteChatPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * task-76/81/82 runtime packet filter for locked (unauthenticated) players on NeoForge 1.21.11.
 *
 * <p>C-12: {@link #resyncBlock} and {@link #resyncInventory} dispatch on the server thread and
 * enforce reach &lt;= 16 blocks, world bounds, and {@code hasChunkAt(pos)}.</p>
 * <p>H-01: {@code ClientboundPlayerChatPacket} is excluded from low-level drop; locked signed chat
 * is intercepted at {@code ServerGamePacketListenerImpl.sendPlayerChatMessage} HEAD.</p>
 * <p>H-06: {@link #filterOutbound} recursively unrolls {@link ClientboundBundlePacket}.</p>
 */
public final class LockedPacketFilter {
    private static final int MAX_BUNDLE_DEPTH = 8;

    private LockedPacketFilter() {
    }

    /** True when a locked player's incoming play handler must be denied at HEAD. */
    public static boolean shouldDenyLockedC2S(AuthManager auth, ServerPlayer player) {
        try {
            return auth != null && player != null && !AuthManager.isFakePlayer(player) && auth.isLocked(player.getUUID());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Outbound filter: returns the packet to send (possibly a filtered replacement), or null when
     * the packet must be dropped for this player. Recursively unrolls {@link ClientboundBundlePacket}.
     */
    public static Packet<?> filterOutbound(AuthManager auth, ServerPlayer player, Packet<?> packet) {
        if (packet == null || auth == null || player == null) {
            return packet;
        }
        if (auth.isListSyncBypass(player)) {
            return packet;
        }
        boolean preVoid = auth.shouldFilterPreVoidOutbound(player);
        boolean lockedInfo = auth.shouldFilterLockedInfo(player);
        if (!preVoid && !lockedInfo) {
            return packet;
        }
        return filterOutboundDepth(player, packet, preVoid, lockedInfo, 0);
    }

    @SuppressWarnings("unchecked")
    private static Packet<?> filterOutboundDepth(ServerPlayer player, Packet<?> packet,
                                                 boolean preVoid, boolean lockedInfo, int depth) {
        if (packet == null) {
            return null;
        }
        if (preVoid && isPreVoidDrop(packet)) {
            return null;
        }
        if (packet instanceof ClientboundBundlePacket bundle) {
            if (depth >= MAX_BUNDLE_DEPTH) {
                return null;
            }
            boolean changed = false;
            List<Packet<? super ClientGamePacketListener>> kept = new ArrayList<>();
            for (Packet<? super ClientGamePacketListener> sub : bundle.subPackets()) {
                Packet<?> filteredSub = filterOutboundDepth(player, sub, preVoid, lockedInfo, depth + 1);
                if (filteredSub == null) {
                    changed = true;
                    continue;
                }
                if (filteredSub != sub) {
                    changed = true;
                }
                kept.add((Packet<? super ClientGamePacketListener>) filteredSub);
            }
            if (!changed) {
                return packet;
            }
            return kept.isEmpty() ? null : new ClientboundBundlePacket(kept);
        }
        if (!lockedInfo) {
            return packet;
        }
        UUID self = player.getUUID();
        if (packet instanceof ClientboundPlayerInfoUpdatePacket info) {
            boolean hasOther = info.entries().stream().anyMatch(e -> !e.profileId().equals(self));
            if (!hasOther) {
                return packet;
            }
            boolean hasSelf = info.entries().stream().anyMatch(e -> e.profileId().equals(self));
            if (!hasSelf) {
                return null;
            }
            return new ClientboundPlayerInfoUpdatePacket(info.actions(), List.of(player));
        }
        if (packet instanceof ClientboundPlayerInfoRemovePacket remove) {
            if (!remove.profileIds().contains(self)) {
                return null;
            }
            if (remove.profileIds().size() == 1) {
                return packet;
            }
            return new ClientboundPlayerInfoRemovePacket(List.of(self));
        }
        if (packet instanceof ClientboundSystemChatPacket chat) {
            return isJoinLeaveSystemMessage(chat) ? null : packet;
        }
        if (isLockedInfoDrop(packet)) {
            return null;
        }
        return packet;
    }

    /** Join/leave/death broadcast messages reveal other players; drop them while locked. */
    public static boolean isJoinLeaveSystemMessage(ClientboundSystemChatPacket packet) {
        try {
            if (packet == null) {
                return false;
            }
            Component content = packet.content();
            if (content != null && content.getContents() instanceof TranslatableContents tc) {
                String key = tc.getKey();
                return "multiplayer.player.joined".equals(key)
                        || "multiplayer.player.left".equals(key)
                        || "multiplayer.player.joined.renamed".equals(key);
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** S2C world/entity/position packets dropped until the joining player is inside the void. */
    public static boolean isPreVoidDrop(Packet<?> packet) {
        // NeoForge pairs each chunk with its auxiliary light payload. Keeping that payload by
        // itself can produce an empty bundle when the receiver has no matching mod channel.
        if (packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket custom
                && custom.payload() instanceof net.neoforged.neoforge.network.payload.AuxiliaryLightDataPayload) {
            return true;
        }
        if (packet == null) {
            return false;
        }
        return packet instanceof ClientboundBundlePacket
                // chunks / light
                || packet instanceof net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundLightUpdatePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket
                // blocks
                || packet instanceof ClientboundBlockUpdatePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundBlockEventPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket
                // entities
                || packet instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundRotateHeadPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetPassengersPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundEntityEventPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDamageEventPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundExplodePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundAnimatePacket
                // 1.21.11 new world/entity/debug packets
                || packet instanceof net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundProjectilePowerPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundGameTestHighlightPosPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetTimePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDebugBlockValuePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDebugChunkValuePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDebugEntityValuePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDebugEventPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDebugSamplePacket
                // world/audio/particles/camera/spawn/position/border
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSoundPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSoundEntityPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundStopSoundPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundLevelEventPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundMapItemDataPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTagQueryPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetCameraPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetBorderLerpSizePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetBorderWarningDelayPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetBorderWarningDistancePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundCooldownPacket;
    }

    /**
     * Other-player metadata packets dropped for the whole locked void episode.
     * H-01: ClientboundPlayerChatPacket is intentionally excluded and intercepted at
     * ServerGamePacketListenerImpl.sendPlayerChatMessage HEAD before pending signature mutation.
     */
    public static boolean isLockedInfoDrop(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        return packet instanceof ClientboundBossEventPacket
                || packet instanceof ClientboundSetPlayerTeamPacket
                || packet instanceof ClientboundSetObjectivePacket
                || packet instanceof ClientboundSetScorePacket
                || packet instanceof ClientboundSetDisplayObjectivePacket
                || packet instanceof ClientboundResetScorePacket
                || packet instanceof ClientboundTabListPacket
                || packet instanceof ClientboundDisguisedChatPacket
                || packet instanceof ClientboundPlayerCombatKillPacket
                || packet instanceof ClientboundCustomChatCompletionsPacket
                || packet instanceof ClientboundDeleteChatPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
    }

    /** C-12: main-thread only, reach <= 16 blocks, in world bounds, and loaded chunk check (no sync chunk load DoS). */
    public static void resyncBlock(ServerPlayer player, BlockPos pos) {
        try {
            if (player == null || pos == null || player.connection == null) {
                return;
            }
            ServerLevel lvl = player.level();
            MinecraftServer srv = lvl != null ? lvl.getServer() : null;
            if (srv == null) {
                return;
            }
            if (!srv.isSameThread()) {
                BlockPos copy = pos.immutable();
                srv.execute(() -> resyncBlockOnServerThread(player, copy));
                return;
            }
            resyncBlockOnServerThread(player, pos);
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static void resyncBlockOnServerThread(ServerPlayer player, BlockPos pos) {
        try {
            if (player == null || pos == null || player.connection == null || player.hasDisconnected()) {
                return;
            }
            ServerLevel level = player.level();
            if (level == null || !level.isInWorldBounds(pos)) {
                return;
            }
            if (!SecurityPolicies.withinBlockResyncReach(player.getX(), player.getY(), player.getZ(),
                    pos.getX(), pos.getY(), pos.getZ())) {
                return;
            }
            if (!level.hasChunkAt(pos)) {
                return;
            }
            player.connection.send(new ClientboundBlockUpdatePacket(pos, level.getBlockState(pos)));
        } catch (Throwable ignored) {
            // best effort
        }
    }

    /** C-12: main-thread inventory resync (never touches inventoryMenu from Netty IO thread). */
    public static void resyncInventory(ServerPlayer player) {
        try {
            if (player == null || player.connection == null) {
                return;
            }
            ServerLevel lvl = player.level();
            MinecraftServer srv = lvl != null ? lvl.getServer() : null;
            if (srv == null) {
                return;
            }
            if (!srv.isSameThread()) {
                srv.execute(() -> resyncInventoryOnServerThread(player));
                return;
            }
            resyncInventoryOnServerThread(player);
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static void resyncInventoryOnServerThread(ServerPlayer player) {
        try {
            if (player != null && !player.hasDisconnected()) {
                player.inventoryMenu.sendAllDataToRemote();
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    /**
     * Runtime reflection self-check of the pure handler allow/deny table against the real 1.21.1
     * NeoForge handler methods (called once on server start). Returns a diagnostic string.
     */
    public static String verifyServerHandlers() {
        try {
            Set<String> actual = new HashSet<>();
            Class<?> play = Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl");
            for (Method m : play.getDeclaredMethods()) {
                if (m.getName().startsWith("handle") && !m.getName().startsWith("handler$")
                        && m.getParameterCount() == 1
                        && Packet.class.isAssignableFrom(m.getParameterTypes()[0])) {
                    actual.add(m.getName());
                }
            }
            Class<?> common = Class.forName("net.minecraft.server.network.ServerCommonPacketListenerImpl");
            for (Method m : common.getDeclaredMethods()) {
                if (m.getName().startsWith("handle") && !m.getName().startsWith("handler$")
                        && m.getParameterCount() == 1
                        && Packet.class.isAssignableFrom(m.getParameterTypes()[0])) {
                    actual.add(m.getName());
                }
            }
            List<String> missing = IsolationSecurityPolicy.missingHandlers(actual);
            List<String> unaccounted = IsolationSecurityPolicy.unaccountedHandlers(actual);
            if (!missing.isEmpty()) {
                return "MISSING " + missing;
            }
            // informational only: handlers present on the class but handled by neither table
            return unaccounted.isEmpty() ? "ok (all locked handlers accounted)" : "ok (informational unaccounted=" + unaccounted + ")";
        } catch (Throwable t) {
            return "error " + t.getClass().getSimpleName();
        }
    }

    /** Record only definitions that pass the outbound filters. */
    public static void recordMetadata(Object listener, Packet<?> packet) {
        if (packet instanceof ClientboundSetPlayerTeamPacket team) {
            var action = team.getTeamAction();
            if (action != null) {
                io.github.codfish789.unilogin.core.MetadataView.team(listener, team.getName(), action == ClientboundSetPlayerTeamPacket.Action.ADD);
            }
        } else if (packet instanceof ClientboundSetObjectivePacket objective) {
            int method = objective.getMethod();
            if (method == ClientboundSetObjectivePacket.METHOD_ADD || method == ClientboundSetObjectivePacket.METHOD_REMOVE) {
                io.github.codfish789.unilogin.core.MetadataView.objective(listener, objective.getObjectiveName(), method == ClientboundSetObjectivePacket.METHOD_ADD);
            }
        } else if (packet instanceof ClientboundBundlePacket bundle) {
            for (var element : bundle.subPackets()) {
                recordMetadata(listener, element);
            }
        }
    }
}
