package io.github.codfish789.unilogin.server;

import io.netty.channel.Channel;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Connection-bound registry of installed inbound guards (H-12).
 *
 * <p>Tracks the currently active Netty channel per player UUID instead of a plain
 * {@code Set<UUID>}. A same-UUID reconnect arrives on a new channel whose pipeline must
 * always receive a fresh {@link InboundGuard}, while a late disconnect on the previous
 * channel becomes inert and cannot detach the new session's guard.</p>
 */
final class GuardChannelRegistry {

    private final ConcurrentHashMap<UUID, Channel> channels = new ConcurrentHashMap<UUID, Channel>();

    boolean install(UUID uuid, Channel channel, InboundGuard.Sink sink) {
        if (uuid == null || channel == null || sink == null) {
            return false;
        }
        Channel previous = null;
        boolean mapped = false;
        try {
            if (!channel.isActive()) {
                return false;
            }
            previous = channels.put(uuid, channel);
            mapped = true;
            if (channel.pipeline().get(InboundGuard.HANDLER_NAME) == null) {
                channel.pipeline().addBefore(InboundGuard.PACKET_HANDLER_NAME, InboundGuard.HANDLER_NAME,
                        new InboundGuard(uuid, channel, sink));
            }
            return true;
        } catch (Throwable t) {
            if (mapped) {
                if (previous == null || previous == channel) {
                    channels.remove(uuid, channel);
                } else {
                    channels.put(uuid, previous);
                }
            }
            return false;
        }
    }

    boolean isCurrent(UUID uuid, Channel channel) {
        return uuid != null && channel != null && channels.get(uuid) == channel;
    }

    void onInactive(UUID uuid, Channel channel) {
        if (uuid != null && channel != null) {
            channels.remove(uuid, channel);
        }
    }

    boolean isInstalled(UUID uuid) {
        Channel ch = uuid == null ? null : channels.get(uuid);
        if (ch == null || !ch.isActive()) {
            return false;
        }
        try {
            return ch.pipeline().get(InboundGuard.HANDLER_NAME) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    Channel current(UUID uuid) {
        return uuid == null ? null : channels.get(uuid);
    }
}
