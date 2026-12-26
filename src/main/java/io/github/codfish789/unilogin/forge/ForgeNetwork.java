package io.github.codfish789.unilogin.forge;

import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import io.github.codfish789.unilogin.forge.client.UniLoginForgeClient;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.EventNetworkChannel;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single {@code unilogin:auth} custom-payload channel for Forge 26.4.1.
 *
 * <p>Uses Forge's {@link EventNetworkChannel} (the same API family as 1.21.1-Forge 52) so the
 * payload body is our raw Protocol v1 wire frame {@code [u8 messageType] || appFrame("ULGN" |
 * u16 0x0001 | type | fields)} — byte-identical to the 26.4.1-Fabric payload body. Forge writes
 * no per-message discriminator, no length prefix and no wrapper beyond the vanilla custom-payload
 * packet itself. The channel is optional so vanilla/Fabric peers that do not advertise Forge
 * channels are accepted (no-client chat-auth path + cross-loader interop).</p>
 */
public final class ForgeNetwork {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final Identifier CHANNEL_ID =
            Identifier.fromNamespaceAndPath("unilogin", "auth");
    private static final int MAX_WIRE_BYTES = ProtocolConstants.MAX_WIRE_ABS;
    private static EventNetworkChannel CHANNEL;

    private ForgeNetwork() {
    }

    public static synchronized void register() {
        if (CHANNEL != null) {
            return;
        }
        // task-169: networkProtocolVersion MUST be set BEFORE optional(). Forge 50+ optional()
        // caches acceptedVersions using the current protocol version (0 by default); calling
        // optional() first makes both peers reject each other with mismatched mod channel list at
        // Configuration. Advertise version 1 first, then mark the channel optional.
        CHANNEL = ChannelBuilder.named(CHANNEL_ID)
                .networkProtocolVersion(1)
                .optional()
                .eventNetworkChannel();
        CHANNEL.addListener(ForgeNetwork::onPayload);
    }

    private static void onPayload(CustomPayloadEvent event) {
        if (event == null || event.getPayload() == null) {
            return;
        }
        final CustomPayloadEvent.Context ctx = event.getSource();
        if (ctx == null) {
            return;
        }
        try {
            FriendlyByteBuf data = event.getPayload();
            final int len = data.readableBytes();
            boolean oversized = len > MAX_WIRE_BYTES;
            byte[] wire = new byte[oversized ? 0 : len];
            if (!oversized && len > 0) {
                data.readBytes(wire);
            }
            ctx.setPacketHandled(true);
            if (ctx.isServerSide()) {
                final ServerPlayer sender = ctx.getSender();
                if (sender == null) {
                    return;
                }
                final java.util.UUID playerId = sender.getUUID();
                ctx.enqueueWork(() -> {
                    UniLoginServer cur = UniLoginServer.peek();
                    if (cur != null) {
                        cur.handleInbound(playerId, wire, oversized);
                    }
                });
            } else {
                // Client-only by construction (ctx.isServerSide()==false): load the client
                // dispatcher lazily so a dedicated server never touches client classes.
                ctx.enqueueWork(() -> {
                    try {
                        Class.forName("io.github.codfish789.unilogin.forge.client.UniLoginForgeClient")
                                .getMethod("handleWire", byte[].class).invoke(null, (Object) wire);
                    } catch (Throwable ignored) {
                        // client class absent (dedicated side) or client shutting down
                    }
                });
            }
        } catch (Throwable t) {
            // Malformed/hostile payload: drop, never propagate into the network pipeline.
            LOG.debug("UniLogin ignored malformed payload: {}", t.getClass().getSimpleName());
            try {
                ctx.setPacketHandled(true);
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    /** Sends an S2C frame. Must be called on the server thread with an online player. */
    public static void sendToPlayer(ServerPlayer player, byte[] wire) {
        if (player == null || wire == null || wire.length > MAX_WIRE_BYTES || CHANNEL == null) {
            return;
        }
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(wire.length, wire.length));
            buf.writeBytes(wire);
            CHANNEL.send(buf, PacketDistributor.PLAYER.with(player));
        } catch (Throwable t) {
            // Connection closing or player gone: never crash the server tick.
            LOG.debug("UniLogin S2C send failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Sends a C2S frame from the physical client. */
    public static void sendToServer(byte[] wire) {
        if (wire == null || wire.length > MAX_WIRE_BYTES || CHANNEL == null) {
            return;
        }
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(wire.length, wire.length));
            buf.writeBytes(wire);
            CHANNEL.send(buf, PacketDistributor.SERVER.noArg());
        } catch (Throwable t) {
            LOG.debug("UniLogin C2S send failed: {}", t.getClass().getSimpleName());
        }
    }
}
