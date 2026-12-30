package io.github.codfish789.unilogin.neoforge.mixin;

import io.github.codfish789.unilogin.neoforge.UniLoginServer;
import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundChangeGameModePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundSetBeaconPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Server-side network guards for unauthenticated players. Packet-level interception (movement,
 * world interaction, containers, com invent ory, command whitelist, suggestions) plus tick-based
 * pull-back in {@code ProtectionManager}. Chat itself is cancelled through the official Fabric
 * {@code ServerMessageEvents.ALLOW_CHAT_MESSAGE} event (never by rewriting signed messages).
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Shadow
    public ServerPlayer player;

    private boolean unilogin$locked() {
        UniLoginServer s = UniLoginServer.peek();
        return s != null && s.isLockedPlayer(player);
    }

    /**
     * task-43: return a void-isolated player to the real world BEFORE vanilla removes and saves the
     * player, so even an abrupt client disconnect never persists the void position/gamemode.
     */
    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void unilogin$beforeDisconnected(DisconnectionDetails info, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null) {
                s.onPreDisconnectRestore(player);
            }
        } catch (Throwable ignored) {
            // never let isolation cleanup fault propagate into vanilla disconnect handling
        }
    }

    private boolean unilogin$onServerThread() {
        net.minecraft.server.MinecraftServer ms = player == null || player.level() == null
                ? null : player.level().getServer();
        return ms != null && ms.isSameThread();
    }

    /**
     * H-01: suppress signed player chat BEFORE vanilla increments nextChatIndex, pushes to
     * messageSignatureCache, or calls lastSeenMessages.addPending(), preventing chat index /
     * LastSeenMessages desync kicks after authentication.
     */
    @Inject(method = "sendPlayerChatMessage", at = @At("HEAD"), cancellable = true)
    private void unilogin$suppressLockedPlayerChat(PlayerChatMessage message, ChatType.Bound boundChatType,
                                                   CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.shouldFilterLockedInfo(player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break vanilla chat handling
        }
    }

    /**
     * task-76 P0-1 & H-07: deny-by-default C2S allow-list gate for locked players. Passes the
     * minimal allow-list, harmless connection/chat-session plumbing, and the movement + 5
     * resync-guarded interaction/container packets so their dedicated server-thread HEAD guards
     * perform snap-back, look-sync, and ghost-block/inventory resync.
     */
    @Inject(method = "shouldHandleMessage", at = @At("RETURN"), cancellable = true)
    private void unilogin$lockedC2SAllowlist(Packet<?> packet, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (packet == null || !Boolean.TRUE.equals(cir.getReturnValue())) {
                return;
            }
            if (!unilogin$locked()) {
                return;
            }
            if (packet instanceof ServerboundMovePlayerPacket) {
                return; // Pos/PosRot/Rot/StatusOnly handled by handleMovePlayer server-thread HEAD guard
            }
            String name = packet.getClass().getSimpleName();
            if (!IsolationSecurityPolicy.isLockedC2SAllowed(name)
                    && !IsolationSecurityPolicy.isLockedC2SPlumbing(name)
                    && !IsolationSecurityPolicy.isLockedC2SGuarded(name)) {
                cir.setReturnValue(false);
            }
        } catch (Throwable ignored) {
            // never let the C2S gate fault propagate into vanilla networking
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        // task-196: HEAD runs on the Netty thread BEFORE vanilla ensureRunningOnSameThread.
        // Off-thread: return WITHOUT cancelling/teleporting/mutating state; vanilla re-dispatches
        // the packet on the server thread, where this hook runs again and only then cancels/snaps.
        net.minecraft.server.MinecraftServer ms = player == null || player.level() == null
                ? null : player.level().getServer();
        final boolean onServerThread = ms != null && ms.isSameThread();
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(onServerThread)) {
            return;
        }
        if (!unilogin$locked()) {
            return;
        }
        boolean changesPosition = packet.hasPosition();
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null) {
                if (changesPosition) {
                    s.onMovePacket(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()),
                            packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()));
                } else {
                    // task-73: look-only packets are allowed through to vanilla (camera may turn);
                    // sync the anchor orientation so snap-backs never reset the view.
                    s.onLookPacket(player, packet.getYRot(player.getYRot()), packet.getXRot(player.getXRot()));
                }
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla networking
        }
        if (changesPosition && MoveGuardPolicy.shouldCancel(onServerThread, true)) {
            ci.cancel();
        }
    }

    // Let vanilla apply last-seen updates and collect signed arguments before blocking execution.
    @Inject(method = "performSignedChatCommand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/commands/Commands;performCommand(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/commands/ParseBox$Result;Ljava/lang/String;)V"),
            cancellable = true)
    private void unilogin$onSignedCommandExecution(ServerboundChatCommandSignedPacket packet,
                                                   LastSeenMessages lastSeenMessages, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player) && !s.onCommandExecution(player, packet.command())) {
            ci.cancel();
        }
    }

    @Inject(method = "handleChatCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCommandExecution(ServerboundChatCommandPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player) && !s.onCommandExecution(player, packet.command())) {
            ci.cancel();
        }
    }

    @Inject(method = "handleCustomCommandSuggestions", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player)) {
            s.onSuggestionRequest(player, packet.id());
            ci.cancel();
        }
    }

    @Inject(method = "handleClientInformation", at = @At("TAIL"))
    private void unilogin$onClientOptions(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null) {
            try {
                s.onClientLocale(player, packet.information().language());
            } catch (Throwable ignored) {
                // locale refresh is best-effort
            }
        }
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(unilogin$onServerThread())) {
            return;
        }
        if (unilogin$locked()) {
            ci.cancel();
            // task-36: correct client-side prediction (ghost holes / predicted item changes) by
            // sending the authoritative block state(s) / inventory back to this player.
            try {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.onBlockedPlayerAction(player, packet.getAction(), packet.getPos());
                }
            } catch (Throwable ignored) {
                // resync is best-effort defence in depth; the cancel above is authoritative
            }
        }
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), cancellable = true)
    private void unilogin$onInteractBlock(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(unilogin$onServerThread())) {
            return;
        }
        if (unilogin$locked()) {
            ci.cancel();
            try {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.onBlockedInteractBlock(player, packet.hitResult());
                }
            } catch (Throwable ignored) {
                // best-effort resync
            }
        }
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$onInteractItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(unilogin$onServerThread())) {
            return;
        }
        if (unilogin$locked()) {
            ci.cancel();
            try {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.onBlockedInteractItem(player);
                }
            } catch (Throwable ignored) {
                // best-effort resync
            }
        }
    }

    @Inject(method = "handleInteract", at = @At("HEAD"), cancellable = true)
    private void unilogin$onInteractEntity(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$onClickSlot(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(unilogin$onServerThread())) {
            return;
        }
        if (unilogin$locked()) {
            ci.cancel();
            try {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.resyncInventory(player);
                }
            } catch (Throwable ignored) {
                // best-effort resync
            }
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCreative(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(unilogin$onServerThread())) {
            return;
        }
        if (unilogin$locked()) {
            ci.cancel();
            try {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.resyncInventory(player);
                }
            } catch (Throwable ignored) {
                // best-effort resync
            }
        }
    }

    // 26.4.1 replaced PickFromInventoryC2SPacket with two pick-block / pick-entity packets.
    @Inject(method = "handlePickItemFromBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPickItemFromBlock(ServerboundPickItemFromBlockPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePickItemFromEntity", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPickItemFromEntity(ServerboundPickItemFromEntityPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleChangeGameMode", at = @At("HEAD"), cancellable = true)
    private void unilogin$onChangeGameMode(ServerboundChangeGameModePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdatePlayerAbilities(ServerboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleTeleportToEntityPacket", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorTeleport(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    /** task-76 P0-1 (26.4.1): the new spectator action packet (spectate/teleport-to-entity) is denied. */
    @Inject(method = "handleSpectatorAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorAction(ServerboundSpectatorActionPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSetCarriedItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateSelectedSlot(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerButtonClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$onButtonClick(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlaceRecipe", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCraftRequest(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSignUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateSign(ServerboundSignUpdatePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSetBeaconPacket", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateBeacon(ServerboundSetBeaconPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleRenameItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRenameItem(ServerboundRenameItemPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleSelectTrade", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSelectTrade(ServerboundSelectTradePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$onClientCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleClientCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$onClientStatus(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void unilogin$onVehicleMove(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerInput", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerInput(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }
}
