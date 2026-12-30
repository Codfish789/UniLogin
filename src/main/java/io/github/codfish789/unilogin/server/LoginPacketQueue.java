package io.github.codfish789.unilogin.server;

import net.minecraft.network.INetworkManager;
import net.minecraft.network.TcpConnection;
import net.minecraft.network.packet.Packet;

import java.lang.reflect.Field;
import java.util.AbstractList;
import java.util.Iterator;
import java.util.List;

/**
 * In 1.6.4, vanilla sends the scoreboard and roster before FML's playerLoggedIn callback.
 * For just that gap, filter the TCP data queue under the same lock used by addToSendQueue.
 * The normal handler filter takes over when FML supplies the player. Neither chunk traffic
 * nor any other player's network manager is changed.
 */
final class LoginPacketQueue extends AbstractList<Packet> {
    private final List<Packet> original;
    private final String viewer;
    private final Object connection;
    private final Field queuedBytes;

    LoginPacketQueue(List<Packet> original, String viewer, Object connection, Field queuedBytes) {
        this.original = original;
        this.viewer = viewer;
        this.connection = connection;
        this.queuedBytes = queuedBytes;
    }

    private static Field field(String... names) throws NoSuchFieldException {
        for (String name : names) {
            try {
                Field f = TcpConnection.class.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // Try the next mapping namespace.
            }
        }
        throw new NoSuchFieldException(names[0]);
    }

    private static Field queue() throws NoSuchFieldException {
        return field("dataPackets", "field_74487_p", "q");
    }

    private static Object lock(INetworkManager manager) throws ReflectiveOperationException {
        return field("sendQueueLock", "field_74478_h", "h").get(manager);
    }

    @SuppressWarnings("unchecked")
    static void begin(INetworkManager manager, String viewer) throws ReflectiveOperationException {
        if (!(manager instanceof TcpConnection)) {
            return;
        }
        synchronized (lock(manager)) {
            Field packets = queue();
            List<Packet> original = (List<Packet>) packets.get(manager);
            if (!(original instanceof LoginPacketQueue)) {
                Field count = field("sendQueueByteLength", "field_74489_y", "z");
                count.getInt(manager); // Verify access before replacing anything.
                packets.set(manager, new LoginPacketQueue(original, viewer, manager, count));
            }
        }
    }

    static boolean installed(INetworkManager manager) throws ReflectiveOperationException {
        if (!(manager instanceof TcpConnection)) {
            return false;
        }
        synchronized (lock(manager)) {
            return queue().get(manager) instanceof LoginPacketQueue;
        }
    }

    static void finish(INetworkManager manager) throws ReflectiveOperationException {
        if (manager instanceof TcpConnection) {
            synchronized (lock(manager)) {
                Field packets = queue();
                Object current = packets.get(manager);
                if (current instanceof LoginPacketQueue) {
                    packets.set(manager, ((LoginPacketQueue) current).original);
                }
            }
        }
    }

    @Override
    public boolean add(Packet packet) {
        if (UniLoginRuntime.allowWhileLocked(viewer, packet)) {
            return original.add(packet);
        }
        // Vanilla charged the payload plus its one-byte packet ID immediately before add().
        // Nothing will be written for this entry, so undo exactly that charge under its lock.
        try {
            queuedBytes.setInt(connection, queuedBytes.getInt(connection) - packet.getPacketSize() - 1);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot update the login send queue", e);
        }
        return false;
    }

    @Override
    public Packet get(int index) {
        return original.get(index);
    }

    @Override
    public int size() {
        return original.size();
    }

    @Override
    public Packet remove(int index) {
        return original.remove(index);
    }

    @Override
    public Iterator<Packet> iterator() {
        return original.iterator();
    }
}
