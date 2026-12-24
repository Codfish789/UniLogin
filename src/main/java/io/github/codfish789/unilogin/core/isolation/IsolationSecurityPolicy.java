package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-78 pure security policy tables for locked (unauthenticated) players on 1.20.1-Forge
 * (Mojmap class names; runtime code uses {@code instanceof}, never name reflection).
 *
 * <p><b>P0-1 (C2S):</b> a locked player may only reach a small allow-list of handlers needed for
 * authentication, chat commands, chat guard, client locale, keep-alive, teleport acknowledgement
 * and the UniLogin custom payload channel. Every other C2S handler is denied at HEAD. In
 * particular {@code ServerboundTeleportToEntityPacket} (vanilla spectator-teleport-to-entity) must
 * never reach vanilla {@code handleTeleportToEntityPacket}, which would let a void spectator
 * teleport to an authenticated player and stream overworld chunks/entities to them.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the join window between vanilla login and the server moving
 * the player into {@code unilogin:void}, every world-data/entity/position packet in
 * {@link #PRE_VOID_S2C_DROP} is suppressed for that player. Login/respawn/custom payload/keep-alive/
 * chat/title/subtitle/actionbar/inventory/command-tree packets are not in the set. Once the player
 * is in the void, the filter is off and void chunks/positions/entities arrive normally.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /**
     * World-data/entity/position S2C packet simple names dropped for a locked player until they are
     * inside the void (1.20.1 Mojmap names). {@code ClientboundMoveEntityPacket} covers its Pos/Rot/
     * PosRot subclasses; {@code ClientboundBundlePacket} is dropped as a whole when pre-void.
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
            "ClientboundAddPlayerPacket", "ClientboundPingPacket", "ClientboundSoundEntityPacket",
            "ClientboundSoundPacket", "ClientboundRemoveMobEffectPacket",
            "ClientboundSetCameraPacket", "ClientboundOpenSignEditorPacket",
            "ClientboundStopSoundPacket", "ClientboundForgetLevelChunkPacket",
            "ClientboundMoveVehiclePacket", "ClientboundSetBorderCenterPacket",
            "ClientboundInitializeBorderPacket", "ClientboundSetBorderLerpSizePacket",
            "ClientboundSetBorderSizePacket", "ClientboundSetBorderWarningDelayPacket",
            "ClientboundSetBorderWarningDistancePacket", "ClientboundLevelEventPacket");

    /**
     * C2S packet simple names explicitly allowed for locked players. Everything else is denied:
     * movement, action, interact, container/inventory/creative, book/sign/command-block/structure/
     * jigsaw, trade/beacon/rename/recipe, vehicle/boat/input/abilities, queries (NBT tag), tab
     * completions, chat acknowledgement/session, resource-pack status, pong and spectator teleport.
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
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundAcceptTeleportationPacket", "ServerboundKeepAlivePacket",
            "ServerboundClientInformationPacket", "ServerboundCustomPayloadPacket",
            "ServerboundChatCommandPacket", "ServerboundChatPacket",
            "ServerboundCommandSuggestionPacket");

    /**
     * task-82/93: other-player info channels dropped for the whole locked void episode (pre-void
     * and while in void until auth): boss bars, other players' chat / chat suggestions / disguised
     * chat / death messages, tab header/footer, scoreboard/objectives/scores/teams. Player-list and
     * remove packets are filtered entry-by-entry to self in the mixin; join/leave system messages
     * are suppressed via ForgeIsolationGuard.isJoinLeaveSystemMessage.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "ClientboundBossEventPacket", "ClientboundPlayerChatPacket", "ClientboundCustomChatCompletionsPacket",
            "ClientboundPlayerCombatKillPacket", "ClientboundTabListPacket", "ClientboundDisguisedChatPacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundSetObjectivePacket",
            "ClientboundSetScorePacket", "ClientboundSetPlayerTeamPacket");

    /** Handlers that must be denied for locked players (the complement of the allow-list). */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "ServerboundSeenAdvancementsPacket", "ServerboundPaddleBoatPacket",
            "ServerboundEditBookPacket", "ServerboundContainerButtonClickPacket",
            "ServerboundContainerClickPacket", "ServerboundPlayerCommandPacket",
            "ServerboundClientCommandPacket", "ServerboundContainerClosePacket",
            "ServerboundPlaceRecipePacket", "ServerboundSetCreativeModeSlotPacket",
            "ServerboundSwingPacket", "ServerboundJigsawGeneratePacket", "ServerboundChatAckPacket",
            "ServerboundPickItemPacket", "ServerboundPongPacket", "ServerboundPlayerActionPacket",
            "ServerboundPlayerInputPacket", "ServerboundUseItemOnPacket", "ServerboundInteractPacket",
            "ServerboundUseItemPacket", "ServerboundChatSessionUpdatePacket",
            "ServerboundBlockEntityTagQuery", "ServerboundEntityTagQuery",
            "ServerboundRecipeBookSeenRecipePacket", "ServerboundRecipeBookChangeSettingsPacket",
            "ServerboundRenameItemPacket", "ServerboundResourcePackPacket",
            "ServerboundSetCarriedItemPacket", "ServerboundSelectTradePacket",
            "ServerboundTeleportToEntityPacket", "ServerboundSetBeaconPacket",
            "ServerboundSetCommandBlockPacket", "ServerboundSetCommandMinecartPacket",
            "ServerboundChangeDifficultyPacket", "ServerboundLockDifficultyPacket",
            "ServerboundSetJigsawBlockPacket", "ServerboundPlayerAbilitiesPacket",
            "ServerboundSetStructureBlockPacket", "ServerboundMoveVehiclePacket",
            "ServerboundSignUpdatePacket", "ServerboundMovePlayerPacket");

    public static boolean isPreVoidS2CDrop(String packetSimpleName) {
        return packetSimpleName != null && PRE_VOID_S2C_DROP.contains(packetSimpleName);
    }

    public static boolean isLockedC2SDenied(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_DENY.contains(packetSimpleName);
    }

    public static boolean isLockedC2SAllowed(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_ALLOW.contains(packetSimpleName);
    }

    public static boolean isLockedInfoDrop(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_INFO_S2C_DROP.contains(packetSimpleName);
    }
}
