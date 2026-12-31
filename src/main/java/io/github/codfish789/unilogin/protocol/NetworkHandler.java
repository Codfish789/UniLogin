package io.github.codfish789.unilogin.protocol;

import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlerEvent;
import net.neoforged.neoforge.network.handling.PlayPayloadContext;
import net.neoforged.neoforge.network.registration.IPayloadRegistrar;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * NeoForge 20.4 (Minecraft 1.20.4) transport: one optional, play-phase, bidirectional payload
 * type {@code unilogin:auth}. The vanilla custom-payload envelope writes the channel id
 * ({@code unilogin:auth}) followed by the payload bytes; {@link UniLoginPayload#write} writes the
 * Protocol 1 wire bytes directly ({@code [messageType u8] || appFrame("ULGN"|0x0001|type|fields)})
 * and nothing else, so the payload body after the channel id is byte-identical to the Fabric 1.20.4
 * implementation (and to the 1.20.1 three-loader wire, same channel and layout):
 *
 * <pre>wire (after channel id) = [type u8] || "ULGN" | version u16be | type u16be | fields</pre>
 *
 * <p>Negotiation notes (NeoForge 20.4 uses the legacy {@code RegisterPayloadHandlerEvent} API, not
 * the 1.20.5+/1.21.1 {@code RegisterPayloadHandlersEvent}/{@code StreamCodec} API):</p>
 * <ul>
 *   <li>The payload is registered {@code optional()} and play-only. A vanilla / other-loader client
 *       can still join; the connection simply negotiates an empty payload setup.</li>
 *   <li>Server -&gt; client sends are gated on {@code NetworkRegistry.isConnected(...)}. A vanilla /
 *       raw client that never advertised {@code unilogin:auth} receives nothing (the server falls
 *       back to the chat-command path after the grace period) and no spurious "not supported"
 *       warnings are logged per tick. A client can advertise the channel ad-hoc by sending the
 *       {@code minecraft:register} payload (NUL-terminated channel names) — this is what the raw
 *       E2E harness does; NeoForge clients negotiate it during the configuration phase.</li>
 *   <li>Client -&gt; server payloads are readable ad-hoc for optional play channels (NeoForge
 *       {@code isAdhocPlayChannelReadable}), so a raw/Fabric-style client can speak the protocol
 *       without a full NeoForge negotiation.</li>
 *   <li>Payload handlers fire on the network thread in 20.4; the handler hops to the main thread
 *       with {@code PlayPayloadContext.workHandler().submitAsync(...)} before touching game state.</li>
 * </ul>
 */
public final class NetworkHandler {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final ResourceLocation CHANNEL_NAME = new ResourceLocation(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH);
    public static final String CHANNEL_VERSION = "1";
    public static final int HARD_FRAME_LIMIT = Protocol.HARD_MAX_APPFRAME_BYTES;

    private static volatile ClientFrameSink clientSink;
    private static volatile ClientSendSink clientSender;
    private static volatile boolean missingChannelLoggedServer;
    private static volatile boolean missingChannelLoggedClient;
    /**
     * Initial Challenge frames that could not be sent yet because the connection has not
     * advertised {@code unilogin:auth} at the moment the server generated its RSA key
     * (e.g. a raw / Fabric-style client whose ad-hoc {@code minecraft:register} arrives a few
     * ticks after join). Flushed from the server tick as soon as the channel is connected; never
     * replayed across sessions (keyed by player UUID, replaced by newer Challenges, short TTL).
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

    /**
     * Mod-bus listener for {@link RegisterPayloadHandlerEvent}: registers the single optional
     * payload type once. Registration is optional so vanilla / other-loader clients can still join
     * (they never send a ClientHello and the server falls back to chat commands).
     */
    public static synchronized void onRegisterPayloads(RegisterPayloadHandlerEvent event) {
        try {
            IPayloadRegistrar registrar = event.registrar(Protocol.CHANNEL_NAMESPACE)
                    .versioned(CHANNEL_VERSION)
                    .optional();
            registrar.play(CHANNEL_NAME, UniLoginPayload::read, NetworkHandler::handle);
            LOG.info("UniLogin: payload {} registered (optional, play, bidirectional, version {}, raw wire body)", CHANNEL_NAME, CHANNEL_VERSION);
        } catch (Throwable t) {
            LOG.error("UniLogin: payload registration failed ({}: {}); the chat-command path remains available",
                    t.getClass().getSimpleName(), t.getMessage());
        }
    }

    /** Sends an appFrame (no discriminator) to a player; wire = [messageType] || appFrame. */
    public static void sendToPlayer(ServerPlayer player, int messageType, byte[] appFrame) {
        if (player == null || appFrame == null) {
            return;
        }
        UniLoginPayload payload = new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false);
        try {
            // NeoForge 20.4 drops unnegotiated modded payloads with a WARN in NetworkRegistry.
            // Only send when this connection can actually carry unilogin:auth (NeoForge
            // negotiation or a client-sent minecraft:register ad-hoc channel).
            if (!NetworkRegistry.getInstance().isConnected(player.connection, CHANNEL_NAME)) {
                if (messageType == Protocol.S2C_AUTH_CHALLENGE) {
                    // The client may advertise the channel ad-hoc a few ticks after join; keep the
                    // initial Challenge pending briefly instead of dropping it. Vanilla clients
                    // never advertise it, so the entry simply expires and the chat path is used.
                    PENDING_CHALLENGES.put(player.getUUID(), new PendingChallenge(messageType, payload.wire(), System.currentTimeMillis() + PENDING_CHALLENGE_TTL_MS));
                } else if (!missingChannelLoggedServer) {
                    missingChannelLoggedServer = true;
                    LOG.info("UniLogin: client {} has not negotiated {}; using the chat-command path (no-client / vanilla fallback)", player.getGameProfile().getName(), CHANNEL_NAME);
                }
                return;
            }
            PacketDistributor.PLAYER.with(player).send(payload);
        } catch (Throwable t) {
            LOG.warn("UniLogin: payload send failed ({}); falling back to direct ClientboundCustomPayloadPacket", t.getClass().getSimpleName());
            try {
                player.connection.send(payload);
            } catch (Throwable t2) {
                LOG.error("UniLogin: direct payload send fallback failed ({})", t2.getClass().getSimpleName());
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
                if (!NetworkRegistry.getInstance().isConnected(player.connection, CHANNEL_NAME)) {
                    continue;
                }
                if (PENDING_CHALLENGES.remove(e.getKey(), pc)) {
                    PacketDistributor.PLAYER.with(player).send(new UniLoginPayload(pc.messageType(), pc.wire(), false));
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
            if (!clientCanSend()) {
                if (!missingChannelLoggedClient) {
                    missingChannelLoggedClient = true;
                    LOG.info("UniLogin: server did not negotiate {}; staying on the chat-command path", CHANNEL_NAME);
                }
                return;
            }
            PacketDistributor.SERVER.noArg().send(new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false));
        } catch (Throwable t) {
            ClientSendSink sink = clientSender;
            if (sink != null) {
                sink.sendRaw(messageType, appFrame);
            } else {
                LOG.error("UniLogin: sendToServer failed ({})", t.getClass().getSimpleName());
            }
        }
    }

    /** Client-only check: has the server negotiated (or ad-hoc registered) the unilogin:auth channel? */
    private static boolean clientCanSend() {
        var conn = Minecraft.getInstance().getConnection();
        if (conn == null) {
            return false;
        }
        return NetworkRegistry.getInstance().isConnected(conn, CHANNEL_NAME);
    }

    /** Client-only helper for the raw fallback (invoked only from client code). */
    public static void sendRawToServer(int messageType, byte[] appFrame) {
        net.minecraft.client.Minecraft.getInstance().getConnection()
                .send(new UniLoginPayload(messageType, Wire.withDiscriminator(messageType, appFrame), false));
    }

    private static void handle(UniLoginPayload payload, PlayPayloadContext ctx) {
        try {
            // NeoForge 20.4 invokes play payload handlers on the network thread; hop to the main
            // thread of the receiving side before touching any game state.
            ctx.workHandler().submitAsync(() -> {
                try {
                    if (ctx.flow() == PacketFlow.SERVERBOUND) {
                        Player player = ctx.player().orElse(null);
                        if (player instanceof ServerPlayer sender) {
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
            });
        } catch (Throwable t) {
            LOG.error("UniLogin: payload enqueue error ({})", t.getClass().getSimpleName());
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
         * Bounded reader: the vanilla envelope already limits a custom payload to 1 MiB. Reads the
         * discriminator + appFrame; frames above HARD_FRAME_LIMIT are truncated (flagged oversized)
         * so a hostile client cannot force an unbounded allocation; the auth core rejects them.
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
