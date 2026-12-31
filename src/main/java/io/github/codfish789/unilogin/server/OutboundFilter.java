package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.util.Log;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetworkManager;
import net.minecraft.network.NetServerHandler;
import net.minecraft.network.packet.NetHandler;
import net.minecraft.network.packet.Packet;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.SocketAddress;

/**
 * 1.6.4 outbound packet filter for locked (unauthenticated) players.
 *
 * <p>1.6.4 has no Netty pipeline/event where a packet can be inspected. All in-play
 * server-to-client traffic sent by {@code NetServerHandler.sendPacketToPlayer(Packet)}
 * (and by {@code ServerConfigurationManager} / Forge through it) ends in
 * {@code this.netManager.addToSendQueue(packet)}. We replace the handler's
 * {@code netManager} field with a delegating wrapper so locked players get a whitelist
 * filter: other players' chat, join/leave/death broadcasts, other Tab (player_info)
 * entries, scoreboard/objective/team packets are dropped. World/chunk/keep-alive/auth
 * custom payload traffic still flows (lockdown keeps the map visible).
 *
 * <p>Own UniLogin replies/reminders and the active meta clear/restore packets are sent
 * inside a thread-local bypass so they always reach the client. {@code /logout} actively
 * sends clear packets (empty display slots, score/objective/team removals and
 * player_info offline entries for others); re-login sends the full snapshot again.
 *
 * <p>Only the current connection's field is changed; server-side scoreboard/team state is
 * never modified.</p>
 */
public final class OutboundFilter {

    private static final ThreadLocal<Integer> BYPASS = new ThreadLocal<Integer>();
    private static final Log LOG = Log.getLogger("UniLogin");

    private OutboundFilter() {
    }

    /** Runs the task with the locked-player outbound filter bypassed on this thread. */
    public static void runBypassed(Runnable task) {
        Integer prev = BYPASS.get();
        BYPASS.set(Integer.valueOf(1));
        try {
            task.run();
        } finally {
            if (prev == null) {
                BYPASS.remove();
            } else {
                BYPASS.set(prev);
            }
        }
    }

    public static boolean bypassed() {
        return BYPASS.get() != null;
    }

    /**
     * Wraps the NetServerHandler's network manager once per connection. Safe to call
     * repeatedly (returns the already-installed wrapper).
     */
    public static boolean install(final UniLoginRuntime runtime, EntityPlayerMP p) {
        if (p == null || p.playerNetServerHandler == null) {
            return false;
        }
        try {
            NetServerHandler handler = p.playerNetServerHandler;
            Field target = null;
            // netManager is declared on NetServerHandler (the superclass of the guard);
            // walk the hierarchy so both the vanilla handler and GuardedNetServerHandler work.
            for (Class<?> c = handler.getClass(); c != null && target == null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers())
                            && INetworkManager.class.isAssignableFrom(f.getType())) {
                        target = f;
                        break;
                    }
                }
            }
            if (target == null) {
                return false;
            }
            target.setAccessible(true);
            Object cur = target.get(handler);
            if (cur instanceof FilteringNetworkManager) {
                return true;
            }
            if (!(cur instanceof INetworkManager)) {
                return false;
            }
            target.set(handler, new FilteringNetworkManager((INetworkManager) cur, runtime,
                    p.getCommandSenderName().toLowerCase(java.util.Locale.ROOT)));
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: could not install outbound filter ({})",
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /** Sends one packet bypassing the locked filter (own meta clear/restore packets). */
    public static void sendBypassed(EntityPlayerMP p, final Packet packet) {
        if (p == null || p.playerNetServerHandler == null || packet == null) {
            return;
        }
        runBypassed(new Runnable() {
            @Override
            public void run() {
                p.playerNetServerHandler.sendPacketToPlayer(packet);
            }
        });
    }

    /** Sends a packet from a locked session only when explicitly bypassed. */
    public static void sendRaw(EntityPlayerMP p, Packet packet) {
        sendBypassed(p, packet);
    }

    static final class FilteringNetworkManager implements INetworkManager {
        private final INetworkManager delegate;
        private final UniLoginRuntime runtime;
        private final String nameLower;

        FilteringNetworkManager(INetworkManager delegate, UniLoginRuntime runtime, String nameLower) {
            this.delegate = delegate;
            this.runtime = runtime;
            this.nameLower = nameLower;
        }

        @Override
        public void setNetHandler(NetHandler handler) {
            delegate.setNetHandler(handler);
        }

        @Override
        public void addToSendQueue(Packet packet) {
            if (packet == null) {
                return;
            }
            if (!bypassed() && !runtime.allowOutboundLocked(nameLower, packet)) {
                return;
            }
            delegate.addToSendQueue(packet);
        }

        @Override
        public void wakeThreads() {
            delegate.wakeThreads();
        }

        @Override
        public void processReadPackets() {
            delegate.processReadPackets();
        }

        @Override
        public SocketAddress getSocketAddress() {
            return delegate.getSocketAddress();
        }

        @Override
        public void serverShutdown() {
            delegate.serverShutdown();
        }

        @Override
        public int packetSize() {
            return delegate.packetSize();
        }

        @Override
        public void networkShutdown(String reason, Object... args) {
            delegate.networkShutdown(reason, args);
        }
    }
}
