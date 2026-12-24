package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.LockedPacketFilter;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.c2s.play.AdvancementTabC2SPacket;
import net.minecraft.network.packet.c2s.play.BoatPaddleStateC2SPacket;
import net.minecraft.network.packet.c2s.play.BookUpdateC2SPacket;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.ConfirmScreenActionC2SPacket;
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
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.c2s.play.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket;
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
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for unauthenticated players on Minecraft 1.16.5 (retrofit task-107):
 *
 * <ul>
 *   <li><b>Outbound isolation filter (task-76/82/91):</b> while locked in void isolation: player list
 *       entries are filtered entry-by-entry to SELF only; other-player info channels (bossbar, tab
 *       header/footer, scoreboard/teams, other players' chat/join-leave/death GameMessages) are
 *       dropped; during the pre-void join window all world/entity/position/block/particle/sound/
 *       map/world-border packets are dropped. Server-initiated resync/clear packets bypass via
 *       {@code isolationListSyncBypass}; disconnect/kick drain bypasses all filters via
 *       {@code isolationVoidDisconnecting} so ClearTitle/empty actionbar/Kick are delivered.</li>
 *   <li><b>C2S deny (task-76 P0):</b> every 1.16.5 Play handler is either in the minimal allowlist
 *       (chat/commands, ClientSettings, CustomPayload, KeepAlive, TeleportConfirm, command
 *       completions) or has a HEAD-cancel guard here. In particular {@code onSpectatorTeleport} is
 *       cancelled for locked spectators (the P0 void-escape/overview leak).</li>
 *   <li><b>Movement (task-73):</b> look-only {@code PlayerMoveC2SPacket.LookOnly} packets are
 *       allowed through so the camera turns; position-changing packets are cancelled and snapped
 *       back immediately by {@link UniLoginServer#onMovePacket} (no throttle in void).</li>
 *   <li><b>Chat (1.16.5):</b> chat and slash commands share {@code onGameMessage(ChatMessageC2SPacket)};
 *       plain chat from a locked player is cancelled with the missing-slash hint and commands go
 *       through the whitelist ({@code onCommandExecution}). No signed chat exists in 1.16.5.</li>
 * </ul>
 */
@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Shadow
    public ServerPlayerEntity player;

    @Shadow
    private boolean floating;

    @Shadow
    private int floatingTicks;

    /**
     * 1.16.5-specific false-positive fix (retrofit task-107): this handler cancels locked players'
     * movement packets at HEAD (freeze / void snap-back), so vanilla's {@code onPlayerMove} never
     * recomputes the server-side {@code floating} flag. Vanilla {@code ServerPlayNetworkHandler.tick()}
     * increments {@code floatingTicks} whenever that stale flag is true (even for spectators) and
     * disconnects at &gt;80 ticks with {@code multiplayer.disconnect.flying}. A player who was
     * airborne (e.g. /logout while jumping, or raw movement over air) just before locking would be
     * kicked ~4s into the void wait room. Clear the stale anti-fly state every tick while locked;
     * after authentication the flag is recomputed normally by vanilla from real movement packets.
     */
    @Inject(method = "tick", at = @At("HEAD"))
    private void unilogin$clearStaleFloatingAntiFly(CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.isLockedPlayer(player) && (floating || floatingTicks != 0)) {
                floating = false;
                floatingTicks = 0;
            }
        } catch (Throwable ignored) {
            // never let the anti-fly reset interfere with vanilla tick handling
        }
    }

    private boolean unilogin$locked() {
        UniLoginServer s = UniLoginServer.peek();
        return s != null && s.isLockedPlayer(player);
    }

    // ------------------------------------------------------------------ task-76/82 outbound filter

    /**
     * Outbound isolation filter (all locked void episodes):
     *  - PlayerListS2CPacket is rewritten entry-by-entry to SELF only (mixed self+others -> self-only
     *    packet; others-only -> dropped; self-only -> allowed).
     *  - other-player info channels (Team/BossBar/Scoreboard/tab header/other chat/join-leave/death)
     *    are dropped while locked.
     *  - during the pre-void join window, world-data/entity/block/particle/sound/map/world-border/
     *    position packets are dropped; once isolationVoidActive is set (before the void teleport
     *    packets) the pre-void filter is off and void chunks/position arrive.
     *  - authentication re-sends the full player list and disables these filters; /logout hides
     *    other players and actively clears already-delivered client metadata.
     */
    @Inject(method = "sendPacket(Lnet/minecraft/network/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedOutbound(Packet<?> packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s == null || player == null || packet == null) {
                return;
            }
            if (s.shouldFilterLockedInfo(player) && !s.isIsolationListSyncBypass(player)) {
                if (packet instanceof PlayerListS2CPacket) {
                    PlayerListS2CPacket pl = (PlayerListS2CPacket) packet;
                    // 1.16.5 dedicated server strips the client-only getEntries()/getAction()
                    // getters from the runtime jar; read the fields through the Mixin accessor.
                    PlayerListS2CPacketAccessor acc = (PlayerListS2CPacketAccessor) (Object) pl;
                    java.util.UUID self = player.getUuid();
                    boolean hasSelf = false;
                    boolean hasOther = false;
                    for (PlayerListS2CPacket.Entry e : acc.unilogin$entries()) {
                        java.util.UUID id = e.getProfile() == null ? null : e.getProfile().getId();
                        if (self.equals(id)) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        if (hasSelf) {
                            ((ServerPlayNetworkHandler) (Object) this).sendPacket(
                                    new PlayerListS2CPacket(acc.unilogin$action(), player));
                        }
                    }
                    return;
                }
                if (packet instanceof GameMessageS2CPacket
                        && LockedPacketFilter.isHiddenOtherPlayerMessage((GameMessageS2CPacket) packet)) {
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

    /**
     * task-73: look-only packets pass through (camera turns); position-changing packets are
     * cancelled and snapped back immediately by {@link UniLoginServer#onMovePacket}. In 1.16.5 all
     * movement variants share PlayerMoveC2SPacket (LookOnly/PositionOnly/Both subclasses).
     */
    @Inject(method = "onPlayerMove", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerMove(PlayerMoveC2SPacket packet, CallbackInfo ci) {
        if (!unilogin$locked()) {
            return;
        }
        try {
            if (packet instanceof PlayerMoveC2SPacket.LookOnly) {
                UniLoginServer s = UniLoginServer.peek();
                if (s != null) {
                    s.onLookPacket(player, packet.getYaw(player.yaw), packet.getPitch(player.pitch));
                }
                return; // allow look-only through to vanilla (camera may turn; never moves)
            }
            UniLoginServer s = UniLoginServer.peek();
            if (s != null) {
                s.onMovePacket(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()),
                        packet.getYaw(player.yaw), packet.getPitch(player.pitch));
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla networking
        }
        ci.cancel();
    }

    /**
     * 1.16.5 routes both chat and slash commands through onGameMessage. Commands go through the
     * whitelist (onCommandExecution); plain chat from a locked player is cancelled and answered
     * with the missing-slash hint. Unlocked players are untouched.
     */
    @Inject(method = "onGameMessage", at = @At("HEAD"), cancellable = true)
    private void unilogin$onGameMessage(ChatMessageC2SPacket packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s == null) {
                return;
            }
            String message = packet.getChatMessage();
            if (message == null || message.isEmpty()) {
                return;
            }
            if (message.startsWith("/")) {
                if (!s.onCommandExecution(player, message)) {
                    ci.cancel();
                }
            } else if (!s.onChatMessage(player, message)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let a guard fault break chat handling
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
                s.onClientLocale(player, ((ClientSettingsC2SPacketAccessor) (Object) packet).unilogin$language());
            } catch (Throwable ignored) {
                // locale refresh is best-effort
            }
        }
    }

    // ------------------------------------------------------------------ task-76 P0-1: deny guards

    /** P0-1: vanilla spectator-teleport-to-player must never run for a locked spectator in void. */
    @Inject(method = "onSpectatorTeleport", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSpectatorTeleport(SpectatorTeleportC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onPlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPlayerAction(PlayerActionC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            // correct client-side prediction (ghost holes / predicted item changes) by sending
            // the authoritative block state(s) / inventory back to this player.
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

    @Inject(method = "onPlayerAbilities", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdatePlayerAbilities(UpdatePlayerAbilitiesC2SPacket packet, CallbackInfo ci) {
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
    private void unilogin$onUpdateStructureBlock(UpdateStructureBlockC2SPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "onJigsawUpdate", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUpdateJigsaw(UpdateJigsawC2SPacket packet, CallbackInfo ci) {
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

    @Inject(method = "onConfirmScreenAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$onConfirmScreenAction(ConfirmScreenActionC2SPacket packet, CallbackInfo ci) {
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
