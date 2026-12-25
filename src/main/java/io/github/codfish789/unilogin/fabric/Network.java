package io.github.codfish789.unilogin.fabric;

import java.util.Arrays;
import java.util.UUID;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.util.Identifier;
import net.minecraft.util.PacketByteBuf;

/**
 * 1.13.2 Fabric transport: raw vanilla {@code CustomPayload} packets on channel
 * {@code unilogin:auth} whose payload is the full unified wire
 * {@code [u8 discriminator=messageType] || appFrame}. No Fabric API networking is involved
 * (there is no Legacy Fabric API build for 1.13.2); vanilla clients simply ignore the channel
 * and the server still delivers Challenge/reminders/actionbar so the chat/no-client flow works.
 */
public final class Network {
    public static final String CHANNEL_ID = "unilogin:auth";
    public static final Identifier CHANNEL = new Identifier("unilogin", "auth");

    private Network() {
    }

    public static void selfCheck() {
        if (CHANNEL == null || !CHANNEL_ID.equals(CHANNEL.toString())) {
            throw new IllegalStateException("UniLogin channel identifier mismatch");
        }
    }

    /** Unified wire: {@code [discriminator(type) u8] || appFrame} (PROTOCOL §2.1). */
    public static byte[] buildWire(int type, byte[] appFrame) {
        if (appFrame == null || appFrame.length > Protocol.HARD_MAX_FRAME) {
            throw new IllegalArgumentException("UniLogin appFrame exceeds hard limit");
        }
        byte[] wire = new byte[appFrame.length + 1];
        wire[0] = (byte) (type & 0xFF);
        System.arraycopy(appFrame, 0, wire, 1, appFrame.length);
        return wire;
    }

    /** Sends an S2C frame to an online player on the server thread. */
    public static void sendToPlayer(ServerPlayerEntity player, int type, byte[] appFrame) {
        if (player == null || player.networkHandler == null || appFrame == null
                || appFrame.length > Protocol.HARD_MAX_FRAME) {
            return;
        }
        try {
            byte[] wire = buildWire(type, appFrame);
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer(wire.length));
            buf.writeBytes(wire);
            player.networkHandler.sendPacket(new CustomPayloadS2CPacket(CHANNEL, buf));
        } catch (Throwable ignored) {
            // connection closing; nothing to do
        }
    }

    /**
     * Handles an inbound wire frame from a player (called on the server thread). Validates the
     * discriminator against the protocol message types and forwards to the AuthManager.
     */
    public static void receiveWire(UUID playerId, byte[] wire) {
        if (playerId == null || wire == null || wire.length < 2 || wire.length > Protocol.HARD_MAX_FRAME + 1) {
            return;
        }
        int type = wire[0] & 0xFF;
        boolean known = false;
        for (int t : Protocol.MESSAGE_TYPES) {
            if (t == type) {
                known = true;
                break;
            }
        }
        if (!known) {
            return;
        }
        byte[] appFrame = Arrays.copyOfRange(wire, 1, wire.length);
        AuthManager rm = UniLoginFabric.runtime();
        if (rm != null) {
            rm.handleClientFrame(playerId, type, appFrame);
        }
    }
}
