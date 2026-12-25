package io.github.codfish789.unilogin.neoforge;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Raw transport payload for {@code unilogin:auth} on Minecraft 26.4.1 NeoForge.
 * Body = exactly the frozen Protocol v1 wire: {@code [u8 messageType] || appFrame}.
 */
public record UniLoginPayload(byte[] data, boolean oversized) implements CustomPacketPayload {
    public static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("unilogin", "auth");
    public static final CustomPacketPayload.Type<UniLoginPayload> ID = new CustomPacketPayload.Type<>(CHANNEL);
    public static final StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload> CODEC =
            StreamCodec.ofMember(UniLoginPayload::write, UniLoginPayload::read);
    public static final int MAX_WIRE_BYTES = 4096;

    public UniLoginPayload(byte[] data) {
        this(data, false);
    }

    private static UniLoginPayload read(RegistryFriendlyByteBuf buf) {
        int n = buf.readableBytes();
        if (n > MAX_WIRE_BYTES) {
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
