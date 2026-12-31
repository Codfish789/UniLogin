package io.github.codfish789.unilogin.forge;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.CChatMessagePacket;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.network.play.client.CClientSettingsPacket;
import net.minecraft.network.play.client.CConfirmTeleportPacket;
import net.minecraft.network.play.client.CCustomPayloadPacket;
import net.minecraft.network.play.client.CKeepAlivePacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.network.play.server.SChatPacket;
import net.minecraft.network.play.server.SCombatPacket;
import net.minecraft.network.play.server.SDisplayObjectivePacket;
import net.minecraft.network.play.server.SPlayerListHeaderFooterPacket;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.network.play.server.SScoreboardObjectivePacket;
import net.minecraft.network.play.server.STeamsPacket;
import net.minecraft.network.play.server.STitlePacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;
import net.minecraft.network.play.server.SUpdateScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Direction;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;

import net.minecraftforge.fml.server.ServerLifecycleHooks;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Forge 1.14.4 per-connection Netty guards for unauthenticated (locked) players, installed on the
 * player's own channel pipeline before the first roster snapshot. Forge 1.14.4 / 28.2.x ships no
 * SpongePowered Mixin runtime, so the guards are plain Netty channel handlers (mirroring 1.13.2).
 *
 * <p><b>Inbound deny-by-default allowlist while locked</b>: allows only keepalive, chat/commands,
 * movement (clamped by ForgeEvents.enforceLock), teleport confirm, client settings (locale
 * refresh), and {@code unilogin:auth} custom payloads; drops all other C2S packets (including
 * spectate, tab-complete, digging/placing/clicking/creative/queries) and schedules bounded
 * server-thread ghost resyncs for interaction packets.</p>
 *
 * <p><b>Outbound metadata privacy while locked</b>: drops other players' PlayerListItem entries
 * (self-only Tab), Teams, Scoreboard objectives/display slots/scores, BossBars, other players'
 * chat and join/leave/death broadcasts ({@link SCombatPacket}) and Tab header/footer while
 * letting UniLogin's own marked chat, titles/actionbar, and deliberate clear/restore snapshots
 * pass through.</p>
 */
public final class UniLoginChannelGuard {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    static final String INBOUND_NAME = "unilogin_guard";
    static final String OUTBOUND_NAME = "unilogin_out_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";
    static final String ENCODER_NAME = "encoder";
    static final String AUTH_CHANNEL = "unilogin:auth";
    private static final ThreadLocal<Integer> OWN_CHAT = ThreadLocal.withInitial(() -> 0);
    private static final Set<IPacket<?>> OWN_CHAT_PACKETS =
            Collections.newSetFromMap(new ConcurrentHashMap<IPacket<?>, Boolean>());
    private static final Set<IPacket<?>> META_BYPASS_PACKETS =
            Collections.newSetFromMap(new ConcurrentHashMap<IPacket<?>, Boolean>());
    private static final Map<UUID, Channel> CURRENT = new ConcurrentHashMap<>();

    private UniLoginChannelGuard() {
    }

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

    public static void markOwnChat(IPacket<?> packet) {
        if (packet != null) {
            OWN_CHAT_PACKETS.add(packet);
        }
    }

    private static boolean consumeOwnChat(IPacket<?> packet) {
        boolean marked = packet != null && OWN_CHAT_PACKETS.remove(packet);
        return marked || isOwnChat();
    }

    public static void markMetaBypass(IPacket<?> packet) {
        if (packet != null) {
            META_BYPASS_PACKETS.add(packet);
        }
    }

    private static boolean consumeMetaBypass(IPacket<?> packet) {
        return packet != null && META_BYPASS_PACKETS.remove(packet);
    }

    private static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    public static boolean install(ServerPlayerEntity player) {
        return player != null && player.connection != null && install(player, player.connection.netManager);
    }

    static boolean install(ServerPlayerEntity player, NetworkManager manager) {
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

    static java.util.List<IPacket<?>> bossPackets(UUID uuid, boolean locked) throws java.io.IOException {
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

    static boolean shouldDropOutbound(UUID uuid, IPacket<?> packet, boolean ownChat) {
        if (packet instanceof STitlePacket) {
            return false;
        }
        if (packet instanceof SChatPacket) {
            return !ownChat;
        }
        if (packet instanceof SPlayerListItemPacket) {
            try {
                for (SPlayerListItemPacket.AddPlayerData entry : ((SPlayerListItemPacket) packet).getEntries()) {
                    if (entry == null || entry.getProfile() == null || entry.getProfile().getId() == null
                            || !uuid.equals(entry.getProfile().getId())) {
                        return true;
                    }
                }
                return false;
            } catch (Throwable t) {
                return true;
            }
        }
        return packet instanceof STeamsPacket
                || packet instanceof SScoreboardObjectivePacket
                || packet instanceof SDisplayObjectivePacket
                || packet instanceof SUpdateScorePacket
                || packet instanceof SUpdateBossInfoPacket
                || packet instanceof SPlayerListHeaderFooterPacket
                || packet instanceof SCombatPacket;
    }

    static boolean shouldAllowInboundLocked(IPacket<?> packet) {
        if (packet == null) {
            return false;
        }
        if (packet instanceof CKeepAlivePacket || packet instanceof CChatMessagePacket
                || packet instanceof CPlayerPacket || packet instanceof CConfirmTeleportPacket
                || packet instanceof CClientSettingsPacket) {
            return true;
        }
        if (packet instanceof CCustomPayloadPacket) {
            try {
                ResourceLocation ch = payloadChannel(packet);
                return ch != null && AUTH_CHANNEL.equals(ch.toString());
            } catch (Throwable t) {
                return false;
            }
        }
        return false;
    }

    private static ResourceLocation payloadChannel(Object payload) {
        for (Class<?> c = payload.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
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
            if (!(msg instanceof IPacket)) {
                ctx.fireChannelRead(msg);
                return;
            }
            AuthManager rm = rm();
            if (rm == null || !isCurrent(uuid, ctx.channel())) {
                ReferenceCountUtil.release(msg);
                return;
            }
            if (msg instanceof CClientSettingsPacket) {
                try {
                    String lang = ((CClientSettingsPacket) msg).getLang();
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
                ctx.fireChannelRead(msg);
                return;
            }
            if (shouldAllowInboundLocked((IPacket<?>) msg)) {
                ctx.fireChannelRead(msg);
                return;
            }
            try {
                if (msg instanceof CPlayerDiggingPacket) {
                    BlockPos pos = ((CPlayerDiggingPacket) msg).getPosition();
                    scheduleBlockResync(uuid, pos);
                    scheduleInventoryResync(uuid);
                } else if (msg instanceof CPlayerTryUseItemOnBlockPacket) {
                    BlockRayTraceResult hit = ((CPlayerTryUseItemOnBlockPacket) msg).func_218794_c();
                    if (hit != null) {
                        BlockPos pos = hit.getPos();
                        Direction face = hit.getFace();
                        scheduleBlockResync(uuid, pos);
                        if (pos != null && face != null) {
                            scheduleBlockResync(uuid, pos.offset(face));
                        }
                    }
                    scheduleInventoryResync(uuid);
                } else if (msg instanceof CPlayerTryUseItemPacket || msg instanceof CUseEntityPacket
                        || msg instanceof CClickWindowPacket) {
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
            if (msg instanceof IPacket) {
                boolean own = consumeOwnChat((IPacket<?>) msg);
                boolean metaBypass = consumeMetaBypass((IPacket<?>) msg);
                if (isCurrent(uuid, ctx.channel()) && !metaBypass) {
                    if (msg instanceof SUpdateBossInfoPacket) {
                        try {
                            bars.remember((SUpdateBossInfoPacket) msg);
                        } catch (RuntimeException | java.io.IOException ex) {
                            LOG.warn("UniLogin could not record boss state: {}", ex.getClass().getSimpleName());
                        }
                    }
                    AuthManager auth = rm();
                    // Until the session is created the client is also untrusted. Deliberate
                    // clears and resyncs carry their own per-packet bypass, not a time window.
                    if ((auth == null || !auth.isAuthenticated(uuid))
                            && shouldDropOutbound(uuid, (IPacket<?>) msg, own)) {
                        ReferenceCountUtil.release(msg);
                        promise.trySuccess();
                        return;
                    }
                }
            }
            ctx.write(msg, promise);
        }
    }

    private static void scheduleBlockResync(final UUID uuid, final BlockPos pos) {
        if (uuid == null || pos == null) {
            return;
        }
        final MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        try {
            server.execute(() -> {
                try {
                    AuthManager rm = rm();
                    ServerPlayerEntity p = server.getPlayerList().getPlayerByUUID(uuid);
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
            server.execute(() -> {
                try {
                    AuthManager rm = rm();
                    ServerPlayerEntity p = server.getPlayerList().getPlayerByUUID(uuid);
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
