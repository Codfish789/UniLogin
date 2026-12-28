package io.github.codfish789.unilogin.mixin.client;

import java.util.Arrays;

import io.github.codfish789.unilogin.client.ClientRuntime;
import io.github.codfish789.unilogin.client.ClientState;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.fabric.Network;

import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.PacketByteBuf;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client network hooks for the UniLogin channel (Fabric 1.13.2, Mixin; no Fabric API):
 * <ul>
 *   <li>{@code onCustomPayload(CustomPayloadS2CPacket)} HEAD: channel {@code unilogin:auth} →
 *       wire {@code [u8 type] || appFrame} → {@link ClientState#onServerFrame} (Challenge / hello /
 *       ModeState / OpenGui / AuthResult / Kick / Error) and cancel vanilla handling;</li>
 *   <li>{@code onDisconnected(Text)} HEAD: kick / disconnect → {@link ClientRuntime#onConnectionClosed}
 *       (ClientState.reset: helloSent, challenge, mode, form, errors, pending — so the next
 *       connection's first Challenge re-sends ClientHello and hello locale / /login gui work);</li>
 *   <li>{@code onPlayerRespawn(PlayerRespawnS2CPacket)} TAIL: same connection/auth state stays
 *       valid; re-open the login GUI in GUI mode if needed.</li>
 * </ul>
 */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
    private static final Logger unilogin$LOG = LogManager.getLogger("UniLogin");

    @Inject(method = "onCustomPayload", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCustomPayload(CustomPayloadS2CPacket packet, CallbackInfo ci) {
        try {
            if (packet == null) {
                return;
            }
            ClientRuntime.setActiveHandler((ClientPlayNetworkHandler) (Object) this);
            Identifier channel = packet.method_7733();
            if (channel == null || !Network.CHANNEL_ID.equals(channel.toString())) {
                return;
            }
            PacketByteBuf payload = packet.getPayload();
            if (payload != null) {
                int len = payload.readableBytes();
                if (len >= 2 && len <= Protocol.HARD_MAX_FRAME + 1) {
                    byte[] wire = new byte[len];
                    payload.readBytes(wire);
                    int type = wire[0] & 0xFF;
                    byte[] appFrame = Arrays.copyOfRange(wire, 1, wire.length);
                    // 1.13.2 packet listeners run on the Netty loop. ClientState mutates GUI
                    // state and may call setScreen/sendMessage/ClientConfig file IO, so hand the
                    // frame to the client main thread (same ordering guarantee as Forge's
                    // NetworkEvent.Context.enqueueWork / 1.12.2's onWireFromNetty queue).
                    final int frameType = type;
                    final byte[] frame = appFrame;
                    net.minecraft.client.MinecraftClient.getInstance().submit(
                            () -> ClientState.onServerFrame(frameType, frame));
                }
            }
            ci.cancel();
        } catch (Throwable t) {
            unilogin$LOG.debug("UniLogin client payload handling failed: {}", t.getClass().getSimpleName());
        }
    }

    @Inject(method = "onDisconnected", at = @At("HEAD"))
    private void unilogin$onDisconnected(Text reason, CallbackInfo ci) {
        ClientRuntime.onConnectionClosed();
    }

    @Inject(method = "onPlayerRespawn", at = @At("TAIL"))
    private void unilogin$onRespawn(PlayerRespawnS2CPacket packet, CallbackInfo ci) {
        // Packet listeners run on the Netty loop; onRespawn may call MinecraftClient.setScreen.
        try {
            net.minecraft.client.MinecraftClient.getInstance().submit(ClientRuntime::onRespawn);
        } catch (Throwable ignored) {
            // client not available (tests/shutdown); nothing to restore
        }
    }
}
