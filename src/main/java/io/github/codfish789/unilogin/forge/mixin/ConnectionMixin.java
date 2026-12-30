package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.forge.LockedPacketFilter;

import io.netty.channel.ChannelHandlerContext;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.INetHandler;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.ServerPlayNetHandler;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-76 P0-1 C2S deny-by-default at the single network read choke point.
 *
 * <p>Every inbound packet on a server connection passes through 1.16.5
 * {@code NetworkManager.channelRead0(ChannelHandlerContext, IPacket)}. When the listener is a
 * {@link ServerPlayNetHandler} and its player is locked (or still in the pre-void join window),
 * ONLY the minimal allow-list in {@link LockedPacketFilter#shouldDropLockedC2S} reaches vanilla
 * handlers. This blocks, in particular, the vanilla spectator-teleport-to-entity packet
 * ({@code CSpectatePacket}) that would otherwise teleport a locked void spectator to an
 * authenticated player and stream overworld chunks/entities, plus creative inventory, container
 * clicks, block-entity/NBT queries, command-block/structure edits, abilities, recipes, books,
 * signs, vehicle movement, inventory picks, etc.</p>
 *
 * <p>On 1.16.5 the runtime field name of {@code NetworkManager.packetListener} is the SRG name
 * {@code field_150744_m}; the shadow is declared with that exact runtime name so no field refmap
 * entry is needed (same technique as the 1.17.1 branch). {@code channelRead0} is not obfuscated in
 * SRG, so the method name needs no refmap entry either.</p>
 */
@Mixin(NetworkManager.class)
public abstract class ConnectionMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    @Shadow(aliases = "packetListener")
    private INetHandler field_150744_m;

    @Inject(
            method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/IPacket;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void unilogin$filterLockedInbound(ChannelHandlerContext ctx, IPacket<?> packet, CallbackInfo ci) {
        try {
            INetHandler listener = this.field_150744_m;
            if (listener instanceof ServerPlayNetHandler) {
                ServerPlayerEntity player = ((ServerPlayNetHandler) listener).player;
                AuthManager rm = UniLoginMod.runtime();
                if (player != null && rm != null && rm.isLockedOrPreVoid(player.getUUID())
                        && LockedPacketFilter.shouldDropLockedC2S(packet)) {
                    ci.cancel();
                }
            }
        } catch (Throwable t) {
            // Fail-closed for inbound play packets while a guard fault is active is impossible to
            // decide without the player; log and let vanilla proceed (the separate handler-level
            // guards — movement freeze, tab completion, commands, events — still apply).
            LOG.error("UniLogin inbound packet guard failed: {}", t.getClass().getSimpleName());
        }
    }
}
