package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.protocol.NetworkHandler;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-side inbound transport for NeoForge 20.2 (see {@link NetworkHandler}).
 *
 * <p>NeoForge 20.2 patches {@code ClientPacketListener.handleCustomPayload} to the two-argument
 * form {@code (ClientboundCustomPayloadPacket, CustomPacketPayload)}: unknown channels arrive as
 * {@code SimplePayload} whose varint {@code packetIndex} consumed our first wire byte (the
 * message type) and whose remaining buffer is the appFrame. We intercept our channel at HEAD,
 * reconstruct {@code (messageType, appFrame)} and hand it to the client bootstrap (GUI/auth
 * state machine); cancelling here avoids NeoForge's generic unknown-payload warning. Everything
 * else (vanilla payloads, other mods) is untouched.</p>
 *
 * <p>Client-only: listed only in {@code unilogin.client.mixins.json}.</p>
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(
            method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void unilogin$handleCustomPayload(ClientboundCustomPayloadPacket packet, CustomPacketPayload payload, CallbackInfo ci) {
        try {
            if (NetworkHandler.handleClientPayload(payload)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break the client packet pipeline
        }
    }
}
