package io.github.codfish789.unilogin.forge.mixin;

import java.util.List;
import java.util.UUID;

import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.forge.ForgeIsolationGuard;
import io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter;
import io.github.codfish789.unilogin.forge.MetadataView;
import io.github.codfish789.unilogin.UniLoginMod;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-85 outbound guards for locked players (1.21.1 Forge declares {@code send} on
 * {@link ServerCommonPacketListenerImpl}, the common superclass of the Play listener):
 *
 * <ul>
 *   <li><b>P1-2 pre-void:</b> world-data/entity/position packets are dropped from session start
 *       until the player has entered {@code unilogin:void} (void chunks/position then flow normally).</li>
 *   <li><b>P2 locked-info:</b> for the whole locked void episode, other-player info channels
 *       (boss bars, other chat/chat suggestions/disguised chat, death messages, tab header/footer,
 *       scoreboard/objectives/scores/teams) and vanilla join/leave system messages are dropped;
 *       player-list/remove packets are rewritten entry-by-entry to SELF only. Dropped info packets
 *       are buffered and replayed after authentication together with a full player-list snapshot.</li>
 * </ul>
 *
 * Only packets for a live {@link ServerGamePacketListenerImpl} with a non-null {@link ServerPlayer}
 * are inspected; login/configuration listeners are untouched. Failures never propagate into the
 * vanilla network pipeline.
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerImplMixin {

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterSend(Packet<?> packet, CallbackInfo ci) {
        unilogin$filterLockedOutbound(packet, ci);
    }

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterSendWithListener(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        unilogin$filterLockedOutbound(packet, ci);
        if (!ci.isCancelled()) {
            MetadataView.record(this, packet);
        }
    }

    private void unilogin$filterLockedOutbound(Packet<?> packet, CallbackInfo ci) {
        try {
            if (packet == null || !((Object) this instanceof ServerGamePacketListenerImpl sgl)) {
                return;
            }
            ServerPlayer player = sgl.player;
            if (player == null) {
                return;
            }
            UUID self = player.getUUID();
            if (ForgeIsolationGuard.shouldFilterPreVoidOutbound(player, packet)
                    && ForgeLockedPacketFilter.shouldDropPreVoid(packet)) {
                ci.cancel();
                return;
            }
            if (ForgeIsolationGuard.shouldFilterLockedInfo(player)) {
                if (packet instanceof ClientboundPlayerInfoUpdatePacket pl) {
                    boolean hasSelf = false;
                    boolean hasOther = false;
                    for (ClientboundPlayerInfoUpdatePacket.Entry e : pl.entries()) {
                        if (self.equals(e.profileId())) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        ForgeIsolationGuard.captureInfo(self, pl);
                        if (hasSelf) {
                            ServerPlayer me = player;
                            sgl.send(new ClientboundPlayerInfoUpdatePacket(pl.actions(), List.of(me)));
                        }
                    }
                    return;
                }
                if (packet instanceof ClientboundPlayerInfoRemovePacket pr) {
                    List<UUID> keep = new java.util.ArrayList<>();
                    for (UUID u : pr.profileIds()) {
                        if (self.equals(u)) {
                            keep.add(u);
                        }
                    }
                    if (keep.size() != pr.profileIds().size()) {
                        ci.cancel();
                        ForgeIsolationGuard.captureInfo(self, pr);
                        if (!keep.isEmpty()) {
                            sgl.send(new ClientboundPlayerInfoRemovePacket(keep));
                        }
                    }
                    return;
                }
                if (ForgeIsolationGuard.isJoinLeaveSystemMessage(packet)) {
                    ci.cancel();
                    return;
                }
                if (ForgeLockedPacketFilter.shouldDropLockedInfo(packet)) {
                    ci.cancel();
                    if (ForgeLockedPacketFilter.isLockedMetadataPacket(packet)) {
                        // task-205: never buffer team/objective/score/display/bossbar for replay;
                        // auth resync clears the client model and sends current state once.
                        return;
                    }
                    ForgeIsolationGuard.captureInfo(self, packet);
                    return;
                }
            }
        } catch (Throwable t) {
            // never let filtering fault propagate into vanilla networking
        }
    }
}
