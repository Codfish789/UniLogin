package io.github.codfish789.unilogin.neoforge.mixin;

import io.github.codfish789.unilogin.neoforge.LockedPacketFilter;
import io.github.codfish789.unilogin.neoforge.UniLoginServer;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4.1 adaptation of the task-76/82 security filters.
 *
 * <p>In 26.4.1 {@code send}, {@code handlePong}, {@code handleResourcePackResponse} and the new
 * {@code handleCustomClickAction}/{@code handleCookieResponse} live on the shared
 * {@link ServerCommonPacketListenerImpl} (not on {@code ServerGamePacketListenerImpl}). The same
 * guards are therefore injected here and only act for play-phase handlers of a locked
 * unauthenticated session; configuration/login phase handling is untouched. The handler-shape
 * filter is complemented by the deny-by-default C2S allow-list gate in
 * {@code ServerPlayNetworkHandlerMixin.shouldHandleMessage}.</p>
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerMixin {
    /** true only for the play handler of an unauthenticated locked player. */
    private boolean unilogin$lockedPlayConnection() {
        if (!((Object) this instanceof ServerGamePacketListenerImpl sph)) {
            return false;
        }
        UniLoginServer s = UniLoginServer.peek();
        if (s == null) {
            return false;
        }
        try {
            ServerPlayer player = sph.player;
            return player != null && s.isLockedPlayer(player);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** task-76: Pong C2S carries no game data and is denied while locked (allow-list policy). */
    @Inject(method = "handlePong", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPong(ServerboundPongPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    /** task-76: resource-pack status C2S is denied while locked (no world/asset side channels). */
    @Inject(method = "handleResourcePackResponse", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyResourcePackStatus(ServerboundResourcePackPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    /** 26.4.1: custom click actions (dialogs etc.) are denied while locked. */
    @Inject(method = "handleCustomClickAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyCustomClickAction(ServerboundCustomClickActionPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    /**
     * task-76/82 outbound isolation filter (all locked void episodes). 26.4.1 funnels every send
     * through {@code send(Packet, ChannelFutureListener)} ({@code send(Packet)} delegates here), so
     * the filter is injected on that overload.
     */
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, ChannelFutureListener callbacks, CallbackInfo ci) {
        try {
            if (!((Object) this instanceof ServerGamePacketListenerImpl sph)) {
                return;
            }
            ServerPlayer player = sph.player;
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
                    return;
                }
            }
            LockedPacketFilter.recordMetadata(sph, packet);
        } catch (Throwable ignored) {
            // never let filtering fault propagate into vanilla networking
        }
    }
}
