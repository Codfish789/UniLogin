package io.github.codfish789.unilogin.server;

import io.netty.channel.Channel;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Connection-bound registry of installed inbound guards (retrofit 2026-12-25, task-92 P0).
 *
 * <p>The old implementation kept a {@code Set<UUID> guardInstalled} and
 * {@code installInboundGuard} returned early when the UUID was already present. Both the
 * membership and the installation decision survived a disconnect: a same-UUID reconnect
 * arrives on a <b>new Netty channel</b> whose pipeline has no {@code unilogin_guard}, yet
 * the UUID was still in the set, so the second session silently ran with no packet guard
 * (C07/C08/C02/C01/C0E/C15 unhandled, no S23 resync, locale C15 never reaching the
 * runtime). That is a P0 security regression.</p>
 *
 * <p>Rules enforced here:</p>
 * <ul>
 *   <li>{@link #install} always inspects the <b>current channel's pipeline</b> and adds the
 *       guard when absent. It never skips based on a UUID flag.</li>
 *   <li>Only one channel is "current" per UUID. Installing a new channel replaces the
 *       mapping; the previous channel's {@link InboundGuard} becomes inert through
 *       {@link #isCurrent}. {@link #onInactive} removes the mapping only when it still
 *       points at the closing channel, so a late close of the old connection can never
 *       detach the new session's guard.</li>
 *   <li>{@link #isInstalled} checks the mapped channel is active and actually has the guard
 *       handler in its pipeline (used by the Forge-event fallback to decide whether it must
 *       act).</li>
 * </ul>
 */
final class GuardChannelRegistry {

    private final ConcurrentHashMap<UUID, Channel> channels = new ConcurrentHashMap<UUID, Channel>();

    /**
     * Install/verify the guard on the given connection's pipeline. Returns false on any
     * failure so the caller can fail closed (kick instead of a partially protected session).
     */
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
            // Publish this channel first so packets arriving right after addBefore see it as
            // current; roll back to the previous mapping if the pipeline rejects the handler.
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

    /** Conditional removal: a closing old connection never detaches the new session's channel. */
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
