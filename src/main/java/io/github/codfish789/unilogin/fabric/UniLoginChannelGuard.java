package io.github.codfish789.unilogin.fabric;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.isolation.ProtectionPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.CustomPayloadC2SPacket;
import net.minecraft.network.packet.c2s.play.KeepAliveC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.CombatEventS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardPlayerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.text.LiteralText;
import net.minecraft.util.Identifier;
import net.minecraft.util.PacketByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Fabric 1.13.2 per-connection Netty guards for unauthenticated (locked) players, installed on the
 * player's own pipeline at join (after the vanilla join packets were written; already-sent
 * metadata is cleared through {@link FabricBridge#onRelockInfoHide}).
 *
 * <p>Fabric has no Forge event bus and no Legacy Fabric API build exists for 1.13.2, so the
 * guard is the single enforcement point for inbound packets and outbound metadata; server-side
 * events (tick, join, quit, chat/commands) are wired via Mixins and this class.</p>
 *
 * <p><b>Inbound allowlist while locked</b>: keep-alive, movement ({@code PlayerMoveC2SPacket},
 * pulled back to the anchor every tick by the tick handler), teleport confirm, client settings
 * (locale pushed to the runtime first), {@code CustomPayload} on {@code unilogin:auth}, and chat
 * messages (routed to UniLogin commands / missing-slash hint; never broadcast). Everything else
 * is dropped before vanilla handlers: dig/place/use/interact/entity/clickwindow/creative/
 * abilities/spectate/tab-complete/vehicle/sign/book/update-sign/input/client-status/unknown.
 * Dropped dig/use packets schedule an authoritative block resync (target + neighbours, including
 * negative coordinates) so local prediction cannot leave ghost blocks.</p>
 *
 * <p><b>Outbound privacy while locked</b>: other players' PlayerList, Teams, Scoreboard
 * objectives/display slots/scores, BossBars, other players' chat and join/leave/death broadcasts
 * and Tab header/footer are dropped; titles/actionbar always pass. UniLogin's own chat and the
 * deliberate clear/restore snapshots are identity-marked and allowed; the state bypass flag
 * ({@link AuthManager#isListSyncBypass}) also lets marked snapshots through. On authentication
 * the bridge resends PlayerList + real Tab header + Teams/Objectives/Scores/Display; on
 * {@code /logout} the bridge actively clears them.</p>
 */
public final class UniLoginChannelGuard {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    static final String INBOUND_NAME = "unilogin_guard";
    static final String OUTBOUND_NAME = "unilogin_out_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";
    static final String ENCODER_NAME = "encoder";
    static final String AUTH_CHANNEL = Network.CHANNEL_ID;

    private static final Set<Packet<?>> OWN_CHAT_PACKETS =
            Collections.newSetFromMap(new ConcurrentHashMap<Packet<?>, Boolean>());
    private static final Set<Packet<?>> META_BYPASS_PACKETS =
            Collections.newSetFromMap(new ConcurrentHashMap<Packet<?>, Boolean>());
    private static final Map<UUID, Channel> CURRENT = new ConcurrentHashMap<>();
    /**
     * Boss bars are managed outside the classic scoreboard packets in 1.13.2. While a player is
     * locked every BossBarS2CPacket sent to them is captured here (latest state per bar UUID) and
     * dropped; on authentication the captured packets are replayed (bypass-marked) and on /logout
     * REMOVE packets for the same bar UUIDs clear the client-side bars again.
     */
    private static final Map<UUID, Map<UUID, BossBarS2CPacket>> BARS = new ConcurrentHashMap<>();
    /**
     * H-12: BossBarS2CPacket.getUuid() and getAction() are annotated @Environment(EnvType.CLIENT)
     * and stripped on dedicated servers. Read both fields directly via cached reflection instead.
     */
    private static final Field BOSSBAR_UUID_FIELD = findBossBarField(UUID.class);
    private static final Field BOSSBAR_ACTION_FIELD = findBossBarField(BossBarS2CPacket.Action.class);

    private static Field findBossBarField(Class<?> type) {
        for (Field f : BossBarS2CPacket.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && f.getType() == type) {
                try {
                    f.setAccessible(true);
                    return f;
                } catch (Throwable ignored) {
                    // try next
                }
            }
        }
        return null;
    }

    public static UUID bossBarUuid(BossBarS2CPacket packet) {
        if (packet == null || BOSSBAR_UUID_FIELD == null) {
            return null;
        }
        try {
            Object v = BOSSBAR_UUID_FIELD.get(packet);
            return v instanceof UUID ? (UUID) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static BossBarS2CPacket.Action bossBarAction(BossBarS2CPacket packet) {
        if (packet == null || BOSSBAR_ACTION_FIELD == null) {
            return null;
        }
        try {
            Object v = BOSSBAR_ACTION_FIELD.get(packet);
            return v instanceof BossBarS2CPacket.Action ? (BossBarS2CPacket.Action) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private UniLoginChannelGuard() {
    }

    /** Marks a UniLogin-originated chat line so the locked outbound filter lets it through. */
    public static void markOwnChat(Packet<?> packet) {
        if (packet != null) {
            OWN_CHAT_PACKETS.add(packet);
        }
    }

    private static boolean consumeOwnChat(Packet<?> packet) {
        return packet != null && OWN_CHAT_PACKETS.remove(packet);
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
        return UniLoginFabric.runtime();
    }

    /** Returns the Netty channel of a player's connection (ClientConnection.channel is private). */
    private static Channel channelOf(ServerPlayerEntity player) {
        if (player == null || player.networkHandler == null) {
            return null;
        }
        ClientConnection conn = player.networkHandler.connection;
        if (conn == null) {
            return null;
        }
        for (Field f : conn.getClass().getDeclaredFields()) {
            if (Channel.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                try {
                    f.setAccessible(true);
                    Object v = f.get(conn);
                    if (v instanceof Channel) {
                        return (Channel) v;
                    }
                } catch (Throwable ignored) {
                    // continue
                }
            }
        }
        return null;
    }

    /**
     * Installs inbound + outbound guards on this connection's pipeline. Always inspects the
     * channel's current pipeline (a same-UUID reconnect is a new channel). Returns false on any
     * failure so the caller can fail closed (disconnect rather than run unprotected).
     */
    public static boolean install(ServerPlayerEntity player) {
        if (player == null || player.networkHandler == null) {
            return false;
        }
        try {
            Channel channel = channelOf(player);
            if (channel == null || !channel.isActive()) {
                LOG.error("UniLogin guard install failed: Netty channel unavailable for {}",
                        player.getGameProfile().getName());
                return false;
            }
            UUID uuid = player.getUuid();
            ChannelPipeline p = channel.pipeline();
            if (p.get(INBOUND_NAME) == null) {
                if (p.get(PACKET_HANDLER_NAME) == null) {
                    LOG.error("UniLogin guard install failed: packet_handler missing for {} pipeline={}",
                            player.getGameProfile().getName(), p.names());
                    return false;
                }
                p.addBefore(PACKET_HANDLER_NAME, INBOUND_NAME, new Inbound(uuid));
            }
            if (p.get(OUTBOUND_NAME) == null) {
                if (p.get(ENCODER_NAME) == null) {
                    LOG.error("UniLogin guard install failed: encoder missing for {} pipeline={}",
                            player.getGameProfile().getName(), p.names());
                    return false;
                }
                p.addAfter(ENCODER_NAME, OUTBOUND_NAME, new Outbound(uuid));
            }
            CURRENT.put(uuid, channel);
            LOG.info("UniLogin packet guards installed for {} pipeline={}",
                    player.getGameProfile().getName(), p.names());
            return true;
        } catch (Throwable t) {
            LOG.error("UniLogin guard install failed for {}: {}",
                    player == null ? "?" : player.getGameProfile().getName(), t.getClass().getName());
            return false;
        }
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

    public static void forget(UUID uuid) {
        if (uuid != null) {
            CURRENT.remove(uuid);
            BARS.remove(uuid);
        }
    }

    private static void captureBossBar(UUID uuid, BossBarS2CPacket packet) {
        UUID barUuid = bossBarUuid(packet);
        if (uuid == null || packet == null || barUuid == null) {
            return;
        }
        Map<UUID, BossBarS2CPacket> m = BARS.get(uuid);
        if (m == null) {
            m = new ConcurrentHashMap<>();
            Map<UUID, BossBarS2CPacket> prev = BARS.putIfAbsent(uuid, m);
            if (prev != null) {
                m = prev;
            }
        }
        if (bossBarAction(packet) == BossBarS2CPacket.Action.REMOVE) {
            m.remove(barUuid);
        } else {
            m.put(barUuid, packet);
        }
    }

    /** Captured server boss bars for a locked player, in no particular order. */
    public static List<BossBarS2CPacket> barsOf(UUID uuid) {
        Map<UUID, BossBarS2CPacket> m = uuid == null ? null : BARS.get(uuid);
        if (m == null || m.isEmpty()) {
            return Collections.emptyList();
        }
        return new ArrayList<>(m.values());
    }

    /**
     * Builds a BossBarS2CPacket(Action.REMOVE) for the same bar UUID (the packet carries only
     * the action + UUID for REMOVE; remaining fields are ignored on write/read).
     */
    public static BossBarS2CPacket bossBarRemovePacket(BossBarS2CPacket original) {
        UUID barUuid = bossBarUuid(original);
        if (original == null || barUuid == null) {
            return null;
        }
        BossBarS2CPacket p = new BossBarS2CPacket();
        try {
            if (BOSSBAR_UUID_FIELD != null) {
                BOSSBAR_UUID_FIELD.set(p, barUuid);
            }
            if (BOSSBAR_ACTION_FIELD != null) {
                BOSSBAR_ACTION_FIELD.set(p, BossBarS2CPacket.Action.REMOVE);
            }
        } catch (Throwable ignored) {
            // field layout difference: best effort
        }
        return p;
    }

    /**
     * The vanilla join sends teams, objectives and Tab entries before the Netty guard can
     * inspect a live session. Suppress those writes at their source for this short window.
     */
    public static boolean shouldDropBeforeJoin(ServerPlayerEntity player, Packet<?> packet) {
        if (player == null || CURRENT.containsKey(player.getUuid())
                || !shouldDropOutbound(player.getUuid(), packet, false)) {
            return false;
        }
        AuthManager manager = rm();
        MinecraftServer server = UniLoginFabric.server();
        return manager != null && server != null && !UniLoginFabric.isExemptJoin(server,
                player.getGameProfile().getName(), manager.config(), false);
    }

    /** Decision for one outbound packet; exposed for unit tests (no Netty/MC runtime required). */
    static boolean shouldDropOutbound(UUID uuid, Packet<?> packet, boolean ownChat) {
        if (packet instanceof TitleS2CPacket) {
            return false; // reminders: title / subtitle / actionbar
        }
        if (packet instanceof ChatMessageS2CPacket) {
            return !ownChat;
        }
        return packet instanceof PlayerListS2CPacket
                || packet instanceof TeamS2CPacket
                || packet instanceof ScoreboardObjectiveUpdateS2CPacket
                || packet instanceof ScoreboardDisplayS2CPacket
                || packet instanceof ScoreboardPlayerUpdateS2CPacket
                || packet instanceof BossBarS2CPacket
                || packet instanceof PlayerListHeaderS2CPacket
                || packet instanceof CombatEventS2CPacket;
    }

    /** Decision for one inbound packet while locked; exposed for unit tests. */
    static boolean shouldAllowInboundLocked(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        if (packet instanceof KeepAliveC2SPacket || packet instanceof PlayerMoveC2SPacket
                || packet instanceof TeleportConfirmC2SPacket || packet instanceof ClientSettingsC2SPacket) {
            return true;
        }
        if (packet instanceof ClientStatusC2SPacket) {
            // task-158: a locked player who died (e.g. /kill) must be able to send the vanilla
            // PERFORM_RESPAWN request; otherwise they stay stuck on the death screen and onRespawn
            // never runs. REQUEST_STATS stays blocked.
            try {
                return ((ClientStatusC2SPacket) packet).getMode() == ClientStatusC2SPacket.Mode.PERFORM_RESPAWN;
            } catch (Throwable t) {
                return false;
            }
        }
        if (packet instanceof CustomPayloadC2SPacket) {
            try {
                Identifier ch = payloadChannel(packet);
                return ch != null && AUTH_CHANNEL.equals(ch.toString());
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }

    /** CustomPayloadC2SPacket has no public channel getter in 1.13.2: read the Identifier field. */
    private static Identifier payloadChannel(Object payload) {
        for (Class<?> c = payload.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Identifier.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(payload);
                        if (v instanceof Identifier) {
                            return (Identifier) v;
                        }
                    } catch (Throwable ignored) {
                        // try next field
                    }
                }
            }
        }
        return null;
    }

    /** CustomPayloadC2SPacket payload buffer is the instance PacketByteBuf field. */
    private static PacketByteBuf payloadBuf(Object payload) {
        for (Class<?> c = payload.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (PacketByteBuf.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(payload);
                        if (v instanceof PacketByteBuf) {
                            return (PacketByteBuf) v;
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
            if (msg instanceof ClientSettingsC2SPacket) {
                try {
                    String lang = ((ClientSettingsC2SPacket) msg).getLanguage();
                    if (lang != null) {
                        rm.onLocaleUpdate(uuid, lang);
                    }
                } catch (Throwable ignored) {
                    // never break inbound flow
                }
                ctx.fireChannelRead(msg);
                return;
            }
            if (msg instanceof CustomPayloadC2SPacket) {
                Identifier ch = null;
                try {
                    ch = payloadChannel(msg);
                } catch (Throwable ignored) {
                    // treat as unknown channel
                }
                if (ch != null && AUTH_CHANNEL.equals(ch.toString())) {
                    try {
                        PacketByteBuf buf = payloadBuf(msg);
                        if (buf != null) {
                            int len = buf.readableBytes();
                            if (len > 0 && len <= Protocol.HARD_MAX_FRAME + 1) {
                                byte[] wire = new byte[len];
                                buf.readBytes(wire);
                                final byte[] frame = wire;
                                rm.bridge().runOnMain(new Runnable() {
                                    @Override
                                    public void run() {
                                        Network.receiveWire(uuid, frame);
                                    }
                                });
                            }
                        }
                    } catch (Throwable ignored) {
                        // malformed payload: drop
                    }
                    ReferenceCountUtil.release(msg);
                    return;
                }
            }
            if (msg instanceof ChatMessageC2SPacket) {
                boolean consumed = false;
                try {
                    consumed = UniLoginCommands.routeChat(uuid, ((ChatMessageC2SPacket) msg).getChatMessage());
                } catch (Throwable t) {
                    LOG.debug("UniLogin chat route failed: {}", t.getClass().getSimpleName());
                    consumed = true;
                }
                if (consumed) {
                    ReferenceCountUtil.release(msg);
                    return;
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
                if (msg instanceof PlayerActionC2SPacket) {
                    BlockPos pos = ((PlayerActionC2SPacket) msg).getPos();
                    scheduleBlockResync(uuid, pos);
                } else if (msg instanceof PlayerInteractBlockC2SPacket) {
                    PlayerInteractBlockC2SPacket use = (PlayerInteractBlockC2SPacket) msg;
                    BlockPos pos = use.getPos();
                    Direction face = use.method_12708();
                    scheduleBlockResync(uuid, pos);
                    if (pos != null && face != null) {
                        scheduleBlockResync(uuid, pos.offset(face));
                    }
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
        private final UUID uuid;

        Outbound(UUID uuid) {
            this.uuid = uuid;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (msg instanceof Packet) {
                boolean own = consumeOwnChat((Packet<?>) msg);
                boolean metaBypass = consumeMetaBypass((Packet<?>) msg);
                if (msg instanceof BossBarS2CPacket && !metaBypass) {
                    try {
                        AuthManager r = rm();
                        if (r != null && r.shouldFilterLockedInfo(uuid)) {
                            captureBossBar(uuid, (BossBarS2CPacket) msg);
                        }
                    } catch (Throwable t) {
                        LOG.debug("UniLogin bossbar capture fault: {}", t.getClass().getSimpleName());
                    }
                }
                if (isCurrent(uuid, ctx.channel())) {
                    try {
                        AuthManager rm = rm();
                        if (rm != null && rm.shouldFilterLockedInfo(uuid) && !rm.isListSyncBypass(uuid)
                                && !metaBypass
                                && shouldDropOutbound(uuid, (Packet<?>) msg, own)) {
                            ReferenceCountUtil.release(msg);
                            promise.setSuccess();
                            return;
                        }
                    } catch (Throwable t) {
                        LOG.debug("UniLogin outbound guard fault: {}", t.getClass().getSimpleName());
                    }
                }
            }
            ctx.write(msg, promise);
        }
    }

    // ------------------------------------------------------------------ scheduled ghost resync

    private static boolean canResync(ServerPlayerEntity player, BlockPos pos) {
        if (!(player.world instanceof ServerWorld)
                || !ProtectionPolicy.isWithinResyncReach(player.x, player.y, player.z, pos.getX(), pos.getY(), pos.getZ())) {
            return false;
        }
        // Legacy Yarn 1.13.2: ServerChunkProvider.method_3864 only checks loadedChunksMap.
        return ((ServerWorld) player.world).method_12782().method_3864(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void scheduleBlockResync(final UUID uuid, final BlockPos pos) {
        if (uuid == null || pos == null) {
            return;
        }
        AuthManager r = rm();
        if (r == null) {
            return;
        }
        r.bridge().runOnMain(new Runnable() {
            @Override
            public void run() {
                try {
                    MinecraftServer server = UniLoginFabric.server();
                    AuthManager rm = rm();
                    if (server == null || rm == null || !rm.isLocked(uuid)) {
                        return;
                    }
                    ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
                    if (p == null || p.networkHandler == null || !canResync(p, pos)) {
                        return;
                    }
                    p.networkHandler.sendPacket(new BlockUpdateS2CPacket(p.world, pos));
                    for (Direction d : Direction.values()) {
                        BlockPos neighbor = pos.offset(d);
                        if (canResync(p, neighbor)) {
                            p.networkHandler.sendPacket(new BlockUpdateS2CPacket(p.world, neighbor));
                        }
                    }
                } catch (Throwable ignored) {
                    // connection closing
                }
            }
        });
    }
}
