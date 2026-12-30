package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeIsolationGuard;
import io.github.codfish789.unilogin.forge.MetadataView;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 2026-12-25 P1-2/P2 outbound filter entry point for 1.20.4-Forge. In 1.20.4 both
 * {@code send(Packet)} and {@code send(Packet, PacketSendListener)} are declared on
 * {@link ServerCommonPacketListenerImpl}; this mixin intercepts both for the play-phase listener
 * ({@link ServerGamePacketListenerImpl}) and delegates to {@link ForgeIsolationGuard}:
 *
 * <ul>
 *   <li>locked pre-void join window: drop overworld chunks/entities/position/world-data packets;</li>
 *   <li>locked episode: hide other-player metadata (player info self-only, teams, scoreboard,
 *       boss bars, other chat/join-leave, Tab header/footer);</li>
 *   <li>unlocked (lockdown-auth, exempt, authenticated) sessions: untouched.</li>
 * </ul>
 *
 * <p>Dual official/SRG method names with {@code remap = false} (SRG {@code m_141995_} /
 * {@code m_295553_}, verified against the 1.20.4 TSRG). Server-only mixin.</p>
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerImplMixin {
    private ServerPlayer unilogin$player() {
        Object self = (Object) this;
        return self instanceof ServerGamePacketListenerImpl game ? game.player : null;
    }

    @Inject(method = {"send(Lnet/minecraft/network/protocol/Packet;)V",
            "m_141995_(Lnet/minecraft/network/protocol/Packet;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$filterOutbound(Packet<?> packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            if (p != null && ForgeIsolationGuard.shouldDropOutbound(p, packet)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // filter faults must never break the vanilla network pipeline (gates stay authoritative)
        }
    }

    @Inject(method = {"send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            "m_295553_(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$filterOutboundWithListener(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            if (p != null && ForgeIsolationGuard.shouldDropOutbound(p, packet)) {
                ci.cancel();
            } else {
                MetadataView.record(this, packet);
            }
        } catch (Throwable ignored) {
            // filter faults must never break the vanilla network pipeline (gates stay authoritative)
        }
    }
}
