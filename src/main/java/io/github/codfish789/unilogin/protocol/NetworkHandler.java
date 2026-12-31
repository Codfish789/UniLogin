package io.github.codfish789.unilogin.protocol;

import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * NeoForge 20.6 (1.20.6) transport: one optional, play-phase, bidirectional payload type
 * {@code unilogin:auth}. The vanilla custom-payload envelope writes the channel id
 * ({@code unilogin:auth}) followed by the codec bytes; this codec writes the Protocol 1 wire
 * bytes directly ({@code [messageType u8] || appFrame("ULGN"|0x0001|type|fields)}) and nothing
 * else, so the payload body after the channel id is byte-identical to the Fabric and Forge
 * 1.21.1 implementations (and to the 1.20.1 three-loader wire, same channel and layout).
 */
public final class NetworkHandler {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final ResourceLocation CHANNEL_NAME = new ResourceLocation(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH);
    public static final String CHANNEL_VERSION = "1";
    public static final int HARD_FRAME_LIMIT = Protocol.HARD_MAX_APPFRAME_BYTES;

    /** Single payload type: channel {@code unilogin:auth}; body = raw Protocol 1 wire. */
    public static final CustomPacketPayload.Type<UniLoginPayload> PAYLOAD_TYPE = new CustomPacketPayload.Type<>(CHANNEL_NAME);

    private static volatile ClientFrameSink clientSink;
    private static volatile ClientSendSink clientSender;

    private NetworkHandler() {
    }

    /** Client-side receiver hook; set only by the client bootstrap. */
    public interface ClientFrameSink {
        void accept(int messageType, byte[] appFrame, boolean oversized);
    }

    /** Client-side raw fallback sender; set only by the client bootstrap. */
    public interface ClientSendSink {
        void sendRaw(int messageType, byte[] appFrame);
    }

    public static void setClientSink(ClientFrameSink sink) {
        clientSink = sink;
    }

    public static void setClientSender(ClientSendSink sink) {
        clientSender = sink;
    }

    /**
     * Mod-bus listener for {@link RegisterPayloadHandlersEvent}: registers the single optional
     * payload type once. Optional registration so vanilla / other-loader clients can still join
     * (they simply never send a ClientHello and the server falls back to chat commands).
     */
    public static synchronized void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(CHANNEL_VERSION).optional();
        registrar.playBidirectional(PAYLOAD_TYPE, UniLoginPayload.STREAM_CODEC, NetworkHandler::handle);
        LOG.info("UniLogin: payload {} registered (optional, play, bidirectional, version {}, raw wire body)", CHANNEL_NAME, CHANNEL_VERSION);
    }

    /** 1.20.6: the new payload API has no per-player "not connected yet" state; nothing is queued. */
    public static void flushPending(net.minecraft.server.MinecraftServer server) {
    }

    /** 1.20.6: nothing queued in the new payload API. */
    public static void clearPending(java.util.UUID playerId) {
    }

    /** Sends an appFrame (no discriminator) to a player; wire = [messageType] || appFrame. */
    public static void sendToPlayer(ServerPlayer player, int messageType, byte[] appFrame) {
        if (player == null || appFrame == null) {
            return;
        }
        UniLoginPayload payload = new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false);
        try {
            PacketDistributor.sendToPlayer(player, payload);
        } catch (Throwable t) {
            if (t instanceof UnsupportedOperationException) {
                // NeoForge 20.6 (new payload API) refuses ANY modded payload sent to a client that
                // did not negotiate the channel during configuration: both PacketDistributor and a
                // direct ClientboundCustomPayloadPacket throw "Payload {} may not be sent to the
                // client!" (verified in E2E diagnostics). Raw/vanilla/other-loader clients therefore
                // run the vanilla chat-command + title/actionbar path only; Challenge/ClientHello/
                // AuthSubmit/GUI need a real NeoForge client (same platform constraint as the
                // 1.21.1-NeoForge branch). This is not an error: no-client sessions are fully
                // protected and usable through commands.
                LOG.debug("UniLogin: client {} has no negotiated {} channel; using vanilla chat-command path", player.getGameProfile().getName(), CHANNEL_NAME);
                return;
            }
            LOG.warn("UniLogin: payload send failed ({}); falling back to direct ClientboundCustomPayloadPacket", t.getClass().getSimpleName());
            try {
                player.connection.send(new ClientboundCustomPayloadPacket(payload));
            } catch (Throwable t2) {
                LOG.error("UniLogin: direct ClientboundCustomPayloadPacket fallback failed ({})", t2.getClass().getSimpleName());
            }
        }
    }

    /** Client -> server send; raw fallback via the client-only sink on failure. */
    public static void sendToServer(int messageType, byte[] appFrame) {
        if (appFrame == null) {
            return;
        }
        try {
            PacketDistributor.sendToServer(new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false));
        } catch (Throwable t) {
            ClientSendSink sink = clientSender;
            if (sink != null) {
                sink.sendRaw(messageType, appFrame);
            } else {
                LOG.error("UniLogin: sendToServer failed ({})", t.getClass().getSimpleName());
            }
        }
    }

    /** Client-only helper for the raw fallback (invoked only from client code). */
    public static void sendRawToServer(int messageType, byte[] appFrame) {
        net.minecraft.client.Minecraft.getInstance().getConnection()
                .send(new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false));
    }

    private static void handle(UniLoginPayload payload, IPayloadContext ctx) {
        try {
            // The registrar's default HandlerThread.MAIN wraps this handler so it runs on the
            // server/client main thread already (no extra enqueueWork needed).
            if (ctx.flow() == PacketFlow.SERVERBOUND) {
                if (ctx.player() instanceof ServerPlayer sender) {
                    UniLoginRuntime.onClientFrame(sender, payload.messageType(), payload.appFrame(), payload.oversized());
                }
            } else {
                ClientFrameSink sink = clientSink;
                if (sink != null) {
                    sink.accept(payload.messageType(), payload.appFrame(), payload.oversized());
                }
            }
        } catch (Throwable t) {
            LOG.error("UniLogin: payload dispatch error ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * The one and only UniLogin payload. {@link #wire} is the complete on-wire body after the
     * channel id: byte 0 is the Protocol 1 discriminator (= messageType), bytes 1.. are the
     * appFrame. No length prefix and no extra wrapper are written by this codec.
     */
    public record UniLoginPayload(int messageType, byte[] wire, boolean oversized) implements CustomPacketPayload {
        public UniLoginPayload {
            if (wire == null) {
                wire = new byte[0];
            }
        }

        @Override
        public CustomPacketPayload.Type<UniLoginPayload> type() {
            return PAYLOAD_TYPE;
        }

        /** The appFrame portion (wire without its first discriminator byte), or empty if absent. */
        public byte[] appFrame() {
            if (wire.length <= 1) {
                return new byte[0];
            }
            byte[] out = new byte[wire.length - 1];
            System.arraycopy(wire, 1, out, 0, out.length);
            return out;
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, UniLoginPayload> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public UniLoginPayload decode(RegistryFriendlyByteBuf buf) {
                int n = buf.readableBytes();
                if (n <= 0) {
                    return new UniLoginPayload(0, new byte[0], false);
                }
                int type = buf.readUnsignedByte();
                int remaining = n - 1;
                // Bounded read: never allocate an unvalidated oversized array. The wire is copied
                // raw (discriminator already consumed); appFrame() strips it.
                if (remaining <= HARD_FRAME_LIMIT) {
                    byte[] d = new byte[remaining];
                    buf.readBytes(d);
                    return new UniLoginPayload(type, Wire.withDiscriminator(type, d), false);
                }
                byte[] d = new byte[HARD_FRAME_LIMIT];
                buf.readBytes(d);
                buf.skipBytes(remaining - HARD_FRAME_LIMIT);
                return new UniLoginPayload(type, Wire.withDiscriminator(type, d), true);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, UniLoginPayload payload) {
                buf.writeBytes(payload.wire());
            }
        };
    }
}
