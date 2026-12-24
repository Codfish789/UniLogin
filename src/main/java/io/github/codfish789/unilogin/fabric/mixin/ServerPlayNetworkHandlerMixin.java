package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.DisconnectionInfo;
import net.minecraft.network.packet.c2s.play.ButtonClickC2SPacket;
import net.minecraft.network.packet.c2s.play.ChangeGameModeC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PickItemFromBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PickItemFromEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.c2s.play.SpectatorTeleportC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateBeaconC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdatePlayerAbilitiesC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSignC2SPacket;
import net.minecraft.network.packet.c2s.play.VehicleMoveC2SPacket;
import net.minecraft.network.packet.c2s.common.ClientOptionsC2SPacket;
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
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && packet.changesPosition()) {
                s.onMovePacket(player, packet.getX(player.getX()), packet.getY(player.getY()), packet.getZ(player.getZ()),
                        packet.getYaw(player.getYaw()), packet.getPitch(player.getPitch()));
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla networking
        }
        ci.cancel();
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
}
