package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRemoveS2CPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.packet.c2s.play.AdvancementTabC2SPacket;
import net.minecraft.network.packet.c2s.play.BoatPaddleStateC2SPacket;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.JigsawGeneratingC2SPacket;
import net.minecraft.network.packet.c2s.play.MessageAcknowledgmentC2SPacket;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayPongC2SPacket;
import net.minecraft.network.packet.c2s.play.QueryBlockNbtC2SPacket;
import net.minecraft.network.packet.c2s.play.QueryEntityNbtC2SPacket;
import net.minecraft.network.packet.c2s.play.RecipeBookDataC2SPacket;
import net.minecraft.network.packet.c2s.play.RecipeCategoryOptionsC2SPacket;
import net.minecraft.network.packet.c2s.play.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockMinecartC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyLockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateJigsawC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateStructureBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerSessionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateBeaconC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for unauthenticated players. Packet-level interception (movement,
 * world interaction, containers, com invent ory, command whitelist, suggestions) plus tick-based
 * pull-back in {@code ProtectionManager}. Chat itself is cancelled through the official Fabric
 * {@code ServerMessageEvents.ALLOW_CHAT_MESSAGE} event (never by rewriting signed messages).
 */
@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Shadow
    public ServerPlayerEntity player;

    private boolean unilogin$locked() {
        UniLoginServer s = UniLoginServer.peek();
        return s != null && s.isLockedPlayer(player);
    }

    /**
     * task-76/82 outbound isolation filter (all locked void episodes):
     *  - PlayerListS2CPacket / PlayerRemoveS2CPacket are rewritten entry-by-entry to SELF only
     *    (mixed self+others -> self-only packet; others-only -> dropped; self-only -> allowed).
     *  - other-player info channels (Team/BossBar/Scoreboard/other chat/chat suggestions/tab header/
     *    death messages) and vanilla join/leave system messages are dropped while locked.
     *  - during the pre-void join window, world-data/entity/block/particle/sound/map/world-border/
     *    position packets are dropped (task-76 P1-2); once isolationVoidActive is set (before the
     *    void teleport packets) the pre-void filter is off and void chunks/position arrive.
     *  - authentication re-sends the full player list and disables these filters; /logout hides
     *    other players again.
     */
    @Inject(method = "sendPacket(Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            if (s.shouldFilterLockedInfo(player) && !s.isIsolationListSyncBypass(player)) {
                if (packet instanceof PlayerListS2CPacket pl) {
                    UUID self = player.getUuid();
                    boolean hasSelf = false;
                    boolean hasOther = false;
                    for (PlayerListS2CPacket.Entry e : pl.getEntries()) {
                        if (self.equals(e.profileId())) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        if (hasSelf) {
                            PlayerListS2CPacket selfOnly = new PlayerListS2CPacket(pl.getActions(), List.of(player));
                            ((ServerPlayNetworkHandler) (Object) this).sendPacket(selfOnly);
                        }
                    }
                    return;
                }
                if (packet instanceof PlayerRemoveS2CPacket pr) {
                    UUID self = player.getUuid();
                    List<UUID> keep = new ArrayList<>();
                    for (UUID u : pr.profileIds()) {
                        if (self.equals(u)) {
                            keep.add(u);
                        }
                    }
                    if (keep.size() != pr.profileIds().size()) {
                        ci.cancel();
                        if (!keep.isEmpty()) {
                            ((ServerPlayNetworkHandler) (Object) this).sendPacket(new PlayerRemoveS2CPacket(keep));
                        }
                    }
                    return;
                }
                if (packet instanceof GameMessageS2CPacket gm && LockedPacketFilter.isOtherPlayerJoinLeaveMessage(gm)) {
                    ci.cancel();
                    return;
                }
                if (LockedPacketFilter.shouldDropLockedInfo(packet)) {
                    ci.cancel();
                    return;
                }
            }
            if (s.shouldFilterPreVoidOutbound(player) && LockedPacketFilter.shouldDropPreVoid(packet)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let filtering fault propagate into vanilla networking
        }
    }

    /**
     * task-43: return a void-isolated player to the real world BEFORE vanilla removes and saves the
     * player, so even an abrupt client disconnect never persists the void position/gamemode.
     */
    @Inject(method = "onDisconnected", at = @At("HEAD"))
    private void unilogin$beforeDisconnected(Text reason, CallbackInfo ci) {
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

    @Inject(method = "onRequestCommandCompletions", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSuggestions(RequestCommandCompletionsC2SPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null && s.isLockedPlayer(player)) {
            s.onSuggestionRequest(player, packet.getCompletionId());
            ci.cancel();
        }
    }

    @Inject(method = "onClientSettings", at = @At("TAIL"))
    private void unilogin$onClientSettings(ClientSettingsC2SPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s != null) {
            try {
                s.onClientLocale(player, packet.language());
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

    @Inject(method = "onPickFromInventory", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPickFromInventory(PickFromInventoryC2SPacket packet, CallbackInfo ci) {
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

    // ------------------------------------------------------------------ task-76 P0-1: deny-by-default audit

    /** P0-1: vanilla spectator-teleport-to-player must never run for a locked spectator in void. */
    @Inject(method = "onSpectatorTeleport", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorTeleport(SpectatorTeleportC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdatePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdatePlayerAbilities(UpdatePlayerAbilitiesC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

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

    @Inject(method = "onResourcePackStatus", at = @At("HEAD"), cancellable = true)
    private void unilogin$onResourcePackStatus(ResourcePackStatusC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onBoatPaddleState", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBoatPaddleState(BoatPaddleStateC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onPong", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPong(PlayPongC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = "onMessageAcknowledgment", at = @At("HEAD"), cancellable = true)
    private void unilogin$onMessageAcknowledgment(MessageAcknowledgmentC2SPacket packet, CallbackInfo ci) {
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

    @Inject(method = "onPlayerSession", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerSession(PlayerSessionC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }
}
