package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-76/84 security policy tables for locked (unauthenticated) players, adapted to the real
 * Minecraft 1.21.11 packet classes (Yarn 1.21.11+build.6; verified by reflection in
 * {@code IsolationSecurityPolicyTest}).
 *
 * <p><b>P0-1 (C2S allowlist-deny):</b> every real play-phase C2S packet is classified as either
 * explicitly allow-listed ({@link #LOCKED_C2S_ALLOW}) or denied/guarded ({@link #LOCKED_C2S_DENY}).
 * A locked player may only reach the minimal auth/chat/liveness plumbing set; every other handler
 * has a HEAD cancel guard in {@code ServerPlayNetworkHandlerMixin} /
 * {@code ServerCommonNetworkHandlerMixin}. In particular the vanilla spectator-teleport packet
 * ({@link #LOCKED_C2S_DENY} contains {@code SpectatorTeleportC2SPacket}) must never reach vanilla
 * {@code onSpectatorTeleport}, which would teleport a void spectator to an authenticated player
 * and stream overworld chunks/entities to them.</p>
 *
 * <p>1.21.11 naming changes vs 1.21.1: {@code PickFromInventoryC2SPacket} was replaced by
 * {@code PickItemFromBlockC2SPacket} + {@code PickItemFromEntityC2SPacket}; new handlers
 * {@code BundleItemSelectedC2SPacket}, {@code ChangeGameModeC2SPacket},
 * {@code DebugSubscriptionRequestC2SPacket}, {@code SetTestBlockC2SPacket},
 * {@code SlotChangedStateC2SPacket}, {@code TestInstanceBlockActionC2SPacket},
 * {@code CustomClickActionC2SPacket}, {@code CookieResponseC2SPacket},
 * {@code AcknowledgeChunksC2SPacket}, {@code AcknowledgeReconfigurationC2SPacket},
 * {@code ClientTickEndC2SPacket}, {@code PlayerLoadedC2SPacket} exist; all are classified below.
 * The minimal allow-list adds only the benign connection/chunk-loading plumbing
 * ({@code AcknowledgeChunksC2SPacket}, {@code AcknowledgeReconfigurationC2SPacket},
 * {@code ClientTickEndC2SPacket}, {@code PlayerLoadedC2SPacket}) which cannot read world data or
 * change position.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the short join window between the vanilla login and the
 * server moving the player into {@code unilogin:void}, every world-data/entity/position packet in
 * {@link #PRE_VOID_S2C_DROP} is suppressed for that player. Login/respawn/custom payload/keep-alive/
 * chat/title/actionbar/inventory/command-tree packets are NOT in this set and pass through. Once
 * the player is in the void (isolationVoidActive), the filter is off and void chunks/entities are
 * delivered normally. 1.21.11 adds debug/data packets (block/chunk/entity/event value debug,
 * debug sample, game-test highlight, projectile power, minecart path, entity position sync,
 * waypoints, world time) which are dropped as well; {@code ExperienceOrbSpawnS2CPacket} no longer
 * exists in 1.21.11.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** S2C packets dropped for a locked player until they are inside the void (P1-2). */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "BlockBreakingProgressS2CPacket", "BlockEntityUpdateS2CPacket", "BlockEventS2CPacket",
            "BlockUpdateS2CPacket", "BlockValueDebugS2CPacket", "BundleS2CPacket",
            "ChunkBiomeDataS2CPacket", "ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket",
            "ChunkRenderDistanceCenterS2CPacket", "ChunkValueDebugS2CPacket", "DamageTiltS2CPacket",
            "DebugSampleS2CPacket", "EntitiesDestroyS2CPacket", "EntityAnimationS2CPacket",
            "EntityAttachS2CPacket", "EntityAttributesS2CPacket", "EntityDamageS2CPacket",
            "EntityEquipmentUpdateS2CPacket", "EntityPassengersSetS2CPacket",
            "EntityPositionS2CPacket", "EntityPositionSyncS2CPacket", "EntityS2CPacket",
            "EntitySetHeadYawS2CPacket", "EntitySpawnS2CPacket", "EntityStatusEffectS2CPacket",
            "EntityStatusS2CPacket", "EntityTrackerUpdateS2CPacket", "EntityValueDebugS2CPacket",
            "EntityVelocityUpdateS2CPacket", "EventDebugS2CPacket", "ExplosionS2CPacket",
            "GameTestHighlightPosS2CPacket", "ItemPickupAnimationS2CPacket", "LightUpdateS2CPacket",
            "LookAtS2CPacket", "MapUpdateS2CPacket", "MoveMinecartAlongTrackS2CPacket",
            "NbtQueryResponseS2CPacket", "ParticleS2CPacket", "PlayerPositionLookS2CPacket",
            "PlayerSpawnPositionS2CPacket", "PlaySoundFromEntityS2CPacket", "PlaySoundS2CPacket",
            "ProjectilePowerS2CPacket", "RemoveEntityStatusEffectS2CPacket",
            "SetCameraEntityS2CPacket", "SignEditorOpenS2CPacket", "StopSoundS2CPacket",
            "UnloadChunkS2CPacket", "VehicleMoveS2CPacket", "WaypointS2CPacket",
            "WorldBorderCenterChangedS2CPacket", "WorldBorderInitializeS2CPacket",
            "WorldBorderInterpolateSizeS2CPacket", "WorldBorderSizeChangedS2CPacket",
            "WorldBorderWarningBlocksChangedS2CPacket", "WorldBorderWarningTimeChangedS2CPacket",
            "WorldEventS2CPacket", "WorldTimeUpdateS2CPacket");

    /**
     * C2S handlers that are cancelled for locked players: either by a dedicated guard in
     * {@code ServerPlayNetworkHandlerMixin} / {@code ServerCommonNetworkHandlerMixin} or by the
     * existing command/chat/suggestion guards. 1.21.11: 50 classes (46 play + 4 common).
     */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "AdvancementTabC2SPacket", "BoatPaddleStateC2SPacket", "BookUpdateC2SPacket",
            "BundleItemSelectedC2SPacket", "ButtonClickC2SPacket", "ChangeGameModeC2SPacket",
            "ClickSlotC2SPacket", "ClientCommandC2SPacket", "ClientStatusC2SPacket",
            "CloseHandledScreenC2SPacket", "CommonPongC2SPacket", "CookieResponseC2SPacket",
            "CraftRequestC2SPacket", "CreativeInventoryActionC2SPacket",
            "CustomClickActionC2SPacket", "DebugSubscriptionRequestC2SPacket",
            "HandSwingC2SPacket", "JigsawGeneratingC2SPacket",
            "PickItemFromBlockC2SPacket", "PickItemFromEntityC2SPacket", "PlayerActionC2SPacket",
            "PlayerInputC2SPacket", "PlayerInteractBlockC2SPacket",
            "PlayerInteractEntityC2SPacket", "PlayerInteractItemC2SPacket",
            "PlayerMoveC2SPacket", "QueryBlockNbtC2SPacket",
            "QueryEntityNbtC2SPacket", "RecipeBookDataC2SPacket", "RecipeCategoryOptionsC2SPacket",
            "RenameItemC2SPacket", "ResourcePackStatusC2SPacket", "SelectMerchantTradeC2SPacket",
            "SetTestBlockC2SPacket", "SlotChangedStateC2SPacket", "SpectatorTeleportC2SPacket",
            "TestInstanceBlockActionC2SPacket", "UpdateBeaconC2SPacket",
            "UpdateCommandBlockC2SPacket", "UpdateCommandBlockMinecartC2SPacket",
            "UpdateDifficultyC2SPacket", "UpdateDifficultyLockC2SPacket",
            "UpdateJigsawC2SPacket", "UpdatePlayerAbilitiesC2SPacket",
            "UpdateSelectedSlotC2SPacket", "UpdateSignC2SPacket",
            "UpdateStructureBlockC2SPacket", "VehicleMoveC2SPacket");

    /**
     * The minimal C2S allow-list for locked players (12 classes). Everything in this set has an
     * own guard or is strictly connection/auth plumbing:
     * <ul>
     *   <li>{@code TeleportConfirmC2SPacket}: acknowledges server position teleports (includes
     *       the void snap-back); vanilla validates the id, it cannot read world data or change
     *       position.</li>
     *   <li>{@code KeepAliveC2SPacket}: connection liveness.</li>
     *   <li>{@code ClientOptionsC2SPacket} (1.21.1+ name of ClientSettings): language / view
     *       settings (feeds localized reminders; TAIL refreshes locale).</li>
     *   <li>{@code CustomPayloadC2SPacket}: UniLogin auth channel (ClientHello / ModeSwitch /
     *       AuthSubmit) via Fabric networking; unrelated custom payloads are inert.</li>
     *   <li>{@code CommandExecutionC2SPacket} and {@code ChatCommandSignedC2SPacket}: both go
     *       through the existing locked command whitelist ({@code /login /register /logout
     *       /changepassword} etc.); all other commands are denied.</li>
     *   <li>{@code RequestCommandCompletionsC2SPacket}: existing guard returns an empty
     *       completion result and cancels vanilla suggestions.</li>
     *   <li>{@code ChatMessageC2SPacket}: non-command chat is cancelled by the existing Fabric
     *       ALLOW_CHAT_MESSAGE guard (never broadcast; replies "missing slash"); slash commands
     *       use CommandExecutionC2SPacket / ChatCommandSignedC2SPacket above.</li>
     *   <li>{@code AcknowledgeChunksC2SPacket}, {@code AcknowledgeReconfigurationC2SPacket},
     *       {@code ClientTickEndC2SPacket}, {@code PlayerLoadedC2SPacket}: 1.21.11 connection /
     *       chunk-pipeline / loading-status plumbing. They carry no world data, cannot move the
     *       player or open screens, and are required for the void client to finish loading
     *       chunks and for play traffic to flow normally.</li>
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "AcknowledgeChunksC2SPacket", "AcknowledgeReconfigurationC2SPacket",
            "ChatCommandSignedC2SPacket", "ChatMessageC2SPacket", "ClientOptionsC2SPacket",
            "ClientTickEndC2SPacket", "CommandExecutionC2SPacket", "CustomPayloadC2SPacket",
            "KeepAliveC2SPacket", "MessageAcknowledgmentC2SPacket", "PlayerLoadedC2SPacket",
            "PlayerSessionC2SPacket", "RequestCommandCompletionsC2SPacket",
            "TeleportConfirmC2SPacket");

    /**
     * task-82 P2: other-player / other-entity information channels dropped for a locked void
     * player (pre-void AND while in void until authenticated). Player list and remove packets are
     * handled separately (self entries only); join/leave system GameMessage keys are also
     * suppressed in the runtime filter. Signed outbound chat is suppressed at
     * {@code ServerPlayNetworkHandler.sendChatMessage} HEAD (H-01) before signature-chain mutation
     * rather than dropping {@code ChatMessageS2CPacket} in {@code send()}.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "BossBarS2CPacket", "ChatSuggestionsS2CPacket",
            "DeathMessageS2CPacket", "PlayerListHeaderS2CPacket", "ProfilelessChatMessageS2CPacket",
            "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
            "ScoreboardScoreResetS2CPacket", "ScoreboardScoreUpdateS2CPacket", "TeamS2CPacket",
            "WaypointS2CPacket");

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
