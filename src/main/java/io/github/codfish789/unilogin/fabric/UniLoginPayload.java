package io.github.codfish789.unilogin.fabric;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Raw transport payload for {@code unilogin:auth} on Minecraft 1.21.11 (Fabric Networking API v1,
 * Fabric API 0.141.x / networking module 5.x, which uses {@link CustomPayload} +
 * {@link PayloadTypeRegistry} + {@link PacketCodec}).
 *
 * <p>The payload body is exactly the frozen Protocol v1 wire frame:
 * {@code [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)}.
 * Fabric writes the payload body verbatim inside the vanilla custom-payload packet (the channel
 * identifier is the packet's channel, not part of the application bytes). This is byte-identical
 * to the payload framing used by the other 1.21.x UniLogin builds, and to the 1.20.1 Fabric
 * raw-channel layout. Minecraft enforces a custom payload size limit well above UniLogin's own
 * 4096-byte cap; larger frames are consumed without allocation and classified as oversized
 * protocol violations instead of letting them desync or exhaust memory.</p>
 */
public record UniLoginPayload(byte[] data, boolean oversized) implements CustomPayload {
    public static final Identifier CHANNEL = Identifier.of("unilogin", "auth");
    public static final CustomPayload.Id<UniLoginPayload> ID = new CustomPayload.Id<>(CHANNEL);
    public static final PacketCodec<RegistryByteBuf, UniLoginPayload> CODEC =
            PacketCodec.of(UniLoginPayload::write, UniLoginPayload::read);

    /** Maximum inbound wire frame accepted for processing (Protocol v1 MAX_WIRE_ABS). */
    public static final int MAX_WIRE_BYTES = 4096;

    public UniLoginPayload(byte[] data) {
        this(data, false);
    }

    /**
     * Registers the payload type on BOTH directions of the play channel. Fabric API requires the
     * type to be known before any receiver is registered / any payload is sent; the common
     * initializer runs on dedicated servers and on clients (including integrated servers).
     */
    public static void registerPayloadTypes() {
        PayloadTypeRegistry.playC2S().register(ID, CODEC);
        PayloadTypeRegistry.playS2C().register(ID, CODEC);
    }

    private static UniLoginPayload read(RegistryByteBuf buf) {
        int n = buf.readableBytes();
        if (n > MAX_WIRE_BYTES) {
            // Consume without allocating unbounded memory; the handler records the violation.
            buf.skipBytes(n);
            return new UniLoginPayload(new byte[0], true);
        }
        byte[] data = new byte[n];
        buf.readBytes(data);
        return new UniLoginPayload(data, false);
    }

    private void write(RegistryByteBuf buf) {
        buf.writeBytes(data);
    }

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
