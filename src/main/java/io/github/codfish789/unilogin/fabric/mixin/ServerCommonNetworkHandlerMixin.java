package io.github.codfish789.unilogin.fabric.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.common.CookieResponseC2SPacket;
import net.minecraft.network.packet.c2s.common.CustomClickActionC2SPacket;
import net.minecraft.network.packet.c2s.common.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRemoveS2CPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 1.21.11 adaptation of the 1.20.1-Fabric task-76/82 security filters.
 *
 * <p>In 1.21.11 {@code sendPacket}, {@code send(Packet, ChannelFutureListener)}, {@code onPong},
 * {@code onResourcePackStatus}, {@code onCookieResponse} and {@code onCustomClickAction} live on
 * the shared {@link ServerCommonNetworkHandler} (not on {@code ServerPlayNetworkHandler}). The
 * same guards are therefore injected here and only act for play-phase handlers of a locked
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

    /** 1.21.11 additions: dialog click actions and cookie responses are not allowed while locked. */
    @Inject(method = "onCustomClickAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyCustomClickAction(CustomClickActionC2SPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    @Inject(method = "onCookieResponse", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyCookieResponse(CookieResponseC2SPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayConnection()) {
            ci.cancel();
        }
    }

    /**
     * task-76/82 outbound isolation filter (all locked void episodes). Moved from
     * {@code ServerPlayNetworkHandler.sendPacket} to the common handler; 1.21.11's
     * {@code send(Packet, ChannelFutureListener)} is the lowest-level play outbound hook.
     */
    @Inject(method = "send(Lnet/minecraft/network/packet/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, io.netty.channel.ChannelFutureListener callbacks, CallbackInfo ci) {
        try {
            if (!((Object) this instanceof ServerPlayNetworkHandler sph)) {
                return;
            }
            ServerPlayerEntity player = sph.player;
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            if (s.shouldFilterLockedInfo(player) && !s.isIsolationListSyncBypass(player)) {
                if (packet instanceof PlayerListS2CPacket pl) {
                    UUID self = player.getUuid();
                    boolean hasSelf = false;
                    boolean hasOther = false;
                    for (PlayerListS2CPacket.Entry e : pl.getEntries()) {
                        if (self.equals(e.profileId())) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        if (hasSelf) {
                            PlayerListS2CPacket selfOnly = new PlayerListS2CPacket(pl.getActions(), List.of(player));
                            sph.sendPacket(selfOnly);
                        }
                    }
                    return;
                }
                if (packet instanceof PlayerRemoveS2CPacket pr) {
                    UUID self = player.getUuid();
                    List<UUID> keep = new ArrayList<>();
                    for (UUID u : pr.profileIds()) {
                        if (self.equals(u)) {
                            keep.add(u);
                        }
                    }
                    if (keep.size() != pr.profileIds().size()) {
                        ci.cancel();
                        if (!keep.isEmpty()) {
                            sph.sendPacket(new PlayerRemoveS2CPacket(keep));
                        }
                    }
                    return;
                }
                if (packet instanceof GameMessageS2CPacket gm && LockedPacketFilter.isOtherPlayerJoinLeaveMessage(gm)) {
                    ci.cancel();
                    return;
                }
                if (LockedPacketFilter.shouldDropLockedInfo(packet)) {
                    ci.cancel();
                    return;
                }
            }
            if (s.shouldFilterPreVoidOutbound(player) && LockedPacketFilter.shouldDropPreVoid(packet)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let filtering fault propagate into vanilla networking
        }
    }
}
