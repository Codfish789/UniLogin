package io.github.codfish789.unilogin.fabric;

import net.fabricmc.fabric.api.networking.v1.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketType;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Raw transport payload for {@code unilogin:auth} on Minecraft 1.20.4 (Fabric Networking API v1,
 * Fabric API 0.97.x / networking module 3.x, which uses {@link FabricPacket}/{@link PacketType}).
 *
 * <p>The payload body is exactly the frozen Protocol v1 wire frame:
 * {@code [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)}.
 * Fabric writes the payload body verbatim inside the vanilla custom-payload packet (the channel
 * identifier is the packet's channel, not part of the application bytes). This is byte-identical
 * to the SimpleChannel/CustomPacketPayload framing used by the 1.20.4 Forge and NeoForge builds,
 * and to the 1.20.1 Fabric raw-channel layout. Minecraft 1.20.4 enforces a 1 MiB custom payload
 * limit; UniLogin keeps its own 4096-byte cap and classifies larger frames as oversized protocol
 * violations instead of letting them desync.</p>
 */
public record UniLoginPayload(byte[] data, boolean oversized) implements FabricPacket {
    public static final Identifier CHANNEL = Identifier.of("unilogin", "auth");
    public static final PacketType<UniLoginPayload> TYPE = PacketType.create(CHANNEL, UniLoginPayload::read);

    /** Maximum inbound wire frame accepted for processing (Protocol v1 MAX_WIRE_ABS). */
    public static final int MAX_WIRE_BYTES = 4096;

    public UniLoginPayload(byte[] data) {
        this(data, false);
    }

    private static UniLoginPayload read(PacketByteBuf buf) {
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
    public void write(PacketByteBuf buf) {
        buf.writeBytes(data);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }
}
