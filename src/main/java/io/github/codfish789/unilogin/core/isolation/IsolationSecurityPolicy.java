package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-85 pure security policy tables for locked (unauthenticated) players on 1.21.1-Forge
 * (Mojmap class names; production Forge 1.21.1 keeps Mojmap names, runtime code uses
 * {@code instanceof}, never name reflection).
 *
 * <p><b>P0-1 (C2S):</b> a locked player may only reach a small allow-list needed for auth, chat
 * commands, chat guard, client locale, keep-alive, teleport acknowledgement, chunk-batch plumbing
 * and the UniLogin custom payload channel. Everything else is denied at HEAD. In particular
 * {@code ServerboundTeleportToEntityPacket} (vanilla spectator-teleport-to-entity) must never
 * reach vanilla {@code handleTeleportToEntityPacket}.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the join window before the player is moved into
 * {@code unilogin:void}, every world-data/entity/position packet in {@link #PRE_VOID_S2C_DROP} is
 * suppressed. Login/respawn/custom payload/keep-alive/chat/title/actionbar/inventory/command-tree
 * and the 1.21.1 chunk-batch start/finish markers (no world data, needed for batching to drain
 * normally) pass. Once in void the pre-void filter is off. task-82 extra: for the whole locked
 * void episode, other-player information channels in {@link #LOCKED_INFO_S2C_DROP} are dropped;
 * player-list/remove packets are filtered entry-by-entry to self.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** World-data/entity/position S2C packet simple names dropped pre-void (1.21.1 Mojmap). */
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
     * Other-player info channels dropped for the whole locked void episode (pre-void + in void,
     * until authenticated): boss bars, other players' chat / chat suggestions / disguised chat,
     * death messages, tab header/footer, scoreboard/objectives/scores/teams. Player list and
     * remove packets are filtered entry-by-entry to self; vanilla join/leave messages suppressed.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "ClientboundBossEventPacket", "ClientboundPlayerChatPacket", "ClientboundCustomChatCompletionsPacket",
            "ClientboundPlayerCombatKillPacket", "ClientboundTabListPacket", "ClientboundDisguisedChatPacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundSetObjectivePacket",
            "ClientboundSetScorePacket", "ClientboundResetScorePacket", "ClientboundSetPlayerTeamPacket");

    /**
     * C2S packets allowed while locked. Everything else (movement, actions, interactions,
     * containers/inventory/creative, books/signs, command blocks/structure/jigsaw, trade/beacon/
     * rename/recipe, vehicle/boat/input/abilities, NBT queries, tab suggestions, chat ack/session,
     * resource-pack/pong, spectator teleport, ...) is denied at HEAD.
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundAcceptTeleportationPacket", "ServerboundKeepAlivePacket",
            "ServerboundClientInformationPacket", "ServerboundCustomPayloadPacket",
            "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket",
            "ServerboundChatPacket", "ServerboundCommandSuggestionPacket",
            "ServerboundChunkBatchReceivedPacket");

    /** Handlers denied for locked players (all 1.21.1 play C2S packets outside the allow-list). */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "ServerboundSeenAdvancementsPacket", "ServerboundPaddleBoatPacket",
            "ServerboundEditBookPacket", "ServerboundContainerButtonClickPacket",
            "ServerboundContainerClickPacket", "ServerboundPlayerCommandPacket",
            "ServerboundClientCommandPacket", "ServerboundContainerClosePacket",
            "ServerboundPlaceRecipePacket", "ServerboundSetCreativeModeSlotPacket",
            "ServerboundSwingPacket", "ServerboundJigsawGeneratePacket", "ServerboundChatAckPacket",
            "ServerboundPickItemPacket", "ServerboundPlayerActionPacket",
            "ServerboundPlayerInputPacket", "ServerboundUseItemOnPacket", "ServerboundInteractPacket",
            "ServerboundUseItemPacket", "ServerboundChatSessionUpdatePacket",
            "ServerboundBlockEntityTagQueryPacket", "ServerboundEntityTagQueryPacket",
            "ServerboundRecipeBookSeenRecipePacket", "ServerboundRecipeBookChangeSettingsPacket",
            "ServerboundRenameItemPacket", "ServerboundSetCarriedItemPacket",
            "ServerboundSelectTradePacket", "ServerboundTeleportToEntityPacket",
            "ServerboundSetBeaconPacket", "ServerboundSetCommandBlockPacket",
            "ServerboundSetCommandMinecartPacket", "ServerboundChangeDifficultyPacket",
            "ServerboundLockDifficultyPacket", "ServerboundSetJigsawBlockPacket",
            "ServerboundPlayerAbilitiesPacket", "ServerboundSetStructureBlockPacket",
            "ServerboundMoveVehiclePacket", "ServerboundSignUpdatePacket",
            "ServerboundMovePlayerPacket", "ServerboundContainerSlotStateChangedPacket",
            "ServerboundConfigurationAcknowledgedPacket", "ServerboundDebugSampleSubscriptionPacket");

    public static boolean isPreVoidS2CDrop(String packetSimpleName) {
        return packetSimpleName != null && PRE_VOID_S2C_DROP.contains(packetSimpleName);
    }

    public static boolean isLockedC2SDenied(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_DENY.contains(packetSimpleName);
    }

    public static boolean isLockedInfoDrop(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_INFO_S2C_DROP.contains(packetSimpleName);
    }

    public static boolean isLockedC2SAllowed(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_ALLOW.contains(packetSimpleName);
    }
}
