package io.github.codfish789.unilogin.fabric.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.PacketCallbacks;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.common.ResourcePackStatusC2SPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.6 adaptation of the 1.20.1-Fabric task-76/82 security filters.
 *
 * <p>In 1.20.6 {@code sendPacket}, {@code onPong} and {@code onResourcePackStatus} live on the
 * shared {@link ServerCommonNetworkHandler} (not on {@code ServerPlayNetworkHandler}). The same
 * guards are therefore injected here and only act for play-phase handlers of a locked
 * unauthenticated session; configuration-phase handling of unrelated players is untouched.</p>
 */
@Mixin(ServerCommonNetworkHandler.class)
public abstract class ServerCommonNetworkHandlerMixin {
    @Shadow
    protected abstract GameProfile getProfile();

    /** true only for the play handler of an unauthenticated locked player. */
    private boolean unilogin$lockedPlayConnection() {
        if (!((Object) this instanceof ServerPlayNetworkHandler)) {
            return false;
        }
        UniLoginServer s = UniLoginServer.peek();
        if (s == null) {
            return false;
        }
        try {
            return s.isLockedProfile(this.getProfile());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** task-76: Pong C2S carries no game data and is denied while locked (allowlist policy). */
    @Inject(method = "onPong", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPong(CommonPongC2SPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    /** task-76: resource-pack status C2S is denied while locked (no world/asset side channels). */
    @Inject(method = "onResourcePackStatus", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyResourcePackStatus(ResourcePackStatusC2SPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    /**
     * task-76/82 outbound isolation filter (all locked void episodes). Moved from
     * {@code ServerPlayNetworkHandler.sendPacket} to the common handler for 1.20.6.
     */
    @Inject(method = "send(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/PacketCallbacks;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, PacketCallbacks callbacks, CallbackInfo ci) {
        try {
            if (!((Object) this instanceof ServerPlayNetworkHandler sph)) {
                return;
            }
            ServerPlayerEntity player = sph.player;
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            if (LockedPacketFilter.shouldDropPreVoid(packet) && s.shouldFilterPreVoidOutbound(player)) {
                ci.cancel();
                return;
            }
            if (s.shouldFilterLockedInfo(player) && !s.isIsolationListSyncBypass(player)) {
                Packet<?> filtered = LockedPacketFilter.filterLockedInfo(packet, player);
                if (filtered != packet) {
                    ci.cancel();
                    if (filtered != null) {
                        sph.send(filtered, callbacks);
                    }
                }
            }
        } catch (Throwable ignored) {
            // never let filtering fault propagate into vanilla networking
        }
    }
}
