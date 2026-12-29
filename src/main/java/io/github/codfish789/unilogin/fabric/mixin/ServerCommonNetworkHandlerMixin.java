package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.common.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkSentS2CPacket;
import net.minecraft.network.packet.s2c.play.StartChunkSendS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.2 networking adaptation: in 1.20.2 the outbound {@code sendPacket}, {@code onClientOptions},
 * {@code onPong} and {@code onResourcePackStatus} handlers live on {@link ServerCommonNetworkHandler}
 * (the shared configuration/play superclass) instead of {@code ServerPlayNetworkHandler}. The play
 * filter only degrades to a no-op for non-play (configuration) handlers; all filtering, locale
 * refresh and locked-packet denials remain identical to the 1.20.1-Fabric implementation for a
 * {@link ServerPlayNetworkHandler}.
 */
@Mixin(ServerCommonNetworkHandler.class)
public abstract class ServerCommonNetworkHandlerMixin {
    private boolean unilogin$inLockedPlay() {
        if (!((Object) this instanceof ServerPlayNetworkHandler sph) || sph.player == null) {
            return false;
        }
        UniLoginServer s = UniLoginServer.peek();
        return s != null && s.isLockedPlayer(sph.player);
    }

    /**
     * task-76/82 outbound isolation filter (all locked void episodes) — 1.20.2 common handler.
     * PlayerList/PlayerRemove are rewritten entry-by-entry to SELF only; other-player info
     * channels and join/leave GameMessages are dropped while locked; the pre-void window drops
     * world-data/entity/block/particle/sound/map/border/position packets until void entry.
     */
    @Inject(method = "send(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/PacketCallbacks;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, net.minecraft.network.PacketCallbacks callbacks, CallbackInfo ci) {
        try {
            if (!((Object) this instanceof ServerPlayNetworkHandler sph)) {
                return;
            }
            ServerPlayerEntity player = sph.player;
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            // Optional E2E diagnostic (-Dunilogin.debug.outbound=true): proves whether 1.20.2 chunk
            // data/batches are generated before void (must be filtered) or after void (must pass);
            // silent in production. (The 1.20.2 raw library cannot decode map_chunk itself.)
            if (Boolean.getBoolean("unilogin.debug.outbound")
                    && (packet instanceof ChunkDataS2CPacket || packet instanceof StartChunkSendS2CPacket
                    || packet instanceof ChunkSentS2CPacket)) {
                try {
                    String tag = packet instanceof ChunkDataS2CPacket ? "ChunkData"
                            : packet instanceof StartChunkSendS2CPacket ? "BatchStart" : "BatchFinished";
                    System.out.println("[UniLogin][diag] " + tag + " player=" + player.getName().getString()
                            + " dim=" + player.getWorld().getRegistryKey().getValue()
                            + " locked=" + s.isLockedPlayer(player)
                            + " preFilter=" + s.shouldFilterPreVoidOutbound(player)
                            + " infoFilter=" + s.shouldFilterLockedInfo(player));
                } catch (Throwable ignored) {
                    // diagnostics only
                }
            }
            // 1.20.2 kick/restore drain: restoreFromVoid teleports the server-side player back to
            // the overworld while the client is about to be disconnected. Suppress the Respawn
            // (and the pre-void filter below already drops PositionLook/chunks) so the locked
            // client never sends TeleportConfirm while the server closes the socket (which
            // otherwise RSTs the queue and can drop the kick packet, raw69 flake).
            if (s.isIsolationVoidDisconnecting(player) && packet instanceof PlayerRespawnS2CPacket) {
                ci.cancel();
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

    /** task-76: deny pong/common packets from locked players (common handler in 1.20.2). */
    @Inject(method = "onPong", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPong(CommonPongC2SPacket packet, CallbackInfo ci) {
        if (unilogin$inLockedPlay()) {
            ci.cancel();
        }
    }

    /** task-76: deny resource-pack status from locked players (common handler in 1.20.2). */
    @Inject(method = "onResourcePackStatus", at = @At("HEAD"), cancellable = true)
    private void unilogin$onResourcePackStatus(ResourcePackStatusC2SPacket packet, CallbackInfo ci) {
        if (unilogin$inLockedPlay()) {
            ci.cancel();
        }
    }
}
