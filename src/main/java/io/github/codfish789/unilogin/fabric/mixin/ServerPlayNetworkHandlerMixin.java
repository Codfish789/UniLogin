package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.c2s.play.AdvancementTabC2SPacket;
import net.minecraft.network.packet.c2s.play.BoatPaddleStateC2SPacket;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.JigsawGeneratingC2SPacket;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayPongC2SPacket;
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
import net.minecraft.network.packet.c2s.play.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateCommandBlockMinecartC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateDifficultyLockC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateJigsawC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateStructureBlockC2SPacket;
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

import java.util.List;
import java.util.UUID;

/**
 * Server-side network guards for unauthenticated players. Packet-level interception (movement,
 * world interaction, containers, inventory, command whitelist, suggestions) plus tick-based
 * pull-back in {@code ProtectionManager}. Minecraft 1.17.1 has no signed chat and no Fabric message
 * event: both plain chat and slash commands arrive through {@code onGameMessage}; locked plain chat
 * is cancelled, only whitelisted commands reach the dispatcher.
 *
 * <p>task-80 security hardening (aligned with 1.20.1-Fabric task-76): (P0-1) every C2S handler
 * without an existing guard is denied at HEAD for locked players, in particular
 * {@code onSpectatorTeleport} (vanilla spectator teleport to an overworld player would stream
 * overworld chunks/entities to a void spectator) and {@code onPlayerAbilities}; (P1-2) every
 * outbound world-data/entity/position S2C packet is dropped for a locked player until they have
 * entered {@code unilogin:void} ({@code isolationVoidActive=true}), so the join window leaks no
 * overworld chunk / entity spawn / position.</p>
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

    /**
     * task-80/95 outbound isolation filter (all locked void episodes). The two-argument
     * {@code sendPacket(Packet, GenericFutureListener)} is the single funnel of 1.17.1's
     * {@code sendPacket(Packet)}:
     * <ul>
     *   <li>task-95/82: other-player info channels (Team/BossBar/Scoreboard/death message/tab header,
     *       plus other-player chat and vanilla join/leave system messages via
     *       {@link LockedPacketFilter#shouldDropLockedGameMessage}) are dropped for the whole
     *       locked episode; {@code PlayerListS2CPacket} is rewritten entry-by-entry to SELF only
     *       (mixed self+others -> self-only; others-only -> dropped; self-only -> allowed).
     *       Deliberate server-side resync/hide/clear packets set {@code isolationListSyncBypass}.</li>
     *   <li>task-80 P1-2: suppress world-data / entity / position / block / particle / sound / map /
     *       world-border S2C packets for a locked player until they have entered unilogin:void
     *       ({@link LockedPacketFilter#shouldDropPreVoid}); once {@code isolationVoidActive} is set
     *       (before the void teleport packets are sent) this part is off, so void world data arrives
     *       normally. Login, respawn, custom payload, keep-alive, chat, title/subtitle/actionbar,
     *       inventory and command tree packets are not in the drop set.</li>
     * </ul>
     */
    @Inject(method = "sendPacket(Lnet/minecraft/network/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet,
                                               GenericFutureListener<? extends Future<? super Void>> listener,
                                               CallbackInfo ci) {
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
                        if (e != null && e.getProfile() != null && self.equals(e.getProfile().getId())) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        if (hasSelf) {
                            try {
                                // 1.17.1 has a single PlayerListS2CPacket with an Action enum; send just
                                // the self entry of the same action (ADD/UPDATE_*/REMOVE_PLAYER).
                                ((ServerPlayNetworkHandler) (Object) this).sendPacket(
                                        new PlayerListS2CPacket(pl.getAction(), List.of(player)));
                            } catch (Throwable ignored) {
                                // self-only list is best effort; other entries were already cancelled
                            }
                        }
                    }
                    return;
                }
                if (packet instanceof GameMessageS2CPacket gm
                        && LockedPacketFilter.shouldDropLockedGameMessage(gm, player.getUuid())) {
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
                return;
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
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && packet.changesPosition()) {
                s.onMovePacket(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()),
                        packet.getYaw(player.getYaw()), packet.getPitch(player.getPitch()));
            }
            // P0 2026-12-25: rotation-only packets (looking around) are allowed to reach vanilla; any
            // packet that changes the position is cancelled and answered by onMovePacket (immediate
            // pull-back in void isolation, anchored pull-back in lockdown).
            if (packet.changesPosition()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla networking; fail closed for moves
            if (packet.changesPosition()) {
                ci.cancel();
            }
        }
    }

    /**
     * Minecraft 1.17.1 has no signed chat and delivers both plain chat and slash commands through
     * {@code onGameMessage(ChatMessageC2SPacket)} (Yarn renamed it to {@code onChatMessage} only in
     * 1.19; there is no CommandExecutionC2SPacket and no Fabric message event in 0.46.1+1.17). A
     * locked player's plain chat is cancelled and answered, and only whitelisted commands
     * (login/register, /unilogin gui, configured pre-auth whitelist) reach the command dispatcher.
     * Authenticated players are never touched.
     */
    @Inject(method = "onGameMessage", at = @At("HEAD"), cancellable = true)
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
                s.onClientLocale(player, packet.getLanguage());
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

    @Inject(method = "onSignUpdate", at = @At("HEAD"), cancellable = true)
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

    @Inject(method = "onMerchantTradeSelect", at = @At("HEAD"), cancellable = true)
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

    // ------------------------------------------------------------------ task-80 P0-1: deny-by-default

    /** P0-1: vanilla spectator-teleport-to-player must never run for a locked spectator in void. */
    @Inject(method = "onSpectatorTeleport", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorTeleport(SpectatorTeleportC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    /** P0-1: client may not toggle flight / abilities while locked. */
    @Inject(method = "onPlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerAbilities(UpdatePlayerAbilitiesC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onRecipeBookData", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRecipeBookData(RecipeBookDataC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onRecipeCategoryOptions", at = @At("HEAD"), cancellable = true)
    private void unilogin$onRecipeCategoryOptions(RecipeCategoryOptionsC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onAdvancementTab", at = @At("HEAD"), cancellable = true)
    private void unilogin$onAdvancementTab(AdvancementTabC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateCommandBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateCommandBlock(UpdateCommandBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateCommandBlockMinecart", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateCommandBlockMinecart(UpdateCommandBlockMinecartC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onStructureBlockUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onStructureBlockUpdate(UpdateStructureBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onJigsawUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onJigsawUpdate(UpdateJigsawC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onJigsawGenerating", at = @At("HEAD"), cancellable = true)
    private void unilogin$onJigsawGenerating(JigsawGeneratingC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onBookUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBookUpdate(BookUpdateC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onQueryEntityNbt", at = @At("HEAD"), cancellable = true)
    private void unilogin$onQueryEntityNbt(QueryEntityNbtC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onQueryBlockNbt", at = @At("HEAD"), cancellable = true)
    private void unilogin$onQueryBlockNbt(QueryBlockNbtC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onResourcePackStatus", at = @At("HEAD"), cancellable = true)
    private void unilogin$onResourcePackStatus(ResourcePackStatusC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onBoatPaddleState", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBoatPaddleState(BoatPaddleStateC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onPong", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPong(PlayPongC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onHandSwing", at = @At("HEAD"), cancellable = true)
    private void unilogin$onHandSwing(HandSwingC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onCloseHandledScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$onCloseHandledScreen(CloseHandledScreenC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateDifficulty", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateDifficulty(UpdateDifficultyC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onUpdateDifficultyLock", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateDifficultyLock(UpdateDifficultyLockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }
}
