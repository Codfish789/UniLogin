package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.forge.ForgeIsolationGuard;
import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 2026-12-25 server-side network guards for locked (unauthenticated) players on 1.20.4-Forge:
 *
 * <ul>
 *   <li><b>P0-1 C2S allow-list:</b> {@code shouldHandleMessage} is the central gate used by
 *       {@code Connection.channelRead0} before any packet is dispatched. For a locked player only
 *       {@link IsolationSecurityPolicy#LOCKED_C2S_ALLOW} may pass (auth payload, chat command /
 *       chat / tab-request with their existing guards, keep-alive, teleport ack, ClientSettings).
 *       Every movement/interaction/creative/query/spectate packet is denied at HEAD, before any
 *       handler runs; interaction packets additionally schedule an authoritative block/inventory
 *       resync so no ghost remains. A vanilla spectator-teleport-to-entity packet is also
 *       explicitly cancelled at {@code handleTeleportToEntityPacket} as defence in depth.</li>
 *   <li><b>Hard freeze:</b> {@code ServerboundMovePlayerPacket} is passed to
 *       {@code handleMovePlayer} only so that this guard can distinguish look-only (allowed,
 *       camera turns normally, anchor rotation follows) from position-changing packets (cancelled
 *       and snapped back immediately to the anchor, preserving the new look; no 250ms throttle).
 *       Locked players are frozen by the server exactly like client-Mod players.</li>
 *   <li><b>Late ClientSettings:</b> TAIL of {@code handleClientInformation} reports the language
 *       to the runtime so late/updated locales refresh the whole reminder group immediately.</li>
 *   <li><b>Locked Tab completion:</b> the existing HEAD cancellation of
 *       {@code handleCustomCommandSuggestions} stays (packet is on the allow-list solely so this
 *       guard can drop the completion without any command/player-name exposure).</li>
 * </ul>
 *
 * <p>All handlers check the player's live lock state per packet and never cache it. New dual
 * official/SRG names are cross-checked against the 1.20.4 TSRG and pinned by
 * {@code MixinWiringTest}; the pre-existing suggestion guard keeps its refmap mapping.</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    /** C2S allow-list gate (called by Connection.channelRead0 before packet dispatch). */
    @Inject(method = {"shouldHandleMessage", "m_294638_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$lockedC2SGate(Packet<?> packet, CallbackInfoReturnable<Boolean> cir) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (player == null) {
                return;
            }
            AuthManager rm = UniLoginMod.runtime();
            if (rm == null || !rm.isLocked(player.getUUID())) {
                return;
            }
            String name = packet == null ? null : packet.getClass().getSimpleName();
            // Position packets (1.20.4 uses the nested ServerboundMovePlayerPacket.Pos/Rot/PosRot
            // subclasses, so this MUST be an instanceof check, not a simple-name comparison) are
            // handed to the dedicated hard-freeze guard, which allows look-only packets through
            // and cancels+snaps everything that changes position.
            if (packet instanceof ServerboundMovePlayerPacket) {
                return;
            }
            if (IsolationSecurityPolicy.isLockedC2SAllowed(name)) {
                return;
            }
            // Denied before any handler: schedule ghost resync for interaction packets.
            ForgeIsolationGuard.onDeniedPacket(player, packet);
            cir.setReturnValue(false);
        } catch (Throwable t) {
            LOG.error("UniLogin C2S allow-list guard failed: {}", t.getClass().getName());
            try {
                ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
                AuthManager rm = UniLoginMod.runtime();
                if (player != null && rm != null && rm.isLocked(player.getUUID())) {
                    cir.setReturnValue(false);
                }
            } catch (Throwable ignored) {
                // if lock state cannot be resolved, leave vanilla handling to its own checks
            }
        }
    }

    /**
     * [H-01] Suppresses outbound signed player chat for locked players BEFORE vanilla increments
     * {@code nextChatIndex} or appends to {@code lastSeenMessages.addPending()}, preventing chat
     * signature chain desync on subsequent messages.
     */
    @Inject(method = {"sendPlayerChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            "m_245431_(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/network/chat/ChatType$Bound;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$suppressLockedPlayerChat(PlayerChatMessage message, ChatType.Bound boundChatType, CallbackInfo ci) {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeIsolationGuard.shouldFilterLockedInfo(p)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // never break vanilla signed chat state
        }
    }

    /**
     * [H-01] Intercepts disallowed signed commands on the server thread AFTER vanilla has already
     * validated last-seen messages and consumed signed arguments, just before dispatch.
     */
    @Inject(method = {"performChatCommand(Lnet/minecraft/network/protocol/game/ServerboundChatCommandPacket;Lnet/minecraft/network/chat/LastSeenMessages;)V",
            "m_246958_(Lnet/minecraft/network/protocol/game/ServerboundChatCommandPacket;Lnet/minecraft/network/chat/LastSeenMessages;)V"},
            at = {
                    @At(value = "INVOKE", target = "Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
                    @At(value = "INVOKE", target = "Lnet/minecraft/commands/Commands;m_242674_(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V")
            }, cancellable = true, remap = false)
    private void unilogin$blockLockedSignedCommand(ServerboundChatCommandPacket packet, LastSeenMessages lastSeen, CallbackInfo ci) {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeIsolationGuard.shouldBlockLockedCommand(p, packet == null ? null : packet.command())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin signed command guard failed: {}", t.getClass().getName());
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeLoginGuard.isLocked(p)) {
                ci.cancel();
            }
        }
    }

    /** P0: vanilla spectator teleport-to-entity must never run for a locked spectator. */
    @Inject(method = {"handleTeleportToEntityPacket", "m_6936_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyTeleportToEntity(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            AuthManager rm = UniLoginMod.runtime();
            if (player != null && rm != null && rm.isLocked(player.getUUID())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin spectate guard failed: {}", t.getClass().getName());
            ci.cancel(); // fail closed for the spectate leak path
        }
    }

    /**
     * Hard freeze: look-only passes (anchor rotation follows); any position change snaps back.
     *
     * <p><b>2026-12-26 task-195 P0 (audit ADDENDUM14 A, same root cause as NeoForge task-167):</b>
     * this HEAD injection runs on the Netty thread <em>before</em> vanilla's
     * {@code PacketUtils.ensureRunningOnSameThread}. We must NOT cancel, teleport or mutate any
     * player state on that thread: {@code snap()} -&gt; {@code connection.teleport(...)} racing the
     * server thread's relock teleport on {@code ++awaitingTeleport} can lose an update and emit two
     * position packets with the same id; the real client then answers the second
     * {@code accept_teleportation} against a cleared {@code awaitingPositionFromClient} and is
     * kicked with "Invalid move player packet received". So: decide via {@link MoveGuardPolicy}
     * first; off the server thread simply return without cancelling so vanilla
     * {@code ensureRunningOnSameThread} re-dispatches {@code handleMovePlayer} (bytecode-verified:
     * {@code executeIfPossible(() -> { if (shouldHandleMessage(packet)) packet.handle(listener); })})
     * onto the server thread, where this injection runs again and may safely cancel + snap.
     * Unlocked players always pass through untouched. {@code ForgeIsolationGuard.handleLockedMove}
     * repeats the same-thread check as defence in depth.</p>
     */
    @Inject(method = {"handleMovePlayer", "m_7185_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$handleLockedMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (player == null) {
                return;
            }
            AuthManager rm = UniLoginMod.runtime();
            if (rm == null || !rm.isLocked(player.getUUID())) {
                return; // unlocked: vanilla handles the packet (PASS)
            }
            boolean onServerThread = player.getServer() != null && player.getServer().isSameThread();
            if (MoveGuardPolicy.decide(true, onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) {
                // Netty thread: return WITHOUT cancel/teleport/state mutation; vanilla
                // ensureRunningOnSameThread re-dispatches this handler on the server thread.
                return;
            }
            if (ForgeIsolationGuard.handleLockedMove(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin move guard failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Late/updated ClientSettings: report the client language to the runtime (locale refresh). */
    @Inject(method = {"handleClientInformation", "m_9844_"}, at = @At("TAIL"), remap = false)
    private void unilogin$onClientInformation(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        try {
            ForgeIsolationGuard.onClientSettings(((ServerGamePacketListenerImpl) (Object) this).player);
        } catch (Throwable ignored) {
            // never break vanilla settings handling
        }
    }

    @Inject(method = "handleCustomCommandSuggestions", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCommandSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeLoginGuard.isLocked(player)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Fail-closed for suggestions: a guard fault must not expose command/player names.
            LOG.error("UniLogin tab-completion guard failed: {}", t.getClass().getName());
            ci.cancel();
        }
    }
}
