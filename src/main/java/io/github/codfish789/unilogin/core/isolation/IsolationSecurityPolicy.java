package io.github.codfish789.unilogin.core.isolation;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * task-76 / task-96 / task-104 pure security tables for locked (unauthenticated) players on
 * 1.16.5-Forge. Packet simple names are the 1.16.5 official-mapping names (S*=clientbound,
 * C*=serverbound play packets) and are verified against the real packet classes by
 * {@code IsolationSecurityPolicyTest}.
 *
 * <p><b>P0-1 (C2S deny-by-default):</b> a locked player may only reach a minimal allow-list of
 * serverbound play handlers: auth custom payloads, client settings (locale), keep-alive, teleport
 * confirmation, chat/commands, Tab completion (own guard), movement (own freeze guard, rotation
 * only), and the block/entity interaction packets that already have server-side Forge-event
 * guards with block/inventory resync. Everything else is denied at the network read choke point.
 * In particular the vanilla spectator-teleport-to-entity packet
 * ({@code CSpectatePacket} on 1.16.5) must never run for a locked spectator: it would move the
 * void spectator to an authenticated player and stream overworld chunks/entities.</p>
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

    private static Set<String> set(String... names) {
        return Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(names)));
    }

    /** C2S packets a locked player may still send (anything else is denied). */
    public static final Set<String> LOCKED_C2S_ALLOW = set(
            "CConfirmTeleportPacket", "CChatMessagePacket",
            "CClientSettingsPacket", "CTabCompletePacket",
            "CCustomPayloadPacket", "CUseEntityPacket",
            "CKeepAlivePacket", "CPlayerPacket",
            "CPlayerDiggingPacket", "CPlayerTryUseItemOnBlockPacket", "CPlayerTryUseItemPacket");

    /** High-risk C2S packets that are always denied for locked players (documented subset). */
    public static final Set<String> LOCKED_C2S_DENY = set(
            "CAnimateHandPacket", "CClientStatusPacket", "CClickWindowPacket", "CCloseWindowPacket",
            "CConfirmTransactionPacket", "CCreativeInventoryActionPacket", "CEditBookPacket",
            "CEnchantItemPacket", "CEntityActionPacket", "CHeldItemChangePacket", "CInputPacket",
            "CJigsawBlockGeneratePacket", "CLockDifficultyPacket", "CMarkRecipeSeenPacket",
            "CMoveVehiclePacket", "CPickItemPacket", "CPlaceRecipePacket", "CPlayerAbilitiesPacket",
            "CQueryEntityNBTPacket", "CQueryTileEntityNBTPacket", "CRenameItemPacket",
            "CResourcePackStatusPacket", "CSeenAdvancementsPacket", "CSelectTradePacket",
            "CSetDifficultyPacket", "CSpectatePacket", "CSteerBoatPacket", "CUpdateBeaconPacket",
            "CUpdateCommandBlockPacket", "CUpdateJigsawBlockPacket", "CUpdateMinecartCommandBlockPacket",
            "CUpdateRecipeBookStatusPacket", "CUpdateSignPacket", "CUpdateStructureBlockPacket");

    /** S2C packets dropped for a locked player during the pre-void window (P1-2). */
    public static final Set<String> PRE_VOID_S2C_DROP = set(
            "SAdvancementInfoPacket", "SAnimateBlockBreakPacket", "SAnimateHandPacket", "SBlockActionPacket",
            "SCameraPacket", "SChangeBlockPacket", "SChunkDataPacket", "SCombatPacket",
            "SDestroyEntitiesPacket", "SDisplayObjectivePacket", "SEntityEquipmentPacket",
            "SEntityHeadLookPacket", "SEntityMetadataPacket", "SEntityPacket", "SEntityPropertiesPacket",
            "SEntityStatusPacket", "SEntityTeleportPacket", "SEntityVelocityPacket", "SExplosionPacket",
            "SMapDataPacket", "SMountEntityPacket", "SMultiBlockChangePacket", "SPlayEntityEffectPacket",
            "SPlaySoundEffectPacket", "SPlaySoundEventPacket", "SPlaySoundPacket", "SPlayerLookPacket",
            "SPlayerPositionLookPacket", "SSpawnExperienceOrbPacket", "SSpawnMobPacket",
            "SSpawnMovingSoundEffectPacket", "SSpawnObjectPacket", "SSpawnPaintingPacket",
            "SSpawnParticlePacket", "SSpawnPlayerPacket", "SStopSoundPacket", "SUpdateBossInfoPacket",
            "SUpdateLightPacket", "SUpdateScorePacket", "SUpdateTileEntityPacket", "SUpdateTimePacket",
            "SUpdateViewDistancePacket", "SUpdateChunkPositionPacket", "SUnloadChunkPacket",
            "SScoreboardObjectivePacket", "STeamsPacket", "SSetPassengersPacket", "SWorldBorderPacket",
            "SWorldSpawnChangedPacket",
            // task-96: metadata must never reach a pre-void player.
            "SPlayerListHeaderFooterPacket");

    /**
     * task-96 / task-104: Team / Scoreboard (sidebar) / BossBar metadata packets suppressed for the
     * whole locked void episode. On /logout relock the client's already-received model is actively
     * cleared (team remove, score remove, objective remove, display slots null, bossbar remove,
     * Tab header/footer blank); the deliberate clear packets bypass the filter, and authentication
     * re-syncs the metadata. Tab header/footer and the combat/death screen packet join the set.
     */
    public static final Set<String> LOCKED_INFO_S2C_DROP = set(
            "STeamsPacket", "SScoreboardObjectivePacket", "SDisplayObjectivePacket", "SUpdateScorePacket",
            "SUpdateBossInfoPacket", "SPlayerListHeaderFooterPacket", "SCombatPacket");

    /** 1.16.5 single clientbound chat packet (ChatType CHAT / SYSTEM / GAME_INFO). */
    public static final String CHAT_PACKET = "SChatPacket";

    /** task-104: vanilla 1.16.5 system-chat translation keys for join/leave broadcasts. */
    public static final Set<String> JOIN_LEAVE_MESSAGE_KEYS = set(
            "multiplayer.player.joined", "multiplayer.player.left", "multiplayer.player.joined.renamed");

    /** task-104: vanilla 1.16.5 death message translation keys all start with this prefix. */
    public static final String DEATH_MESSAGE_KEY_PREFIX = "death.";

    /** True when a serverbound play packet is allowed to reach vanilla handlers for a locked player. */
    public static boolean isLockedC2SAllowed(String packetSimpleName) {
        if (packetSimpleName == null) {
            return false;
        }
        // 1.16.5 has one CPlayerPacket with nested PositionPacket/PositionRotationPacket/RotationPacket.
        if (packetSimpleName.startsWith("CPlayerPacket")) {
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
        return PRE_VOID_S2C_DROP.contains(packetSimpleName);
    }

    /** Player-info packets are stripped to self-only for locked players; full list is re-sent after auth. */
    public static boolean isPlayerInfoPacket(String packetSimpleName) {
        return "SPlayerListItemPacket".equals(packetSimpleName);
    }

    /** task-96: true when a new Team/Scoreboard/BossBar/Tab/death packet must be dropped while locked. */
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
