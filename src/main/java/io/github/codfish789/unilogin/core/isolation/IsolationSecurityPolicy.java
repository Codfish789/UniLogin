package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * Pure task-99 security policy tables for locked (unauthenticated) void players. The runtime
 * Fabric filters use {@code instanceof} checks (production class names are remapped and cannot be
 * matched by simple-name strings); these tables are the reviewable contract for the deny/allow
 * decisions and are asserted by {@code IsolationSecurityPolicyTest}.
 *
 * <ul>
 *   <li>{@link #LOCKED_C2S_DENY}: every C2S handler that can move the player, read world/entity
 *       data, interact, use creative inventory, edit command/structure blocks, query NBT or change
 *       state is cancelled at HEAD for a locked player. In particular the vanilla spectator
 *       teleport packet must never reach {@code onSpectatorTeleport}, which would stream
 *       overworld chunks/entities around any target entity to a void spectator.</li>
 *   <li>{@link #LOCKED_C2S_ALLOW}: the only handlers allowed through: connection/auth plumbing,
 *       locale settings, the unilogin:auth custom payload, chat (filtered by the command
 *       whitelist / missing-slash guard) and command-completion requests (empty reply).</li>
 *   <li>{@link #LOCKED_INFO_S2C_DROP}: other-player metadata channels hidden for the whole locked
 *       void episode: other players' chat / join-leave / death / system messages (1.18.2 has a
 *       single GameMessageS2CPacket), Team, Scoreboard objective/display/score, BossBar and Tab
 *       header/footer. PlayerList packets are handled separately: entry-by-entry rewritten to
 *       self-only (initial locked) and other players actively removed on /logout.</li>
 *   <li>{@link #PRE_VOID_S2C_DROP}: world-data / entity / position / spawn packets suppressed
 *       between JOIN and the void teleport so the join window leaks zero overworld chunks,
 *       entities or coordinates.</li>
 * </ul>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** C2S handlers denied for locked players (1.18.2 Yarn). */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "AdvancementTabC2SPacket", "BoatPaddleStateC2SPacket", "BookUpdateC2SPacket",
            "ButtonClickC2SPacket", "ClickSlotC2SPacket", "ClientCommandC2SPacket",
            "ClientStatusC2SPacket", "CloseHandledScreenC2SPacket", "CraftRequestC2SPacket",
            "CreativeInventoryActionC2SPacket", "HandSwingC2SPacket", "JigsawGeneratingC2SPacket",
            "PickFromInventoryC2SPacket", "PlayerActionC2SPacket", "PlayerInputC2SPacket",
            "PlayerInteractBlockC2SPacket", "PlayerInteractEntityC2SPacket",
            "PlayerInteractItemC2SPacket", "PlayerMoveC2SPacket", "QueryBlockNbtC2SPacket",
            "QueryEntityNbtC2SPacket", "RecipeBookDataC2SPacket", "RecipeCategoryOptionsC2SPacket",
            "RenameItemC2SPacket", "SelectMerchantTradeC2SPacket", "SpectatorTeleportC2SPacket",
            "UpdateBeaconC2SPacket", "UpdateCommandBlockC2SPacket",
            "UpdateCommandBlockMinecartC2SPacket", "UpdateDifficultyC2SPacket",
            "UpdateDifficultyLockC2SPacket", "UpdateJigsawC2SPacket", "UpdatePlayerAbilitiesC2SPacket",
            "UpdateSelectedSlotC2SPacket", "UpdateSignC2SPacket", "UpdateStructureBlockC2SPacket",
            "VehicleMoveC2SPacket");

    /** Minimal C2S allow-list: auth/connection plumbing, locale, our payload, filtered chat/commands. */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ChatMessageC2SPacket", "ClientSettingsC2SPacket", "CustomPayloadC2SPacket",
            "KeepAliveC2SPacket", "PlayPongC2SPacket", "RequestCommandCompletionsC2SPacket",
            "ResourcePackStatusC2SPacket", "TeleportConfirmC2SPacket");

    /** Other-player metadata/messages hidden for the whole locked void episode. */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "BossBarS2CPacket", "GameMessageS2CPacket", "PlayerListHeaderS2CPacket",
            "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
            "ScoreboardPlayerUpdateS2CPacket", "TeamS2CPacket");

    /** World/entity/position data suppressed between JOIN and the void teleport (no overworld leak). */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "BlockBreakingProgressS2CPacket", "BlockEntityUpdateS2CPacket", "BlockEventS2CPacket",
            "BlockUpdateS2CPacket", "ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket",
            "ChunkRenderDistanceCenterS2CPacket", "EntityAnimationS2CPacket", "EntityAttachS2CPacket",
            "EntityAttributesS2CPacket", "EntityEquipmentUpdateS2CPacket", "EntityPassengersSetS2CPacket",
            "EntityPositionS2CPacket", "EntityS2CPacket", "EntitySetHeadYawS2CPacket",
            "EntitySpawnS2CPacket", "EntityStatusEffectS2CPacket", "EntityStatusS2CPacket",
            "EntityTrackerUpdateS2CPacket", "EntityVelocityUpdateS2CPacket",
            "ExperienceOrbSpawnS2CPacket", "ExplosionS2CPacket", "LightUpdateS2CPacket",
            "LookAtS2CPacket", "MobSpawnS2CPacket", "PaintingSpawnS2CPacket", "ParticleS2CPacket",
            "PlayerPositionLookS2CPacket", "PlayerRespawnS2CPacket", "PlayerSpawnPositionS2CPacket",
            "PlayerSpawnS2CPacket", "SetCameraEntityS2CPacket", "UnloadChunkS2CPacket",
            "VibrationS2CPacket", "WorldEventS2CPacket");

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
