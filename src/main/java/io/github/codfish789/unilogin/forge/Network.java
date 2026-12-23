package io.github.codfish789.unilogin.forge;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import io.netty.buffer.Unpooled;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * The single {@code unilogin:auth} SimpleChannel. Nine messages are registered with no fixed
 * direction (index == messageType); encoders only write the appFrame and decoders read the
 * appFrame. S2C delivery uses SimpleChannel when the peer has the channel and falls back to a
 * vanilla custom payload (discriminator || appFrame) for cross-loader peers.
 */
public final class Network {
    public static final ResourceLocation CHANNEL_ID = new ResourceLocation(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH);
    public static SimpleChannel CHANNEL;

    /** Wire envelope handed between the SimpleChannel codec and the runtime. */
    public static final class WireMessage {
        public final int index;
        public final byte[] appFrame;

        public WireMessage(int index, byte[] appFrame) {
            this.index = index;
            this.appFrame = appFrame;
        }
    }

    private Network() {
    }

    public static synchronized void register() {
        if (CHANNEL != null) {
            return;
        }
        CHANNEL = NetworkRegistry.newSimpleChannel(CHANNEL_ID, () -> "1", v -> true, v -> true);
        for (int type : Protocol.MESSAGE_TYPES) {
            registerOne(type);
        }
    }

    private static void registerOne(final int type) {
        CHANNEL.registerMessage(type, WireMessage.class,
                new BiConsumer<WireMessage, FriendlyByteBuf>() {
                    @Override
                    public void accept(WireMessage msg, FriendlyByteBuf out) {
                        encode(type, msg, out);
                    }
                },
                new Function<FriendlyByteBuf, WireMessage>() {
                    @Override
                    public WireMessage apply(FriendlyByteBuf in) {
                        return decode(type, in);
                    }
                },
                new BiConsumer<WireMessage, Supplier<NetworkEvent.Context>>() {
                    @Override
                    public void accept(WireMessage msg, Supplier<NetworkEvent.Context> supplier) {
                        handle(type, msg, supplier.get());
                    }
                });
    }

    public static void encode(int type, WireMessage msg, FriendlyByteBuf out) {
        if (msg == null || msg.appFrame == null || msg.appFrame.length > Protocol.HARD_MAX_FRAME) {
            throw new IllegalArgumentException("UniLogin frame exceeds hard limit");
        }
        out.writeBytes(msg.appFrame);
    }

    public static WireMessage decode(int type, FriendlyByteBuf in) {
        int len = in.readableBytes();
        if (len <= 0 || len > Protocol.HARD_MAX_FRAME) {
            throw new IllegalArgumentException("UniLogin frame length out of range");
        }
        byte[] frame = new byte[len];
        in.readBytes(frame);
        return new WireMessage(type, frame);
    }

    private static void handle(final int type, final WireMessage msg, final NetworkEvent.Context ctx) {
        if (ctx == null) {
            return;
        }
        ctx.setPacketHandled(true);
        final ServerPlayer sender = ctx.getSender();
        if (sender != null) {
            final UUID playerId = sender.getUUID();
            ctx.enqueueWork(new Runnable() {
                @Override
                public void run() {
                    AuthManager rm = UniLoginMod.runtime();
                    if (rm != null) {
                        rm.handleClientFrame(playerId, type, msg.appFrame);
                    }
                }
            });
        } else {
            ctx.enqueueWork(new Runnable() {
                @Override
                public void run() {
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.onServerFrame(type, msg.appFrame));
                }
            });
        }
    }

    /** Sends an S2C frame. Must be called on the server thread with an online player. */
    public static void sendToPlayer(ServerPlayer player, int type, byte[] appFrame) {
        if (player == null || appFrame == null || appFrame.length > Protocol.HARD_MAX_FRAME) {
            return;
        }
        try {
            if (CHANNEL != null && player.connection != null && player.connection.connection != null
                    && CHANNEL.isRemotePresent(player.connection.connection)) {
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new WireMessage(type, appFrame));
                return;
            }
        } catch (Throwable ignored) {
            // fall through to raw vanilla custom payload (also works for Fabric peers)
        }
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(appFrame.length + 1));
            buf.writeByte(type);
            buf.writeBytes(appFrame);
            player.connection.send(new ClientboundCustomPayloadPacket(CHANNEL_ID, buf));
        } catch (Throwable ignored) {
            // connection is closing; nothing to do
        }
    }
}
