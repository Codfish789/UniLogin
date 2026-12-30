package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.fabric.UniLoginChannelGuard;
import io.netty.util.concurrent.GenericFutureListener;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.Packet;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.text.Text;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Disconnect cleanup: when a player connection ends (quit, kick, timeout, /logout kick, shutdown),
 * notify AuthManager so the session, anchor, attempts and metadata filter state are released.
 * Bridge metadata state is dropped by AuthManager.onPlayerQuit → bridge.onInfoDisconnect.
 */
@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Inject(method = "method_21319", at = @At("HEAD"), cancellable = true)
    private void unilogin$protectInitialMetadata(Packet<?> packet, GenericFutureListener<?> listener, CallbackInfo ci) {
        ServerPlayerEntity player = ((ServerPlayNetworkHandler) (Object) this).player;
        if (UniLoginChannelGuard.shouldDropBeforeJoin(player, packet)) {
            ci.cancel();
        }
    }

    /**
     * task-173 real-client/raw protect probe: vanilla {@code ServerPlayNetworkHandler.tick()}
     * increments its floating counter whenever the last movement packet left {@code floating}=true
     * (dy >= -0.03125) and kicks after 80 ticks ("floating too long -> Flying is not enabled").
     * A locked player cannot move: its movement packets are dropped/clamped and may stop arriving
     * after a jump attempt, leaving the flag stuck true (reproduced: protect-e2e at spawn y=65,
     * kicked 8s after join even though the anchor was grounded). Reset the handler's floating
     * flag/counter for locked players every tick; the anchor enforcement is authoritative.
     */
    @Inject(method = "tick", at = @At("HEAD"))
    private void unilogin$clearLockedFloating(CallbackInfo ci) {
        try {
            ServerPlayNetworkHandler self = (ServerPlayNetworkHandler) (Object) this;
            ServerPlayerEntity player = self.player;
            AuthManager rm = UniLoginFabric.runtime();
            if (player == null || rm == null || !rm.isLocked(player.getUuid())) {
                return;
            }
            for (java.lang.reflect.Field f : self.getClass().getDeclaredFields()) {
                if (f.getType() == boolean.class && "field_13878".equals(f.getName())) {
                    f.setAccessible(true);
                    f.setBoolean(self, false);
                } else if (f.getType() == int.class && "field_8932".equals(f.getName())) {
                    f.setAccessible(true);
                    f.setInt(self, 0);
                }
            }
        } catch (Throwable ignored) {
            // never break the network tick
        }
    }

    @Inject(method = "onDisconnected", at = @At("HEAD"))
    private void unilogin$onDisconnected(Text reason, CallbackInfo ci) {
        ServerPlayerEntity player = ((ServerPlayNetworkHandler) (Object) this).player;
        AuthManager rm = UniLoginFabric.runtime();
        if (player == null) {
            return;
        }
        try {
            if (rm != null) {
                rm.onPlayerQuit(player.getUuid());
            }
        } catch (Throwable t) {
            UniLoginFabric.LOG.warn("UniLogin quit hook failed: {}", t.getClass().getSimpleName());
        }
    }
}
