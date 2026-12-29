package io.github.codfish789.unilogin.protocol;

import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.custom.payload.SimplePayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * NeoForge 20.2 (Minecraft 1.20.2) transport: one optional, play-phase, bidirectional payload
 * type {@code unilogin:auth}. The vanilla custom-payload envelope writes the channel id
 * ({@code unilogin:auth}) followed by the payload bytes; {@link UniLoginPayload#write} writes the
 * Protocol 1 wire bytes directly ({@code [messageType u8] || appFrame("ULGN"|0x0001|type|fields)})
 * and nothing else, so the payload body after the channel id is byte-identical to the Fabric 1.20.2
 * implementation and to the 1.20.1 three-loader wire (same channel and layout):
 *
 * <pre>wire (after channel id) = [type u8] || "ULGN" | version u16be | type u16be | fields</pre>
 *
 * <p><b>NeoForge 20.2 transport note.</b> NeoForge 20.2 (FML 1.0.16) predates the 20.4
 * {@code RegisterPayloadHandlerEvent}/{@code IPayloadRegistrar} payload API and the 1.20.2 vanilla
 * payload reader registry has no hook for arbitrary modded channels. NeoForge 20.2's legacy
 * userdev networking is the Forge {@code SimpleChannel} system, whose on-wire framing is an extra
 * varint message-index prefix before the message body (and whose outbound packets carry an extra
 * login-index varint). Registering a SimpleChannel would therefore change our contract wire bytes
 * and break cross-loader byte identity, so this branch deliberately <b>does not register a
 * NeoForge channel</b>. Instead it:</p>
 * <ul>
 *   <li>sends plain vanilla {@link ClientboundCustomPayloadPacket}/{@link ServerboundCustomPayloadPacket}
 *       carrying {@link UniLoginPayload} — the payload body after the channel id is exactly our
 *       wire, identical to Fabric 1.20.2 / 1.20.1;</li>
 *   <li>on inbound, NeoForge 20.2 patches {@code readUnknownPayload} to wrap any unregistered
 *       channel in {@link SimplePayload}: {@code SimplePayload.inbound} reads the leading varint as
 *       {@code packetIndex} and leaves the remaining bytes in {@code buffer()}. Our first wire byte
 *       is the message type (1..7, a single-byte varint), so {@code packetIndex()} is exactly the
 *       message type and {@code buffer()} is exactly the appFrame — the original wire is
 *       reconstructed losslessly in {@link #handleServerPayload}/{@link #handleClientPayload}
 *       (called from the {@code ServerCommonPacketListenerImplMixin} / client
 *       {@code ClientPacketListenerMixin} before NeoForge's unknown-payload warning).</li>
 *   <li>sends the initial Challenge to every joining client (no optional-payload negotiation
 *       exists in 20.2). Vanilla / other-loader clients ignore unknown custom payloads and use the
 *       chat-command path; a NeoForge client without this mod logs one harmless
 *       "Unknown custom packet payload: unilogin:auth" warning per received payload.</li>
 * </ul>
 */
public final class NetworkHandler {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final ResourceLocation CHANNEL_NAME = new ResourceLocation(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH);
    public static final String CHANNEL_VERSION = "1";
    public static final int HARD_FRAME_LIMIT = Protocol.HARD_MAX_APPFRAME_BYTES;

    private static volatile ClientFrameSink clientSink;
    private static volatile ClientSendSink clientSender;
    private static volatile boolean missingConnectionLogged;
    /**
     * Initial Challenge frames whose direct send failed (e.g. connection not ready yet). Retried
     * from the server tick until the channel is ready or the short TTL expires; never replayed
     * across sessions (keyed by player UUID, replaced by newer Challenges).
     */
    private static final Map<UUID, PendingChallenge> PENDING_CHALLENGES = new ConcurrentHashMap<>();
    private static final long PENDING_CHALLENGE_TTL_MS = 5_000L;

    private record PendingChallenge(int messageType, byte[] wire, long expiresAt) {
    }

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

    /** Sends an appFrame (no discriminator) to a player; wire = [messageType] || appFrame. */
    public static void sendToPlayer(ServerPlayer player, int messageType, byte[] appFrame) {
        if (player == null || appFrame == null) {
            return;
        }
        UniLoginPayload payload = new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false);
        try {
            player.connection.send(new ClientboundCustomPayloadPacket(payload));
        } catch (Throwable t) {
            if (messageType == Protocol.S2C_AUTH_CHALLENGE) {
                // The connection may not be ready during the very first join ticks; retry from the
                // server tick for a short window instead of dropping the initial Challenge.
                PENDING_CHALLENGES.put(player.getUUID(), new PendingChallenge(messageType, payload.wire(), System.currentTimeMillis() + PENDING_CHALLENGE_TTL_MS));
            } else {
                LOG.warn("UniLogin: payload send failed ({}); messageType={}", t.getClass().getSimpleName(), messageType);
            }
        }
    }

    /** Server-tick flush of pending initial Challenges (called on the main thread, END phase). */
    public static void flushPending(MinecraftServer server) {
        if (PENDING_CHALLENGES.isEmpty() || server == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, PendingChallenge> e : PENDING_CHALLENGES.entrySet()) {
            PendingChallenge pc = e.getValue();
            if (pc == null || now >= pc.expiresAt()) {
                PENDING_CHALLENGES.remove(e.getKey(), pc);
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null) {
                continue;
            }
            try {
                if (PENDING_CHALLENGES.remove(e.getKey(), pc)) {
                    player.connection.send(new ClientboundCustomPayloadPacket(new UniLoginPayload(pc.messageType(), pc.wire(), false)));
                }
            } catch (Throwable t) {
                PENDING_CHALLENGES.remove(e.getKey(), pc);
                LOG.warn("UniLogin: pending Challenge send failed for {} ({})", player.getGameProfile().getName(), t.getClass().getSimpleName());
            }
        }
    }

    /** Drops a pending initial Challenge (player left / authenticated / session cleaned up). */
    public static void clearPending(UUID uuid) {
        if (uuid != null) {
            PENDING_CHALLENGES.remove(uuid);
        }
    }

    /** Client -> server send; raw fallback via the client-only sink on failure. */
    public static void sendToServer(int messageType, byte[] appFrame) {
        if (appFrame == null) {
            return;
        }
        try {
            var conn = Minecraft.getInstance().getConnection();
            if (conn == null) {
                if (!missingConnectionLogged) {
                    missingConnectionLogged = true;
                    LOG.info("UniLogin: no active client connection; staying on the chat-command path");
                }
                return;
            }
            conn.send(new ServerboundCustomPayloadPacket(new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false)));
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
                .send(new ServerboundCustomPayloadPacket(new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false)));
    }

    /** H-07: immutable copy of payload bytes extracted safely on the Netty thread before server-thread dispatch. */
    public record ExtractedFrame(int messageType, byte[] appFrame, boolean oversized) {
    }

    /** H-07: safely copies bytes out of NeoForge 20.2 SimplePayload on the Netty thread. */
    public static ExtractedFrame extractPayload(SimplePayload simple) {
        if (simple == null || !CHANNEL_NAME.equals(simple.id())) {
            return null;
        }
        int messageType = simple.packetIndex();
        FriendlyByteBuf buf = simple.buffer();
        int n = buf.readableBytes();
        boolean oversized = n > HARD_FRAME_LIMIT;
        byte[] appFrame = new byte[Math.min(n, HARD_FRAME_LIMIT)];
        if (appFrame.length > 0) {
            buf.readBytes(appFrame);
        }
        return new ExtractedFrame(messageType, appFrame, oversized);
    }

    /** H-07: dispatches a copied frame strictly on the server main thread. */
    public static void dispatchServerPayload(ServerPlayer player, ExtractedFrame frame) {
        if (player == null || frame == null) {
            return;
        }
        try {
            UniLoginRuntime.onClientFrame(player, frame.messageType(), frame.appFrame(), frame.oversized());
        } catch (Throwable t) {
            LOG.error("UniLogin: server payload dispatch error ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * Server-side inbound dispatch: copies payload bytes safely on the calling (Netty) thread and
     * dispatches onto the main server thread via {@code server.execute(...)}. Returns true when the
     * packet belonged to {@code unilogin:auth} and was consumed.
     */
    public static boolean handleServerPayload(ServerPlayer player, SimplePayload simple) {
        if (simple == null || player == null || !CHANNEL_NAME.equals(simple.id())) {
            return false;
        }
        try {
            final ExtractedFrame frame = extractPayload(simple);
            if (frame == null) {
                return false;
            }
            MinecraftServer srv = player.getServer();
            if (srv != null && !srv.isSameThread()) {
                srv.execute(() -> dispatchServerPayload(player, frame));
            } else {
                dispatchServerPayload(player, frame);
            }
            return true;
        } catch (Throwable t) {
            LOG.error("UniLogin: server payload dispatch error ({})", t.getClass().getSimpleName());
            return true;
        }
    }

    /**
     * Client-side inbound dispatch: copies payload bytes safely and ensures client-thread execution.
     */
    public static boolean handleClientPayload(CustomPacketPayload payload) {
        if (!(payload instanceof SimplePayload simple) || !CHANNEL_NAME.equals(simple.id())) {
            return false;
        }
        try {
            final ExtractedFrame frame = extractPayload(simple);
            if (frame == null) {
                return false;
            }
            Minecraft mc = Minecraft.getInstance();
            Runnable deliver = () -> {
                ClientFrameSink sink = clientSink;
                if (sink != null) {
                    sink.accept(frame.messageType(), frame.appFrame(), frame.oversized());
                }
            };
            if (mc != null && !mc.isSameThread()) {
                mc.execute(deliver);
            } else {
                deliver.run();
            }
            return true;
        } catch (Throwable t) {
            LOG.error("UniLogin: client payload dispatch error ({})", t.getClass().getSimpleName());
            return true;
        }
    }

    /**
     * The one and only UniLogin payload. {@link #wire} is the complete on-wire body after the
     * channel id: byte 0 is the Protocol 1 discriminator (= messageType), bytes 1.. are the
     * appFrame. No length prefix and no extra wrapper are written by this payload.
     *
     * <p>{@link ClientboundCustomPayloadPacket}/{@link ServerboundCustomPayloadPacket} write
     * {@code id()} followed by {@link #write(FriendlyByteBuf)}; on the receiving NeoForge 20.2
     * side the unknown channel is wrapped in a {@link SimplePayload} whose varint index consumes
     * wire byte 0 (the message type) and whose remaining buffer is the appFrame.</p>
     */
    public record UniLoginPayload(int messageType, byte[] wire, boolean oversized) implements CustomPacketPayload {
        public UniLoginPayload {
            if (wire == null) {
                wire = new byte[0];
            }
        }

        @Override
        public ResourceLocation id() {
            return CHANNEL_NAME;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeBytes(wire);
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

        /**
         * Bounded reader: the vanilla envelope already limits a custom payload to 32 KiB on the
         * serverbound side. Reads the discriminator + appFrame; frames above HARD_FRAME_LIMIT are
         * truncated (flagged oversized) so a hostile client cannot force an unbounded allocation;
         * the auth core rejects them.
         */
        public static UniLoginPayload read(FriendlyByteBuf buf) {
            int n = buf.readableBytes();
            if (n <= 0) {
                return new UniLoginPayload(0, new byte[0], false);
            }
            int type = buf.readUnsignedByte();
            int remaining = n - 1;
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
    }
}
