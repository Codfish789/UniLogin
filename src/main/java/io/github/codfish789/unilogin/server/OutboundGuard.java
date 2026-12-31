package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.UniLoginMod;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraftforge.fml.common.network.handshake.NetworkDispatcher;

/**
 * Per-connection Netty outbound (S2C) guard for 1.12.2 Forge, installed before the join
 * sequence sends any world/metadata packets.
 *
 * <p>Forge 1.12.2 has no global outbound packet event and no Mixin runtime; a Netty outbound
 * handler before {@code packet_handler} is the reliable version-native interception point.
 * While a player is locked (no session yet during the join window, EXEMPT excluded, or
 * UNAUTHENTICATED/AUTHENTICATING) the runtime filter:</p>
 * <ul>
 *   <li>drops other-player info: Team, Scoreboard objective/display/score, BossBar updates,
 *       Tab header/footer, combat/death event, tab-complete responses and all chat except
 *       UniLogin's own deliberately bypassed messages;</li>
 *   <li>rewrites PlayerList (player_info) packets to the locked player's own entry only;</li>
 *   <li>lets world packets (lockdown shows the map), title/subtitle/actionbar, keep-alive,
 *       JoinGame/Respawn and custom payloads through.</li>
 * </ul>
 * UniLogin's deliberate clears/resyncs are sent through {@code sendBypassPacket}, which marks
 * the exact packet instance in the session bypass map; the handler consumes the mark once.
 */
final class OutboundGuard extends ChannelOutboundHandlerAdapter {

    static final String NAME = "unilogin_outbound";
    private static final String GUARD_NAME = "unilogin_guard";

    OutboundGuard() {
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof Packet) {
            try {
                UniLoginRuntime rt = UniLoginRuntime.get();
                if (rt != null) {
                    EntityPlayerMP player = resolvePlayer(ctx);
                    if (player != null) {
                        Object filtered = rt.filterOutbound(player, (Packet<?>) msg);
                        if (filtered == null) {
                            ReferenceCountUtil.release(msg);
                            promise.setSuccess();
                            return;
                        }
                        if (filtered != msg) {
                            msg = filtered;
                        }
                    }
                }
            } catch (Throwable t) {
                // Never break the connection because of a filter bug: keep the packet.
                UniLoginMod.LOGGER.warn("UniLogin outbound filter error ({})", t.toString());
            }
        }
        ctx.write(msg, promise);
    }

    /**
     * Resolves the player for this channel. Called on the Netty event loop; both lookups are
     * plain field reads from handlers on the same pipeline. During the early join window the
     * vanilla {@code NetHandlerPlayServer} constructor has already called
     * {@code manager.setNetHandler(this)} and assigned its public {@code player} field.
     */
    private static EntityPlayerMP resolvePlayer(ChannelHandlerContext ctx) {
        try {
            ChannelHandler ph = ctx.pipeline().get("packet_handler");
            if (ph instanceof NetHandlerPlayServer) {
                EntityPlayerMP p = ((NetHandlerPlayServer) ph).player;
                if (p != null) {
                    return p;
                }
            }
        } catch (Throwable ignored) {
            // fall through to the FML dispatcher lookup
        }
        try {
            ChannelHandler fh = ctx.pipeline().get("fml:packet_handler");
            if (fh instanceof NetworkDispatcher) {
                INetHandler nh = ((NetworkDispatcher) fh).getNetHandler();
                if (nh instanceof NetHandlerPlayServer) {
                    EntityPlayerMP p = ((NetHandlerPlayServer) nh).player;
                    if (p != null) {
                        return p;
                    }
                }
            }
        } catch (Throwable ignored) {
            // no player resolvable yet
        }
        return null;
    }

    /** Installs the outbound guard on the given NetworkManager channel (idempotent). */
    static boolean install(NetworkManager manager) {
        if (manager == null) {
            return false;
        }
        try {
            Channel ch = manager.channel();
            return install(ch);
        } catch (Throwable t) {
            UniLoginMod.LOGGER.debug("UniLogin outbound guard unavailable ({})", t.getClass().getSimpleName());
            return false;
        }
    }

    static boolean install(EntityPlayerMP player) {
        if (player == null || player.connection == null) {
            return false;
        }
        return install(player.connection.netManager);
    }

    private static boolean install(Channel ch) {
        if (ch == null || !ch.isActive()) {
            return false;
        }
        if (ch.pipeline().get(NAME) != null) {
            return true;
        }
        if (ch.pipeline().get("packet_handler") != null) {
            ch.pipeline().addBefore("packet_handler", NAME, new OutboundGuard());
        } else {
            ch.pipeline().addLast(NAME, new OutboundGuard());
        }
        return ch.pipeline().get(NAME) != null;
    }

    static String guardName() {
        return GUARD_NAME;
    }
}
