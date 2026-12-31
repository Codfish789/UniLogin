package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.network.IPacketHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.PacketDispatcher;
import cpw.mods.fml.common.network.Player;
import io.github.codfish789.unilogin.protocol.Frames;
import io.github.codfish789.unilogin.util.Log;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetworkManager;
import net.minecraft.network.packet.Packet250CustomPayload;

import java.util.Locale;

/**
 * 1.6.4 network adapter: {@code Packet250CustomPayload} on the single channel {@code unilogin}
 * (8 bytes; NOT {@code unilogin:auth}), routed through FML's {@code IPacketHandler}.
 *
 * <p>{@code data} is exactly the Protocol 1 wire bytes: {@code [u8 discriminator=messageType]
 * || "ULGN" || protocolVersion u16be || messageType u8 || fields}. No Netty and no transport
 * prefix are added/removed by 1.6.4 networking.</p>
 *
 * <p>1.6.4 has no client GUI in this branch, so inbound packets from a real client are
 * ignored (player is not an EntityPlayerMP). A raw protocol client can still drive the full
 * Challenge/ClientHello/AuthSubmit flow.</p>
 */
public final class NetworkChannel {

    public static final String CHANNEL = "unilogin";
    public static final int MAX_CUSTOM_PAYLOAD = 32767;
    private static final Log LOG = Log.getLogger("UniLogin");

    private NetworkChannel() {
    }

    public static void register() {
        NetworkRegistry.instance().registerChannel(new Handler(), CHANNEL);
    }

    public static void sendToPlayer(EntityPlayerMP p, byte[] wire) {
        if (p == null || wire == null || wire.length > MAX_CUSTOM_PAYLOAD) {
            return;
        }
        try {
            PacketDispatcher.sendPacketToPlayer(new Packet250CustomPayload(CHANNEL, wire),
                    (Player) (Object) p);
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send custom payload ({})", e.getClass().getSimpleName());
        }
    }

    public static final class Handler implements IPacketHandler {
        @Override
        public void onPacketData(INetworkManager manager, Packet250CustomPayload packet, Player player) {
            try {
                if (packet == null || !CHANNEL.equals(packet.channel) || packet.data == null
                        || packet.data.length == 0 || packet.data.length > Frames.MAX_INBOUND_BYTES) {
                    return;
                }
                if (!(player instanceof EntityPlayerMP)) {
                    return; // client side: this branch has no client-side protocol module
                }
                final EntityPlayerMP p = (EntityPlayerMP) player;
                final String name = p.getCommandSenderName();
                if (name == null) {
                    return;
                }
                final String lower = name.toLowerCase(Locale.ROOT);
                final byte[] data = packet.data;
                final UniLoginRuntime rt = UniLoginRuntime.get();
                if (rt == null) {
                    return;
                }
                // Outbound packets are only processed on the server main thread; never do
                // JDBC/BCrypt here (1.6.4 network callbacks must not block the server tick).
                rt.runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        rt.onWire(lower, data, p);
                    }
                });
            } catch (Throwable t) {
                LOG.warn("UniLogin: inbound custom payload failed ({})", t.getClass().getSimpleName());
            }
        }
    }
}
