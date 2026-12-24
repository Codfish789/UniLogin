package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * task-80 (aligned with 1.20.1-Fabric task-76) pure security policy tables for locked
 * (unauthenticated) players on Minecraft 1.17.1 / Yarn 1.17.1+build.65.
 *
 * <p><b>P0-1 (C2S):</b> a locked player may only reach the small set of C2S handlers that are
 * needed for authentication / chat commands / connection liveness, plus the handlers that already
 * have their own stricter guards ({@code onPlayerMove}, {@code onPlayerAction}, interact, slot /
 * inventory, {@code onGameMessage}, {@code onClientCommand}, {@code onClientStatus}, sign update,
 * command completions, ...). Everything else is denied at HEAD. In particular the vanilla
 * spectator-teleport packet ({@code SpectatorTeleportC2SPacket}, handled by
 * {@code ServerPlayNetworkHandler#onSpectatorTeleport}) must never run for a locked spectator in
 * void: it would teleport them to an authenticated player and stream overworld chunks/entities to
 * them.</p>
 *
 * <p><b>P1-2 (S2C pre-void):</b> during the join window between the vanilla login (GameJoin) and
 * the server moving the player into {@code unilogin:void}, every world-data / entity / position /
 * block / particle / sound / map / world-border S2C packet in {@link #PRE_VOID_S2C_DROP} is
 * suppressed for that locked player. Login / respawn / custom payload / keep-alive / chat / title /
 * subtitle / actionbar / player list / command tree / recipes / inventory / abilities / game state
 * packets are NOT in this set and pass through. Once the player is in the void
 * ({@code isolationVoidActive=true}, set before the void teleport packets are sent), the filter is
 * off and void data is delivered normally.</p>
 *
 * <p>The runtime Fabric filter ({@code LockedPacketFilter}) mirrors {@link #PRE_VOID_S2C_DROP}
 * using class literals (production class names are remapped, so runtime code must not rely on
 * simple-name strings). {@code Fabric1171AdaptationTest} reflects over the real 1.17.1
 * {@code ServerPlayNetworkHandler} and the packet classes to prove that every C2S handler is
 * accounted for and every drop-set entry is a real 1.17.1 S2C packet class.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** S2C packets dropped for a locked player until they are inside the void (P1-2), 1.17.1 names. */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            // chunks / lighting / terrain
            "ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket", "ChunkLoadDistanceS2CPacket",
            "ChunkRenderDistanceCenterS2CPacket", "LightUpdateS2CPacket", "UnloadChunkS2CPacket",
            "BlockBreakingProgressS2CPacket", "BlockEntityUpdateS2CPacket", "BlockEventS2CPacket",
            "BlockUpdateS2CPacket", "MapUpdateS2CPacket", "WorldEventS2CPacket", "ExplosionS2CPacket",
            // entities / players / projectiles / items on the ground
            "EntitySpawnS2CPacket", "MobSpawnS2CPacket", "PaintingSpawnS2CPacket",
            "PlayerSpawnS2CPacket", "ExperienceOrbSpawnS2CPacket", "ItemPickupAnimationS2CPacket",
            "EntitiesDestroyS2CPacket", "EntityAnimationS2CPacket", "EntityAttachS2CPacket",
            "EntityAttributesS2CPacket", "EntityEquipmentUpdateS2CPacket",
            "EntityPassengersSetS2CPacket", "EntityPositionS2CPacket", "EntityS2CPacket",
            "EntitySetHeadYawS2CPacket", "EntityStatusEffectS2CPacket", "EntityStatusS2CPacket",
            "EntityTrackerUpdateS2CPacket", "EntityVelocityUpdateS2CPacket",
            "RemoveEntityStatusEffectS2CPacket", "LookAtS2CPacket", "SetCameraEntityS2CPacket",
            // positions / spawn point / sounds / particles / query answers
            "PlayerPositionLookS2CPacket", "PlayerSpawnPositionS2CPacket", "VehicleMoveS2CPacket",
            "SignEditorOpenS2CPacket", "ParticleS2CPacket", "VibrationS2CPacket",
            "PlaySoundS2CPacket", "PlaySoundFromEntityS2CPacket", "PlaySoundIdS2CPacket",
            "StopSoundS2CPacket", "NbtQueryResponseS2CPacket", "PlayPingS2CPacket",
            "DeathMessageS2CPacket",
            // world border geometry
            "WorldBorderCenterChangedS2CPacket", "WorldBorderInitializeS2CPacket",
            "WorldBorderInterpolateSizeS2CPacket", "WorldBorderSizeChangedS2CPacket",
            "WorldBorderWarningBlocksChangedS2CPacket", "WorldBorderWarningTimeChangedS2CPacket");

    /**
     * Every C2S packet whose handler is denied or already guarded for locked players (P0-1). A
     * locked player's only non-denied C2S packets are {@link #LOCKED_C2S_ALLOW}.
     */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "AdvancementTabC2SPacket", "BoatPaddleStateC2SPacket", "BookUpdateC2SPacket",
            "ButtonClickC2SPacket", "ClickSlotC2SPacket", "ClientCommandC2SPacket",
            "ClientStatusC2SPacket", "CloseHandledScreenC2SPacket", "CraftRequestC2SPacket",
            "CreativeInventoryActionC2SPacket", "HandSwingC2SPacket", "JigsawGeneratingC2SPacket",
            "PickFromInventoryC2SPacket", "PlayerActionC2SPacket", "PlayerInputC2SPacket",
            "PlayerInteractBlockC2SPacket", "PlayerInteractEntityC2SPacket",
            "PlayerInteractItemC2SPacket", "PlayerMoveC2SPacket", "PlayPongC2SPacket",
            "QueryBlockNbtC2SPacket", "QueryEntityNbtC2SPacket", "RecipeBookDataC2SPacket",
            "RecipeCategoryOptionsC2SPacket", "RenameItemC2SPacket", "ResourcePackStatusC2SPacket",
            "SelectMerchantTradeC2SPacket", "SpectatorTeleportC2SPacket", "UpdateBeaconC2SPacket",
            "UpdateCommandBlockC2SPacket", "UpdateCommandBlockMinecartC2SPacket",
            "UpdateDifficultyC2SPacket", "UpdateDifficultyLockC2SPacket",
            "UpdateJigsawC2SPacket", "UpdatePlayerAbilitiesC2SPacket",
            "UpdateSelectedSlotC2SPacket", "UpdateSignC2SPacket", "UpdateStructureBlockC2SPacket",
            "VehicleMoveC2SPacket");

    /**
     * The minimal C2S allow-list for locked players (Minecraft 1.17.1 has no separate command
     * execution packet; chat and slash commands share {@code ChatMessageC2SPacket}):
     * <ul>
     *   <li>{@code TeleportConfirmC2SPacket}: acknowledges server position teleports (void entry /
     *       snap-back); vanilla only consumes the id and cannot read world data or move the player.</li>
     *   <li>{@code KeepAliveC2SPacket}: connection liveness.</li>
     *   <li>{@code ClientSettingsC2SPacket}: language / view settings (feeds localized reminders).</li>
     *   <li>{@code CustomPayloadC2SPacket}: UniLogin auth channel (ClientHello / ModeSwitch /
     *       AuthSubmit) via Fabric networking.</li>
     *   <li>{@code RequestCommandCompletionsC2SPacket}: existing guard cancels vanilla suggestions
     *       and returns an empty completion result.</li>
     *   <li>{@code ChatMessageC2SPacket}: existing {@code onGameMessage} guard cancels non-command
     *       chat and only lets the locked command whitelist ({@code /login /register /logout
     *       /changepassword /unilogin gui} ...) reach the dispatcher.</li>
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ChatMessageC2SPacket", "ClientSettingsC2SPacket", "CustomPayloadC2SPacket",
            "KeepAliveC2SPacket", "RequestCommandCompletionsC2SPacket",
            "TeleportConfirmC2SPacket");

    /**
     * task-95 (aligned with 1.20.1-Fabric task-82/91): other-player / other-entity information
     * channels that must be dropped for a locked void player for the WHOLE locked episode
     * (pre-void join window AND inside unilogin:void), until authentication. Boss bars, other
     * players' death messages, tab header/footer, scoreboard objectives/scores/displays and teams
     * must not leak names/UUIDs/scores to a locked void spectator. Player list / removal packets
     * are handled entry-by-entry in the runtime mixin (self entry only). 1.17.1 has no separate
     * clientbound ChatMessageS2CPacket / ProfilelessChatMessageS2CPacket / ChatSuggestionsS2CPacket:
     * other-player chat and vanilla join/leave system messages arrive as {@code GameMessageS2CPacket}
     * and are filtered selectively at runtime (sender UUID != zero for CHAT; translatable
     * multiplayer.player.joined/left keys for SYSTEM) while UniLogin's own chat feedback
     * (zero-sender CHAT messages) and actionbar/GAME_INFO messages keep passing.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "BossBarS2CPacket", "DeathMessageS2CPacket", "PlayerListHeaderS2CPacket",
            "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
            "ScoreboardPlayerUpdateS2CPacket", "TeamS2CPacket");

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
