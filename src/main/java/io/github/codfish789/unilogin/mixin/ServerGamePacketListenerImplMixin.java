package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.BlockResync;
import io.github.codfish789.unilogin.core.LoginGuard;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;

import net.minecraft.network.Connection;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundBlockEntityTagQueryPacket;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundConfigurationAcknowledgedPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundContainerSlotStateChangedPacket;
import net.minecraft.network.protocol.game.ServerboundEditBookPacket;
import net.minecraft.network.protocol.game.ServerboundEntityTagQueryPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundJigsawGeneratePacket;
import net.minecraft.network.protocol.game.ServerboundLockDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPaddleBoatPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookChangeSettingsPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookSeenRecipePacket;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.network.protocol.game.ServerboundSeenAdvancementsPacket;
import net.minecraft.network.protocol.game.ServerboundSetBeaconPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetCommandMinecartPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundSetJigsawBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetStructureBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.network.protocol.game.ServerboundDebugSampleSubscriptionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for locked (unauthenticated/authenticating) players, NeoForge 20.4 /
 * MC 1.20.4 security retrofit (aligned with the 1.20.1-Fabric / 1.20.1-NeoForge task-73/76/79/82/94
 * standard):
 *
 * <ul>
 *   <li><b>Pre-void gate arm</b>: the {@code ServerGamePacketListenerImpl} constructor RETURN marks
 *       the new connection as "not yet in void" so the outbound filter (in
 *       {@code ServerCommonPacketListenerImplMixin}) drops overworld world data until void entry.</li>
 *   <li><b>C2S deny-by-default</b>: Tab completion (guarded), movement (special), block/use actions
 *       (+ authoritative block/inventory resync), entity interaction, containers, creative slots,
 *       pick/swap, player commands, and every other dangerous vanilla C2S handler (spectator
 *       teleport, abilities, recipe book, query NBT, command block / structure / jigsaw / sign /
 *       book / beacon / trade / difficulty / chat-session / ping-request / configuration ack /
 *       container-slot-state, swing, client command, container close, place recipe, held-slot
 *       switch, player input, vehicle move) are cancelled at HEAD. The minimal allow-list is
 *       teleport-confirm, keep-alive, ClientSettings (locale refresh), custom payload (UniLogin
 *       auth channel), chat commands (whitelist guard), non-command chat (ServerChatEvent guard),
 *       command suggestions (existing Tab guard) and chunk-batch acknowledgements (flow control).</li>
 *   <li><b>Look-only movement</b> is allowed through to vanilla so the camera can turn; the
 *       protection anchor's yaw/pitch follow it so snap-backs never reset the view. Position-changing
 *       move packets are cancelled and handed to {@link AuthManager#onLockedMove}, which in void
 *       hard-freeze mode immediately teleports back (no 250ms throttle).</li>
 *   <li><b>Locale refresh</b>: after vanilla {@code handleClientInformation}, the runtime refreshes
 *       the complete persistent reminder group (title + command subtitle + actionbar).</li>
 *   <li><b>Void isolation disconnect restore</b>: {@code onDisconnect} HEAD restores the original
 *       dimension/position/gamemode before vanilla saves playerdata.</li>
 * </ul>
 *
 * <p>Authenticated / EXEMPT players are never touched. A guard fault is logged and the packet is
 * cancelled (fail-closed). NeoForge 20.4.253 runs official Mojang names at runtime, so no refmap
 * is required.</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    // TEMP task-167 diagnostics: inspect vanilla teleport accept state (debug property unilogin.debug.move)
    @Shadow private int awaitingTeleport;
    @Shadow private Vec3 awaitingPositionFromClient;

    private void unilogin$diag(String msg) {
        if (Boolean.getBoolean("unilogin.debug.move")) {
            LOG.info("UniLogin: [diag][move] " + msg);
        }
    }

    @Inject(method = "handleAcceptTeleportPacket", at = @At("HEAD"))
    private void unilogin$diagAccept(ServerboundAcceptTeleportationPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            unilogin$diag("ACCEPT id=" + packet.getId() + " awaitingTeleport=" + awaitingTeleport
                    + " awaitingPos=" + awaitingPositionFromClient + " pos=(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")"
                    + " locked=" + unilogin$locked(p) + " dim=" + p.level().dimension().location());
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "teleport(DDDFF)V", at = @At("HEAD"))
    private void unilogin$diagTeleportHead(double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        try {
            ServerPlayer p = unilogin$player();
            unilogin$diag("teleport() called -> (" + x + "," + y + "," + z + ") from pos=(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")"
                    + " locked=" + unilogin$locked(p) + " dim=" + p.level().dimension().location());
        } catch (Throwable ignored) {
        }
    }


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

    private static boolean unilogin$locked(ServerPlayer player) {
        return LoginGuard.isLocked(player);
    }

    /** Common fail-closed deny body: cancel when the player is locked. */
    private boolean unilogin$cancelIfLocked(CallbackInfo ci) {
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
                return true;
            }
        } catch (Throwable t) {
            LOG.error("UniLogin packet guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ pre-void gate arm

    @Inject(method = "<init>", at = @At("RETURN"))
    private void unilogin$armPreVoidGate(MinecraftServer server, Connection connection, ServerPlayer player,
                                         CommonListenerCookie cookie, CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            if (auth != null) {
                auth.onConnectionCreated(player);
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin pre-void gate arm failed: {}", t.getClass().getSimpleName());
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
                    && !auth.isIsolationListSyncBypass(player)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin outbound chat filter failed: {}", t.getClass().getSimpleName());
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
        } catch (Throwable t) {
            LOG.error("UniLogin signed command guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    // ------------------------------------------------------------------ UX 3 / hardening: Tab completion

    @Inject(method = "handleCustomCommandSuggestions", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCommandSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Fail-closed for suggestions: a guard fault must not expose command/player names.
            LOG.error("UniLogin tab-completion guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    // ------------------------------------------------------------------ movement / look-only

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardMovePlayer(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        boolean changesPosition = true;
        try {
            ServerPlayer player = unilogin$player();
            AuthManager auth = UniLoginRuntime.auth();
            boolean locked = auth != null && auth.isLockedPlayer(player);
            // task-167 P0: mixin HEAD injects run on the Netty thread BEFORE vanilla's
            // PacketUtils.ensureRunningOnSameThread(). Calling onLockedMove() (which calls
            // ServerGamePacketListenerImpl.teleport -> ++awaitingTeleport + absMoveTo + send)
            // from here races with the server thread's own relock teleport: both can increment
            // the same awaitingTeleport value and send TWO ClientboundPlayerPositionPacket with
            // the same id. The client accepts each, so the second accept_teleportation matches
            // awaitingTeleport while awaitingPositionFromClient is already null -> vanilla
            // handleAcceptTeleportPacket disconnects with "Invalid move player packet received".
            // Policy (MoveGuardPolicy): PASS when unlocked; DEFER (return without cancelling)
            // off-thread so vanilla ensureRunningOnSameThread re-dispatches handleMovePlayer onto
            // the server thread; only HANDLE_NOW (locked + server thread) cancels / snaps.
            MoveGuardPolicy.Decision decision = MoveGuardPolicy.decide(locked,
                    player.serverLevel().getServer().isSameThread());
            if (decision == MoveGuardPolicy.Decision.PASS || decision == MoveGuardPolicy.Decision.DEFER_TO_SERVER_THREAD) {
                return;
            }
            changesPosition = packet.hasPosition();
            unilogin$diag("MOVE hasPos=" + changesPosition + " raw=(" + packet.getX(player.getX()) + "," + packet.getY(player.getY()) + "," + packet.getZ(player.getZ()) + ")"
                    + " yaw=" + packet.getYRot(player.getYRot()) + " awaitingTeleport=" + awaitingTeleport + " awaitingPos=" + awaitingPositionFromClient
                    + " cur=(" + player.getX() + "," + player.getY() + "," + player.getZ() + ") dim=" + player.level().dimension().location());
            if (changesPosition) {
                // Position change: cancel, and in void mode snap back immediately (no throttle).
                ci.cancel();
                auth.onLockedMove(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()),
                        packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()));
            } else {
                // Look-only (or on-ground-only): let vanilla turn the camera, keep anchor look in sync.
                auth.onLockedLook(player, packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()));
            }
        } catch (Throwable t) {
            LOG.error("UniLogin movement guard failed: {}", t.getClass().getSimpleName());
            if (changesPosition) {
                ci.cancel();
            }
        }
    }

    // ------------------------------------------------------------------ ClientSettings late locale refresh

    @Inject(method = "handleClientInformation", at = @At("RETURN"))
    private void unilogin$onClientInformation(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            if (auth != null) {
                auth.onClientInformation(unilogin$player());
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin late locale refresh failed: {}", t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ UX 4: server-side lock + resync

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
                if (!player.serverLevel().getServer().isSameThread()) {
                    return; // C-12: defer to server thread; never resync world state from Netty IO thread
                }
                ci.cancel();
                BlockResync.onBlockedPlayerAction(player, packet.getAction(), packet.getPos());
            }
        } catch (Throwable t) {
            LOG.error("UniLogin block-action guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
                if (!player.serverLevel().getServer().isSameThread()) {
                    return; // C-12: defer to server thread; never resync world state from Netty IO thread
                }
                ci.cancel();
                BlockResync.onBlockedInteractBlock(player, packet.getHitResult());
            }
        } catch (Throwable t) {
            LOG.error("UniLogin block-interaction guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedUseItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
                if (!player.serverLevel().getServer().isSameThread()) {
                    return; // C-12: defer to server thread; never resync world state from Netty IO thread
                }
                ci.cancel();
                BlockResync.onBlockedInteractItem(player);
            }
        } catch (Throwable t) {
            LOG.error("UniLogin item-interaction guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleInteract", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
                if (!player.serverLevel().getServer().isSameThread()) {
                    return; // C-12: defer to server thread; never resync inventory off-thread
                }
                ci.cancel();
                BlockResync.inventory(player);
            }
        } catch (Throwable t) {
            LOG.error("UniLogin container-click guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerButtonClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedContainerButton(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
                if (!player.serverLevel().getServer().isSameThread()) {
                    return; // C-12: defer to server thread; never resync inventory off-thread
                }
                ci.cancel();
                BlockResync.inventory(player);
            }
        } catch (Throwable t) {
            LOG.error("UniLogin creative-slot guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handlePickItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPickItem(ServerboundPickItemPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handlePlayerCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    // ------------------------------------------------------------------ deny-by-default C2S audit (P0 spectate first)

    /** P0-1: vanilla spectator-teleport-to-player must never run for a locked spectator in void. */
    @Inject(method = "handleTeleportToEntityPacket", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySpectatorTeleport(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handlePlayerInput", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPlayerInput(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyMoveVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handlePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPlayerAbilities(ServerboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleRecipeBookSeenRecipePacket", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyRecipeSeen(ServerboundRecipeBookSeenRecipePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleRecipeBookChangeSettingsPacket", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyRecipeSettings(ServerboundRecipeBookChangeSettingsPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSeenAdvancements", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySeenAdvancements(ServerboundSeenAdvancementsPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetCommandBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySetCommandBlock(ServerboundSetCommandBlockPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetCommandMinecart", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySetCommandMinecart(ServerboundSetCommandMinecartPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleRenameItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyRenameItem(ServerboundRenameItemPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetBeaconPacket", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySetBeacon(ServerboundSetBeaconPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetStructureBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySetStructureBlock(ServerboundSetStructureBlockPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetJigsawBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySetJigsawBlock(ServerboundSetJigsawBlockPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleJigsawGenerate", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyJigsawGenerate(ServerboundJigsawGeneratePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSelectTrade", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySelectTrade(ServerboundSelectTradePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleEditBook", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyEditBook(ServerboundEditBookPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleEntityTagQuery", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyEntityTagQuery(ServerboundEntityTagQueryPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleBlockEntityTagQuery", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyBlockEntityTagQuery(ServerboundBlockEntityTagQueryPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handlePaddleBoat", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPaddleBoat(ServerboundPaddleBoatPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSetCarriedItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySetCarriedItem(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleAnimate", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyAnimate(ServerboundSwingPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleClientCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyClientCommand(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleContainerClose", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyContainerClose(ServerboundContainerClosePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handlePlaceRecipe", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPlaceRecipe(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleSignUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$denySignUpdate(ServerboundSignUpdatePacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleChangeDifficulty", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyChangeDifficulty(ServerboundChangeDifficultyPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleLockDifficulty", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyLockDifficulty(ServerboundLockDifficultyPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    // --- 1.20.2+/1.20.4 additions ---

    @Inject(method = "handleContainerSlotStateChanged", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyContainerSlotStateChanged(ServerboundContainerSlotStateChangedPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handleConfigurationAcknowledged", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyConfigurationAcknowledged(ServerboundConfigurationAcknowledgedPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    @Inject(method = "handlePingRequest", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyPingRequest(ServerboundPingRequestPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    // 1.20.6: new serverbound debug-sample subscription handler -> deny for locked players.
    @Inject(method = "handleDebugSampleSubscription", at = @At("HEAD"), cancellable = true)
    private void unilogin$denyDebugSampleSubscription(ServerboundDebugSampleSubscriptionPacket packet, CallbackInfo ci) {
        unilogin$cancelIfLocked(ci);
    }

    // ------------------------------------------------------------------ UX 5: void isolation disconnect restore

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void unilogin$restoreBeforeDisconnect(Component reason, CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            if (auth != null) {
                auth.onPreDisconnectRestore(unilogin$player());
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin pre-disconnect restore failed: {}", t.getClass().getSimpleName());
        }
    }
}
