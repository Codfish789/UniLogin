package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-76 pure security policy tables for locked (unauthenticated) players, adapted to
 * Minecraft 26.4.1 packet classes (Mojang official names; no Yarn/intermediary exists for 26.x).
 *
 * <p><b>P0-1 (C2S):</b> a locked player may only reach the small set of handlers that are needed
 * for authentication / chat commands / connection liveness, plus the handlers that already have
 * their own stricter guards. Everything else is denied at HEAD. In particular the vanilla
 * spectator-teleport packets ({@link #LOCKED_C2S_DENY} contains both the legacy
 * {@code ServerboundTeleportToEntityPacket} and the 26.4.1 {@code ServerboundSpectatorActionPacket})
 * must never reach vanilla spectator handling, which would teleport a void spectator to an
 * authenticated player and stream overworld chunks/entities to them.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the short join window between the vanilla login and the
 * server moving the player into {@code unilogin:void}, every world-data/entity/position packet in
 * {@link #PRE_VOID_S2C_DROP} is suppressed for that player. Login/respawn/custom payload/keep-alive/
 * chat/title/actionbar/inventory/command-tree packets are NOT in this set and pass through. Once
 * the player is in the void (isolationVoidActive), the filter is off and void chunks/entities are
 * delivered normally. The runtime Fabric filter mirrors this set with {@code instanceof}/class
 * literals ({@link io.github.codfish789.unilogin.fabric.LockedPacketFilter}).</p>
 *
 * <p>26.4.1 renames vs 1.21.1: {@code GameJoinS2CPacket -> ClientboundLoginPacket},
 * {@code ChunkDataS2CPacket -> ClientboundLevelChunkWithLightPacket},
 * {@code PlayerPositionLookS2CPacket -> ClientboundPlayerPositionPacket},
 * {@code BossBarS2CPacket -> ClientboundBossEventPacket},
 * {@code TeamS2CPacket -> ClientboundSetPlayerTeamPacket},
 * {@code GameMessageS2CPacket -> ClientboundSystemChatPacket},
 * {@code PlayerListS2CPacket -> ClientboundPlayerInfoUpdatePacket},
 * {@code OverlayMessageS2CPacket -> ClientboundSetActionBarTextPacket},
 * {@code ClientOptionsC2SPacket -> ServerboundClientInformationPacket},
 * {@code CommonPongC2SPacket -> ServerboundPongPacket},
 * {@code SpectatorTeleportC2SPacket -> ServerboundTeleportToEntityPacket} (+ new
 * {@code ServerboundSpectatorActionPacket}), {@code ChatCommandSignedC2SPacket ->
 * ServerboundChatCommandSignedPacket}; new 26.4.1 packets (SetGameRule/SetTestBlock/
 * TestInstanceBlockAction/Punch/Attack/CustomClickAction/DebugSubscription/ContainerSlotState/
 * SelectBundleItem/SetJigsawBlock/SetStructureBlock/SetCommandBlock/SetCommandMinecart/EditBook
 * etc.) are denied as well.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** S2C packets dropped for a locked player until they are inside the void (P1-2). 26.4.1: 60 classes. */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "ClientboundAddEntityMotionPacket", "ClientboundAddEntityPacket",
            "ClientboundAnimatePacket", "ClientboundBlockDestructionPacket",
            "ClientboundBlockEntityDataPacket", "ClientboundBlockEventPacket", "ClientboundBlockUpdatePacket",
            "ClientboundBundlePacket", "ClientboundChunkBatchFinishedPacket", "ClientboundChunkBatchStartPacket",
            "ClientboundChunksBiomesPacket", "ClientboundDamageEventPacket", "ClientboundDebugBlockValuePacket",
            "ClientboundDebugChunkValuePacket", "ClientboundDebugEntityValuePacket",
            "ClientboundEntityEventPacket", "ClientboundEntityPositionSyncPacket", "ClientboundExplodePacket",
            "ClientboundForgetLevelChunkPacket", "ClientboundGameRuleValuesPacket", "ClientboundHurtAnimationPacket",
            "ClientboundInitializeBorderPacket", "ClientboundLevelChunkWithLightPacket", "ClientboundLevelEventPacket",
            "ClientboundLevelParticlesPacket", "ClientboundLightUpdatePacket", "ClientboundMapItemDataPacket",
            "ClientboundMoveEntityPacket", "ClientboundMoveMinecartPacket", "ClientboundMoveVehiclePacket",
            "ClientboundOpenSignEditorPacket", "ClientboundPlayerLookAtPacket", "ClientboundPlayerPositionPacket",
            "ClientboundPlayerRotationPacket", "ClientboundRemoveEntitiesPacket", "ClientboundRemoveMobEffectPacket",
            "ClientboundRotateHeadPacket", "ClientboundSectionBlocksUpdatePacket", "ClientboundSetBorderCenterPacket",
            "ClientboundSetBorderLerpSizePacket", "ClientboundSetBorderSizePacket",
            "ClientboundSetBorderWarningDelayPacket", "ClientboundSetBorderWarningDistancePacket",
            "ClientboundSetCameraPacket", "ClientboundSetChunkCacheCenterPacket",
            "ClientboundSetDefaultSpawnPositionPacket", "ClientboundSetEntityDataPacket",
            "ClientboundSetEntityLinkPacket", "ClientboundSetEntityMotionPacket", "ClientboundSetEquipmentPacket",
            "ClientboundSetPassengersPacket", "ClientboundSoundEntityPacket", "ClientboundSoundPacket",
            "ClientboundStopSoundPacket", "ClientboundTagQueryPacket", "ClientboundTakeItemEntityPacket",
            "ClientboundTeleportEntityPacket", "ClientboundTrackedWaypointPacket",
            "ClientboundUpdateAttributesPacket", "ClientboundUpdateMobEffectPacket");

    /**
     * C2S handlers that are cancelled for locked players: either by a dedicated guard mixin (move /
     * action / interact / inventory / command / completions) or by the deny-by-default C2S gate in
     * {@code ServerGamePacketListenerImpl.shouldHandleMessage} and the deny injections in
     * {@code ServerPlayNetworkHandlerMixin} / {@code ServerCommonPacketListenerMixin}. 26.4.1: 52
     * classes (all {@code net.minecraft.network.protocol.game} packets that are dangerous for a
     * locked player; the rest of the game/common C2S traffic is limited to the allow + plumbing
     * sets below by the runtime gate).
     */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "ServerboundAttackPacket", "ServerboundBlockEntityTagQueryPacket", "ServerboundChangeDifficultyPacket",
            "ServerboundChangeGameModePacket", "ServerboundClientCommandPacket",
            "ServerboundContainerButtonClickPacket", "ServerboundContainerClickPacket",
            "ServerboundContainerClosePacket", "ServerboundContainerSlotStateChangedPacket",
            "ServerboundCustomClickActionPacket", "ServerboundDebugSubscriptionRequestPacket",
            "ServerboundEditBookPacket", "ServerboundEntityTagQueryPacket", "ServerboundInteractPacket",
            "ServerboundJigsawGeneratePacket", "ServerboundLockDifficultyPacket", "ServerboundMovePlayerPacket",
            "ServerboundMoveVehiclePacket", "ServerboundPaddleBoatPacket", "ServerboundPickItemFromBlockPacket",
            "ServerboundPickItemFromEntityPacket", "ServerboundPlaceRecipePacket", "ServerboundPlayerAbilitiesPacket",
            "ServerboundPlayerActionPacket", "ServerboundPlayerCommandPacket", "ServerboundPlayerInputPacket",
            "ServerboundPongPacket", "ServerboundPunchPacket", "ServerboundRecipeBookChangeSettingsPacket",
            "ServerboundRecipeBookSeenRecipePacket", "ServerboundRenameItemPacket", "ServerboundResourcePackPacket",
            "ServerboundSeenAdvancementsPacket", "ServerboundSelectBundleItemPacket", "ServerboundSelectTradePacket",
            "ServerboundSetBeaconPacket", "ServerboundSetCarriedItemPacket", "ServerboundSetCommandBlockPacket",
            "ServerboundSetCommandMinecartPacket", "ServerboundSetCreativeModeSlotPacket",
            "ServerboundSetGameRulePacket", "ServerboundSetJigsawBlockPacket", "ServerboundSetStructureBlockPacket",
            "ServerboundSetTestBlockPacket", "ServerboundSignUpdatePacket", "ServerboundSpectatorActionPacket",
            "ServerboundTeleportToEntityPacket", "ServerboundTestInstanceBlockActionPacket",
            "ServerboundUseItemOnPacket", "ServerboundUseItemPacket");

    /**
     * C2S packets denied/guarded by dedicated server-thread {@code @At("HEAD")} handlers in
     * {@code ServerPlayNetworkHandlerMixin} that perform movement snap-back / look-sync or client
     * block/inventory prediction resync. {@code shouldHandleMessage} lets these packets reach their
     * dedicated HEAD guards (never vanilla gameplay handling, except look-only camera updates).
     */
    public static final Set<String> LOCKED_C2S_GUARDED = Set.of(
            "ServerboundMovePlayerPacket",
            "ServerboundPlayerActionPacket",
            "ServerboundUseItemOnPacket",
            "ServerboundUseItemPacket",
            "ServerboundContainerClickPacket",
            "ServerboundSetCreativeModeSlotPacket");

    /**
     * task-82 P2 (sec-auditor): other-player / other-entity information channels dropped for a
     * locked void player (pre-void AND while in void until authenticated). Player list and remove
     * packets are handled separately (self entries only); join/leave system message keys are also
     * suppressed in the runtime filter. Signed player chat ({@code ClientboundPlayerChatPacket}) is
     * suppressed at {@code ServerGamePacketListenerImpl.sendPlayerChatMessage} HEAD BEFORE
     * {@code nextChatIndex++}, {@code messageSignatureCache.push}, and {@code lastSeenMessages.addPending},
     * so it is deliberately NOT dropped post-state inside {@code send()}.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "ClientboundBossEventPacket", "ClientboundCustomChatCompletionsPacket", "ClientboundDisguisedChatPacket",
            "ClientboundPlayerCombatKillPacket", "ClientboundResetScorePacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundSetObjectivePacket",
            "ClientboundSetPlayerTeamPacket", "ClientboundSetScorePacket", "ClientboundTabListPacket");

    /**
     * The minimal C2S allow-list for locked players. Everything in this set has an own guard or is
     * strictly connection/auth plumbing:
     * <ul>
     *   <li>ServerboundAcceptTeleportationPacket: acknowledges server position teleports (includes
     *       the void snap-back); vanilla validates the id, it cannot read world data or change
     *       position.</li>
     *   <li>ServerboundKeepAlivePacket: connection liveness.</li>
     *   <li>ServerboundClientInformationPacket: language / view settings (feeds localized reminders).</li>
     *   <li>ServerboundCustomPayloadPacket: UniLogin auth channel (ClientHello / ModeSwitch /
     *       AuthSubmit) via Fabric networking.</li>
     *   <li>ServerboundChatCommandPacket and ServerboundChatCommandSignedPacket: both go through the
     *       existing locked command whitelist ({@code /login /register /logout /changepassword}
     *       etc.); all other commands are denied.</li>
     *   <li>ServerboundCommandSuggestionPacket: existing guard returns an empty completion result
     *       and cancels vanilla suggestions.</li>
     *   <li>ServerboundChatPacket: non-command chat is cancelled by the existing Fabric
     *       ALLOW_CHAT_MESSAGE guard (never broadcast; replies "missing slash").</li>
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundAcceptTeleportationPacket", "ServerboundChatCommandPacket",
            "ServerboundChatCommandSignedPacket", "ServerboundChatPacket", "ServerboundClientInformationPacket",
            "ServerboundCommandSuggestionPacket", "ServerboundCustomPayloadPacket", "ServerboundKeepAlivePacket");

    /**
     * 26.4.1: harmless connection/loading/chat-session plumbing that a locked vanilla client
     * legitimately sends and that cannot move, read or modify the world: post-respawn player-loaded
     * ack, client tick end, chunk-batch flow control, configuration-phase acknowledgement, cookie
     * response, ping, and chat signature/session state synchronization ({@code ServerboundChatAckPacket}
     * / {@code ServerboundChatSessionUpdatePacket}). The deny-by-default {@code shouldHandleMessage}
     * gate passes {@link #LOCKED_C2S_ALLOW} union this set union {@link #LOCKED_C2S_GUARDED}.
     */
    public static final Set<String> LOCKED_C2S_PLUMBING = Set.of(
            "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket",
            "ServerboundChunkBatchReceivedPacket", "ServerboundClientTickEndPacket",
            "ServerboundConfigurationAcknowledgedPacket", "ServerboundCookieResponsePacket",
            "ServerboundPingRequestPacket", "ServerboundPlayerLoadedPacket");

    public static boolean isLockedC2SGuarded(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_GUARDED.contains(packetSimpleName);
    }

    public static boolean isLockedC2SPlumbing(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_PLUMBING.contains(packetSimpleName);
    }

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
