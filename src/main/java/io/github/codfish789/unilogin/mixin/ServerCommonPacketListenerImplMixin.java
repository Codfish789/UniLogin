package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.LockedPacketFilter;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Outbound isolation filter for NeoForge 20.4 / MC 1.20.4.
 *
 * <p>H-06: recursively unrolls {@code ClientboundBundlePacket} via {@link LockedPacketFilter#filterOutbound}.</p>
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
}
