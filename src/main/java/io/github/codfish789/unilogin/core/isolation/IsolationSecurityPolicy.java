package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-78/82/93/96/104 pure security policy tables for locked (unauthenticated) players,
 * <b>adapted for the 1.18.2-Forge runtime packet classes</b> (the Forge layer enforces the same
 * tables with {@code instanceof} class literals in {@code ForgeLockedPacketFilter}; this class is
 * the pure-Java documentation/reflection-test mirror, never used for name-based filtering at
 * runtime).
 *
 * <p><b>P0-1 (C2S):</b> at the {@code Connection.channelRead0} choke point a locked player may
 * only deliver the small allow-list below to vanilla handlers. Everything else (spectator
 * teleport-to-entity, creative slots, containers, NBT tag queries, command-block/structure/jigsaw,
 * signs/books/recipes/advancements, abilities, vehicles, pick/swap, pong, resource-pack) is
 * dropped before any handler runs. {@code ServerboundMovePlayerPacket}, {@code PlayerAction},
 * {@code UseItemOn}, {@code UseItem} and {@code Interact} are allowed through to their handlers
 * only because those handlers apply the dedicated hard-freeze / cancel+ghost-resync logic
 * (defense in depth); they never perform the vanilla effect while locked. 1.18.2 has no
 * ServerboundChatCommandPacket/ChatAck/ChatSessionUpdate (chat and commands share
 * ServerboundChatPacket); 1.19+ secure-chat packets do not exist here.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the join window between vanilla login and the server moving
 * the player into {@code unilogin:void}, every world-data / entity / position / block / particle /
 * sound / map / border / team / scoreboard / boss-bar packet below is suppressed for that player.
 * Login/Respawn/CustomPayload/KeepAlive/ChatPacket/title/subtitle/actionbar/inventory/command-tree
 * packets are not in the set. Once the player is in void the pre-void filter is off and void
 * chunks/positions/entities arrive normally.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** World-data/entity/position S2C packet simple names dropped for a locked player until void. */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "ClientboundAddEntityPacket", "ClientboundAddExperienceOrbPacket", "ClientboundAddMobPacket",
            "ClientboundAddPaintingPacket", "ClientboundAddPlayerPacket",
            "ClientboundAddVibrationSignalPacket", "ClientboundAnimatePacket",
            "ClientboundBlockBreakAckPacket", "ClientboundBlockDestructionPacket",
            "ClientboundBlockEntityDataPacket", "ClientboundBlockEventPacket",
            "ClientboundBlockUpdatePacket", "ClientboundCustomSoundPacket", "ClientboundEntityEventPacket",
            "ClientboundExplodePacket", "ClientboundForgetLevelChunkPacket",
            "ClientboundInitializeBorderPacket", "ClientboundLevelChunkWithLightPacket",
            "ClientboundLevelEventPacket", "ClientboundLevelParticlesPacket", "ClientboundLightUpdatePacket",
            "ClientboundMapItemDataPacket", "ClientboundMoveEntityPacket", "ClientboundMoveVehiclePacket",
            "ClientboundOpenSignEditorPacket", "ClientboundPingPacket", "ClientboundPlayerCombatEndPacket",
            "ClientboundPlayerCombatEnterPacket", "ClientboundPlayerCombatKillPacket",
            "ClientboundPlayerLookAtPacket", "ClientboundPlayerPositionPacket",
            "ClientboundRemoveEntitiesPacket", "ClientboundRemoveMobEffectPacket",
            "ClientboundRotateHeadPacket", "ClientboundSectionBlocksUpdatePacket",
            "ClientboundSetBorderCenterPacket", "ClientboundSetBorderLerpSizePacket",
            "ClientboundSetBorderSizePacket", "ClientboundSetBorderWarningDelayPacket",
            "ClientboundSetBorderWarningDistancePacket", "ClientboundSetCameraPacket",
            "ClientboundSetChunkCacheCenterPacket", "ClientboundSetChunkCacheRadiusPacket",
            "ClientboundSetDefaultSpawnPositionPacket", "ClientboundSetEntityDataPacket",
            "ClientboundSetEntityLinkPacket", "ClientboundSetEntityMotionPacket",
            "ClientboundSetEquipmentPacket", "ClientboundSetPassengersPacket",
            "ClientboundSetSimulationDistancePacket", "ClientboundSetTimePacket",
            "ClientboundSoundEntityPacket", "ClientboundSoundPacket", "ClientboundStopSoundPacket",
            "ClientboundTagQueryPacket", "ClientboundTeleportEntityPacket",
            "ClientboundUpdateAttributesPacket", "ClientboundUpdateMobEffectPacket",
            // task-96: Team/Scoreboard/BossBar metadata must never reach a pre-void player.
            "ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundSetScorePacket",
            "ClientboundBossEventPacket");

    /** C2S packet simple names allowed through to locked-player handlers (11 for 1.18.2). */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundCustomPayloadPacket", "ServerboundClientInformationPacket",
            "ServerboundKeepAlivePacket", "ServerboundAcceptTeleportationPacket",
            "ServerboundChatPacket", "ServerboundCommandSuggestionPacket",
            "ServerboundMovePlayerPacket", "ServerboundPlayerActionPacket",
            "ServerboundUseItemOnPacket", "ServerboundUseItemPacket", "ServerboundInteractPacket");

    /**
     * task-82/93/96/104: other-player info channels dropped for the whole locked void episode,
     * including newly sent metadata. 1.18.2 has a single {@code ClientboundChatPacket}; other
     * players' chat, join/leave and death messages are classified by ChatType/sender/translation
     * key in {@code ForgeIsolationGuard.shouldDropLockedChat} and suppressed; the player-info
     * (Tab) packet is filtered entry-by-entry to self in the mixin. Active clear packets sent on
     * /logout run under listSyncBypass.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "ClientboundBossEventPacket", "ClientboundPlayerCombatKillPacket",
            "ClientboundTabListPacket", "ClientboundSetDisplayObjectivePacket",
            "ClientboundSetObjectivePacket", "ClientboundSetScorePacket",
            "ClientboundSetPlayerTeamPacket");

    /**
     * Every other real 1.18.2 serverbound play packet (the complement of {@link #LOCKED_C2S_ALLOW}):
     * denied for locked players at the Connection read choke point.
     */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "ServerboundBlockEntityTagQuery", "ServerboundChangeDifficultyPacket",
            "ServerboundClientCommandPacket", "ServerboundContainerButtonClickPacket",
            "ServerboundContainerClickPacket", "ServerboundContainerClosePacket",
            "ServerboundEditBookPacket", "ServerboundEntityTagQuery", "ServerboundJigsawGeneratePacket",
            "ServerboundLockDifficultyPacket", "ServerboundMoveVehiclePacket",
            "ServerboundPaddleBoatPacket", "ServerboundPickItemPacket", "ServerboundPlaceRecipePacket",
            "ServerboundPlayerAbilitiesPacket", "ServerboundPlayerCommandPacket",
            "ServerboundPlayerInputPacket", "ServerboundPongPacket",
            "ServerboundRecipeBookChangeSettingsPacket", "ServerboundRecipeBookSeenRecipePacket",
            "ServerboundRenameItemPacket", "ServerboundResourcePackPacket",
            "ServerboundSeenAdvancementsPacket", "ServerboundSelectTradePacket",
            "ServerboundSetBeaconPacket", "ServerboundSetCarriedItemPacket",
            "ServerboundSetCommandBlockPacket", "ServerboundSetCommandMinecartPacket",
            "ServerboundSetCreativeModeSlotPacket", "ServerboundSetJigsawBlockPacket",
            "ServerboundSetStructureBlockPacket", "ServerboundSignUpdatePacket",
            "ServerboundSwingPacket", "ServerboundTeleportToEntityPacket");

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
