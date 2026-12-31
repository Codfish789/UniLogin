package io.github.codfish789.unilogin.fabric;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Raw transport payload for {@code unilogin:auth} on Minecraft 1.21.1 (Fabric Networking API v1).
 *
 * <p>The payload body is exactly the frozen Protocol v1 wire frame:
 * {@code [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)}.
 * Fabric/vanilla add no bytes to the payload body; the channel identifier is the vanilla
 * CustomPayload packet id and is not part of the application bytes. This is byte-identical to
 * the SimpleChannel / CustomPacketPayload framing used by the 1.21.1 Forge and NeoForge builds.
 * 1.21.1 vanilla enforces a 1 MiB CustomPayload limit; UniLogin keeps its own 4096-byte cap and
 * classifies larger frames as oversized protocol violations instead of letting them desync.</p>
 */
public record UniLoginPayload(byte[] data, boolean oversized) implements CustomPayload {
    public static final CustomPayload.Id<UniLoginPayload> ID =
            new CustomPayload.Id<>(Identifier.of("unilogin", "auth"));

    /** Maximum inbound wire frame accepted for processing (Protocol v1 MAX_WIRE_ABS). */
    public static final int MAX_WIRE_BYTES = 4096;

    public static final PacketCodec<RegistryByteBuf, UniLoginPayload> CODEC =
            PacketCodec.of(UniLoginPayload::write, UniLoginPayload::read);

    public UniLoginPayload(byte[] data) {
        this(data, false);
    }

    private static void write(UniLoginPayload payload, RegistryByteBuf buf) {
        buf.writeBytes(payload.data);
    }

    private static UniLoginPayload read(RegistryByteBuf buf) {
        int n = buf.readableBytes();
        if (n > MAX_WIRE_BYTES) {
            // Consume without allocating unbounded memory; server handler records the violation.
            buf.skipBytes(n);
            return new UniLoginPayload(new byte[0], true);
        }
        byte[] data = new byte[n];
        buf.readBytes(data);
        return new UniLoginPayload(data, false);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
