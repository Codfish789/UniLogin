package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter;

import io.netty.channel.ChannelHandlerContext;

import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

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
 * <p>Every inbound packet on a server connection passes through
 * {@code Connection.channelRead0(ChannelHandlerContext, Packet)}. When the listener is a
 * {@link ServerGamePacketListenerImpl} and its player is locked (or still in the pre-void join
 * window), ONLY the minimal allow-list in {@link LockedPacketFilter#shouldDropLockedC2S} reaches
 * vanilla handlers. This blocks, in particular, the vanilla spectator-teleport-to-entity packet
 * ({@code ServerboundTeleportToEntityPacket}) that would otherwise teleport a locked void spectator
 * to an authenticated player and stream overworld chunks/entities, plus creative inventory,
 * container clicks, block-entity/NBT queries, command-block/structure edits, abilities, recipes,
 * books, signs, vehicle movement, inventory picks, etc.</p>
 *
 * <p>1.18.2: the runtime field name of {@code Connection.packetListener} is the SRG name
 * {@code f_129470_} (verified against the 1.18.2 SRG server jar); the shadow is declared with
 * that exact runtime name so no field refmap entry is needed. {@code channelRead0} keeps its
 * official name in the 1.18.2 Forge runtime (verified by javap).</p>
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    @Shadow(aliases = "packetListener")
    private PacketListener f_129470_;

    @Inject(
            method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false)
    private void unilogin$filterLockedInbound(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        try {
            PacketListener listener = this.f_129470_;
            if (listener instanceof ServerGamePacketListenerImpl) {
                ServerPlayer player = ((ServerGamePacketListenerImpl) listener).player;
                AuthManager rm = UniLoginMod.runtime();
                if (player != null && rm != null && rm.isLocked(player.getUUID())
                        && ForgeLockedPacketFilter.shouldDropLockedC2S(packet)) {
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
