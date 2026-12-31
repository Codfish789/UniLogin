package io.github.codfish789.unilogin.forge;

import java.util.Map;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.ChannelPipeline;
import io.netty.util.ReferenceCountUtil;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketChatMessage;
import net.minecraft.network.play.client.CPacketClickWindow;
import net.minecraft.network.play.client.CPacketClientSettings;
import net.minecraft.network.play.client.CPacketConfirmTeleport;
import net.minecraft.network.play.client.CPacketCustomPayload;
import net.minecraft.network.play.client.CPacketKeepAlive;
import net.minecraft.network.play.client.CPacketPlayer;
import net.minecraft.network.play.client.CPacketPlayerDigging;
import net.minecraft.network.play.client.CPacketPlayerTryUseItem;
import net.minecraft.network.play.client.CPacketPlayerTryUseItemOnBlock;
import net.minecraft.network.play.client.CPacketUseEntity;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketCombatEvent;
import net.minecraft.network.play.server.SPacketDisplayObjective;
import net.minecraft.network.play.server.SPacketPlayerListItem;
import net.minecraft.network.play.server.SPacketPlayerListHeaderFooter;
import net.minecraft.network.play.server.SPacketScoreboardObjective;
import net.minecraft.network.play.server.SPacketTeams;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.network.play.server.SPacketUpdateBossInfo;
import net.minecraft.network.play.server.SPacketUpdateScore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

import net.minecraftforge.fml.server.ServerLifecycleHooks;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Forge 1.13.2 per-connection Netty guards for unauthenticated (locked) players, installed on the
 * player's own channel pipeline before the first roster snapshot. Forge 1.13.2 / 25.0.x ships no
 * SpongePowered Mixin runtime, so the guards are plain Netty channel handlers rather than mixins.
 *
 * <p><b>Inbound deny-by-default allowlist while locked</b> (locked state = AuthManager
 * {@code shouldFilterLockedInfo}):</p>
 * <ul>
 *   <li>{@code CPacketKeepAlive} — keepalive;</li>
 *   <li>{@code CPacketChatMessage} — UniLogin commands (/login, /register, ...), the third-wrong
 *       password kick and the plain-chat filter are handled by ForgeEvents (ServerChatEvent /
 *       CommandEvent); plain chat is cancelled there and never broadcast;</li>
 *   <li>{@code CPacketPlayer} + subclasses — movement reaches vanilla and the position is pulled
 *       back to the anchor every tick by ForgeEvents.enforceLock (look preserved);</li>
 *   <li>{@code CPacketConfirmTeleport} — confirms server-issued teleports;</li>
 *   <li>{@code CPacketClientSettings} — language is pushed into AuthManager first (late
 *       ClientSettings refreshes title+subtitle+actionbar in the new locale);</li>
 *   <li>{@code CPacketCustomPayload} channel {@code unilogin:auth} — UniLogin encrypted frames.</li>
 * </ul>
 * <p>Everything else is dropped before vanilla handlers: spectate (C18 {@code CPacketSpectate}),
 * digging/placing/using items/entities, containers/clicks, creative inventory, abilities,
 * held-item/animation/entity-action/input, tab-complete, sign/book/command-block updates, recipe,
 * vehicle, resource-pack status, client status and any unknown future/mod packet. Dropped dig /
 * place-use packets schedule an authoritative block + inventory resync (including negative
 * coordinates) so local prediction cannot leave ghost blocks/holes.</p>
 *
 * <p><b>Outbound metadata privacy while locked</b>: drops other players' PlayerListItem entries
 * (self-only Tab), Teams, Scoreboard objectives/display slots/scores, BossBars, other players'
 * chat and join/leave/death broadcasts (SPacketCombatEvent) and Tab header/footer. UniLogin's own
 * chat lines are marked by {@link #runWithOwnChat}; titles/actionbar (SPacketTitle) always pass.
 * {@link AuthManager#isListSyncBypass} lets deliberate clear/restore snapshots through while the
 * bridge sends them. In explicit lockdown on 1.13.2 these filters are active for the whole locked
 * episode (void is not implemented on this version: no data-pack dimensions).</p>
 */
public final class UniLoginChannelGuard {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    static final String INBOUND_NAME = "unilogin_guard";
    static final String OUTBOUND_NAME = "unilogin_out_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";
    static final String ENCODER_NAME = "encoder";
    static final String AUTH_CHANNEL = "unilogin:auth";
    private static final ThreadLocal<Integer> OWN_CHAT = ThreadLocal.withInitial(() -> 0);
    /**
     * Identity-marked UniLogin chat packets. 1.13.2 NetworkManager defers the actual channel
     * write to the Netty event loop thread, so a ThreadLocal marker set on the server thread is
     * lost before the outbound guard runs; the packet instance itself crosses threads unchanged.
     */
    private static final Set<Packet<?>> OWN_CHAT_PACKETS =
            Collections.newSetFromMap(new ConcurrentHashMap<Packet<?>, Boolean>());
    /**
     * Identity set for deliberate metadata clear/restore snapshots (onRelockInfoHide /
     * onAuthInfoResync). 1.13.2 defers the channel write to the Netty event-loop thread, so a
     * short-lived listSyncBypass flag reset on the server thread is NOT visible when the outbound
     * guard finally runs; marking each packet instance is race-free.
     */
    private static final Set<Packet<?>> META_BYPASS_PACKETS =
            Collections.newSetFromMap(new ConcurrentHashMap<Packet<?>, Boolean>());
    /** UUID -> current guard channel. Each Netty channel is independent; stale guards become inert. */
    private static final Map<UUID, Channel> CURRENT = new ConcurrentHashMap<>();

    private UniLoginChannelGuard() {
    }

    /** Marks a UniLogin-originated chat line so the locked outbound filter lets it through. */
    public static void runWithOwnChat(Runnable task) {
        Integer depth = OWN_CHAT.get();
        OWN_CHAT.set(depth + 1);
        try {
            task.run();
        } finally {
            if (depth <= 0) {
                OWN_CHAT.remove();
            } else {
                OWN_CHAT.set(depth);
            }
        }
    }

    private static boolean isOwnChat() {
        return OWN_CHAT.get() > 0;
    }

    /** Marks one exact SPacketChat instance as UniLogin-originated (thread-safe, identity based). */
    public static void markOwnChat(Packet<?> packet) {
        if (packet != null) {
            OWN_CHAT_PACKETS.add(packet);
        }
    }

    private static boolean consumeOwnChat(Packet<?> packet) {
        boolean marked = packet != null && OWN_CHAT_PACKETS.remove(packet);
        return marked || isOwnChat();
    }

    /** Marks one exact metadata packet as a deliberate clear/restore snapshot (always allowed). */
    public static void markMetaBypass(Packet<?> packet) {
        if (packet != null) {
            META_BYPASS_PACKETS.add(packet);
        }
    }

    private static boolean consumeMetaBypass(Packet<?> packet) {
        return packet != null && META_BYPASS_PACKETS.remove(packet);
    }

    private static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    /**
     * Installs the inbound + outbound guards on THIS connection's pipeline before the first roster snapshot.
     * Always inspects the current channel's pipeline (never a UUID-keyed "already installed" flag):
     * a same-UUID reconnect is a brand-new Netty channel and must get its own handlers. Returns
     * false on any failure so the caller can fail closed (disconnect instead of running with
     * partial protection).
     */
    public static boolean install(EntityPlayerMP player) {
        return player != null && player.connection != null && install(player, player.connection.netManager);
    }

    static boolean install(EntityPlayerMP player, NetworkManager manager) {
        try {
            Channel channel = manager == null ? null : manager.channel();
            if (channel == null || !channel.isActive()) {
                LOG.error("UniLogin guard install failed: Netty channel unavailable for {}",
                        player.getScoreboardName());
                return false;
            }
            UUID uuid = player.getUniqueID();
            ChannelPipeline p = channel.pipeline();
            if (p.get(INBOUND_NAME) == null) {
                if (p.get(PACKET_HANDLER_NAME) == null) {
                    LOG.error("UniLogin guard install failed: packet_handler missing for {} pipeline={}",
                            player.getScoreboardName(), p.names());
                    return false;
                }
                p.addBefore(PACKET_HANDLER_NAME, INBOUND_NAME, new Inbound(uuid));
            }
            if (p.get(OUTBOUND_NAME) == null) {
                if (p.get(ENCODER_NAME) == null) {
                    LOG.error("UniLogin guard install failed: encoder missing for {} pipeline={}",
                            player.getScoreboardName(), p.names());
                    return false;
                }
                // Outbound events travel tail -> head: the filter must sit AFTER "encoder" in
                // pipeline order (closer to the tail) to see Packet objects before encoding.
                p.addAfter(ENCODER_NAME, OUTBOUND_NAME, new Outbound(uuid));
            }
            CURRENT.put(uuid, channel);
            LOG.info("UniLogin packet guards installed for {} pipeline={}", player.getScoreboardName(), p.names());
            return true;
        } catch (Throwable t) {
            LOG.error("UniLogin guard install failed for {}: {}", player == null ? "?" : player.getScoreboardName(),
                    t.getClass().getName());
            return false;
        }
    }

    static java.util.List<Packet<?>> bossPackets(UUID uuid, boolean locked) throws java.io.IOException {
        Channel channel = CURRENT.get(uuid);
        Outbound guard = channel == null ? null : (Outbound) channel.pipeline().get(OUTBOUND_NAME);
        return guard == null ? Collections.emptyList() : guard.bars.bossPackets(locked);
    }

    public static boolean isInstalled(UUID uuid) {
        Channel ch = uuid == null ? null : CURRENT.get(uuid);
        if (ch == null || !ch.isActive()) {
            return false;
        }
        try {
            return ch.pipeline().get(INBOUND_NAME) != null && ch.pipeline().get(OUTBOUND_NAME) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isCurrent(UUID uuid, Channel channel) {
        return uuid != null && channel != null && CURRENT.get(uuid) == channel;
    }

    static void forget(UUID uuid, Channel channel) {
        if (uuid != null && channel != null) {
            CURRENT.remove(uuid, channel);
        }
    }

    /** Decision for one outbound packet; exposed for unit tests (no Netty/MC runtime required). */
    static boolean shouldDropOutbound(UUID uuid, Packet<?> packet, boolean ownChat) {
        if (packet instanceof SPacketTitle) {
            return false; // reminders: title / subtitle / actionbar
        }
        if (packet instanceof SPacketChat) {
            return !ownChat;
        }
        if (packet instanceof SPacketPlayerListItem) {
            try {
                for (SPacketPlayerListItem.AddPlayerData entry : ((SPacketPlayerListItem) packet).getEntries()) {
                    if (entry == null || entry.getProfile() == null || entry.getProfile().getId() == null
                            || !uuid.equals(entry.getProfile().getId())) {
                        return true; // any other player in the tab list hides the whole packet
                    }
                }
                return false; // self-only entry passes
            } catch (Throwable t) {
                return true; // fail closed for other-player metadata
            }
        }
        return packet instanceof SPacketTeams
                || packet instanceof SPacketScoreboardObjective
                || packet instanceof SPacketDisplayObjective
                || packet instanceof SPacketUpdateScore
                || packet instanceof SPacketUpdateBossInfo
                || packet instanceof SPacketPlayerListHeaderFooter
                || packet instanceof SPacketCombatEvent;
    }

    /** Decision for one inbound packet while locked; exposed for unit tests. */
    static boolean shouldAllowInboundLocked(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        if (packet instanceof CPacketKeepAlive || packet instanceof CPacketChatMessage
                || packet instanceof CPacketPlayer || packet instanceof CPacketConfirmTeleport
                || packet instanceof CPacketClientSettings) {
            return true;
        }
        if (packet instanceof CPacketCustomPayload) {
            try {
                ResourceLocation ch = payloadChannel(packet);
                return ch != null && AUTH_CHANNEL.equals(ch.toString());
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }

    /**
     * 1.13.2's CPacketCustomPayload has no public channel getter (only a private ResourceLocation
     * field, name SRG-mapped in production). Read it type-safely via reflection.
     */
    private static ResourceLocation payloadChannel(Object payload) {
        for (Class<?> c = payload.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                // CPacketCustomPayload has a STATIC ResourceLocation BRAND field declared before
                // the instance channel field: skip statics or every payload looks like
                // "minecraft:brand" and UniLogin auth frames get denied.
                if (ResourceLocation.class.equals(f.getType())
                        && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(payload);
                        if (v instanceof ResourceLocation) {
                            return (ResourceLocation) v;
                        }
                    } catch (Throwable ignored) {
                        // try next field
                    }
                }
            }
        }
        return null;
    }

    private static final class Inbound extends ChannelInboundHandlerAdapter {
        private final UUID uuid;

        Inbound(UUID uuid) {
            this.uuid = uuid;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (!(msg instanceof Packet)) {
                ctx.fireChannelRead(msg);
                return;
            }
            AuthManager rm = rm();
            if (rm == null || !isCurrent(uuid, ctx.channel())) {
                // Stopping or stale connection (same-UUID reconnect replaced this channel): drop.
                ReferenceCountUtil.release(msg);
                return;
            }
            if (msg instanceof CPacketClientSettings) {
                try {
                    String lang = ((CPacketClientSettings) msg).getLang();
                    if (lang != null) {
                        rm.onLocaleUpdate(uuid, lang);
                    }
                } catch (Throwable ignored) {
                    // never break inbound flow
                }
                ctx.fireChannelRead(msg);
                return;
            }
            if (!rm.shouldFilterLockedInfo(uuid)) {
                // Authenticated / exempt / closed: vanilla handles every packet.
                ctx.fireChannelRead(msg);
                return;
            }
            if (shouldAllowInboundLocked((Packet<?>) msg)) {
                ctx.fireChannelRead(msg);
                return;
            }
            // Denied interaction packets: authoritative resync before dropping (ghost protection).
            try {
                if (msg instanceof CPacketPlayerDigging) {
                    BlockPos pos = ((CPacketPlayerDigging) msg).getPosition();
                    scheduleBlockResync(uuid, pos);
                    scheduleInventoryResync(uuid);
                } else if (msg instanceof CPacketPlayerTryUseItemOnBlock) {
                    CPacketPlayerTryUseItemOnBlock use = (CPacketPlayerTryUseItemOnBlock) msg;
                    BlockPos pos = use.getPos();
                    EnumFacing face = use.getDirection();
                    scheduleBlockResync(uuid, pos);
                    if (pos != null && face != null) {
                        scheduleBlockResync(uuid, pos.offset(face));
                    }
                    scheduleInventoryResync(uuid);
                } else if (msg instanceof CPacketPlayerTryUseItem || msg instanceof CPacketUseEntity
                        || msg instanceof CPacketClickWindow) {
                    scheduleInventoryResync(uuid);
                }
            } catch (Throwable ignored) {
                // best-effort ghost protection; packet is still denied
            }
            LOG.debug("UniLogin inbound guard denied locked packet {} for {}",
                    msg.getClass().getSimpleName(), uuid);
            ReferenceCountUtil.release(msg);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            forget(uuid, ctx.channel());
            super.channelInactive(ctx);
        }
    }

    private static final class Outbound extends ChannelOutboundHandlerAdapter {
        private final ViewerBossBars bars = new ViewerBossBars();
        private final UUID uuid;

        Outbound(UUID uuid) {
            this.uuid = uuid;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (msg instanceof Packet) {
                // Always consume the identity mark (even when no filter is active) so the set
                // never accumulates packets after authentication.
                boolean own = consumeOwnChat((Packet<?>) msg);
                boolean metaBypass = consumeMetaBypass((Packet<?>) msg);
                if (isCurrent(uuid, ctx.channel()) && !metaBypass) {
                    if (msg instanceof SPacketUpdateBossInfo) {
                        try {
                            bars.remember((SPacketUpdateBossInfo) msg);
                        } catch (RuntimeException | java.io.IOException ex) {
                            LOG.warn("UniLogin could not record boss state: {}", ex.getClass().getSimpleName());
                        }
                    }
                    AuthManager auth = rm();
                    // Until the session is created the client is also untrusted. Deliberate
                    // clears and resyncs carry their own per-packet bypass, not a time window.
                    if ((auth == null || !auth.isAuthenticated(uuid))
                            && shouldDropOutbound(uuid, (Packet<?>) msg, own)) {
                        ReferenceCountUtil.release(msg);
                        promise.trySuccess();
                        return;
                    }
                }
            }
            ctx.write(msg, promise);
        }
    }

    // ------------------------------------------------------------------ scheduled ghost resync

    private static void scheduleBlockResync(final UUID uuid, final BlockPos pos) {
        if (uuid == null || pos == null) {
            return;
        }
        final MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        try {
            server.addScheduledTask(() -> {
                try {
                    AuthManager rm = rm();
                    EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(uuid);
                    if (p != null && rm != null && rm.isLocked(uuid)) {
                        ForgeEvents.resyncBlock(p, pos);
                    }
                } catch (Throwable ignored) {
                    // connection closing
                }
            });
        } catch (Throwable ignored) {
            // server stopping
        }
    }

    private static void scheduleInventoryResync(final UUID uuid) {
        if (uuid == null) {
            return;
        }
        final MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        try {
            server.addScheduledTask(() -> {
                try {
                    AuthManager rm = rm();
                    EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(uuid);
                    if (p != null && rm != null && rm.isLocked(uuid)) {
                        ForgeEvents.resyncInventory(p);
                    }
                } catch (Throwable ignored) {
                    // connection closing
                }
            });
        } catch (Throwable ignored) {
            // server stopping
        }
    }
}
