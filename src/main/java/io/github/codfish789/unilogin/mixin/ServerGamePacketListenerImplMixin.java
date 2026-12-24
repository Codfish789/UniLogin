package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.BlockResync;
import io.github.codfish789.unilogin.core.UniLoginRuntime;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for locked (unauthenticated/authenticating) players.
 *
 * <ul>
 *   <li>Tab completion: requests are dropped at the handler before vanilla/other mods compute
 *       suggestions (RUNTIME §4.1 #6, UX standard §4).</li>
 *   <li>World interaction packets (break/place/use actions, movement, entity interaction, container
 *       clicks, creative slots, pick/swap) are cancelled at packet level. For cancelled block
 *       actions the authoritative block state(s) and inventory menu are resynced to the acting
 *       client so vanilla/no-mod clients never keep predicted ghost holes/blocks/items (UX
 *       standard §4; see {@link BlockResync}).</li>
 *   <li>On disconnect the runtime restores a void-isolated player before vanilla saves playerdata
 *       (UX standard §5).</li>
 * </ul>
 *
 * <p>Authenticated / EXEMPT players are never touched. A guard fault is logged and the packet is
 * cancelled (fail-closed).</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private ServerPlayer unilogin$player() {
        return ((ServerGamePacketListenerImpl) (Object) this).player;
    }

    private static boolean unilogin$locked(ServerPlayer player) {
        AuthManager auth = UniLoginRuntime.auth();
        return auth != null && auth.isLockedPlayer(player);
    }

    // ------------------------------------------------------------------ UX §3 / hardening: Tab completion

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

    // ------------------------------------------------------------------ UX §4: server-side lock + resync

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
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
                ci.cancel();
                BlockResync.onBlockedInteractItem(player);
            }
        } catch (Throwable t) {
            LOG.error("UniLogin item-interaction guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin movement guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleInteract", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin entity-interaction guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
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
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin container-button guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = unilogin$player();
            if (unilogin$locked(player)) {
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
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin pick-item guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerCommand", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        try {
            if (unilogin$locked(unilogin$player())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin player-command guard failed: {}", t.getClass().getSimpleName());
            ci.cancel();
        }
    }

    // ------------------------------------------------------------------ UX §5: void isolation disconnect restore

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
