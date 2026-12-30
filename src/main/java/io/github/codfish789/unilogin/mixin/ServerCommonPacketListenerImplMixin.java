package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.LockedPacketFilter;
import io.github.codfish789.unilogin.protocol.NetworkHandler;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.network.custom.payload.SimplePayload;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Outbound isolation filter &amp; NeoForge 20.2 inbound payload dispatch on
 * {@code ServerCommonPacketListenerImpl}.
 *
 * <p>H-06: recursively unrolls {@code ClientboundBundlePacket} via {@link LockedPacketFilter#filterOutbound}.</p>
 * <p>H-07: copies inbound {@code SimplePayload} bytes safely on the Netty thread and dispatches
 * {@code NetworkHandler.dispatchServerPayload} onto the main server thread via {@code server.execute}.</p>
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final ThreadLocal<Boolean> UNILOGIN_REENTRANT_SEND = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutbound(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        if (Boolean.TRUE.equals(UNILOGIN_REENTRANT_SEND.get())) {
            return;
        }
        try {
            Object selfListener = (Object) this;
            if (!(selfListener instanceof ServerGamePacketListenerImpl gameListener)) {
                return;
            }
            ServerPlayer player = gameListener.player;
            if (player == null || packet == null) {
                return;
            }
            AuthManager auth = UniLoginRuntime.auth();
            if (auth == null) {
                return;
            }
            boolean preVoid = auth.shouldFilterPreVoidOutbound(player);
            boolean lockedInfo = (auth.shouldFilterLockedInfo(player) || preVoid)
                    && !auth.isIsolationListSyncBypass(player);
            if (!lockedInfo && !preVoid) {
                LockedPacketFilter.recordMetadata(this, packet);
                return;
            }
            LockedPacketFilter.FilterOutcome outcome = LockedPacketFilter.filterOutbound(packet, player, lockedInfo, preVoid);
            if (outcome.action == LockedPacketFilter.FilterOutcome.Action.REPLACE && outcome.replacement != null) {
                LockedPacketFilter.recordMetadata(this, outcome.replacement);
            }
            if (outcome.action == LockedPacketFilter.FilterOutcome.Action.DROP) {
                ci.cancel();
            } else if (outcome.action == LockedPacketFilter.FilterOutcome.Action.REPLACE && outcome.replacement != null) {
                ci.cancel();
                UNILOGIN_REENTRANT_SEND.set(Boolean.TRUE);
                try {
                    gameListener.send(outcome.replacement, listener);
                } finally {
                    UNILOGIN_REENTRANT_SEND.set(Boolean.FALSE);
                }
            }
        } catch (Throwable t) {
            LOG.error("UniLogin outbound isolation filter failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * H-07: Server-side inbound payload dispatch (NeoForge 20.2 transport).
     * Copies payload bytes safely on the Netty thread, cancels vanilla handling, and dispatches
     * onto the main server thread via {@code server.execute(...)}.
     */
    @Inject(method = "handleCustomPayload", at = @At("HEAD"), cancellable = true)
    private void unilogin$handleCustomPayload(ServerboundCustomPayloadPacket packet, CallbackInfo ci) {
        try {
            if (packet == null) {
                return;
            }
            CustomPacketPayload payload = packet.payload();
            if (!(payload instanceof SimplePayload simple) || !NetworkHandler.CHANNEL_NAME.equals(simple.id())) {
                return;
            }
            Object selfListener = (Object) this;
            if (selfListener instanceof ServerGamePacketListenerImpl game && game.player != null) {
                ci.cancel();
                final NetworkHandler.ExtractedFrame frame = NetworkHandler.extractPayload(simple);
                if (frame != null) {
                    final ServerPlayer target = game.player;
                    MinecraftServer srv = target.getServer();
                    if (srv != null && !srv.isSameThread()) {
                        srv.execute(() -> NetworkHandler.dispatchServerPayload(target, frame));
                    } else {
                        NetworkHandler.dispatchServerPayload(target, frame);
                    }
                }
            }
        } catch (Throwable t) {
            LOG.error("UniLogin inbound payload dispatch failed: {}", t.getClass().getSimpleName());
        }
    }
}
