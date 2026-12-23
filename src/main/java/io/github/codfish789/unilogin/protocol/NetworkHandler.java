package io.github.codfish789.unilogin.protocol;

import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * NeoForge 1.20.1 (net.minecraftforge.network) transport: one SimpleChannel {@code unilogin:auth},
 * version predicates accept every string (including ABSENT / ACCEPT_VANILLA), nine message types
 * registered per-message without a fixed direction. The encoder writes only the appFrame; the
 * SimpleChannel IndexedMessageCodec writes/consumes the one-byte discriminator (= messageType).
 */
public final class NetworkHandler {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final ResourceLocation CHANNEL_NAME = new ResourceLocation(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH);
    public static final String CHANNEL_VERSION = "1";
    public static final int HARD_FRAME_LIMIT = Protocol.HARD_MAX_APPFRAME_BYTES;

    public static volatile SimpleChannel channel;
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

    /** Registers the channel and all nine message types (common side, once). */
    public static synchronized void register() {
        if (channel != null) {
            return;
        }
        SimpleChannel ch = NetworkRegistry.newSimpleChannel(CHANNEL_NAME, () -> CHANNEL_VERSION, v -> true, v -> true);
        channel = ch;
        ch.registerMessage(Protocol.S2C_AUTH_CHALLENGE, ChallengeFrame.class, ChallengeFrame::encode, ChallengeFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.S2C_MODE_STATE, ModeStateFrame.class, ModeStateFrame::encode, ModeStateFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.S2C_OPEN_GUI, OpenGuiFrame.class, OpenGuiFrame::encode, OpenGuiFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.S2C_AUTH_RESULT, AuthResultFrame.class, AuthResultFrame::encode, AuthResultFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.S2C_KICK, KickFrame.class, KickFrame::encode, KickFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.S2C_ERROR, ErrorFrame.class, ErrorFrame::encode, ErrorFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.C2S_CLIENT_HELLO, ClientHelloFrame.class, ClientHelloFrame::encode, ClientHelloFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.C2S_MODE_SWITCH, ModeSwitchFrame.class, ModeSwitchFrame::encode, ModeSwitchFrame::decode, NetworkHandler::handle);
        ch.registerMessage(Protocol.C2S_AUTH_SUBMIT, AuthSubmitFrame.class, AuthSubmitFrame::encode, AuthSubmitFrame::decode, NetworkHandler::handle);
        LOG.info("UniLogin: SimpleChannel {} registered 9 message types (no fixed direction, accept-all version predicates)", CHANNEL_NAME);
    }

    /** Sends an appFrame (no discriminator) to a player; falls back to a raw vanilla CustomPayload on failure. */
    public static void sendToPlayer(ServerPlayer player, int messageType, byte[] appFrame) {
        SimpleChannel ch = channel;
        if (ch == null || player == null || appFrame == null) {
            return;
        }
        Frame msg = newFrame(messageType, appFrame);
        try {
            ch.send(PacketDistributor.PLAYER.with(() -> player), msg);
        } catch (Throwable t) {
            LOG.warn("UniLogin: SimpleChannel send failed ({}); falling back to raw ClientboundCustomPayloadPacket", t.getClass().getSimpleName());
            try {
                FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(Wire.withDiscriminator(messageType, appFrame)));
                player.connection.send(new ClientboundCustomPayloadPacket(CHANNEL_NAME, buf));
            } catch (Throwable t2) {
                LOG.error("UniLogin: raw ClientboundCustomPayloadPacket fallback failed ({})", t2.getClass().getSimpleName());
            }
        }
    }

    /** Client -> server send via SimpleChannel; raw vanilla fallback via the client-only sink on failure. */
    public static void sendToServer(int messageType, byte[] appFrame) {
        SimpleChannel ch = channel;
        if (ch == null || appFrame == null) {
            return;
        }
        try {
            ch.sendToServer(newFrame(messageType, appFrame));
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
        FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(Wire.withDiscriminator(messageType, appFrame)));
        net.minecraft.client.Minecraft.getInstance().getConnection().send(new ServerboundCustomPayloadPacket(CHANNEL_NAME, buf));
    }

    private static Frame newFrame(int messageType, byte[] appFrame) {
        switch (messageType) {
            case Protocol.S2C_AUTH_CHALLENGE:
                return new ChallengeFrame(appFrame, false);
            case Protocol.S2C_MODE_STATE:
                return new ModeStateFrame(appFrame, false);
            case Protocol.S2C_OPEN_GUI:
                return new OpenGuiFrame(appFrame, false);
            case Protocol.S2C_AUTH_RESULT:
                return new AuthResultFrame(appFrame, false);
            case Protocol.S2C_KICK:
                return new KickFrame(appFrame, false);
            case Protocol.S2C_ERROR:
                return new ErrorFrame(appFrame, false);
            case Protocol.C2S_CLIENT_HELLO:
                return new ClientHelloFrame(appFrame, false);
            case Protocol.C2S_MODE_SWITCH:
                return new ModeSwitchFrame(appFrame, false);
            case Protocol.C2S_AUTH_SUBMIT:
                return new AuthSubmitFrame(appFrame, false);
            default:
                throw new IllegalArgumentException("unregistered message type 0x" + Integer.toHexString(messageType));
        }
    }

    private static void handle(Frame msg, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context ctx = supplier.get();
        try {
            NetworkDirection dir = ctx.getDirection();
            if (dir == NetworkDirection.PLAY_TO_SERVER) {
                ServerPlayer sender = ctx.getSender();
                if (sender != null) {
                    ctx.enqueueWork(() -> {
                        try {
                            UniLoginRuntime.onClientFrame(sender, msg.type, msg.appFrame, msg.oversized);
                        } catch (Throwable t) {
                            LOG.error("UniLogin: server frame handling error ({})", t.getClass().getSimpleName());
                        }
                    });
                }
            } else if (dir == NetworkDirection.PLAY_TO_CLIENT) {
                ClientFrameSink sink = clientSink;
                if (sink != null) {
                    ctx.enqueueWork(() -> {
                        try {
                            sink.accept(msg.type, msg.appFrame, msg.oversized);
                        } catch (Throwable t) {
                            LOG.error("UniLogin: client frame handling error ({})", t.getClass().getSimpleName());
                        }
                    });
                }
            }
        } catch (Throwable t) {
            LOG.error("UniLogin: channel dispatch error ({})", t.getClass().getSimpleName());
        } finally {
            ctx.setPacketHandled(true);
        }
    }

    private static final class Read {
        final byte[] data;
        final boolean oversized;

        Read(byte[] data, boolean oversized) {
            this.data = data;
            this.oversized = oversized;
        }
    }

    private static Read readBounded(FriendlyByteBuf buf) {
        int n = buf.readableBytes();
        if (n <= HARD_FRAME_LIMIT) {
            byte[] d = new byte[n];
            buf.readBytes(d);
            return new Read(d, false);
        }
        byte[] d = new byte[HARD_FRAME_LIMIT];
        buf.readBytes(d);
        buf.skipBytes(n - HARD_FRAME_LIMIT);
        return new Read(d, true);
    }

    // ---- 9 distinct frame classes (SimpleChannel maps message class -> index, so classes must be distinct)

    public abstract static class Frame {
        public final byte[] appFrame;
        public final boolean oversized;
        protected final int type;

        Frame(int type, byte[] appFrame, boolean oversized) {
            this.type = type;
            this.appFrame = appFrame;
            this.oversized = oversized;
        }
    }

    public static final class ChallengeFrame extends Frame {
        public ChallengeFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.S2C_AUTH_CHALLENGE, appFrame, oversized);
        }

        public static void encode(ChallengeFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static ChallengeFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new ChallengeFrame(r.data, r.oversized);
        }
    }

    public static final class ModeStateFrame extends Frame {
        public ModeStateFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.S2C_MODE_STATE, appFrame, oversized);
        }

        public static void encode(ModeStateFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static ModeStateFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new ModeStateFrame(r.data, r.oversized);
        }
    }

    public static final class OpenGuiFrame extends Frame {
        public OpenGuiFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.S2C_OPEN_GUI, appFrame, oversized);
        }

        public static void encode(OpenGuiFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static OpenGuiFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new OpenGuiFrame(r.data, r.oversized);
        }
    }

    public static final class AuthResultFrame extends Frame {
        public AuthResultFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.S2C_AUTH_RESULT, appFrame, oversized);
        }

        public static void encode(AuthResultFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static AuthResultFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new AuthResultFrame(r.data, r.oversized);
        }
    }

    public static final class KickFrame extends Frame {
        public KickFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.S2C_KICK, appFrame, oversized);
        }

        public static void encode(KickFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static KickFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new KickFrame(r.data, r.oversized);
        }
    }

    public static final class ErrorFrame extends Frame {
        public ErrorFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.S2C_ERROR, appFrame, oversized);
        }

        public static void encode(ErrorFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static ErrorFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new ErrorFrame(r.data, r.oversized);
        }
    }

    public static final class ClientHelloFrame extends Frame {
        public ClientHelloFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.C2S_CLIENT_HELLO, appFrame, oversized);
        }

        public static void encode(ClientHelloFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static ClientHelloFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new ClientHelloFrame(r.data, r.oversized);
        }
    }

    public static final class ModeSwitchFrame extends Frame {
        public ModeSwitchFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.C2S_MODE_SWITCH, appFrame, oversized);
        }

        public static void encode(ModeSwitchFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static ModeSwitchFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new ModeSwitchFrame(r.data, r.oversized);
        }
    }

    public static final class AuthSubmitFrame extends Frame {
        public AuthSubmitFrame(byte[] appFrame, boolean oversized) {
            super(Protocol.C2S_AUTH_SUBMIT, appFrame, oversized);
        }

        public static void encode(AuthSubmitFrame msg, FriendlyByteBuf buf) {
            buf.writeBytes(msg.appFrame);
        }

        public static AuthSubmitFrame decode(FriendlyByteBuf buf) {
            Read r = readBounded(buf);
            return new AuthSubmitFrame(r.data, r.oversized);
        }
    }
}
