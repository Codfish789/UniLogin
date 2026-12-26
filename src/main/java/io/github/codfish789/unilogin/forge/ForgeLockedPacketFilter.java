package io.github.codfish789.unilogin.forge;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAddExperienceOrbPacket;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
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
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTagQueryPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;

/**
 * task-78 P1-2 runtime outbound filter for 1.20.1-Forge (Mojmap classes; production-safe
 * {@code instanceof}, no name reflection). While a locked player is still in the pre-void join
 * window (or is returning from void), world-data / entity / position / block / particle / sound /
 * map / world-border packet classes are dropped in {@code ServerGamePacketListenerImpl.send}.
 * Login, Respawn, custom payload, keep-alive, chat, title/subtitle/actionbar, inventory and command
 * tree packets are not in this set. Once the player is in void the filter is off, so void chunks,
 * position and entities arrive normally. Mirrors
 * {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy#PRE_VOID_S2C_DROP}.
 */
public final class ForgeLockedPacketFilter {
    private ForgeLockedPacketFilter() {
    }

    /** true when this S2C packet is world/entity/position data that must not leak pre-void. */
    public static boolean shouldDrop(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        return packet instanceof ClientboundBlockDestructionPacket
                || packet instanceof ClientboundBlockEntityDataPacket
                || packet instanceof ClientboundBlockEventPacket
                || packet instanceof ClientboundBlockUpdatePacket
                || packet instanceof ClientboundBundlePacket
                || packet instanceof ClientboundChunksBiomesPacket
                || packet instanceof ClientboundLevelChunkWithLightPacket
                || packet instanceof ClientboundSectionBlocksUpdatePacket
                || packet instanceof ClientboundSetChunkCacheCenterPacket
                || packet instanceof ClientboundHurtAnimationPacket
                || packet instanceof ClientboundRemoveEntitiesPacket
                || packet instanceof ClientboundAnimatePacket
                || packet instanceof ClientboundSetEntityLinkPacket
                || packet instanceof ClientboundUpdateAttributesPacket
                || packet instanceof ClientboundDamageEventPacket
                || packet instanceof ClientboundSetEquipmentPacket
                || packet instanceof ClientboundSetPassengersPacket
                || packet instanceof ClientboundTeleportEntityPacket
                || packet instanceof ClientboundMoveEntityPacket
                || packet instanceof ClientboundRotateHeadPacket
                || packet instanceof ClientboundAddEntityPacket
                || packet instanceof ClientboundUpdateMobEffectPacket
                || packet instanceof ClientboundEntityEventPacket
                || packet instanceof ClientboundSetEntityDataPacket
                || packet instanceof ClientboundSetEntityMotionPacket
                || packet instanceof ClientboundAddExperienceOrbPacket
                || packet instanceof ClientboundExplodePacket
                || packet instanceof ClientboundTakeItemEntityPacket
                || packet instanceof ClientboundLightUpdatePacket
                || packet instanceof ClientboundPlayerLookAtPacket
                || packet instanceof ClientboundMapItemDataPacket
                || packet instanceof ClientboundTagQueryPacket
                || packet instanceof ClientboundLevelParticlesPacket
                || packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundSetDefaultSpawnPositionPacket
                || packet instanceof ClientboundAddPlayerPacket
                || packet instanceof ClientboundPingPacket
                || packet instanceof ClientboundSoundEntityPacket
                || packet instanceof ClientboundSoundPacket
                || packet instanceof ClientboundRemoveMobEffectPacket
                || packet instanceof ClientboundSetCameraPacket
                || packet instanceof ClientboundOpenSignEditorPacket
                || packet instanceof ClientboundStopSoundPacket
                || packet instanceof ClientboundForgetLevelChunkPacket
                || packet instanceof ClientboundMoveVehiclePacket
                || packet instanceof ClientboundSetBorderCenterPacket
                || packet instanceof ClientboundInitializeBorderPacket
                || packet instanceof ClientboundSetBorderLerpSizePacket
                || packet instanceof ClientboundSetBorderSizePacket
                || packet instanceof ClientboundSetBorderWarningDelayPacket
                || packet instanceof ClientboundSetBorderWarningDistancePacket
                || packet instanceof ClientboundLevelEventPacket;
    }

    /**
     * task-82/93: other-player info channels dropped for the whole locked void episode (pre-void and
     * while in void until auth): boss bars, other players' chat/suggestions/disguised chat, death
     * messages, tab header/footer, scoreboard/objectives/scores/teams. Player-list and remove
     * packets are filtered entry-by-entry to self in the mixin; join/leave system messages are
     * suppressed via ForgeIsolationGuard.isJoinLeaveSystemMessage.
     */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        return packet instanceof net.minecraft.network.protocol.game.ClientboundBossEventPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerChatPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundTabListPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetObjectivePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetScorePacket
                || packet instanceof net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
    }

    /** task-212: true for team/scoreboard/display/bossbar packets (never buffered for replay). */
    public static boolean isLockedMetadataPacket(net.minecraft.network.protocol.Packet<?> packet) {
        return packet != null
                && io.github.codfish789.unilogin.core.isolation.MetadataRestorePolicy.isLockedMetadataPacket(
                        packet.getClass().getSimpleName());
    }
}
