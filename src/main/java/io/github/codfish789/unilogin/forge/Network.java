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
import net.minecraftforge.fmllegacy.network.NetworkEvent;
import net.minecraftforge.fmllegacy.network.NetworkRegistry;
import net.minecraftforge.fmllegacy.network.simple.SimpleChannel;

/**
 * The single {@code unilogin:auth} SimpleChannel. Nine messages are registered with no fixed
 * direction (index == messageType); encoders only write the appFrame and decoders read the
 * appFrame.
 *
 * <p><b>Sending is raw-only in both directions.</b> Forge's {@code IndexedMessageCodec}
 * looks up the wire discriminator by message <em>class</em> ({@code types.get(msg.getClass())});
 * registering all nine types with the same {@code WireMessage} class would collapse to the last
 * registered index (0x13), so every SimpleChannel-sent frame would carry discriminator 0x13 (e.g.
 * a Fabric client that registered {@code unilogin:auth} via {@code minecraft:register} would
 * receive ModeState/OpenGui/Kick with prefix 0x13 and reject them). All outbound frames therefore
 * use vanilla raw custom payloads carrying {@code wire = [type u8] || appFrame}. Receiving still
 * goes through the SimpleChannel registrations: Forge's patched handleCustomPayload routes raw
 * packets on this channel to {@code NetworkRegistry}, and {@code IndexedMessageCodec.consume}
 * dispatches by discriminator index (not by class), so the nine decoders remain correct.</p>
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

    /**
     * Builds the unified transport wire {@code [discriminator(type) u8] || appFrame} (PROTOCOL
     * §2.1). Used for both S2C (ClientboundCustomPayloadPacket) and C2S
 * (ServerboundCustomPayloadPacket) so the discriminator can never diverge from the message type.
 * On 1.17.1 the Forge network classes live in {@code net.minecraftforge.fmllegacy.network} and the
 * same raw-only send path is kept (verified by raw E2E against a real 1.17.1 dedicated server).
     */
    public static byte[] buildWire(int type, byte[] appFrame) {
        if (appFrame == null || appFrame.length > Protocol.HARD_MAX_FRAME) {
            throw new IllegalArgumentException("UniLogin frame exceeds hard limit");
        }
        if (type < 0 || type > 0xFF) {
            throw new IllegalArgumentException("UniLogin message type out of range");
        }
        byte[] wire = new byte[appFrame.length + 1];
        wire[0] = (byte) type;
        System.arraycopy(appFrame, 0, wire, 1, appFrame.length);
        return wire;
    }

    /**
     * Sends an S2C frame. Must be called on the server thread with an online player. Always uses a
     * raw {@link ClientboundCustomPayloadPacket} with {@code wire = [type] || appFrame}: never
     * {@code SimpleChannel.send} (see class javadoc for the Forge 47.4.32 class-collision bug).
     */
    public static void sendToPlayer(ServerPlayer player, int type, byte[] appFrame) {
        if (player == null || appFrame == null || appFrame.length > Protocol.HARD_MAX_FRAME) {
            return;
        }
        try {
            byte[] wire = buildWire(type, appFrame);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(wire.length));
            buf.writeBytes(wire);
            player.connection.send(new ClientboundCustomPayloadPacket(CHANNEL_ID, buf));
        } catch (Throwable ignored) {
            // connection is closing; nothing to do
        }
    }
}
