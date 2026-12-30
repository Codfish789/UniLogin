package io.github.codfish789.unilogin.mixin.server;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.LockedPacketFilter;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-76/81/82 server-side C2S allow/deny enforcement for locked (unauthenticated) players on
 * NeoForge 1.21.1, plus the task-73 hard movement freeze for void isolation.
 *
 * <p>Allowed while locked: keep-alive/pong/custom payload, client information (locale refresh),
 * chat + commands (guarded by ServerChatEvent / CommandEvent whitelist), teleport acknowledgements,
 * chunk batch acks, configuration ack, ping request, swing, container close, and look-only movement.
 * Everything else (including vanilla spectator teleport {@code handleTeleportToEntityPacket},
 * block/entity actions, inventory/creative, command block/structure/jigsaw, queries, abilities,
 * difficulty, chat-session update, recipe book, debug subscriptions, command tab completions) is
 * denied at HEAD and never reaches the vanilla handler.</p>
 *
 * <p>Movement: every position-changing packet from a locked void-isolated player is cancelled and
 * the player is snapped back to their private void spot immediately with their current look
 * (yaw/pitch preserved); rotation-only packets pass through so the camera can still look around.
 * The per-tick anchor enforcement in {@code Protection} is the second layer.</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow private boolean clientIsFloating;
    @Shadow private int aboveGroundTickCount;
    @Shadow private boolean clientVehicleIsFloating;
    @Shadow private int aboveGroundVehicleTickCount;

    // Vanilla tracks hovering independently of onGround, including stale vehicle state.
    @Inject(method = "tick", at = @At("HEAD"))
    private void unilogin$resetLockedFloating(CallbackInfo ci) {
        AuthManager auth = UniLoginRuntime.auth();
        if (auth == null || !auth.isLockedPlayer(unilogin$player())) {
            return;
        }
        this.clientIsFloating = false;
        this.aboveGroundTickCount = 0;
        this.clientVehicleIsFloating = false;
        this.aboveGroundVehicleTickCount = 0;
    }

    private ServerPlayer unilogin$player() {
        return ((ServerGamePacketListenerImpl) (Object) this).player;
    }

    private boolean unilogin$locked() {
        return LockedPacketFilter.shouldDenyLockedC2S(UniLoginRuntime.auth(), unilogin$player());
    }

    /**
     * task-182: HEAD injects run on the Netty thread BEFORE vanilla ensureRunningOnSameThread().
     * Never resync world state (or rotate/teleport) off the server thread: return without
     * cancelling and let vanilla re-dispatch the handler onto the server thread, where this
     * guard runs again and cancels on the server thread.
     */
    private boolean unilogin$onServerThread() {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            return auth == null || auth.isServerThread();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Hard-denied C2S handlers for locked players (H-01: handleChatSessionUpdate is allowed). */
    @Inject(method = {
            "handlePlayerInput", "handleMoveVehicle", "handleRecipeBookSeenRecipePacket",
            "handleRecipeBookChangeSettingsPacket", "handleSeenAdvancements", "handleCustomCommandSuggestions",
            "handleSetCommandBlock", "handleSetCommandMinecart", "handlePickItem", "handleRenameItem",
            "handleSetBeaconPacket", "handleSetStructureBlock", "handleSetJigsawBlock", "handleJigsawGenerate",
            "handleSelectTrade", "handleEditBook", "handleEntityTagQuery", "handleContainerSlotStateChanged",
            "handleBlockEntityTagQuery", "handleUseItem", "handleTeleportToEntityPacket", "handlePaddleBoat",
            "handleSetCarriedItem", "handlePlayerCommand", "handleInteract", "handleClientCommand",
            "handlePlaceRecipe", "handleContainerButtonClick", "handleSignUpdate", "handlePlayerAbilities",
            "handleChangeDifficulty", "handleLockDifficulty",
            "handleDebugSampleSubscription"
    }, at = @At("HEAD"), cancellable = true)
    private void unilogin$denyLockedC2S(CallbackInfo ci) {
        try {
            if (unilogin$locked()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break the play listener on a guard error
        }
    }

    /** H-01: intercept locked outbound signed chat BEFORE addPendingMessage / signature chain mutation. */
    @Inject(method = "sendPlayerChatMessage", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerChat(PlayerChatMessage message, ChatType.Bound bound, CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            ServerPlayer player = unilogin$player();
            if (auth == null || player == null) {
                return;
            }
            if ((auth.shouldFilterLockedInfo(player) || auth.shouldFilterPreVoidOutbound(player))
                    && !auth.isListSyncBypass(player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // fail open for chat dispatch exception safety
        }
    }

    /** H-01: block disallowed signed commands AFTER unpackAndApplyLastSeen + collectSignedArguments on server thread. */
    @Inject(method = "performSignedChatCommand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
            cancellable = true)
    private void unilogin$guardSignedChatCommand(ServerboundChatCommandSignedPacket packet, LastSeenMessages lastSeen,
                                                 CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            ServerPlayer player = unilogin$player();
            if (auth == null || !auth.isLockedPlayer(player)) {
                return;
            }
            if (!auth.protection().allowedLockedCommand(packet.command())) {
                ci.cancel();
                AuthManager.Session s = auth.session(player.getUUID());
                if (s != null) {
                    auth.sendGuidePublic(s, "unilogin.error.command_not_allowed");
                }
            }
        } catch (Throwable ignored) {
            ci.cancel();
        }
    }

    /** Block break / start / stop / drop actions: cancel and resend the real block state (ghost protection). */
    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            if (!unilogin$onServerThread()) {
                return; // task-182: defer to server thread (vanilla re-dispatch); never resync world state off-thread
            }
            if (LockedPacketFilter.shouldDenyLockedC2S(UniLoginRuntime.auth(), p)) {
                LockedPacketFilter.resyncBlock(p, packet.getPos());
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Block placement / right-click-on-block: cancel and resend the real block state. */
    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            if (!unilogin$onServerThread()) {
                return; // task-182: defer to server thread (vanilla re-dispatch); never resync world state off-thread
            }
            if (LockedPacketFilter.shouldDenyLockedC2S(UniLoginRuntime.auth(), p)) {
                if (packet.getHitResult() != null) {
                    LockedPacketFilter.resyncBlock(p, packet.getHitResult().getBlockPos());
                }
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Container clicks: cancel and resynchronise the vanilla inventory. */
    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            if (!unilogin$onServerThread()) {
                return; // task-182: defer to server thread (vanilla re-dispatch); never resync world state off-thread
            }
            if (LockedPacketFilter.shouldDenyLockedC2S(UniLoginRuntime.auth(), p)) {
                LockedPacketFilter.resyncInventory(p);
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Creative inventory actions: cancel and resynchronise the vanilla inventory. */
    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            if (!unilogin$onServerThread()) {
                return; // task-182: defer to server thread (vanilla re-dispatch); never resync world state off-thread
            }
            if (LockedPacketFilter.shouldDenyLockedC2S(UniLoginRuntime.auth(), p)) {
                LockedPacketFilter.resyncInventory(p);
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * task-73: hard movement freeze for locked void players. Position-changing packets are
     * cancelled and the player is teleported back to the void spot immediately (no 250ms throttle),
     * keeping the packet's look rotation; rotation-only packets pass through so look works.
     */
    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockedMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            AuthManager auth = UniLoginRuntime.auth();
            if (auth == null || !auth.isServerThread()) {
                // task-182 P0 (same root cause as 1.20.6 task-167): HEAD injects run on the Netty
                // thread BEFORE vanilla PacketUtils.ensureRunningOnSameThread(). Never
                // teleport/rotate here: onLockedMovePacket -> connection.teleport off-thread races
                // the server thread's relock teleport on ++awaitingTeleport (lost update ->
                // duplicate position id -> real client "Invalid move player packet received").
                // Return without cancelling so vanilla re-dispatches handleMovePlayer onto the
                // server thread, where this guard runs again and cancels safely.
                return;
            }
            if (p != null && auth.onLockedMovePacket(p, packet)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }

    /** task-71: late ClientSettings locale change -> immediately refresh the whole title/actionbar group. */
    @Inject(method = "handleClientInformation", at = @At("TAIL"))
    private void unilogin$onClientInformation(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            AuthManager auth = UniLoginRuntime.auth();
            if (p != null && auth != null && packet.information() != null) {
                auth.onClientLocale(p, packet.information().language());
            }
        } catch (Throwable ignored) {
        }
    }
}
