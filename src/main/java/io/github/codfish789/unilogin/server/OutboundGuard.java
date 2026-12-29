package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.network.play.server.S3BPacketScoreboardObjective;
import net.minecraft.network.play.server.S3CPacketUpdateScore;
import net.minecraft.network.play.server.S3DPacketDisplayScoreboard;
import net.minecraft.network.play.server.S3EPacketTeams;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-connection Netty outbound privacy filter for locked (unauthenticated) players on 1.7.10
 * (C-07 remediation).
 *
 * <p>Uses instance-keyed bypass (matching 1.12.2-Forge) rather than ThreadLocal flags so packets
 * enqueued from the server main thread and written asynchronously on the Netty event loop are
 * handled deterministically without thread races. While locked, hides:</p>
 * <ul>
 *   <li>{@link S02PacketChat}: other players' chat, join/leave/death/system broadcasts (only
 *       UniLogin's own instance-bypassed chat messages pass);</li>
 *   <li>{@link S38PacketPlayerListItem}: other players' Tab entries (only self entry passes);</li>
 *   <li>{@link S3BPacketScoreboardObjective}, {@link S3CPacketUpdateScore},
 *       {@link S3DPacketDisplayScoreboard}, {@link S3EPacketTeams}: all scoreboard/team updates.</li>
 * </ul>
 */
final class OutboundGuard extends ChannelOutboundHandlerAdapter {

    static final String HANDLER_NAME = "unilogin_out_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";
    static final String ENCODER_NAME = "encoder";

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final Set<String> WARNED = Collections.newSetFromMap(
            new ConcurrentHashMap<String, Boolean>());

    /** Cached String field on S38PacketPlayerListItem (player name; MCP/SRG agnostic). */
    private static volatile Field playerListNameField;
    private static volatile boolean playerListNameFieldSearched;

    interface Sink {
        boolean isLocked(UUID uuid);

        String sessionPlayerName(UUID uuid);

        boolean consumeOutboundBypass(UUID uuid, Object packet);
    }

    private final UUID uuid;
    private final Sink sink;

    OutboundGuard(UUID uuid, Sink sink) {
        this.uuid = uuid;
        this.sink = sink;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof Packet) {
            try {
                if (sink != null) {
                    if (sink.consumeOutboundBypass(uuid, msg)) {
                        ctx.write(msg, promise);
                        return;
                    }
                    if (sink.isLocked(uuid)
                            && shouldDropLockedOutbound((Packet) msg, sink.sessionPlayerName(uuid))) {
                        ReferenceCountUtil.release(msg);
                        promise.setSuccess();
                        return;
                    }
                }
            } catch (Throwable t) {
                warnOnce(msg.getClass().getSimpleName(), t);
            }
        }
        ctx.write(msg, promise);
    }

    /** Pure locked-phase outbound policy (package-visible for unit tests). */
    static boolean shouldDropLockedOutbound(Packet pkt, String selfName) {
        if (pkt == null) {
            return false;
        }
        if (pkt instanceof S02PacketChat) {
            return true;
        }
        if (pkt instanceof S38PacketPlayerListItem) {
            String targetName = readPlayerListName((S38PacketPlayerListItem) pkt);
            return selfName == null || targetName == null || !selfName.equalsIgnoreCase(targetName);
        }
        if (pkt instanceof S3BPacketScoreboardObjective
                || pkt instanceof S3CPacketUpdateScore
                || pkt instanceof S3DPacketDisplayScoreboard
                || pkt instanceof S3EPacketTeams) {
            return true;
        }
        return false;
    }

    private static String readPlayerListName(S38PacketPlayerListItem pkt) {
        if (!playerListNameFieldSearched) {
            synchronized (OutboundGuard.class) {
                if (!playerListNameFieldSearched) {
                    for (Field f : S38PacketPlayerListItem.class.getDeclaredFields()) {
                        if (f.getType() == String.class) {
                            try {
                                f.setAccessible(true);
                                playerListNameField = f;
                                break;
                            } catch (Throwable ignored) {
                                // continue
                            }
                        }
                    }
                    playerListNameFieldSearched = true;
                }
            }
        }
        Field f = playerListNameField;
        if (f == null) {
            return null;
        }
        try {
            Object v = f.get(pkt);
            return v instanceof String ? (String) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void warnOnce(String cls, Throwable t) {
        if (WARNED.add(cls)) {
            LOG.warn("UniLogin: outbound privacy filter skipped {} ({}: {})", cls,
                    t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
        }
    }
}
