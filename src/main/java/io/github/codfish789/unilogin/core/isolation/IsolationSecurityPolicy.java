package io.github.codfish789.unilogin.core.isolation;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pure security policy tables for locked (unauthenticated) players on Minecraft 1.16.5 / Fabric.
 *
 * <p><b>C2S (P0):</b> a locked player may only reach the minimal set of handlers needed for
 * authentication / chat commands / connection liveness ({@link #LOCKED_C2S_ALLOW}); every other
 * C2S Play handler is denied at HEAD ({@link #LOCKED_C2S_DENY}). In particular the vanilla
 * spectator-teleport packet ({@code SpectatorTeleportC2SPacket}) must never reach
 * {@code onSpectatorTeleport}: it would teleport a void spectator to an arbitrary online entity and
 * stream overworld chunks/entities/coordinates to them. The handler-name tables mirror the actual
 * 1.16.5 {@code ServerPlayNetworkHandler.on*}(Packet) list; {@code IsolationSecurityReflectionTest}
 * verifies by reflection against the real class that every C2S handler packet is either
 * allow-listed or denied (and that each deny name is a real 1.16.5 packet class).</p>
 *
 * <p><b>1.16.5 specifics:</b> there is no {@code CommandExecutionC2SPacket} — slash commands and
 * chat share {@code ChatMessageC2SPacket}, which is allow-listed and guarded by the
 * {@code onGameMessage} auth/command whitelist; {@code PlayerMoveC2SPacket} is denied for position
 * changes by its dedicated {@code onPlayerMove} guard while look-only packets pass so the camera can
 * turn; {@code RequestCommandCompletionsC2SPacket} is allow-listed but the guard cancels it and
 * returns an empty completion result. No {@code PlayPongC2SPacket}, {@code MessageAcknowledgmentC2SPacket}
 * or {@code PlayerSessionC2SPacket} exists in 1.16.5.</p>
 *
 * <p><b>S2C pre-void (P1-2):</b> during the join window between vanilla login and the server moving
 * the player into {@code unilogin:void}, world-data / entity / position / block / particle / sound /
 * map / world-border packets in {@link #PRE_VOID_S2C_DROP} are suppressed. GameJoin, respawn,
 * custom payload, keep-alive, chat/command UI, title/subtitle/actionbar, player list, command tree,
 * recipes, inventory, abilities, game state, metadata, health, experience and screen packets pass.
 * Once the player is in the void ({@code isolationVoidActive}), the filter is off and void chunks /
 * entities are delivered normally.</p>
 *
 * <p><b>S2C other-player info (P2):</b> other-player information channels in
 * {@link #LOCKED_INFO_S2C_DROP} (boss bars, tabs header/footer, scoreboard/teams) are dropped for
 * the whole locked episode. Player list entries are filtered entry-by-entry to self in the runtime
 * filter; in 1.16.5 other players' chat, join/leave, death messages and tab-list chat all travel as
 * {@code GameMessageS2CPacket} and are filtered in {@code LockedPacketFilter}; authentication
 * restores PlayerList + Team + Scoreboard + BossBar, and {@code /logout} actively clears the client
 * metadata (team/scoreboard/objective/bossbar remove) before hiding again.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    private static Set<String> set(String... names) {
        return Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(names)));
    }

    /** S2C packets dropped for a locked player until they are inside the void (P1-2). */
    public static final Set<String> PRE_VOID_S2C_DROP = set(
            "BlockBreakingProgressS2CPacket", "BlockEntityUpdateS2CPacket", "BlockEventS2CPacket",
            "BlockUpdateS2CPacket", "ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket",
            "ChunkRenderDistanceCenterS2CPacket", "CombatEventS2CPacket", "EntitiesDestroyS2CPacket",
            "EntityAnimationS2CPacket", "EntityAttachS2CPacket", "EntityAttributesS2CPacket",
            "EntityEquipmentUpdateS2CPacket", "EntityPassengersSetS2CPacket", "EntityPositionS2CPacket",
            "EntityS2CPacket", "EntitySetHeadYawS2CPacket", "EntitySpawnS2CPacket",
            "EntityStatusEffectS2CPacket", "EntityStatusS2CPacket", "EntityTrackerUpdateS2CPacket",
            "EntityVelocityUpdateS2CPacket", "ExperienceOrbSpawnS2CPacket", "ExplosionS2CPacket",
            "ItemPickupAnimationS2CPacket", "LightUpdateS2CPacket", "LookAtS2CPacket",
            "MapUpdateS2CPacket", "MobSpawnS2CPacket", "NbtQueryResponseS2CPacket",
            "PaintingSpawnS2CPacket", "ParticleS2CPacket", "PlaySoundFromEntityS2CPacket",
            "PlaySoundIdS2CPacket", "PlaySoundS2CPacket", "PlayerPositionLookS2CPacket",
            "PlayerSpawnPositionS2CPacket", "PlayerSpawnS2CPacket", "RemoveEntityStatusEffectS2CPacket",
            "SetCameraEntityS2CPacket", "SignEditorOpenS2CPacket", "StopSoundS2CPacket",
            "UnloadChunkS2CPacket", "VehicleMoveS2CPacket", "WorldBorderS2CPacket",
            "WorldEventS2CPacket");

    /**
     * C2S handler packets denied for locked players (by dedicated guard mixins; every packet here
     * corresponds to a real 1.16.5 {@code ServerPlayNetworkHandler.on*} handler).
     */
    public static final Set<String> LOCKED_C2S_DENY = set(
            "AdvancementTabC2SPacket", "BoatPaddleStateC2SPacket", "BookUpdateC2SPacket",
            "ButtonClickC2SPacket", "ClickSlotC2SPacket", "ClientCommandC2SPacket",
            "ClientStatusC2SPacket", "CloseHandledScreenC2SPacket", "ConfirmScreenActionC2SPacket",
            "CraftRequestC2SPacket", "CreativeInventoryActionC2SPacket", "HandSwingC2SPacket",
            "JigsawGeneratingC2SPacket", "PickFromInventoryC2SPacket", "PlayerActionC2SPacket",
            "PlayerInputC2SPacket", "PlayerInteractBlockC2SPacket", "PlayerInteractEntityC2SPacket",
            "PlayerInteractItemC2SPacket", "PlayerMoveC2SPacket", "QueryBlockNbtC2SPacket",
            "QueryEntityNbtC2SPacket", "RecipeBookDataC2SPacket", "RecipeCategoryOptionsC2SPacket",
            "RenameItemC2SPacket", "ResourcePackStatusC2SPacket", "SelectMerchantTradeC2SPacket",
            "SpectatorTeleportC2SPacket", "UpdateBeaconC2SPacket", "UpdateCommandBlockC2SPacket",
            "UpdateCommandBlockMinecartC2SPacket", "UpdateDifficultyC2SPacket",
            "UpdateDifficultyLockC2SPacket", "UpdateJigsawC2SPacket", "UpdatePlayerAbilitiesC2SPacket",
            "UpdateSelectedSlotC2SPacket", "UpdateSignC2SPacket", "UpdateStructureBlockC2SPacket",
            "VehicleMoveC2SPacket");

    /**
     * Minimal C2S allow-list for locked players (1.16.5 handlers):
     * <ul>
     *   <li>{@code ChatMessageC2SPacket}: 1.16.5 carries both plain chat and slash commands; guarded
     *       by the {@code onGameMessage} auth/command whitelist (plain chat cancelled with hint).</li>
     *   <li>{@code ClientSettingsC2SPacket}: language / view settings (feeds localized reminders).</li>
     *   <li>{@code CustomPayloadC2SPacket}: Fabric networking; only the UniLogin auth channel is
     *       processed.</li>
     *   <li>{@code KeepAliveC2SPacket}: connection liveness.</li>
     *   <li>{@code RequestCommandCompletionsC2SPacket}: guarded (cancelled; empty completion result).</li>
     *   <li>{@code TeleportConfirmC2SPacket}: acknowledges server position teleports (includes the
     *       void snap-back); cannot read world data or change position.</li>
     * </ul>
     */
    public static final Set<String> LOCKED_C2S_ALLOW = set(
            "ChatMessageC2SPacket", "ClientSettingsC2SPacket", "CustomPayloadC2SPacket",
            "KeepAliveC2SPacket", "RequestCommandCompletionsC2SPacket", "TeleportConfirmC2SPacket");

    /**
     * Other-player info channels dropped for a locked void player while locked (pre-void and in
     * void until authenticated). 1.16.5 has no {@code PlayerRemoveS2CPacket} (player removal uses
     * {@code PlayerListS2CPacket(Action.REMOVE_PLAYER)} filtered entry-by-entry), no separate
     * {@code ChatMessageS2CPacket}/{@code DeathMessageS2CPacket} S2C (all chat/death/join-leave
     * travel as {@code GameMessageS2CPacket}, filtered by {@code LockedPacketFilter}). The 1.16.5
     * join sequence sends the overworld spawn point ({@code PlayerSpawnPositionS2CPacket}) and world
     * border ({@code WorldBorderS2CPacket}) AFTER the async void teleport, so both are dropped for
     * the whole locked episode and re-sent on authentication together with the other metadata.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = set(
            "BossBarS2CPacket", "PlayerListHeaderS2CPacket", "PlayerSpawnPositionS2CPacket",
            "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
            "ScoreboardPlayerUpdateS2CPacket", "TeamS2CPacket", "WorldBorderS2CPacket");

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
