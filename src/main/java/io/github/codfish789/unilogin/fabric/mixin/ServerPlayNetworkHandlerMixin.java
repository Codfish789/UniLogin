package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.DisconnectionInfo;
import net.minecraft.network.message.LastSeenMessageList;
import net.minecraft.network.message.MessageType;
import net.minecraft.network.message.SignedMessage;
import net.minecraft.network.packet.c2s.common.ClientOptionsC2SPacket;
import net.minecraft.network.packet.c2s.play.AdvancementTabC2SPacket;
import net.minecraft.network.packet.c2s.play.BoatPaddleStateC2SPacket;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.BundleItemSelectedC2SPacket;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ChangeGameModeC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.DebugSubscriptionRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.JigsawGeneratingC2SPacket;
import net.minecraft.network.packet.c2s.play.PickItemFromBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PickItemFromEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.QueryBlockNbtC2SPacket;
import net.minecraft.network.packet.c2s.play.QueryEntityNbtC2SPacket;
import net.minecraft.network.packet.c2s.play.RecipeBookDataC2SPacket;
import net.minecraft.network.packet.c2s.play.RecipeCategoryOptionsC2SPacket;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.network.packet.c2s.play.SetTestBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.SlotChangedStateC2SPacket;
import net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket;
import net.minecraft.network.packet.c2s.play.TestInstanceBlockActionC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateBeaconC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockMinecartC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyLockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateJigsawC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateStructureBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for unauthenticated players (Minecraft 1.21.11).
 *
 * <p>Packet-level interception (movement, world interaction, containers, creative inventory,
 * command whitelist, suggestions) plus tick-based pull-back in {@code ProtectionManager}. The
 * locked-player C2S policy is deny-by-default: {@code core.isolation.IsolationSecurityPolicy}
 * lists every real 1.21.11 C2S handler; every dangerous handler has a dedicated guard here or in
 * {@code ServerCommonNetworkHandlerMixin} (pong / resource-pack status / cookie / custom click),
 * while only the minimal auth/chat/keepalive/teleport-confirm/options set is allowed through.
 * Chat itself is cancelled through the official Fabric {@code ServerMessageEvents.ALLOW_CHAT_MESSAGE}
 * event (never by rewriting signed messages).</p>
 */
@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Shadow
    public ServerPlayerEntity player;
    @Shadow
    private boolean floating;
    @Shadow
    private int floatingTicks;
    @Shadow
    private boolean vehicleFloating;
    @Shadow
    private int vehicleFloatingTicks;

    private boolean unilogin$locked() {
        UniLoginServer s = UniLoginServer.peek();
        return s != null && s.isLockedPlayer(player);
    }

    /** M-08: reset vanilla fly-kick floating counters while locked so locked players are never kicked for flying. */
    @Inject(method = "tick", at = @At("HEAD"))
    private void unilogin$resetFloatingTicksWhileLocked(CallbackInfo ci) {
        if (unilogin$locked()) {
            this.floating = false;
            this.floatingTicks = 0;
            this.vehicleFloating = false;
            this.vehicleFloatingTicks = 0;
        }
    }

    /**
     * H-01: suppress outbound signed chat messages before vanilla increments nextChatIndex /
     * adds pending last-seen signatures, preventing client chat-signature desync disconnects.
     */
    @Inject(method = "sendChatMessage", at = @At("HEAD"), cancellable = true)
    private void unilogin$suppressLockedChatMessage(SignedMessage message, MessageType.Parameters params, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && player != null && s.shouldFilterLockedInfo(player) && !s.isIsolationListSyncBypass(player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let chat filter fault break vanilla networking
        }
    }

    /**
     * task-43: return a void-isolated player to the real world BEFORE vanilla removes and saves the
     * player, so even an abrupt client disconnect never persists the void position/gamemode.
     */
    @Inject(method = "onDisconnected", at = @At("HEAD"))
    private void unilogin$beforeDisconnected(DisconnectionInfo info, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null) {
                s.onPreDisconnectRestore(player);
            }
        } catch (Throwable ignored) {
            // never let isolation cleanup fault propagate into vanilla disconnect handling
        }
    }

    @Inject(method = "onPlayerMove", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerMove(PlayerMoveC2SPacket packet, CallbackInfo ci) {
        if (!unilogin$locked()) {
            return;
        }
        boolean changesPosition = packet.changesPosition();
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null) {
                if (changesPosition) {
                    s.onMovePacket(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()),
                            packet.getYaw(player.getYaw()), packet.getPitch(player.getPitch()));
                } else {
                    // task-73: look-only packets are allowed through to vanilla (camera may turn);
                    // sync the anchor orientation so snap-backs never reset the view.
                    s.onLookPacket(player, packet.getYaw(player.getYaw()), packet.getPitch(player.getPitch()));
                }
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla networking
        }
        if (changesPosition) {
            ci.cancel();
        }
    }

    @Inject(method = "onCommandExecution", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCommandExecution(CommandExecutionC2SPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player) && !s.onCommandExecution(player, packet.command())) {
            ci.cancel();
        }
    }

    /**
     * H-01: intercept disallowed signed commands AFTER vanilla validates and applies the last-seen
     * signature chain (on the server thread inside handleCommandExecution) so the cryptographic
     * chat session stays synchronized with the client.
     */
    // Preserve vanilla's last-seen and signed argument state even when execution is denied.
    @Inject(method = "handleCommandExecution", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/command/CommandManager;execute(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
            cancellable = true)
    private void unilogin$handleSignedCommandExecution(ChatCommandSignedC2SPacket packet,
                                                       LastSeenMessageList lastSeenMessages,
                                                       CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player) && !s.onCommandExecution(player, packet.command())) {
            ci.cancel();
        }
    }

    @Inject(method = "onRequestCommandCompletions", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSuggestions(RequestCommandCompletionsC2SPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player)) {
            s.onSuggestionRequest(player, packet.getCompletionId());
            ci.cancel();
        }
    }

    @Inject(method = "onClientOptions", at = @At("TAIL"))
    private void unilogin$onClientOptions(ClientOptionsC2SPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null) {
            try {
                s.onClientLocale(player, packet.options().language());
            } catch (Throwable ignored) {
                // locale refresh is best-effort
            }
        }
    }

    @Inject(method = "onPlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerAction(PlayerActionC2SPacket packet, CallbackInfo ci) {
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

    @Inject(method = "onPlayerInteractBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onInteractBlock(PlayerInteractBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            try {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.onBlockedInteractBlock(player, packet.getBlockHitResult());
                }
            } catch (Throwable ignored) {
                // best-effort resync
            }
        }
    }

    @Inject(method = "onPlayerInteractItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$onInteractItem(PlayerInteractItemC2SPacket packet, CallbackInfo ci) {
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

    @Inject(method = "onPlayerInteractEntity", at = @At("HEAD"), cancellable = true)
    private void unilogin$onInteractEntity(PlayerInteractEntityC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onClickSlot", at = @At("HEAD"), cancellable = true)
    private void unilogin$onClickSlot(ClickSlotC2SPacket packet, CallbackInfo ci) {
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

    @Inject(method = "onCreativeInventoryAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCreative(CreativeInventoryActionC2SPacket packet, CallbackInfo ci) {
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

    // 1.21.11 replaced PickFromInventoryC2SPacket with two pick-block / pick-entity packets.
    @Inject(method = "onPickItemFromBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPickItemFromBlock(PickItemFromBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onPickItemFromEntity", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPickItemFromEntity(PickItemFromEntityC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onChangeGameMode", at = @At("HEAD"), cancellable = true)
    private void unilogin$onChangeGameMode(ChangeGameModeC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdatePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdatePlayerAbilities(UpdatePlayerAbilitiesC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    /** P0-1: vanilla spectator-teleport-to-player must never run for a locked spectator in void. */
    @Inject(method = "onSpectatorTeleport", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorTeleport(SpectatorTeleportC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateSelectedSlot", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateSelectedSlot(UpdateSelectedSlotC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onButtonClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$onButtonClick(ButtonClickC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onCraftRequest", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCraftRequest(CraftRequestC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateSign", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateSign(UpdateSignC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateBeacon", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateBeacon(UpdateBeaconC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onRenameItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRenameItem(RenameItemC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onSelectMerchantTrade", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSelectTrade(SelectMerchantTradeC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onClientCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$onClientCommand(ClientCommandC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onClientStatus", at = @At("HEAD"), cancellable = true)
    private void unilogin$onClientStatus(ClientStatusC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onVehicleMove", at = @At("HEAD"), cancellable = true)
    private void unilogin$onVehicleMove(VehicleMoveC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onPlayerInput", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerInput(PlayerInputC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    // ------------------------------------------------------------------ task-76 P0-1: deny-by-default C2S audit

    @Inject(method = "onRecipeBookData", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRecipeBookData(RecipeBookDataC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onRecipeCategoryOptions", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRecipeCategoryOptions(RecipeCategoryOptionsC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onAdvancementTab", at = @At("HEAD"), cancellable = true)
    private void unilogin$onAdvancementTab(AdvancementTabC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onUpdateCommandBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateCommandBlock(UpdateCommandBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onUpdateCommandBlockMinecart", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateCommandBlockMinecart(UpdateCommandBlockMinecartC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onUpdateStructureBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateStructureBlock(UpdateStructureBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onUpdateJigsaw", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateJigsaw(UpdateJigsawC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onJigsawGenerating", at = @At("HEAD"), cancellable = true)
    private void unilogin$onJigsawGenerating(JigsawGeneratingC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onBookUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBookUpdate(BookUpdateC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onQueryEntityNbt", at = @At("HEAD"), cancellable = true)
    private void unilogin$onQueryEntityNbt(QueryEntityNbtC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onQueryBlockNbt", at = @At("HEAD"), cancellable = true)
    private void unilogin$onQueryBlockNbt(QueryBlockNbtC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onBoatPaddleState", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBoatPaddleState(BoatPaddleStateC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onHandSwing", at = @At("HEAD"), cancellable = true)
    private void unilogin$onHandSwing(HandSwingC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onCloseHandledScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCloseHandledScreen(CloseHandledScreenC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onUpdateDifficulty", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateDifficulty(UpdateDifficultyC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onUpdateDifficultyLock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateDifficultyLock(UpdateDifficultyLockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    // 1.21.11 C2S additions (not present in the 1.21.1 policy): no world/creative/test-block access.
    @Inject(method = "onBundleItemSelected", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBundleItemSelected(BundleItemSelectedC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onSetTestBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSetTestBlock(SetTestBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onTestInstanceBlockAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onTestInstanceBlockAction(TestInstanceBlockActionC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onSlotChangedState", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSlotChangedState(SlotChangedStateC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onDebugSubscriptionRequest", at = @At("HEAD"), cancellable = true)
    private void unilogin$onDebugSubscription(DebugSubscriptionRequestC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }
}
