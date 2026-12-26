package io.github.codfish789.unilogin.forge;

import java.util.UUID;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import io.netty.buffer.Unpooled;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.EventNetworkChannel;
import net.minecraftforge.network.PacketDistributor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single {@code unilogin:auth} custom-payload channel for Forge 1.21.1.
 *
 * <p>Forge 52 replaced the legacy {@code SimpleChannel} with a {@code CustomPacketPayload}-based
 * API. Registering an {@link EventNetworkChannel} named {@code unilogin:auth} makes the vanilla
 * {@code ClientboundCustomPayloadPacket}/{@code ServerboundCustomPayloadPacket} payload type id
 * exactly {@code unilogin:auth}; the payload body is raw bytes chosen by this class. We write the
 * unified Protocol 1 wire envelope:</p>
 *
 * <pre>body = [messageType u8] || appFrame("ULGN" | protocolVersion u16be=1 | messageType u8 | fields)</pre>
 *
 * <p>That is byte-for-byte identical to the Fabric 1.21.1 payload body and to the 1.20.1
 * SimpleChannel wire (whose per-message discriminator was written in front of the same appFrame).
 * No per-message Forge payload {@code Type}s, length prefixes or wrapper bytes are added. The
 * channel is {@code optional()} so vanilla/Fabric peers that do not advertise Forge channels are
 * accepted (no-client chat-auth path and cross-loader interop).</p>
 */
public final class Network {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final ResourceLocation CHANNEL_ID =
            ResourceLocation.fromNamespaceAndPath(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH);
    private static EventNetworkChannel CHANNEL;

    private Network() {
    }

    public static synchronized void register() {
        if (CHANNEL != null) {
            return;
        }
        // 2026-12-26 P0: networkProtocolVersion MUST be set BEFORE optional().
        // optional() == optionalServer()+optionalClient(), and those build + cache the accepted
        // version test from the CURRENT networkProtocolVersion (default 0): exact(0) | ACCEPT_VANILLA |
        // ACCEPT_MISSING. Calling networkProtocolVersion(1) afterwards only changes the advertised
        // version, leaving accepted=0 -> a real Forge client/server advertising 1 rejects the other's
        // "1" and disconnects during Configuration with "mismatched mod channel list". Raw/minimal
        // clients never do Forge channel negotiation, so raw E2E could not see it.
        CHANNEL = ChannelBuilder.named(CHANNEL_ID)
                .networkProtocolVersion(Protocol.VERSION)
                .optional()
                .eventNetworkChannel();
        CHANNEL.addListener((CustomPayloadEvent event) -> onPayload(event));
    }

    public static boolean isRegistered() {
        return CHANNEL != null;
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
            if (len < 1 || len > Protocol.HARD_MAX_FRAME + 1) {
                ctx.setPacketHandled(true);
                return;
            }
            final int discriminator = data.readUnsignedByte();
            final byte[] appFrame = new byte[len - 1];
            data.readBytes(appFrame);
            if (ctx.isServerSide()) {
                final ServerPlayer sender = ctx.getSender();
                if (sender == null) {
                    ctx.setPacketHandled(true);
                    return;
                }
                final UUID playerId = sender.getUUID();
                ctx.enqueueWork(() -> {
                    AuthManager rm = UniLoginMod.runtime();
                    if (rm != null) {
                        rm.handleClientFrame(playerId, discriminator, appFrame);
                    }
                });
            } else {
                ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> ClientHooks.onServerFrame(discriminator, appFrame)));
            }
            ctx.setPacketHandled(true);
        } catch (Throwable t) {
            // Malformed or hostile payload: drop it; never propagate into the network pipeline.
            LOG.debug("UniLogin ignored malformed payload: {}", t.getClass().getSimpleName());
            try {
                ctx.setPacketHandled(true);
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    /**
     * Sends an S2C frame. Must be called on the server thread with an online player.
     * S2C body = {@code [messageType u8] || appFrame}.
     */
    public static void sendToPlayer(ServerPlayer player, int type, byte[] appFrame) {
        if (player == null || appFrame == null || appFrame.length > Protocol.HARD_MAX_FRAME
                || type < 0 || type > 0xFF || CHANNEL == null) {
            return;
        }
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(appFrame.length + 1));
            buf.writeByte(type);
            buf.writeBytes(appFrame);
            CHANNEL.send(buf, PacketDistributor.PLAYER.with(player));
        } catch (Throwable t) {
            // Connection closing or player gone: nothing else to do; never crash the server tick.
            LOG.debug("UniLogin S2C send failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * Sends a C2S frame from the physical client. C2S body = {@code [messageType u8] || appFrame}.
     * Called from {@code ClientState} on the client main thread.
     */
    public static void sendToServer(int type, byte[] appFrame) {
        if (appFrame == null || appFrame.length > Protocol.HARD_MAX_FRAME
                || type < 0 || type > 0xFF || CHANNEL == null) {
            return;
        }
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(appFrame.length + 1));
            buf.writeByte(type);
            buf.writeBytes(appFrame);
            CHANNEL.send(buf, PacketDistributor.SERVER.noArg());
        } catch (Throwable t) {
            LOG.debug("UniLogin C2S send failed: {}", t.getClass().getSimpleName());
        }
    }
}
