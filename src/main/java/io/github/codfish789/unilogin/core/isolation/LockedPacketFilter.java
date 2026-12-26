package io.github.codfish789.unilogin.core.isolation;

import io.github.codfish789.unilogin.core.AuthManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.game.ClientboundDeleteChatPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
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
import net.minecraft.server.level.ServerPlayer;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * task-76/81/82 runtime packet filter for locked (unauthenticated) players on NeoForge 1.21.1.
 * Mirrors {@link IsolationSecurityPolicy} with {@code instanceof} checks (official Mojang class
 * names). Called from the server-only mixins on the network thread / server thread.
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    /** True when a locked player's incoming play handler must be denied at HEAD. */
    public static boolean shouldDenyLockedC2S(AuthManager auth, ServerPlayer player) {
        try {
            return auth != null && player != null && auth.isLocked(player.getUUID());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Outbound filter: returns the packet to send (possibly a filtered replacement), or null when
     * the packet must be dropped for this player.
     */
    public static Packet<?> filterOutbound(AuthManager auth, ServerPlayer player, Packet<?> packet) {
        if (packet == null || auth == null || player == null) {
            return packet;
        }
        if (auth.isListSyncBypass(player)) {
            return packet;
        }
        if (auth.shouldFilterPreVoidOutbound(player) && isPreVoidDrop(packet)) {
            return null;
        }
        if (!auth.shouldFilterLockedInfo(player)) {
            return packet;
        }
        // sec-auditor addendum6 (task-166): the locked-info path must also handle
        // ClientboundBundlePacket. Vanilla bundles Team/Score/Objective/BossBar/Waypoint packets
        // (and player_info updates) together; dropping only standalone packets let a bundled
        // metadata update bypass the hidden-info filter. Recursively apply the same locked-info
        // rules to every sub-packet, keep unaffected sub-packets, and drop the bundle only if it
        // becomes empty. PRE_VOID already drops whole bundles (0-leak window).
        if (packet instanceof ClientboundBundlePacket bundle) {
            boolean changed = false;
            List<Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>> kept = new java.util.ArrayList<>();
            for (Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> sub : bundle.subPackets()) {
                Packet<?> filteredSub = filterOutbound(auth, player, sub);
                if (filteredSub == null) {
                    changed = true;
                    continue;
                }
                if (filteredSub != sub) {
                    changed = true;
                }
                @SuppressWarnings("unchecked")
                Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> castSub =
                        (Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener>) filteredSub;
                kept.add(castSub);
            }
            if (!changed) {
                return packet;
            }
            return kept.isEmpty() ? null : new ClientboundBundlePacket(kept);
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

    /** Other-player metadata packets dropped for the whole locked void episode. */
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
                || packet instanceof ClientboundPlayerChatPacket
                || packet instanceof ClientboundDisguisedChatPacket
                || packet instanceof ClientboundPlayerCombatKillPacket
                || packet instanceof ClientboundCustomChatCompletionsPacket
                || packet instanceof ClientboundDeleteChatPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
    }

    public static void resyncBlock(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        try {
            if (player != null && pos != null) {
                player.connection.send(new ClientboundBlockUpdatePacket(player.level(), pos));
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    public static void resyncInventory(ServerPlayer player) {
        try {
            if (player != null) {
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
}
