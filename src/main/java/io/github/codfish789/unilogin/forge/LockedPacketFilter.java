package io.github.codfish789.unilogin.forge;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;

import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CChatMessagePacket;
import net.minecraft.network.play.client.CClientSettingsPacket;
import net.minecraft.network.play.client.CConfirmTeleportPacket;
import net.minecraft.network.play.client.CCustomPayloadPacket;
import net.minecraft.network.play.client.CKeepAlivePacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.client.CTabCompletePacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SAdvancementInfoPacket;
import net.minecraft.network.play.server.SAnimateBlockBreakPacket;
import net.minecraft.network.play.server.SAnimateHandPacket;
import net.minecraft.network.play.server.SBlockActionPacket;
import net.minecraft.network.play.server.SCameraPacket;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SChatPacket;
import net.minecraft.network.play.server.SChunkDataPacket;
import net.minecraft.network.play.server.SCombatPacket;
import net.minecraft.network.play.server.SDestroyEntitiesPacket;
import net.minecraft.network.play.server.SDisplayObjectivePacket;
import net.minecraft.network.play.server.SEntityEquipmentPacket;
import net.minecraft.network.play.server.SEntityHeadLookPacket;
import net.minecraft.network.play.server.SEntityMetadataPacket;
import net.minecraft.network.play.server.SEntityPacket;
import net.minecraft.network.play.server.SEntityPropertiesPacket;
import net.minecraft.network.play.server.SEntityStatusPacket;
import net.minecraft.network.play.server.SEntityTeleportPacket;
import net.minecraft.network.play.server.SEntityVelocityPacket;
import net.minecraft.network.play.server.SExplosionPacket;
import net.minecraft.network.play.server.SMapDataPacket;
import net.minecraft.network.play.server.SMountEntityPacket;
import net.minecraft.network.play.server.SMultiBlockChangePacket;
import net.minecraft.network.play.server.SPlayEntityEffectPacket;
import net.minecraft.network.play.server.SPlaySoundEffectPacket;
import net.minecraft.network.play.server.SPlaySoundEventPacket;
import net.minecraft.network.play.server.SPlaySoundPacket;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.network.play.server.SPlayerListHeaderFooterPacket;
import net.minecraft.network.play.server.SPlayerLookPacket;
import net.minecraft.network.play.server.SPlayerPositionLookPacket;
import net.minecraft.network.play.server.SScoreboardObjectivePacket;
import net.minecraft.network.play.server.SSetPassengersPacket;
import net.minecraft.network.play.server.SSpawnExperienceOrbPacket;
import net.minecraft.network.play.server.SSpawnMobPacket;
import net.minecraft.network.play.server.SSpawnMovingSoundEffectPacket;
import net.minecraft.network.play.server.SSpawnObjectPacket;
import net.minecraft.network.play.server.SSpawnPaintingPacket;
import net.minecraft.network.play.server.SSpawnParticlePacket;
import net.minecraft.network.play.server.SSpawnPlayerPacket;
import net.minecraft.network.play.server.SStopSoundPacket;
import net.minecraft.network.play.server.STeamsPacket;
import net.minecraft.network.play.server.SUnloadChunkPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;
import net.minecraft.network.play.server.SUpdateChunkPositionPacket;
import net.minecraft.network.play.server.SUpdateLightPacket;
import net.minecraft.network.play.server.SUpdateScorePacket;
import net.minecraft.network.play.server.SUpdateTileEntityPacket;
import net.minecraft.network.play.server.SUpdateTimePacket;
import net.minecraft.network.play.server.SUpdateViewDistancePacket;
import net.minecraft.network.play.server.SWorldBorderPacket;
import net.minecraft.network.play.server.SWorldSpawnChangedPacket;
import net.minecraft.util.text.ChatType;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TranslationTextComponent;

/**
 * 1.16.5 runtime mirror of {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy}.
 *
 * <p><b>P1-2 pre-void outbound filter:</b> {@link #shouldDropPreVoid(IPacket)} matches outbound
 * world-data / entity / position / block / particle / sound / map / world-border packets using
 * class literals (runtime packet classes are the remapped official names, so simple-name strings
 * cannot be used). It is only consulted while the player is in the pre-void join window, and
 * deliberately does NOT match login/respawn/custom payload/keep-alive/chat/title/subtitle/actionbar/
 * inventory/recipes/command-tree packets needed to log in and enter the void.</p>
 *
 * <p><b>P0-1 player-info / Tab privacy:</b> {@link #isPlayerInfo(IPacket)} lets the send hook strip
 * player-info packets down to the locked player's own entry; {@link ForgeLoginGuard} holds the
 * self-identification helpers.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static final List<Class<?>> PRE_VOID_DROP = Arrays.<Class<?>>asList(
            SAdvancementInfoPacket.class, SAnimateBlockBreakPacket.class, SAnimateHandPacket.class,
            SBlockActionPacket.class, SCameraPacket.class, SChangeBlockPacket.class,
            SChunkDataPacket.class, SCombatPacket.class, SDestroyEntitiesPacket.class,
            SDisplayObjectivePacket.class, SEntityEquipmentPacket.class, SEntityHeadLookPacket.class,
            SEntityMetadataPacket.class, SEntityPacket.class, SEntityPropertiesPacket.class,
            SEntityStatusPacket.class, SEntityTeleportPacket.class, SEntityVelocityPacket.class,
            SExplosionPacket.class, SMapDataPacket.class, SMountEntityPacket.class,
            SMultiBlockChangePacket.class, SPlayEntityEffectPacket.class,
            SPlaySoundEffectPacket.class, SPlaySoundEventPacket.class, SPlaySoundPacket.class,
            SPlayerLookPacket.class, SPlayerPositionLookPacket.class,
            SPlayerListHeaderFooterPacket.class, SSpawnExperienceOrbPacket.class, SSpawnMobPacket.class,
            SSpawnMovingSoundEffectPacket.class, SSpawnObjectPacket.class,
            SSpawnPaintingPacket.class, SSpawnParticlePacket.class, SSpawnPlayerPacket.class,
            SStopSoundPacket.class, STeamsPacket.class, SScoreboardObjectivePacket.class,
            SSetPassengersPacket.class, SUpdateBossInfoPacket.class, SUpdateChunkPositionPacket.class,
            SUpdateLightPacket.class, SUpdateScorePacket.class, SUpdateTileEntityPacket.class,
            SUpdateTimePacket.class, SUpdateViewDistancePacket.class, SUnloadChunkPacket.class,
            SWorldBorderPacket.class, SWorldSpawnChangedPacket.class);

    /**
     * task-96 / task-104: metadata packets already on the client from an authenticated phase are
     * actively cleared on /logout relock, and any NEW packet of these classes is dropped for the
     * whole locked void episode (initial lock included). The deliberate clear packets bypass the
     * filter via {@code ForgeLoginGuard.META_BYPASS}.
     */
    private static final List<Class<?>> LOCKED_INFO_DROP = Arrays.<Class<?>>asList(
            STeamsPacket.class, SScoreboardObjectivePacket.class, SDisplayObjectivePacket.class,
            SUpdateScorePacket.class, SUpdateBossInfoPacket.class,
            // task-104: Tab header/footer and the combat/death-screen packet.
            SPlayerListHeaderFooterPacket.class, SCombatPacket.class);

    /**
     * World-state packets vanilla sends after PlayerLoggedInEvent (spawn position, world border)
     * that are not part of the void waiting room. Dropped for the whole locked void episode:
     * the pre-void mark may already be consumed by the void teleport by the time vanilla emits
     * them, and a locked void player must never receive overworld spawn/border data.
     */
    private static final List<Class<?>> LOCKED_WORLD_STATE_DROP = Arrays.<Class<?>>asList(
            SWorldSpawnChangedPacket.class, SWorldBorderPacket.class);

    /** True for world spawn-position / world-border packets suppressed while locked in void. */
    public static boolean shouldDropLockedWorldState(IPacket<?> packet) {
        if (packet == null) {
            return false;
        }
        for (Class<?> c : LOCKED_WORLD_STATE_DROP) {
            if (c.isInstance(packet)) {
                return true;
            }
        }
        return false;
    }

    /** True when this outbound packet must be dropped during the pre-void join window (P1-2). */
    public static boolean shouldDropPreVoid(IPacket<?> packet) {
        if (packet == null) {
            return false;
        }
        for (Class<?> c : PRE_VOID_DROP) {
            if (c.isInstance(packet)) {
                return true;
            }
        }
        return false;
    }

    /** True for the vanilla player-info / Tab packet (handled by the self-only strip logic). */
    public static boolean isPlayerInfo(IPacket<?> packet) {
        return packet instanceof SPlayerListItemPacket;
    }

    /** task-96: true when new Team/Scoreboard/BossBar metadata must be dropped for a locked player. */
    public static boolean shouldDropLockedInfo(IPacket<?> packet) {
        if (packet == null) {
            return false;
        }
        for (Class<?> c : LOCKED_INFO_DROP) {
            if (c.isInstance(packet)) {
                return true;
            }
        }
        return false;
    }

    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    /**
     * task-104: selective filter for 1.16.5's single {@code SChatPacket} (ChatType CHAT / SYSTEM /
     * GAME_INFO):
     * <ul>
     *   <li>{@code CHAT} with a non-zero sender UUID = another player's chat (or /me) → drop;
     *       {@code CHAT} with the zero UUID = server/UniLogin feedback → keep;</li>
     *   <li>{@code SYSTEM}: vanilla join/leave broadcasts (translatable
     *       {@code multiplayer.player.joined / left / joined.renamed}) and death messages
     *       (translatable keys starting with {@code death.}) → drop; every other SYSTEM message
     *       (UniLogin guide / errors / green confirmations / logout line, command feedback) → keep;</li>
     *   <li>{@code GAME_INFO} (actionbar-class messages) → keep.</li>
     * </ul>
     * UniLogin's own chat is sent via {@code ServerPlayer.sendMessage(Component, Util.NIL_UUID)}
     * which is {@code SChatPacket(SYSTEM, zeroUUID)} and literal text → always kept.
     */
    public static boolean shouldDropLockedChat(IPacket<?> packet) {
        if (!(packet instanceof SChatPacket)) {
            return false;
        }
        try {
            SChatPacket chat = (SChatPacket) packet;
            ChatType type = null;
            try {
                type = chat.getType();
            } catch (Throwable missingGetter) {
                Object raw = readField(CHAT_TYPE_FIELD, chat);
                if (raw instanceof ChatType) {
                    type = (ChatType) raw;
                }
            }
            if (type == ChatType.CHAT) {
                // 1.16.5: every player chat (and /me) broadcast is ChatType.CHAT. UniLogin's own
                // messages, guides, errors and confirmations are ChatType.SYSTEM literal text.
                // The dedicated-server runtime jar omits SChatPacket's client-only getters, so
                // classify by type only and never call getSender()/getMessage().
                return true;
            }
            if (type == ChatType.SYSTEM) {
                return isJoinLeaveOrDeathMessage(chatMessage(chat));
            }
            // GAME_INFO (actionbar-class), unknown or unreadable: keep (never hide UniLogin/feedback).
            return false;
        } catch (Throwable t) {
            // best-effort classification: never drop if uncertain
            return false;
        }
    }

    // 1.16.5 dedicated-server runtime jar: the following client-side-only getters are absent on
    // SChatPacket (getMessage/getSender) and TranslationTextComponent (getKey); read the SRG
    // fields directly instead (reflection once, cached; plain Java 8 access, no modules issues).
    private static final java.lang.reflect.Field CHAT_TYPE_FIELD =
            findField(SChatPacket.class, "field_179842_b");
    private static final java.lang.reflect.Field CHAT_MESSAGE_FIELD =
            findField(SChatPacket.class, "field_148919_a");
    private static final java.lang.reflect.Field TRANSLATION_KEY_FIELD =
            findField(TranslationTextComponent.class, "field_150276_d");

    private static java.lang.reflect.Field findField(Class<?> type, String name) {
        try {
            java.lang.reflect.Field f = type.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object readField(java.lang.reflect.Field field, Object target) {
        if (field == null || target == null) {
            return null;
        }
        try {
            return field.get(target);
        } catch (Throwable t) {
            return null;
        }
    }

    private static ITextComponent chatMessage(SChatPacket chat) {
        Object raw = readField(CHAT_MESSAGE_FIELD, chat);
        if (raw instanceof ITextComponent) {
            return (ITextComponent) raw;
        }
        try {
            return chat.getMessage();
        } catch (Throwable missingGetter) {
            return null;
        }
    }

    private static String translationKey(TranslationTextComponent message) {
        Object raw = readField(TRANSLATION_KEY_FIELD, message);
        if (raw instanceof String) {
            return (String) raw;
        }
        try {
            return message.getKey();
        } catch (Throwable missingGetter) {
            return null;
        }
    }

    /** task-104: vanilla 1.16.5 join/leave and death broadcasts are translatable system chat. */
    private static boolean isJoinLeaveOrDeathMessage(ITextComponent message) {
        if (message instanceof TranslationTextComponent) {
            String key = translationKey((TranslationTextComponent) message);
            return IsolationSecurityPolicy.isJoinLeaveMessageKey(key)
                    || IsolationSecurityPolicy.isDeathMessageKey(key);
        }
        return false;
    }

    /**
     * P0-1 C2S deny-by-default for locked players: ONLY the minimal allow-list reaches vanilla
     * handlers. Everything else (spectator teleport, creative inventory, container clicks, NBT
     * queries, command-block/structure updates, abilities, recipe/book/sign/etc.) is dropped at
     * the network read choke point before any handler runs.
     */
    public static boolean shouldDropLockedC2S(IPacket<?> packet) {
        if (packet == null) {
            return true;
        }
        return !(packet instanceof CCustomPayloadPacket
                || packet instanceof CClientSettingsPacket
                || packet instanceof CKeepAlivePacket
                || packet instanceof CConfirmTeleportPacket
                || packet instanceof CChatMessagePacket
                || packet instanceof CTabCompletePacket
                || packet instanceof CPlayerPacket
                || packet instanceof CPlayerDiggingPacket
                || packet instanceof CPlayerTryUseItemOnBlockPacket
                || packet instanceof CPlayerTryUseItemPacket
                || packet instanceof CUseEntityPacket);
    }

    public static int preVoidDropClassCount() {
        return PRE_VOID_DROP.size();
    }
}
