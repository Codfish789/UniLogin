package io.github.codfish789.unilogin.mixin.server;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.LockedPacketFilter;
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
 * task-76/82 outbound filter for locked players in void isolation (H-06 bundle unrolling + reentrancy guard).
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerImplMixin {
    private static final ThreadLocal<Boolean> UNILOGIN_REENTRANT_SEND = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutbound(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        if (Boolean.TRUE.equals(UNILOGIN_REENTRANT_SEND.get())) {
            return;
        }
        try {
            if (!((Object) this instanceof ServerGamePacketListenerImpl self)) {
                return;
            }
            ServerPlayer player = self.player;
            if (player == null || packet == null) {
                return;
            }
            AuthManager auth = UniLoginRuntime.auth();
            if (auth == null) {
                return;
            }
            Packet<?> filtered = LockedPacketFilter.filterOutbound(auth, player, packet);
            if (filtered != null) {
                LockedPacketFilter.recordMetadata(this, filtered);
            }
            if (filtered == null) {
                ci.cancel();
            } else if (filtered != packet) {
                ci.cancel();
                UNILOGIN_REENTRANT_SEND.set(Boolean.TRUE);
                try {
                    self.send(filtered, listener);
                } finally {
                    UNILOGIN_REENTRANT_SEND.set(Boolean.FALSE);
                }
            }
        } catch (Throwable ignored) {
            // never let the filter break packet delivery on an unexpected error
        }
    }
}
