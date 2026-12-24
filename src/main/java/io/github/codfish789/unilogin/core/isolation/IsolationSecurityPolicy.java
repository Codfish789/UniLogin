package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-76 pure security tables for locked (unauthenticated) players on 1.17.1-Forge.
 *
 * <p><b>P0-1 (C2S deny-by-default):</b> a locked player may only reach a minimal allow-list of
 * serverbound play handlers: auth custom payloads, client settings (locale), keep-alive, teleport
 * confirmation, chat/commands, Tab completion (own guard), movement (own freeze guard, rotation
 * only), and the block/entity interaction packets that already have server-side Forge-event
 * guards with block/inventory resync. Everything else is denied at the network read choke point.
 * In particular {@code ServerboundTeleportToEntityPacket} (vanilla spectator-teleport-to-entity)
 * must never run for a locked spectator: it would move the void spectator to an authenticated
 * player and stream overworld chunks/entities.</p>
 *
 * <p><b>P1-2 (S2C pre-void filter):</b> between the vanilla login and the moment the player is
 * moved into {@code unilogin:void}, all world-data / entity / position / block / particle / sound
 * / map / world-border packets are dropped for that player. Login, respawn, custom payload,
 * keep-alive, chat, title/subtitle/actionbar, inventory, recipes and command tree packets pass.
 * Player-info packets are handled separately (strip to self only while locked; full Tab list is
 * re-sent after authentication).</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** C2S packets a locked player may still send (anything else is denied). */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundAcceptTeleportationPacket", "ServerboundChatPacket",
            "ServerboundClientInformationPacket", "ServerboundCommandSuggestionPacket",
            "ServerboundCustomPayloadPacket", "ServerboundInteractPacket",
            "ServerboundKeepAlivePacket", "ServerboundMovePlayerPacket",
            "ServerboundPlayerActionPacket", "ServerboundUseItemOnPacket", "ServerboundUseItemPacket");

    /** High-risk C2S packets that are always denied for locked players (documented subset). */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "ServerboundChangeDifficultyPacket", "ServerboundClientCommandPacket",
            "ServerboundContainerButtonClickPacket", "ServerboundContainerClickPacket",
            "ServerboundContainerClosePacket", "ServerboundEditBookPacket",
            "ServerboundEntityTagQuery", "ServerboundBlockEntityTagQuery",
            "ServerboundJigsawGeneratePacket", "ServerboundLockDifficultyPacket",
            "ServerboundMoveVehiclePacket", "ServerboundPaddleBoatPacket",
            "ServerboundPickItemPacket", "ServerboundPlaceRecipePacket",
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

    /** S2C packets dropped for a locked player during the pre-void window (P1-2). */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "ClientboundAddEntityPacket", "ClientboundAddExperienceOrbPacket",
            "ClientboundAddMobPacket", "ClientboundAddPaintingPacket",
            "ClientboundAddPlayerPacket", "ClientboundAddVibrationSignalPacket",
            "ClientboundAnimatePacket", "ClientboundBlockBreakAckPacket",
            "ClientboundBlockDestructionPacket", "ClientboundBlockEntityDataPacket",
            "ClientboundBlockEventPacket", "ClientboundBlockUpdatePacket",
            "ClientboundCustomSoundPacket", "ClientboundEntityEventPacket",
            "ClientboundExplodePacket", "ClientboundForgetLevelChunkPacket",
            "ClientboundInitializeBorderPacket", "ClientboundLevelChunkPacket",
            "ClientboundLevelEventPacket", "ClientboundLevelParticlesPacket",
            "ClientboundLightUpdatePacket", "ClientboundMapItemDataPacket",
            "ClientboundMoveEntityPacket", "ClientboundPingPacket",
            "ClientboundPlayerCombatEndPacket", "ClientboundPlayerCombatEnterPacket",
            "ClientboundPlayerCombatKillPacket", "ClientboundPlayerLookAtPacket",
            "ClientboundPlayerPositionPacket", "ClientboundRemoveEntitiesPacket",
            "ClientboundRemoveMobEffectPacket", "ClientboundRotateHeadPacket",
            "ClientboundSectionBlocksUpdatePacket", "ClientboundSetBorderCenterPacket",
            "ClientboundSetBorderLerpSizePacket", "ClientboundSetBorderSizePacket",
            "ClientboundSetBorderWarningDelayPacket", "ClientboundSetBorderWarningDistancePacket",
            "ClientboundSetCameraPacket", "ClientboundSetChunkCacheCenterPacket",
            "ClientboundSetChunkCacheRadiusPacket", "ClientboundSetDefaultSpawnPositionPacket",
            "ClientboundSetEntityDataPacket", "ClientboundSetEntityLinkPacket",
            "ClientboundSetEntityMotionPacket", "ClientboundSetEquipmentPacket",
            "ClientboundSetPassengersPacket", "ClientboundSetTimePacket",
            "ClientboundSoundEntityPacket", "ClientboundSoundPacket",
            "ClientboundStopSoundPacket", "ClientboundTagQueryPacket",
            "ClientboundTeleportEntityPacket", "ClientboundUpdateAttributesPacket",
            "ClientboundUpdateMobEffectPacket",
            // task-96: metadata must never reach a pre-void player.
            "ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundSetScorePacket",
            "ClientboundBossEventPacket");

    /**
     * task-96: Team / Scoreboard (sidebar) / BossBar metadata packets suppressed for the whole
     * locked void episode. On /logout relock the client's already-received model is actively
     * cleared (team remove, score remove, objective remove, display slots null, bossbar remove);
     * the deliberate clear packets bypass the filter, and authentication re-syncs the metadata.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundSetScorePacket",
            "ClientboundBossEventPacket",
            // task-104: Tab header/footer and the combat-kill (death screen) packet.
            "ClientboundTabListPacket", "ClientboundPlayerCombatKillPacket");

    /**
     * task-104: in 1.17.1 there is no separate clientbound player-chat / system-chat packet — all
     * chat shares {@code ClientboundChatPacket} with a {@code ChatType} (CHAT / SYSTEM / GAME_INFO):
     * CHAT with a non-zero sender is other players' chat (dropped); SYSTEM translatable messages
     * for join/leave or death are dropped; SYSTEM literal messages (UniLogin guide / errors /
     * confirmations / command feedback), zero-sender CHAT and GAME_INFO are kept.
     */
    public static final String CHAT_PACKET = "ClientboundChatPacket";

    /** task-104: vanilla 1.17.1 system-chat translation keys for join/leave broadcasts. */
    public static final Set<String> JOIN_LEAVE_MESSAGE_KEYS = Set.of(
            "multiplayer.player.joined", "multiplayer.player.left", "multiplayer.player.joined.renamed");

    /** task-104: vanilla 1.17.1 death message translation keys all start with this prefix. */
    public static final String DEATH_MESSAGE_KEY_PREFIX = "death.";

    /** True when a serverbound play packet is allowed to reach vanilla handlers for a locked player. */
    public static boolean isLockedC2SAllowed(String packetSimpleName) {
        if (packetSimpleName == null) {
            return false;
        }
        // Pos/PosRot/Rot/StatusOnly subclasses are all movement packets (the freeze mixin handles them).
        if (packetSimpleName.startsWith("ServerboundMovePlayerPacket")) {
            return true;
        }
        return LOCKED_C2S_ALLOW.contains(packetSimpleName);
    }

    /** True when a serverbound play packet must be dropped for a locked player (deny-by-default). */
    public static boolean isLockedC2SDenied(String packetSimpleName) {
        return !isLockedC2SAllowed(packetSimpleName);
    }

    /** True when an outbound world-data packet must be dropped during the pre-void window. */
    public static boolean isPreVoidS2CDrop(String packetSimpleName) {
        if (packetSimpleName == null) {
            return false;
        }
        if (packetSimpleName.startsWith("ClientboundMoveEntityPacket")) {
            return true;
        }
        return PRE_VOID_S2C_DROP.contains(packetSimpleName);
    }

    /** Player-info packets are stripped to self-only for locked players; full list is re-sent after auth. */
    public static boolean isPlayerInfoPacket(String packetSimpleName) {
        return "ClientboundPlayerInfoPacket".equals(packetSimpleName);
    }

    /** task-96: true when a new Team/Scoreboard/BossBar packet must be dropped while locked. */
    public static boolean isLockedInfoS2CDrop(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_INFO_S2C_DROP.contains(packetSimpleName);
    }

    /** task-104: true for a vanilla join/leave system-chat translation key. */
    public static boolean isJoinLeaveMessageKey(String key) {
        return key != null && JOIN_LEAVE_MESSAGE_KEYS.contains(key);
    }

    /** task-104: true for a vanilla death-message translation key (death.attack.*, death.fell.*, ...). */
    public static boolean isDeathMessageKey(String key) {
        return key != null && key.startsWith(DEATH_MESSAGE_KEY_PREFIX);
    }
}
