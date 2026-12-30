package io.github.codfish789.unilogin.forge;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchStartPacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundDebugBlockValuePacket;
import net.minecraft.network.protocol.game.ClientboundDebugChunkValuePacket;
import net.minecraft.network.protocol.game.ClientboundDebugEntityValuePacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundGameRuleValuesPacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderLerpSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDelayPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDistancePacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ClientboundTagQueryPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * task-76 P1-2 runtime filter: suppresses world-data / entity / position / block / particle /
 * sound / map / world-border S2C packets while a locked player is still in the pre-void join
 * window. Mirrors {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy#PRE_VOID_S2C_DROP}
 * using {@code Class} literals (26.4.1 production packets are Mojang-named classes; simple-name
 * strings cannot be used at runtime for the Fabric remapped runtime).
 *
 * <p>Deliberately NOT in this set: Login / Respawn / CustomPayload / KeepAlive / chat / title /
 * subtitle / title fade / clear title / actionbar overlay / player list / command tree / recipes /
 * inventory / abilities / game state / metadata / health / experience / screen packets. Those are
 * needed to log in and enter the void, and the void teleport + void chunks are sent only after
 * {@code isolationVoidActive=true} (filter off), so void world data is delivered normally.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static final Set<Class<?>> PRE_VOID_DROP = Set.of(
            ClientboundAddEntityMotionPacket.class, ClientboundAddEntityPacket.class,
            ClientboundAnimatePacket.class, ClientboundBlockDestructionPacket.class,
            ClientboundBlockEntityDataPacket.class, ClientboundBlockEventPacket.class,
            ClientboundBlockUpdatePacket.class, ClientboundBundlePacket.class,
            ClientboundChunkBatchFinishedPacket.class, ClientboundChunkBatchStartPacket.class,
            ClientboundChunksBiomesPacket.class, ClientboundDamageEventPacket.class,
            ClientboundDebugBlockValuePacket.class, ClientboundDebugChunkValuePacket.class,
            ClientboundDebugEntityValuePacket.class, ClientboundEntityEventPacket.class,
            ClientboundEntityPositionSyncPacket.class, ClientboundExplodePacket.class,
            ClientboundForgetLevelChunkPacket.class, ClientboundGameRuleValuesPacket.class,
            ClientboundHurtAnimationPacket.class, ClientboundInitializeBorderPacket.class,
            ClientboundLevelChunkWithLightPacket.class, ClientboundLevelEventPacket.class,
            ClientboundLevelParticlesPacket.class, ClientboundLightUpdatePacket.class,
            ClientboundMapItemDataPacket.class, ClientboundMoveEntityPacket.class,
            ClientboundMoveMinecartPacket.class, ClientboundMoveVehiclePacket.class,
            ClientboundOpenSignEditorPacket.class, ClientboundPlayerLookAtPacket.class,
            ClientboundPlayerPositionPacket.class, ClientboundPlayerRotationPacket.class,
            ClientboundRemoveEntitiesPacket.class, ClientboundRemoveMobEffectPacket.class,
            ClientboundRotateHeadPacket.class, ClientboundSectionBlocksUpdatePacket.class,
            ClientboundSetBorderCenterPacket.class, ClientboundSetBorderLerpSizePacket.class,
            ClientboundSetBorderSizePacket.class, ClientboundSetBorderWarningDelayPacket.class,
            ClientboundSetBorderWarningDistancePacket.class, ClientboundSetCameraPacket.class,
            ClientboundSetChunkCacheCenterPacket.class, ClientboundSetDefaultSpawnPositionPacket.class,
            ClientboundSetEntityDataPacket.class, ClientboundSetEntityLinkPacket.class,
            ClientboundSetEntityMotionPacket.class, ClientboundSetEquipmentPacket.class,
            ClientboundSetPassengersPacket.class, ClientboundSoundEntityPacket.class,
            ClientboundSoundPacket.class, ClientboundStopSoundPacket.class, ClientboundTagQueryPacket.class,
            ClientboundTakeItemEntityPacket.class, ClientboundTeleportEntityPacket.class,
            ClientboundTrackedWaypointPacket.class, ClientboundUpdateAttributesPacket.class,
            ClientboundUpdateMobEffectPacket.class);

    /**
     * task-82: other-player information channels that must be dropped for the entire locked void
     * episode (pre-void + in void, until authentication): boss bars, other players' chat
     * suggestions / disguised chat, death messages, tab header/footer, scoreboard / teams.
     * Signed player chat ({@code ClientboundPlayerChatPacket}) is suppressed at
     * {@code ServerGamePacketListenerImpl.sendPlayerChatMessage} HEAD before {@code nextChatIndex}
     * / {@code LastSeenMessages} mutation, so it is deliberately not dropped post-state here.
     * Player list and player remove packets are filtered entry-by-entry to self in the
     * common-handler send filter; join/leave system messages are suppressed by
     * {@link #isOtherPlayerJoinLeaveMessage}.
     */
    private static final Set<Class<?>> LOCKED_INFO_DROP = Set.of(
            ClientboundBossEventPacket.class, ClientboundCustomChatCompletionsPacket.class,
            ClientboundDisguisedChatPacket.class,
            ClientboundPlayerCombatKillPacket.class, ClientboundResetScorePacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetPlayerTeamPacket.class, ClientboundSetScorePacket.class,
            ClientboundTabListPacket.class);

    /** true when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        return packet != null && PRE_VOID_DROP.contains(packet.getClass());
    }

    private static final int MAX_BUNDLE_DEPTH = 8;

    /** Without a viewer, packets requiring a per-player rewrite cannot be sent intact. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return filterLockedInfo(packet, null, 0) != packet;
    }

    /** Returns the original packet, a self-only replacement, or null to suppress delivery. */
    public static Packet<?> filterLockedInfo(Packet<?> packet, ServerPlayer player) {
        return filterLockedInfo(packet, player, 0);
    }

    @SuppressWarnings("unchecked") // Every replacement below is a server-to-client play packet.
    private static Packet<?> filterLockedInfo(Packet<?> packet, ServerPlayer player, int depth) {
        if (packet == null || LOCKED_INFO_DROP.contains(packet.getClass())) {
            return null;
        }
        if (packet instanceof ClientboundBundlePacket bundle) {
            if (depth >= MAX_BUNDLE_DEPTH) {
                return null;
            }
            return BundleContents.filter(bundle, bundle.subPackets(),
                    child -> (Packet<? super ClientGamePacketListener>) filterLockedInfo(child, player, depth + 1),
                    ClientboundBundlePacket::new);
        }
        if (packet instanceof ClientboundPlayerInfoUpdatePacket info) {
            if (player == null) {
                return null;
            }
            UUID self = player.getUUID();
            boolean hasSelf = false;
            boolean hasOther = false;
            for (ClientboundPlayerInfoUpdatePacket.Entry entry : info.entries()) {
                if (self.equals(entry.profileId())) {
                    hasSelf = true;
                } else {
                    hasOther = true;
                }
            }
            if (hasOther) {
                return hasSelf ? new ClientboundPlayerInfoUpdatePacket(info.actions(), List.of(player)) : null;
            }
        }
        if (packet instanceof ClientboundPlayerInfoRemovePacket remove) {
            if (player == null) {
                return null;
            }
            UUID self = player.getUUID();
            if (remove.profileIds().stream().anyMatch(id -> !self.equals(id))) {
                return remove.profileIds().contains(self) ? new ClientboundPlayerInfoRemovePacket(List.of(self)) : null;
            }
        }
        if (packet instanceof ClientboundSystemChatPacket message && isOtherPlayerJoinLeaveMessage(message)) {
            return null;
        }
        return packet;
    }

    static final class BundleContents {
        private BundleContents() {}

        static <T, B> B filter(B original, Iterable<T> children, UnaryOperator<T> filter, Function<List<T>, B> pack) {
            List<T> kept = new ArrayList<>();
            boolean changed = false;
            for (T child : children) {
                T result = filter.apply(child);
                if (result != null) {
                    kept.add(result);
                }
                changed |= result == null || result != child;
            }
            if (!changed) {
                return original;
            }
            return kept.isEmpty() ? null : pack.apply(kept);
        }
    }

    /**
     * task-82: suppress vanilla "X joined the game" / "X left the game" system messages while locked
     * so other players' names don't leak through chat. UniLogin's own system messages (guide, errors,
     * registration/login confirmations, which may be unprefixed error strings such as "Incorrect
     * password.") are not translatable join/leave keys and are kept.
     */
    public static boolean isOtherPlayerJoinLeaveMessage(ClientboundSystemChatPacket packet) {
        try {
            if (packet == null) {
                return false;
            }
            Component content = packet.content();
            if (content == null || !(content.getContents() instanceof TranslatableContents ttc)) {
                return false;
            }
            String key = ttc.getKey();
            return "multiplayer.player.joined".equals(key)
                    || "multiplayer.player.left".equals(key)
                    || "multiplayer.player.joined.renamed".equals(key);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** exposed for diagnostics/tests (number of dropped packet classes). */
    public static int preVoidDropClassCount() {
        return PRE_VOID_DROP.size();
    }

    /** exposed for diagnostics/tests (number of other-player info packet classes). */
    public static int lockedInfoDropClassCount() {
        return LOCKED_INFO_DROP.size();
    }

    /** Record only definitions that pass the outbound filters. */
    public static void recordMetadata(Object listener, Packet<?> packet) {
        if (packet instanceof ClientboundSetPlayerTeamPacket team) {
            var action = team.getTeamAction();
            if (action != null) {
                MetadataView.team(listener, team.getName(), action == ClientboundSetPlayerTeamPacket.Action.ADD);
            }
        } else if (packet instanceof ClientboundSetObjectivePacket objective) {
            int method = objective.getMethod();
            if (method == ClientboundSetObjectivePacket.METHOD_ADD || method == ClientboundSetObjectivePacket.METHOD_REMOVE) {
                MetadataView.objective(listener, objective.getObjectiveName(), method == ClientboundSetObjectivePacket.METHOD_ADD);
            }
        } else if (packet instanceof ClientboundBundlePacket bundle) {
            for (var element : bundle.subPackets()) {
                recordMetadata(listener, element);
            }
        }
    }
}
