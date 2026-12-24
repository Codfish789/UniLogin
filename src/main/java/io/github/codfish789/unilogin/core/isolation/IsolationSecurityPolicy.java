package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-76/89 pure security policy tables for locked (unauthenticated) players on Minecraft 1.20.4
 * (Yarn {@code 1.20.4+build.3}; protocol 765).
 *
 * <p><b>P0-1 (C2S):</b> a locked player may only reach the small set of handlers that are needed
 * for authentication / chat commands / connection liveness / chunk-delivery plumbing, plus the
 * handlers that already have their own stricter guards. Everything else is denied at HEAD. In
 * particular the vanilla spectator-teleport packet ({@link #LOCKED_C2S_DENY} contains
 * SpectatorTeleportC2SPacket) must never reach vanilla {@code onSpectatorTeleport}, which would
 * teleport a void spectator to an authenticated player and stream overworld chunks/entities to
 * them.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the short join window between the vanilla login and the
 * server moving the player into {@code unilogin:void}, every world-data/entity/position packet in
 * {@link #PRE_VOID_S2C_DROP} is suppressed for that player. Login/respawn/custom payload/keep-alive/
 * chat/title/actionbar/inventory/command-tree packets are NOT in this set and pass through. Once
 * the player is in the void (isolationVoidActive), the filter is off and void chunks/entities are
 * delivered normally. The runtime Fabric filter mirrors this set with {@code instanceof} checks
 * (production class names are remapped, so runtime code must not rely on simple-name strings).</p>
 *
 * <p>1.20.4 packet mapping notes (vs the 1.20.1 reference): {@code ClientSettingsC2SPacket} is
 * {@code ClientOptionsC2SPacket}; {@code PlayPongC2SPacket} is {@code CommonPongC2SPacket} and
 * {@code ResourcePackStatusC2SPacket} moved to {@code c2s/common} (both handled by
 * {@code ServerCommonNetworkHandler}); 1.20.4 adds {@code AcknowledgeChunksC2SPacket} (chunk
 * delivery throttle ack, required to receive void chunks), {@code AcknowledgeReconfigurationC2SPacket}
 * and {@code SlotChangedStateC2SPacket}; {@code ScoreboardPlayerUpdateS2CPacket} is
 * {@code ScoreboardScoreUpdateS2CPacket}/{@code ScoreboardScoreResetS2CPacket}; and
 * {@code PlayPingS2CPacket}/{@code PlayerSpawnS2CPacket} no longer exist.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** S2C packets dropped for a locked player until they are inside the void (P1-2). */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "BlockBreakingProgressS2CPacket", "BlockEntityUpdateS2CPacket", "BlockEventS2CPacket",
            "BlockUpdateS2CPacket", "BundleS2CPacket", "ChunkBiomeDataS2CPacket", "ChunkDataS2CPacket",
            "ChunkDeltaUpdateS2CPacket", "ChunkRenderDistanceCenterS2CPacket", "DamageTiltS2CPacket",
            "EntitiesDestroyS2CPacket", "EntityAnimationS2CPacket", "EntityAttachS2CPacket",
            "EntityAttributesS2CPacket", "EntityDamageS2CPacket", "EntityEquipmentUpdateS2CPacket",
            "EntityPassengersSetS2CPacket", "EntityPositionS2CPacket", "EntityS2CPacket",
            "EntitySetHeadYawS2CPacket", "EntitySpawnS2CPacket", "EntityStatusEffectS2CPacket",
            "EntityStatusS2CPacket", "EntityTrackerUpdateS2CPacket", "EntityVelocityUpdateS2CPacket",
            "ExperienceOrbSpawnS2CPacket", "ExplosionS2CPacket", "ItemPickupAnimationS2CPacket",
            "LightUpdateS2CPacket", "LookAtS2CPacket", "MapUpdateS2CPacket", "NbtQueryResponseS2CPacket",
            "ParticleS2CPacket", "PlayerPositionLookS2CPacket", "PlayerSpawnPositionS2CPacket",
            "PlaySoundFromEntityS2CPacket", "PlaySoundS2CPacket", "RemoveEntityStatusEffectS2CPacket",
            "SetCameraEntityS2CPacket", "SignEditorOpenS2CPacket", "StopSoundS2CPacket",
            "UnloadChunkS2CPacket", "VehicleMoveS2CPacket", "WorldBorderCenterChangedS2CPacket",
            "WorldBorderInitializeS2CPacket", "WorldBorderInterpolateSizeS2CPacket",
            "WorldBorderSizeChangedS2CPacket", "WorldBorderWarningBlocksChangedS2CPacket",
            "WorldBorderWarningTimeChangedS2CPacket", "WorldEventS2CPacket");

    /**
     * C2S handlers that are cancelled for locked players: either by a dedicated guard in
     * {@code ServerPlayNetworkHandlerMixin} / {@code ServerCommonNetworkHandlerMixin}, or by the
     * task-76 deny injections. Together with {@link #LOCKED_C2S_ALLOW} this covers every top-level
     * C2S packet class of protocol 765 play/common state (43 + 8; 1.20.4 adds two play packets
     * and moves two common packets compared to 1.20.1). {@code QueryPingC2SPacket} belongs to the
     * server-list ping state and never reaches a play handler.
     */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "AcknowledgeReconfigurationC2SPacket", "AdvancementTabC2SPacket", "BoatPaddleStateC2SPacket",
            "BookUpdateC2SPacket", "ButtonClickC2SPacket", "ClickSlotC2SPacket", "ClientCommandC2SPacket",
            "ClientStatusC2SPacket", "CloseHandledScreenC2SPacket", "CommonPongC2SPacket",
            "CraftRequestC2SPacket", "CreativeInventoryActionC2SPacket", "HandSwingC2SPacket",
            "JigsawGeneratingC2SPacket", "MessageAcknowledgmentC2SPacket", "PickFromInventoryC2SPacket",
            "PlayerActionC2SPacket", "PlayerInputC2SPacket", "PlayerInteractBlockC2SPacket",
            "PlayerInteractEntityC2SPacket", "PlayerInteractItemC2SPacket", "PlayerMoveC2SPacket",
            "PlayerSessionC2SPacket", "QueryBlockNbtC2SPacket", "QueryEntityNbtC2SPacket",
            "RecipeBookDataC2SPacket", "RecipeCategoryOptionsC2SPacket", "RenameItemC2SPacket",
            "ResourcePackStatusC2SPacket", "SelectMerchantTradeC2SPacket", "SlotChangedStateC2SPacket",
            "SpectatorTeleportC2SPacket", "UpdateBeaconC2SPacket", "UpdateCommandBlockC2SPacket",
            "UpdateCommandBlockMinecartC2SPacket", "UpdateDifficultyC2SPacket",
            "UpdateDifficultyLockC2SPacket", "UpdateJigsawC2SPacket", "UpdatePlayerAbilitiesC2SPacket",
            "UpdateSelectedSlotC2SPacket", "UpdateSignC2SPacket", "UpdateStructureBlockC2SPacket",
            "VehicleMoveC2SPacket");

    /**
     * task-82 P2 (sec-auditor): other-player / other-entity information channels dropped for a
     * locked void player (pre-void AND while in void until authenticated). Player list and remove
     * packets are handled separately (self entries only); join/leave system GameMessage keys are
     * also suppressed in the runtime filter. Team/BossBar/Scoreboard/chat/header/advancement-tab-
     * independent info must not leak other players (names, UUIDs, latency, teams, scores) to a
     * locked void spectator. On authentication the full player list is re-sent; on /logout other
     * players are removed again.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "BossBarS2CPacket", "ChatMessageS2CPacket", "ChatSuggestionsS2CPacket",
            "DeathMessageS2CPacket", "PlayerListHeaderS2CPacket", "ProfilelessChatMessageS2CPacket",
            "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
            "ScoreboardScoreResetS2CPacket", "ScoreboardScoreUpdateS2CPacket", "TeamS2CPacket");

    /**
     * The minimal C2S allow-list for locked players (8 of the 51 protocol-765 play/common C2S
     * packets). Everything in this set has an own guard or is strictly connection/auth plumbing:
     * <ul>
     *   <li>TeleportConfirmC2SPacket: acknowledges server position teleports (includes the void
     *       snap-back); vanilla validates the id, it cannot read world data or change position.</li>
     *   <li>KeepAliveC2SPacket: connection liveness.</li>
     *   <li>ClientOptionsC2SPacket: language / view settings (feeds localized reminders).</li>
     *   <li>CustomPayloadC2SPacket: UniLogin auth channel (ClientHello / ModeSwitch / AuthSubmit) via
     *       Fabric networking; server-to-client payloads are not involved.</li>
     *   <li>CommandExecutionC2SPacket: goes through the existing locked command whitelist
     *       ({@code /login /register /logout /changepassword} etc.); all other commands are denied.</li>
     *   <li>RequestCommandCompletionsC2SPacket: existing guard returns an empty completion result and
     *       cancels vanilla suggestions.</li>
     *   <li>ChatMessageC2SPacket: non-command chat is cancelled by the existing Fabric
     *       ALLOW_CHAT_MESSAGE guard (never broadcast; replies "missing slash").</li>
     *   <li>AcknowledgeChunksC2SPacket: 1.20.4 chunk-delivery throttle acknowledgement
     *       ({@code desiredChunksPerTick} float only). Required so the client can receive the void
     *       chunks after the teleport; reveals nothing and cannot move/read the world.</li>
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "AcknowledgeChunksC2SPacket", "ChatMessageC2SPacket", "ClientOptionsC2SPacket",
            "CommandExecutionC2SPacket", "CustomPayloadC2SPacket", "KeepAliveC2SPacket",
            "RequestCommandCompletionsC2SPacket", "TeleportConfirmC2SPacket");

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
