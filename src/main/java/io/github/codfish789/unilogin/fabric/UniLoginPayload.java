package io.github.codfish789.unilogin.fabric;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Raw transport payload for {@code unilogin:auth} on Minecraft 26.4.1 (Fabric Networking API v1,
 * Fabric API 0.170.x / networking module 6.x, using {@link CustomPacketPayload} +
 * {@link PayloadTypeRegistry} + {@link StreamCodec}).
 *
 * <p>The payload body is exactly the frozen Protocol v1 wire frame:
 * {@code [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields)}.
 * Fabric writes the payload body verbatim inside the vanilla custom-payload packet (the channel
 * identifier is the packet's channel, not part of the application bytes). Minecraft enforces a
 * custom payload size limit well above UniLogin's own 4096-byte cap; larger frames are consumed
 * without allocation and classified as oversized protocol violations instead of letting them
 * desync or exhaust memory.</p>
 */
public record UniLoginPayload(byte[] data, boolean oversized) implements CustomPacketPayload {
    public static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("unilogin", "auth");
    public static final CustomPacketPayload.Type<UniLoginPayload> ID = new CustomPacketPayload.Type<>(CHANNEL);
    public static final StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload> CODEC =
            StreamCodec.ofMember(UniLoginPayload::write, UniLoginPayload::read);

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
        PayloadTypeRegistry.serverboundPlay().register(ID, CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ID, CODEC);
    }

    private static UniLoginPayload read(RegistryFriendlyByteBuf buf) {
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

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeBytes(data);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
