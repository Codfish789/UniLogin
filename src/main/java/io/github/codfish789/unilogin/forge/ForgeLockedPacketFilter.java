package io.github.codfish789.unilogin.forge;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAddExperienceOrbPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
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
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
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
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ClientboundTagQueryPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;

/**
 * 2026-12-25 runtime outbound filters for 1.20.4-Forge (Mojmap classes; production-safe
 * {@code instanceof}, no name reflection).
 *
 * <ul>
 *   <li>{@link #shouldDropPreVoid} — while a locked player is still in the pre-void join window
 *       (or returning from void), world-data / entity / position / block / particle / sound / map
 *       / world-border packets are dropped in {@code ServerCommonPacketListenerImpl.send}.</li>
 *   <li>{@link #shouldDropLockedInfoLegacy} — other-player information / server metadata dropped
 *       for the whole locked episode (boss bars, teams, objectives, scores, player chat, tab
 *       header/footer). Player-info update/remove and system chat are handled specially in
 *       {@link ForgeIsolationGuard} (self-only rewrite / UniLogin-owned lines allowed).</li>
 * </ul>
 *
 * <p>Deliberately NOT in these sets: Login / Respawn / CustomPayload / KeepAlive / title / subtitle
 * / title fade / clear title / actionbar / command tree / inventory / abilities / game state /
 * metadata / health / experience / screen packets. Void chunks/positions arrive only after
 * {@code voidActive=true} (pre-void filter off), so the void renders normally.</p>
 */
public final class ForgeLockedPacketFilter {
    private ForgeLockedPacketFilter() {
    }

    /** true when this S2C packet is world/entity/position data that must not leak pre-void. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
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
     * Locked-episode metadata drops (excluding player-info and system chat, which need special
     * handling in {@link ForgeIsolationGuard}).
     */
    public static boolean shouldDropLockedInfoLegacy(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        return packet instanceof ClientboundBossEventPacket
                || packet instanceof ClientboundSetPlayerTeamPacket
                || packet instanceof ClientboundSetObjectivePacket
                || packet instanceof ClientboundSetScorePacket
                || packet instanceof ClientboundResetScorePacket
                || packet instanceof ClientboundSetDisplayObjectivePacket
                || packet instanceof ClientboundPlayerChatPacket
                || packet instanceof ClientboundDisguisedChatPacket
                || packet instanceof ClientboundTabListPacket;
    }

    /** True for player-info packets, which are rewritten to self-only or dropped while locked. */
    public static boolean isPlayerInfo(Packet<?> packet) {
        return packet instanceof ClientboundPlayerInfoUpdatePacket
                || packet instanceof ClientboundPlayerInfoRemovePacket;
    }
}
