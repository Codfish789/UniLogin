package io.github.codfish789.unilogin.mixin.server;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.LockedPacketFilter;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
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
    private ServerPlayer unilogin$player() {
        return ((ServerGamePacketListenerImpl) (Object) this).player;
    }

    private boolean unilogin$locked() {
        return LockedPacketFilter.shouldDenyLockedC2S(UniLoginRuntime.auth(), unilogin$player());
    }

    /** Hard-denied C2S handlers for locked players (all but the specially handled ones below). */
    @Inject(method = {
            "handleBlockEntityTagQuery", "handleBundleItemSelectedPacket", "handleChangeDifficulty",
            "handleChangeGameMode", "handleChatSessionUpdate", "handleClientCommand",
            "handleContainerButtonClick", "handleContainerSlotStateChanged", "handleCookieResponse",
            "handleCustomClickAction", "handleCustomCommandSuggestions", "handleDebugSubscriptionRequest",
            "handleEditBook", "handleEntityTagQuery", "handleInteract", "handleJigsawGenerate",
            "handleLockDifficulty", "handleMoveVehicle", "handlePaddleBoat", "handlePickItemFromBlock",
            "handlePickItemFromEntity", "handlePlaceRecipe", "handlePlayerAbilities", "handlePlayerCommand",
            "handlePlayerInput", "handleRecipeBookChangeSettingsPacket", "handleRecipeBookSeenRecipePacket",
            "handleRenameItem", "handleResourcePackResponse", "handleSeenAdvancements", "handleSelectTrade",
            "handleSetBeaconPacket", "handleSetCarriedItem", "handleSetCommandBlock",
            "handleSetCommandMinecart", "handleSetJigsawBlock", "handleSetStructureBlock",
            "handleSetTestBlock", "handleSignUpdate", "handleTeleportToEntityPacket",
            "handleTestInstanceBlockAction", "handleUseItem"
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

    /** Block break / start / stop / drop actions: cancel and resend the real block state (ghost protection). */
    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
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
            if (p == null || auth == null) {
                return;
            }
            // task-251 P2: this HEAD inject runs on the Netty thread BEFORE vanilla's
            // PacketUtils.ensureRunningOnSameThread(). Calling onLockedMovePacket() here invokes
            // ServerGamePacketListenerImpl.teleport() (++awaitingTeleport / awaitingPositionFromClient)
            // off-thread; it races with the server thread's /logout relock teleport -> two position
            // packets can share one id -> the client's second accept_teleportation hits vanilla
            // "Invalid move player packet received". Policy: PASS when unlocked; DEFER (return
            // without cancelling/mutating) off-thread so vanilla ensureRunningOnSameThread
            // re-dispatches handleMovePlayer onto the server thread; only HANDLE_NOW (locked +
            // server thread) may cancel/snap. task-178's movedBeyond gate in onLockedMovePacket is
            // unchanged (only actually-moved positions are snapped; unchanged PosRot passes).
            boolean locked = auth.isLocked(p.getUUID());
            MoveGuardPolicy.Decision decision = MoveGuardPolicy.decide(locked, auth.isServerThread());
            if (decision != MoveGuardPolicy.Decision.HANDLE_NOW) {
                return;
            }
            if (auth.onLockedMovePacket(p, packet)) {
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
