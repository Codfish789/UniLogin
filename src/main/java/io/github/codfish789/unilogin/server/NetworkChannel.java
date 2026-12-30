package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.network.FMLEventChannel;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;
import io.github.codfish789.unilogin.UniLoginMod;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SPacketCustomPayload;

import java.util.UUID;

/**
 * 1.8.9 FML transport: channel {@code unilogin:auth}, payload = full wire frame
 * ({@code [messageType u8] || appFrame}). We use the event-driven channel and construct
 * {@link FMLProxyPacket} ourselves so the wire bytes are under our full control and can
 * be asserted against protocol-vectors.json.
 */
public final class NetworkChannel {

    public static final String NAME = "unilogin:auth";
    private static FMLEventChannel channel;
    private static volatile boolean initialized;

    private NetworkChannel() {
    }

    public static void initCommon() {
        if (initialized) {
            return;
        }
        channel = NetworkRegistry.INSTANCE.newEventDrivenChannel(NAME);
        channel.register(new ServerListener());
        initialized = true;
        UniLoginMod.LOGGER.info("UniLogin network channel registered: {}", NAME);
    }

    /** Register the client-side receiver (only called from the client proxy). */
    public static void initClientReceiver() {
        initCommon();
        channel.register(new ClientListener());
    }

    public static void sendToPlayer(EntityPlayerMP player, byte[] wire) {
        FMLEventChannel ch = channel;
        if (ch == null || player == null || wire == null || wire.length == 0) {
            return;
        }
        try {
            FMLProxyPacket packet = new FMLProxyPacket(new PacketBuffer(Unpooled.wrappedBuffer(wire)), NAME);
            ch.sendTo(packet, player);
        } catch (Throwable e) {
            UniLoginMod.LOGGER.warn("UniLogin: failed to send wire frame ({}: {})", e.getClass().getSimpleName(), String.valueOf(e.getMessage()));
        }
    }

    public static void sendToServer(byte[] wire) {
        FMLEventChannel ch = channel;
        if (ch == null || wire == null || wire.length == 0) {
            return;
        }
        FMLProxyPacket packet = new FMLProxyPacket(new PacketBuffer(Unpooled.wrappedBuffer(wire)), NAME);
        ch.sendToServer(packet);
    }

    private static final int MAX_S2C_BYTES = 16384;

    static byte[] copyPayload(FMLProxyPacket packet, int maxBytes) {
        if (packet == null) {
            return null;
        }
        ByteBuf buf = packet.payload();
        if (buf == null) {
            return null;
        }
        int readable = buf.readableBytes();
        if (readable <= 0 || readable > maxBytes) {
            return null;
        }
        byte[] data = new byte[readable];
        buf.readBytes(data);
        return data;
    }

    /** Server-side receiver: copy bytes on the netty thread, process on the server main thread. */
    public static final class ServerListener {
        @SubscribeEvent
        public void onServerPacket(FMLNetworkEvent.ServerCustomPacketEvent event) {
            try {
                FMLProxyPacket pkt = event.getPacket();
                if (pkt == null || !NAME.equals(pkt.channel())) {
                    return;
                }
                if (!(pkt.handler() instanceof NetHandlerPlayServer)) {
                    return;
                }
                final EntityPlayerMP player = ((NetHandlerPlayServer) pkt.handler()).playerEntity;
                if (player == null) {
                    return;
                }
                final UUID uuid = player.getUniqueID();
                final byte[] wire = copyPayload(pkt, io.github.codfish789.unilogin.protocol.Frames.MAX_INBOUND_BYTES);
                if (wire == null || wire.length == 0) {
                    return;
                }
                final UniLoginRuntime rt = UniLoginRuntime.get();
                if (rt != null) {
                    rt.runOnMain(new Runnable() {
                        @Override
                        public void run() {
                            rt.onWire(uuid, wire, player);
                        }
                    });
                }
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: server packet handling error ({})", t.getClass().getSimpleName());
            }
        }
    }

    /** Client-side receiver: forward wire bytes to the client runtime (no client classes here). */
    public static final class ClientListener {
        @SubscribeEvent
        public void onClientPacket(FMLNetworkEvent.ClientCustomPacketEvent event) {
            try {
                FMLProxyPacket pkt = event.getPacket();
                if (pkt == null || !NAME.equals(pkt.channel())) {
                    return;
                }
                byte[] wire = copyPayload(pkt, MAX_S2C_BYTES);
                if (wire == null || wire.length == 0) {
                    return;
                }
                io.github.codfish789.unilogin.client.ClientRuntime.onWireFromNetty(wire);
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: client packet handling error ({})", t.getClass().getSimpleName());
            }
        }
    }
}
