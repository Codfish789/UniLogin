package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * 2026-12-25 retrofit pure security policy tables for locked (unauthenticated) players on
 * 1.20.4-Forge (Mojmap simple class names; runtime code uses {@code instanceof}, never name
 * reflection).
 *
 * <p><b>P0-1 (C2S allow-list):</b> a locked player may only reach a small allow-list of packets
 * needed for authentication, chat commands / chat guard, client locale, keep-alive, teleport
 * acknowledgement and the UniLogin custom payload channel. Everything else (all movement,
 * action/interact, container/inventory/creative, book/sign/command-block/structure/jigsaw,
 * trade/beacon/rename/recipe, vehicle/boat/input/abilities, NBT queries, chat ack/session,
 * resource-pack status, pong, configuration ack and vanilla spectator teleport-to-entity) is
 * denied centrally in {@code ServerGamePacketListenerImpl.shouldHandleMessage} before any handler
 * runs. In particular {@code ServerboundTeleportToEntityPacket} must never reach vanilla
 * {@code handleTeleportToEntityPacket}, which would let a void spectator teleport to an
 * authenticated player and stream overworld chunks/entities to them.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the join window between vanilla login and the server moving
 * the player into {@code unilogin:void}, every world-data/entity/position packet in
 * {@link #PRE_VOID_S2C_DROP} is suppressed for that player. Login/respawn/custom payload/keep-alive/
 * chat/title/subtitle/actionbar/command-tree packets are not in the set. Once the player is in the
 * void, this filter is off and void chunks/positions/entities arrive normally.</p>
 *
 * <p><b>P2 (locked metadata):</b> for the whole locked episode (pre-void + in void) other-player
 * information and server metadata ({@link #LOCKED_INFO_DROP}: boss bars, teams, objectives,
 * scores, other-player chat, Tab header/footer, player-info updates) are suppressed; player-info
 * updates are rewritten to self only, UniLogin's own system chat lines stay allowed. After
 * authentication the platform layer restores the complete player list + teams + scoreboard +
 * command boss bars + captured tab header/footer; on /logout it actively clears them again.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /**
     * World-data/entity/position S2C packet simple names dropped for a locked player until they are
     * inside the void (1.20.4 Mojmap names; {@code ClientboundAddPlayerPacket} and
     * {@code ClientboundPingPacket} do not exist in 1.20.4 and are therefore not listed).
     * {@code ClientboundMoveEntityPacket} covers its Pos/Rot/PosRot subclasses;
     * {@code ClientboundBundlePacket} is dropped as a whole when pre-void.
     */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "ClientboundBlockDestructionPacket", "ClientboundBlockEntityDataPacket",
            "ClientboundBlockEventPacket", "ClientboundBlockUpdatePacket", "ClientboundBundlePacket",
            "ClientboundChunksBiomesPacket", "ClientboundLevelChunkWithLightPacket",
            "ClientboundSectionBlocksUpdatePacket", "ClientboundSetChunkCacheCenterPacket",
            "ClientboundHurtAnimationPacket", "ClientboundRemoveEntitiesPacket",
            "ClientboundAnimatePacket", "ClientboundSetEntityLinkPacket",
            "ClientboundUpdateAttributesPacket", "ClientboundDamageEventPacket",
            "ClientboundSetEquipmentPacket", "ClientboundSetPassengersPacket",
            "ClientboundTeleportEntityPacket", "ClientboundMoveEntityPacket",
            "ClientboundRotateHeadPacket", "ClientboundAddEntityPacket",
            "ClientboundUpdateMobEffectPacket", "ClientboundEntityEventPacket",
            "ClientboundSetEntityDataPacket", "ClientboundSetEntityMotionPacket",
            "ClientboundAddExperienceOrbPacket", "ClientboundExplodePacket",
            "ClientboundTakeItemEntityPacket", "ClientboundLightUpdatePacket",
            "ClientboundPlayerLookAtPacket", "ClientboundMapItemDataPacket",
            "ClientboundTagQueryPacket", "ClientboundLevelParticlesPacket",
            "ClientboundPlayerPositionPacket", "ClientboundSetDefaultSpawnPositionPacket",
            "ClientboundSoundEntityPacket", "ClientboundSoundPacket",
            "ClientboundRemoveMobEffectPacket", "ClientboundSetCameraPacket",
            "ClientboundOpenSignEditorPacket", "ClientboundStopSoundPacket",
            "ClientboundForgetLevelChunkPacket", "ClientboundMoveVehiclePacket",
            "ClientboundSetBorderCenterPacket", "ClientboundInitializeBorderPacket",
            "ClientboundSetBorderLerpSizePacket", "ClientboundSetBorderSizePacket",
            "ClientboundSetBorderWarningDelayPacket", "ClientboundSetBorderWarningDistancePacket",
            "ClientboundLevelEventPacket");

    /**
     * Other-player information / server metadata channels that are dropped for the whole locked
     * episode. Player-info updates/removes are handled specially (self-only rewrite / drop) and
     * player chat is dropped; {@code ClientboundSystemChatPacket} is allowed only when it is one
     * of UniLogin's own feedback lines. Tab header/footer is captured and restored on auth.
     */
    public static final Set<String> LOCKED_INFO_DROP = Set.of(
            "ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
            "ClientboundSetObjectivePacket", "ClientboundSetScorePacket", "ClientboundResetScorePacket",
            "ClientboundSetDisplayObjectivePacket",
            "ClientboundDisguisedChatPacket",
            "ClientboundTabListPacket", "ClientboundPlayerInfoUpdatePacket",
            "ClientboundPlayerInfoRemovePacket");

    /**
     * C2S packet simple names explicitly allowed for locked players. Everything else is denied by
     * default in {@code ServerGamePacketListenerImpl.shouldHandleMessage} before any handler runs:
     *
     * <ul>
     *   <li>{@code ServerboundAcceptTeleportationPacket}: ACKs server position teleports (entering
     *       void and snap-backs); vanilla only validates the id, cannot read world data.</li>
     *   <li>{@code ServerboundKeepAlivePacket}: connection liveness.</li>
     *   <li>{@code ServerboundClientInformationPacket}: client language/settings (localized
     *       reminders + late locale refresh); harmless otherwise.</li>
     *   <li>{@code ServerboundCustomPayloadPacket}: UniLogin auth channel (hello/mode/submit).</li>
     *   <li>{@code ServerboundChatCommandPacket}: passes the existing locked command whitelist
     *       ({@code /register /login /logout /changepassword} and admin commands stay guarded).</li>
     *   <li>{@code ServerboundChatPacket}: cancelled by the existing locked chat guard (never
     *       broadcast; a locked player gets the login guidance/error only).</li>
     *   <li>{@code ServerboundCommandSuggestionPacket}: existing guard drops the completion request
     *       at HEAD (no command/player name exposure).</li>
     *   <li>{@code ServerboundChunkBatchReceivedPacket}: 1.20.2+ chunk-batch flow-control ACK. It
     *       carries only a chunk count (no world data); without it the server's void chunk quota
     *       stalls after the first batch, leaving a locked spectator without terrain.</li>
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundAcceptTeleportationPacket", "ServerboundKeepAlivePacket",
            "ServerboundClientInformationPacket", "ServerboundCustomPayloadPacket",
            "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket", "ServerboundChatPacket",
            "ServerboundCommandSuggestionPacket", "ServerboundChunkBatchReceivedPacket",
            "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket");

    public static boolean isPreVoidS2CDrop(String packetSimpleName) {
        return packetSimpleName != null && PRE_VOID_S2C_DROP.contains(packetSimpleName);
    }

    public static boolean isLockedInfoDrop(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_INFO_DROP.contains(packetSimpleName);
    }

    public static boolean isLockedC2SAllowed(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_ALLOW.contains(packetSimpleName);
    }
}
