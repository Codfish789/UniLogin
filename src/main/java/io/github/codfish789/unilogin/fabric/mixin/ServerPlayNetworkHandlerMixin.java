package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardPlayerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.network.packet.c2s.play.AdvancementTabC2SPacket;
import net.minecraft.network.packet.c2s.play.BoatPaddleStateC2SPacket;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.JigsawGeneratingC2SPacket;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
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
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateBeaconC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockMinecartC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyLockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateJigsawC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateStructureBlockC2SPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.UUID;

/**
 * Server-side network guards for locked (unauthenticated) players, task-43/73/77: packet-level
 * deny-list covering movement, world queries, interaction, containers, creative inventory,
 * commands/suggestions, spectator teleport and every other C2S handler that could move the player,
 * read the world or change state. Chat/commands use {@code onChatMessage} (1.18.2 has no signed
 * chat); movement packets are snapped back immediately in void (look-only passes); tick-based
 * pull-back lives in {@code ProtectionManager}. {@link #unilogin$filterOutbound} additionally
 * drops pre-void world packets from the outbound stream (task-77 join-leak fix).
 *
 * <p>Only handlers that must keep working for authentication stay ungated: {@code onKeepAlive},
 * {@code onTeleportConfirm} (acks server teleports; carries no position), {@code onClientSettings}
 * (locale refresh), {@code onCustomPayload} (unilogin:auth channel), {@code onPong},
 * {@code onResourcePackStatus} and {@code onDisconnected}.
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

    @Inject(method = "tick", at = @At("HEAD"))
    private void unilogin$resetFloatingTicksWhileLocked(CallbackInfo ci) {
        if (unilogin$locked()) {
            this.floating = false;
            this.floatingTicks = 0;
            this.vehicleFloating = false;
            this.vehicleFloatingTicks = 0;
        }
    }

    private boolean unilogin$locked() {
        UniLoginServer s = UniLoginServer.peek();
        return s != null && s.isLockedPlayer(player);
    }

    private void unilogin$deny(CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    private void unilogin$dropOutboundLeak(Packet<?> packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            // task-99: while locked in void, Tab/player list is self-only, other-player chat and
            // join/leave/death/system messages are hidden, and Team/Scoreboard/BossBar/Tab-header
            // packets are suppressed. Deliberate UniLogin chat and metadata sync/clear packets set
            // isolationListSyncBypass and pass.
            if (s.shouldFilterLockedInfo(player) && !s.isIsolationListSyncBypass(player)) {
                if (packet instanceof PlayerListS2CPacket pl) {
                    UUID self = player.getUuid();
                    boolean hasSelf = false;
                    boolean hasOther = false;
                    for (PlayerListS2CPacket.Entry e : pl.getEntries()) {
                        if (e.getProfile() != null && self.equals(e.getProfile().getId())) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        if (hasSelf) {
                            // mixed self+others -> re-send only the self entry with the same action
                            ((ServerPlayNetworkHandler) (Object) this).sendPacket(
                                    new PlayerListS2CPacket(pl.getAction(), List.of(player)));
                        }
                    }
                    return;
                }
                // 1.18.2 has a single GameMessageS2CPacket for player chat AND system/join-leave
                // messages: drop ALL not sent via UniLogin's bypass (guide/errors/replies).
                if (packet instanceof GameMessageS2CPacket) {
                    ci.cancel();
                    return;
                }
                if (packet instanceof TeamS2CPacket
                        || packet instanceof ScoreboardObjectiveUpdateS2CPacket
                        || packet instanceof ScoreboardDisplayS2CPacket
                        || packet instanceof ScoreboardPlayerUpdateS2CPacket
                        || packet instanceof BossBarS2CPacket
                        || packet instanceof PlayerListHeaderS2CPacket) {
                    ci.cancel();
                    return;
                }
            }
            if (s.shouldDropLockedWorldPacket(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let outbound filtering fault propagate into vanilla networking
        }
    }

    /**
     * task-77 outbound join-leak guard: covers both sendPacket overloads (chunk sends go through
     * the 1-arg overload; teleports/respawn/disconnect through the listener overload as well).
     */
    @Inject(method = "sendPacket(Lnet/minecraft/network/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutbound(Packet<?> packet, CallbackInfo ci) {
        unilogin$dropOutboundLeak(packet, ci);
    }

    @Inject(method = "sendPacket(Lnet/minecraft/network/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutboundWithListener(Packet<?> packet,
                                                     GenericFutureListener<? extends Future<? super Void>> listener,
                                                     CallbackInfo ci) {
        unilogin$dropOutboundLeak(packet, ci);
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
                    // task-77: look-only packets pass through to vanilla (camera may turn); keep the
                    // protection anchor orientation in sync so snap-backs never reset the view.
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

    /**
     * Minecraft 1.18.2 has no signed chat and delivers both plain chat and slash commands through
     * {@code onChatMessage(ChatMessageC2SPacket)} (there is no CommandExecutionC2SPacket and no
     * Fabric message event in 0.77.0+1.18.2). A locked player's plain chat is cancelled and answered,
     * and only whitelisted commands (login/register, /unilogin gui, configured pre-auth whitelist)
     * reach the command dispatcher. Authenticated players are never touched.
     */
    @Inject(method = "onChatMessage", at = @At("HEAD"), cancellable = true)
    private void unilogin$onGameMessage(ChatMessageC2SPacket packet, CallbackInfo ci) {
        UniLoginServer s = UniLoginServer.peek();
        if (s == null || !s.isLockedPlayer(player)) {
            return;
        }
        String message = packet.getChatMessage();
        if (message == null) {
            ci.cancel();
            return;
        }
        if (message.startsWith("/")) {
            if (!s.onCommandExecution(player, message)) {
                ci.cancel();
            }
        } else if (!s.onChatMessage(player, message)) {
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

    // ------------------------------------------------------------------ task-77 security deny-list
    // Everything below is blocked while locked (unauthenticated): the vanilla SPECTATOR teleport
    // (server would load chunks/entities around any target UUID), NBT/world queries, command
    // block / structure / jigsaw / difficulty / ability updates, recipe/advancement queries,
    // book editing, container close, boat paddling and hand swings. Only the authentication-
    // critical handlers listed in the class javadoc stay ungated.

    @Inject(method = "onSpectatorTeleport", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorTeleport(SpectatorTeleportC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onQueryEntityNbt", at = @At("HEAD"), cancellable = true)
    private void unilogin$onQueryEntityNbt(QueryEntityNbtC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onQueryBlockNbt", at = @At("HEAD"), cancellable = true)
    private void unilogin$onQueryBlockNbt(QueryBlockNbtC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdateCommandBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateCommandBlock(UpdateCommandBlockC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdateCommandBlockMinecart", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateCommandBlockMinecart(UpdateCommandBlockMinecartC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdateStructureBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateStructureBlock(UpdateStructureBlockC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdateJigsaw", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateJigsaw(UpdateJigsawC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onJigsawGenerating", at = @At("HEAD"), cancellable = true)
    private void unilogin$onJigsawGenerating(JigsawGeneratingC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdateDifficulty", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateDifficulty(UpdateDifficultyC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdateDifficultyLock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateDifficultyLock(UpdateDifficultyLockC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onUpdatePlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdatePlayerAbilities(UpdatePlayerAbilitiesC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onRecipeBookData", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRecipeBookData(RecipeBookDataC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onRecipeCategoryOptions", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRecipeCategoryOptions(RecipeCategoryOptionsC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onAdvancementTab", at = @At("HEAD"), cancellable = true)
    private void unilogin$onAdvancementTab(AdvancementTabC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onBookUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBookUpdate(BookUpdateC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onCloseHandledScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCloseHandledScreen(CloseHandledScreenC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onBoatPaddleState", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBoatPaddleState(BoatPaddleStateC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }

    @Inject(method = "onHandSwing", at = @At("HEAD"), cancellable = true)
    private void unilogin$onHandSwing(HandSwingC2SPacket packet, CallbackInfo ci) {
        unilogin$deny(ci);
    }
}
