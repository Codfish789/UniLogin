package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PickFromInventoryC2SPacket;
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
 * world interaction, containers, inventory, command whitelist, suggestions) plus tick-based
 * pull-back in {@code ProtectionManager}. Minecraft 1.17.1 has no signed chat and no Fabric message
 * event: both plain chat and slash commands arrive through {@code onGameMessage}; locked plain chat
 * is cancelled, only whitelisted commands reach the dispatcher.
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
}
