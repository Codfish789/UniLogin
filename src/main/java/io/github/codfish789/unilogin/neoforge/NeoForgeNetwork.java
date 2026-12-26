package io.github.codfish789.unilogin.neoforge;

import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * NeoForge 26.4.1 transport: one optional, play-phase, bidirectional payload type
 * {@code unilogin:auth}. The codec writes Protocol v1 wire bytes directly
 * ({@code [u8 messageType] || appFrame("ULGN" | 0x0001 | type | fields)}), so the payload body
 * after the channel id is byte-identical to the Fabric and Forge 26.4.1 implementations.
 */
public final class NeoForgeNetwork {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final String CHANNEL_VERSION = "1";

    private NeoForgeNetwork() {
    }

    /** Mod-bus listener: register the single optional payload type (never mandatory). */
    public static synchronized void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(CHANNEL_VERSION).optional();
        registrar.playBidirectional(UniLoginPayload.ID, UniLoginPayload.CODEC, NeoForgeNetwork::handle);
        LOG.info("UniLogin: payload {} registered (optional, play, bidirectional, version {}, raw wire body)",
                UniLoginPayload.CHANNEL, CHANNEL_VERSION);
    }

    /** Sends a full wire frame (with discriminator) to a player. */
    public static void sendToPlayer(ServerPlayer player, byte[] wire) {
        if (player == null || wire == null || wire.length > UniLoginPayload.MAX_WIRE_BYTES) {
            return;
        }
        try {
            PacketDistributor.sendToPlayer(player, new UniLoginPayload(wire));
        } catch (Throwable t) {
            LOG.debug("UniLogin S2C send failed for {}: {}", player.getGameProfile().name(), t.getClass().getSimpleName());
        }
    }

    /** Sends a full wire frame from the physical client. */
    public static void sendToServer(byte[] wire) {
        if (wire == null || wire.length > UniLoginPayload.MAX_WIRE_BYTES) {
            return;
        }
        try {
            ClientPacketDistributor.sendToServer(new UniLoginPayload(wire));
        } catch (Throwable t) {
            LOG.debug("UniLogin C2S send failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-185 (26.4.1 NeoForge API): client-only registration for the CLIENTBOUND handler map.
     *
     * <p>26.4.1 {@code ClientNetworkRegistry.setup()} posts the client-only
     * {@code RegisterClientPayloadHandlersEvent} and then requires every CLIENTBOUND payload type to
     * have an entry in {@code NetworkRegistry.CLIENTBOUND_HANDLERS}. The common
     * {@code RegisterPayloadHandlersEvent}/{@code PayloadRegistrar.playBidirectional(...)} path
     * registers advertisement + serverbound handling but does NOT populate that client map, so a
     * real client crashes at startup with "Some clientbound payloads are missing client-side
     * handlers: [unilogin:auth]". Register the same handler here, from the client-only event whose
     * class must only be referenced on the physical client (see UniLoginNeoForge's Dist.CLIENT
     * guard).</p>
     */
    public static void onRegisterClientPayloads(
            net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent event) {
        event.register(UniLoginPayload.ID, NeoForgeNetwork::handle);
    }

    private static void handle(UniLoginPayload payload, IPayloadContext ctx) {
        try {
            final byte[] wire = payload.oversized() ? new byte[0] : payload.data();
            final boolean oversized = payload.oversized();
            if (ctx.flow() == PacketFlow.SERVERBOUND) {
                if (ctx.player() instanceof ServerPlayer sender) {
                    final java.util.UUID playerId = sender.getUUID();
                    ctx.enqueueWork(() -> {
                        UniLoginServer cur = UniLoginServer.peek();
                        if (cur != null) {
                            cur.handleInbound(playerId, wire, oversized);
                        }
                    });
                }
            } else {
                ctx.enqueueWork(() -> {
                    try {
                        Class.forName("io.github.codfish789.unilogin.neoforge.client.UniLoginNeoForgeClient")
                                .getMethod("handleWire", byte[].class).invoke(null, (Object) wire);
                    } catch (Throwable ignored) {
                        // client class absent (dedicated side) or client shutting down
                    }
                });
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin payload dispatch error ({})", t.getClass().getSimpleName());
        }
    }
}
