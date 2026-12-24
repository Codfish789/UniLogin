package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.common.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRemoveS2CPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * task-89 (Minecraft 1.20.4) common-handler guards for locked (unauthenticated) players.
 *
 * <p><b>Outbound isolation filter.</b> 1.20.4 declares {@code sendPacket(Packet)} on
 * {@link ServerCommonNetworkHandler} (not on {@code ServerPlayNetworkHandler}), so the task-76/82
 * outbound filter is injected here and only acts when {@code this} is a play-phase handler:</p>
 * <ul>
 *   <li>{@code PlayerListS2CPacket} / {@code PlayerRemoveS2CPacket} are rewritten entry-by-entry to
 *       SELF only (mixed self+others -&gt; self-only packet; others-only -&gt; dropped; self-only -&gt;
 *       allowed).</li>
 *   <li>other-player info channels (Team/BossBar/Scoreboard/other chat/chat suggestions/tab header/
 *       death messages) and vanilla join/leave system messages are dropped while locked.</li>
 *   <li>during the pre-void join window, world-data/entity/block/particle/sound/map/world-border/
 *       position packets are dropped (task-76 P1-2); once isolationVoidActive is set (before the
 *       void teleport packets) the pre-void filter is off and void chunks/position arrive.</li>
 *   <li>authentication re-sends the full player list and disables these filters; /logout hides
 *       other players again.</li>
 * </ul>
 *
 * <p><b>Common C2S deny.</b> 1.20.2+ moved {@code CommonPongC2SPacket} and
 * {@code ResourcePackStatusC2SPacket} to {@code c2s/common}, handled by
 * {@link ServerCommonNetworkHandler} instead of the play handler. They are denied at HEAD for
 * locked play-phase players so the locked C2S allow-list remains deny-by-default on 1.20.4
 * (KeepAlive / onKeepAlive is untouched and allow-listed).</p>
 */
@Mixin(ServerCommonNetworkHandler.class)
public abstract class ServerCommonNetworkHandlerMixin {
    private ServerPlayerEntity unilogin$playPlayer() {
        try {
            if ((Object) this instanceof ServerPlayNetworkHandler play) {
                return play.player;
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla networking
        }
        return null;
    }

    private boolean unilogin$lockedPlayPlayer() {
        try {
            ServerPlayerEntity p = unilogin$playPlayer();
            UniLoginServer s = UniLoginServer.peek();
            return p != null && s != null && s.isLockedPlayer(p);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Inject(method = "sendPacket(Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, CallbackInfo ci) {
        try {
            ServerPlayerEntity player = unilogin$playPlayer();
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            ServerPlayNetworkHandler handler = (ServerPlayNetworkHandler) (Object) this;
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
                            handler.sendPacket(selfOnly);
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
                            handler.sendPacket(new PlayerRemoveS2CPacket(keep));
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

    @Inject(method = "onPong", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPong(CommonPongC2SPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayPlayer()) {
            ci.cancel();
        }
    }

    @Inject(method = "onResourcePackStatus", at = @At("HEAD"), cancellable = true)
    private void unilogin$onResourcePackStatus(ResourcePackStatusC2SPacket packet, CallbackInfo ci) {
        if (unilogin$lockedPlayPlayer()) {
            ci.cancel();
        }
    }
}
