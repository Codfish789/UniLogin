package io.github.codfish789.unilogin.server;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketPlayerListItem;
import net.minecraft.network.play.server.SPacketScoreboardObjective;
import net.minecraft.network.play.server.SPacketUpdateScore;
import net.minecraft.network.play.server.SPacketDisplayObjective;
import net.minecraft.network.play.server.SPacketTeams;
import net.minecraft.network.play.server.SPacketPlayerListHeaderFooter;
import net.minecraft.network.play.server.SPacketUpdateBossInfo;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.BossInfo;
import net.minecraft.entity.player.EntityPlayerMP;

import java.util.List;
import java.util.UUID;
import java.lang.reflect.Field;

/**
 * Per-connection Netty outbound privacy filter for locked (unauthenticated) players
 * (retrofit 2026-12-25, aligned with the 1.20.1-Fabric / 1.17.1-Forge / 1.16.5 security baseline).
 *
 * <p>Installed right before the vanilla {@code encoder} in the same channel pipeline as the
 * inbound guard. While the session is locked it drops outbound metadata / social packets
 * that vanilla would otherwise deliver in full during the join window or while locked:</p>
 * <ul>
 *   <li>{@code SPacketPlayerListItem}: only entries about the locked player themself pass
 *       (self-only Tab); packets that include any other UUID are dropped;</li>
 *   <li>{@code SPacketTeams}, {@code SPacketScoreboardObjective},
 *       {@code SPacketUpdateScore}, {@code SPacketDisplayObjective}: all Team/Scoreboard
 *       metadata is hidden (sidebar, prefixes, scores) while locked;</li>
 *   <li>{@code SPacketPlayerListHeaderFooter}: Tab header/footer hidden (cleared to empty);</li>
 *   <li>{@code SPacketChat}: the action bar (type 2) is always allowed; normal chat only UniLogin's own lines (marked via
 *       {@link #runWithOwnChat(Runnable)} around {@code sendChat}) and the native action bar
 *       ({@code type == 2}, the UniLogin reminder) pass; other players' chat, vanilla
 *       join/leave broadcasts, death messages and other server chat are dropped.</li>
 * </ul>
 *
 * <p>Deliberate cleanup / restoration packets sent by the runtime (remove others, clear
 * teams/objectives/display/header, restore PlayerList/Team/Scoreboard) run inside
 * {@link #runWithMetaBypass(Runnable)} and are never filtered. Normal gameplay packets
 * (titles, kick/disconnect, position, block-change resync, keep-alive, inventory, ...) are
 * not matched and pass unchanged; once authenticated the session is no longer locked and the
 * filter is completely inactive. 1.8.9 has no BossBar packet/API (N/A).</p>
 */
final class OutboundGuard extends ChannelOutboundHandlerAdapter {

    static final String HANDLER_NAME = "unilogin_out_guard";
    static final String ENCODER_NAME = "encoder";

    /** Minimal runtime bridge: is this UUID still locked (unauthenticated, not exempt/closed)? */
    interface Sink {
        boolean isLocked(UUID uuid);
    }

    private static final ThreadLocal<Integer> META_BYPASS_DEPTH = new ThreadLocal<Integer>();
    private static final ThreadLocal<Integer> OWN_CHAT_DEPTH = new ThreadLocal<Integer>();

    private final UUID uuid;
    private final Sink sink;

    OutboundGuard(UUID uuid, Sink sink) {
        this.uuid = uuid;
        this.sink = sink;
    }

    /** Run deliberate metadata cleanup/restore packets with the locked filter bypassed. */
    static void runWithMetaBypass(Runnable task) {
        Integer d = META_BYPASS_DEPTH.get();
        META_BYPASS_DEPTH.set((d == null ? 0 : d) + 1);
        try {
            task.run();
        } finally {
            int n = (d == null ? 0 : d);
            if (n <= 0) {
                META_BYPASS_DEPTH.remove();
            } else {
                META_BYPASS_DEPTH.set(n);
            }
        }
    }

    /** Mark a runnable as sending UniLogin's own chat line (the only non-actionbar S02 allowed while locked). */
    static void runWithOwnChat(Runnable task) {
        Integer d = OWN_CHAT_DEPTH.get();
        OWN_CHAT_DEPTH.set((d == null ? 0 : d) + 1);
        try {
            task.run();
        } finally {
            int n = (d == null ? 0 : d);
            if (n <= 0) {
                OWN_CHAT_DEPTH.remove();
            } else {
                OWN_CHAT_DEPTH.set(n);
            }
        }
    }

    static boolean isMetaBypass() {
        Integer d = META_BYPASS_DEPTH.get();
        return d != null && d > 0;
    }

    static boolean isOwnChat() {
        Integer d = OWN_CHAT_DEPTH.get();
        return d != null && d > 0;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof Packet) {
            try {
                boolean metaBypass = isMetaBypass();
                if (!metaBypass && msg instanceof SPacketUpdateBossInfo) {
                    rememberBoss(uuid, (SPacketUpdateBossInfo) msg);
                }
                boolean drop = !metaBypass && sink != null && sink.isLocked(uuid)
                        && shouldDropLockedOutbound((Packet<?>) msg, uuid, isOwnChat());
                if (drop) {
                    ReferenceCountUtil.release(msg);
                    promise.setSuccess();
                    return;
                }
            } catch (Throwable t) {
                // A filter bug must never break the outbound pipeline. Log once per class so
                // reobf/runtime method mismatches cannot silently open the privacy filter.
                warnOnce(msg.getClass().getSimpleName(), t);
            }
        }
        ctx.write(msg, promise);
    }

    @Override
    public void close(ChannelHandlerContext ctx, ChannelPromise promise) throws Exception {
        clearTracking(uuid);
        super.close(ctx, promise);
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
        clearTracking(uuid);
        super.handlerRemoved(ctx);
    }

    private static final java.util.Set<String> WARNED = java.util.Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    private static final org.apache.logging.log4j.Logger LOG = org.apache.logging.log4j.LogManager.getLogger("UniLogin");

    private static void warnOnce(String cls, Throwable t) {
        if (WARNED.add(cls)) {
            LOG.warn("UniLogin: outbound privacy filter skipped {} ({}: {})", cls,
                    t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
        }
    }

    /**
     * Pure locked-phase outbound policy (package-visible for unit tests).
     *
     * @param pkt     the outbound packet
     * @param self    the locked player's UUID
     * @param ownChat true only while UniLogin's own {@code sendChat} is writing on this thread
     */
    static boolean shouldDropLockedOutbound(Packet<?> pkt, UUID self, boolean ownChat) {
        if (pkt == null) {
            return false;
        }
        if (pkt instanceof SPacketPlayerListItem) {
            // Reflection (not SPacketPlayerListItem.getEntries()): 1.8.9 runtime SRG names
            // for some accessors do not match the stable_22 reobf target and would throw
            // NoSuchMethodError; field-based access is name/obf-agnostic and fail-closed.
            Object entries = listField((SPacketPlayerListItem) pkt);
            if (!(entries instanceof List)) {
                return true;
            }
            List<?> list = (List<?>) entries;
            java.util.List<UUID> ids = new java.util.ArrayList<UUID>(list.size());
            for (Object d : list) {
                GameProfile gp = d == null ? null : (GameProfile) fieldOfType(d, GameProfile.class);
                ids.add(gp == null ? null : gp.getId());
            }
            // Any other player's Tab entry: drop the whole packet; self-only update: allowed.
            return !playerInfoOnlySelf(ids, self);
        }
        if (pkt instanceof SPacketTeams
                || pkt instanceof SPacketScoreboardObjective
                || pkt instanceof SPacketUpdateScore
                || pkt instanceof SPacketDisplayObjective
                || pkt instanceof SPacketPlayerListHeaderFooter) {
            return true;
        }
        if (pkt instanceof SPacketChat) {
            // 1.10.2 has no SPacketTitle.ACTIONBAR: the action bar is SPacketChat type 2
            // (GAME_INFO), as in 1.8.9/1.9.4. It is always allowed while locked (only UniLogin's
            // reminder uses it; C2S commands that could emit /title actionbar are blocked).
            if (chatType((SPacketChat) pkt) == 2) {
                return false;
            }
            return !ownChat; // others' chat / join-leave / death / system messages hidden
        }
        if (pkt instanceof SPacketUpdateBossInfo) {
            return true; // BossBar updates hidden while locked (tracked for auth restore)
        }
        return false;
    }

    /** Pure Tab privacy predicate: entries present and every entry belongs to the locked player. */
    static boolean playerInfoOnlySelf(List<UUID> entryIds, UUID self) {
        if (entryIds == null || entryIds.isEmpty() || self == null) {
            return false;
        }
        for (UUID id : entryIds) {
            if (id == null || !self.equals(id)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Read SPacketChat's byte type without calling the MCP accessor (1.8.9 runtime SRG name
     * for getType() differs from the stable_22 reobf mapping). 0=chat, 1=system, 2=actionbar.
     */
    static int chatType(SPacketChat chat) {
        try {
            for (Field f : SPacketChat.class.getDeclaredFields()) {
                if (f.getType() == byte.class || f.getType() == Byte.class) {
                    f.setAccessible(true);
                    Object v = f.get(chat);
                    if (v instanceof Byte) {
                        return ((Byte) v) & 0xFF;
                    }
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return 0;
    }

    // ---- BossBar tracking (1.10.2): the latest state per bar, used for clear/restore ----

    private static final java.util.concurrent.ConcurrentHashMap<UUID,
            java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo>> BOSS_BARS =
            new java.util.concurrent.ConcurrentHashMap<UUID,
                    java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo>>();

    private static void rememberBoss(UUID player, SPacketUpdateBossInfo pkt) {
        try {
            java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> bars = BOSS_BARS.get(player);
            if (bars == null) {
                bars = new java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo>();
                java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> prev = BOSS_BARS.putIfAbsent(player, bars);
                if (prev != null) {
                    bars = prev;
                }
            }
            UUID id = pkt.getUniqueId();
            if (id == null) {
                return;
            }
            if (pkt.getOperation() == SPacketUpdateBossInfo.Operation.REMOVE) {
                bars.remove(id);
            } else {
                bars.put(id, pkt);
            }
        } catch (Throwable ignored) {
            // tracking is best-effort; hiding is handled by shouldDropLockedOutbound
        }
    }

    private static BossInfo bossInfoFrom(SPacketUpdateBossInfo src) {
        if (src == null || src.getUniqueId() == null) {
            return null;
        }
        ITextComponent name = src.getName() == null ? new TextComponentString("") : src.getName();
        BossInfo.Color color = src.getColor() == null ? BossInfo.Color.WHITE : src.getColor();
        BossInfo.Overlay overlay = src.getOverlay() == null ? BossInfo.Overlay.PROGRESS : src.getOverlay();
        BossInfo info = new BossInfo(src.getUniqueId(), name, color, overlay) { };
        try {
            info.setPercent(src.getPercent());
            info.setDarkenSky(src.shouldDarkenSky());
            info.setPlayEndBossMusic(src.shouldPlayEndBossMusic());
            info.setCreateFog(src.shouldCreateFog());
        } catch (Throwable ignored) {
            // best-effort snapshot
        }
        return info;
    }

    /** Clear tracked BossBar entries when a player disconnects (M-12: prevent memory leak). */
    static void clearTracking(UUID player) {
        if (player != null) {
            BOSS_BARS.remove(player);
        }
    }

    static int trackedBossBarCount(UUID player) {
        if (player == null) {
            return 0;
        }
        java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> bars = BOSS_BARS.get(player);
        return bars == null ? 0 : bars.size();
    }

    static java.util.List<SPacketUpdateBossInfo> clearBossBarPackets(UUID player) {
        java.util.List<SPacketUpdateBossInfo> out = new java.util.ArrayList<SPacketUpdateBossInfo>();
        if (player == null) {
            return out;
        }
        try {
            java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> bars = BOSS_BARS.get(player);
            if (bars == null) {
                return out;
            }
            for (SPacketUpdateBossInfo latest : bars.values()) {
                BossInfo info = bossInfoFrom(latest);
                if (info != null) {
                    out.add(new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.REMOVE, info));
                }
            }
        } catch (Throwable ignored) {
            // best-effort
        }
        return out;
    }

    static java.util.List<SPacketUpdateBossInfo> restoreBossBarPackets(UUID player) {
        java.util.List<SPacketUpdateBossInfo> out = new java.util.ArrayList<SPacketUpdateBossInfo>();
        if (player == null) {
            return out;
        }
        try {
            java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> bars = BOSS_BARS.get(player);
            if (bars == null) {
                return out;
            }
            for (SPacketUpdateBossInfo latest : bars.values()) {
                BossInfo info = bossInfoFrom(latest);
                if (info != null) {
                    out.add(new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.ADD, info));
                }
            }
        } catch (Throwable ignored) {
            // best-effort
        }
        return out;
    }

    /** /logout relock: actively remove every BossBar currently shown to this player (bypass active). */
    static void clearBossBars(EntityPlayerMP p) {
        if (p == null) {
            return;
        }
        try {
            java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> bars = BOSS_BARS.get(p.getUniqueID());
            if (bars == null) {
                return;
            }
            for (SPacketUpdateBossInfo latest : bars.values()) {
                BossInfo info = bossInfoFrom(latest);
                if (info != null) {
                    p.connection.sendPacket(new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.REMOVE, info));
                }
            }
        } catch (Throwable ignored) {
            // best-effort
        }
    }

    /** Auth restore: re-add every BossBar the server has sent to this player (latest state). */
    static void restoreBossBars(EntityPlayerMP p) {
        if (p == null) {
            return;
        }
        try {
            java.util.concurrent.ConcurrentHashMap<UUID, SPacketUpdateBossInfo> bars = BOSS_BARS.get(p.getUniqueID());
            if (bars == null) {
                return;
            }
            for (SPacketUpdateBossInfo latest : bars.values()) {
                BossInfo info = bossInfoFrom(latest);
                if (info != null) {
                    p.connection.sendPacket(new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.ADD, info));
                }
            }
        } catch (Throwable ignored) {
            // best-effort
        }
    }

    private static Object listField(Object owner) {
        Object v = fieldOfType(owner, List.class);
        return v;
    }

    private static Object fieldOfType(Object owner, Class<?> wanted) {
        if (owner == null) {
            return null;
        }
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (wanted.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        return f.get(owner);
                    } catch (Throwable ignored) {
                        // try next field/superclass
                    }
                }
            }
        }
        return null;
    }
}
