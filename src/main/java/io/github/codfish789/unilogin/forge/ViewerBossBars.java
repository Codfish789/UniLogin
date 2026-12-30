package io.github.codfish789.unilogin.forge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.netty.buffer.Unpooled;
import net.minecraft.network.IPacket;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket.Operation;

/** Only bars addressed to this connection may be replayed after authentication. */
final class ViewerBossBars {
    // Vanilla only exposes the packet getters on the physical client. Keep the last ADD and
    // one update per operation for each bar actually addressed to this connection.
    private final Map<UUID, EnumMap<Operation, SUpdateBossInfoPacket>> bars = new LinkedHashMap<>();

    synchronized void remember(SUpdateBossInfoPacket packet) throws IOException {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            packet.writePacketData(buffer);
            UUID id = buffer.readUniqueId();
            Operation op = buffer.readEnumValue(Operation.class);
            if (op == Operation.REMOVE) {
                bars.remove(id);
            } else if (op == Operation.ADD) {
                EnumMap<Operation, SUpdateBossInfoPacket> current = new EnumMap<>(Operation.class);
                current.put(op, packet);
                bars.put(id, current);
            } else if (bars.containsKey(id)) {
                bars.get(id).put(op, packet);
            }
        } finally {
            buffer.release();
        }
    }

    synchronized List<IPacket<?>> bossPackets(boolean locked) throws IOException {
        List<IPacket<?>> result = new ArrayList<>();
        for (Map.Entry<UUID, EnumMap<Operation, SUpdateBossInfoPacket>> entry : bars.entrySet()) {
            if (!locked) {
                result.addAll(entry.getValue().values());
                continue;
            }
            PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
            try {
                buffer.writeUniqueId(entry.getKey());
                buffer.writeEnumValue(Operation.REMOVE);
                SUpdateBossInfoPacket remove = new SUpdateBossInfoPacket();
                remove.readPacketData(buffer);
                result.add(remove);
            } finally {
                buffer.release();
            }
        }
        return result;
    }
}
