package io.github.codfish789.unilogin.forge.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.forge.ForgeIsolationGuard;
import io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter;
import io.github.codfish789.unilogin.forge.ForgeLoginGuard;
import io.github.codfish789.unilogin.forge.MetadataView;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket;
import net.minecraft.network.protocol.game.ServerboundBlockEntityTagQuery;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundEditBookPacket;
import net.minecraft.network.protocol.game.ServerboundEntityTagQuery;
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
import net.minecraft.network.protocol.game.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookChangeSettingsPacket;
import net.minecraft.network.protocol.game.ServerboundRecipeBookSeenRecipePacket;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.network.protocol.game.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.game.ServerboundSeenAdvancementsPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import io.netty.util.concurrent.GenericFutureListener;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.18.2-Forge retrofit of the task-78/82/93/96/104 security packet guard (ported from
 * 1.20.1-Forge 2d22720 with 1.18.2 official/SRG mappings, verified against the real 1.18.2
 * Forge 40.2.34 SRG server jar).
 *
 * <ul>
 *   <li><b>P1-2 outbound filter</b>: while a locked player is in the pre-void join window, world /
 *       entity / position / block / particle / sound / map / border packets are dropped (see
 *       ForgeLockedPacketFilter.PRE_VOID_DROP); Respawn/Login/CustomPayload/title/actionbar pass.
 *       Once void isolation is active (s.inVoid) the filter is off and void packets arrive.</li>
 *   <li><b>P2/93 locked info</b>: for the whole locked void episode other-player player-info
 *       entries are stripped to self, remove packets are filtered, join/leave and death system
 *       messages and other players' chat are dropped, Team/Scoreboard/BossBar/Tab/death metadata is
 *       dropped and buffered. Deliberate clear/resync packets run under listSyncBypass and pass.</li>
 *   <li><b>P0 spectate + C2S deny-by-default</b>: ConnectionMixin drops every inbound packet not
 *       in the allowlist; this mixin additionally cancels the vanilla handlers for locked players
 *       (defense-in-depth) and keeps the existing Tab-completion block for locked sessions.</li>
 *   <li><b>Hard freeze</b>: handleMovePlayer HEAD; position packets are cancelled and immediately
 *       snapped back (epsilon 1e-4, no 250ms throttle) with the packet's current look; look-only
 *       packets pass to vanilla and update the anchor rotation. Every-tick pull-back lives in
 *       ForgeEvents.enforceLock.</li>
 *   <li><b>Late ClientSettings</b>: handleClientInformation TAIL refreshes locale reminders.</li>
 * </ul>
 *
 * All handler guards read the live lock state per packet (never cached). Server-only (config
 * "server" list). Method arrays carry both official and 1.18.2 SRG names with remap=false, the
 * same pattern proven on 1.20.1-Forge, so production SRG runtime and dev runtime both resolve.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private boolean unilogin$locked() {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            return ForgeLoginGuard.isLocked(p);
        } catch (Throwable t) {
            LOG.error("UniLogin packet guard failed: {}", t.getClass().getName());
            return true; // Fail-closed: a guard fault must never expose the locked player.
        }
    }

    // ------------------------------------------------------------------ P1-2 outbound filter

    @Inject(method = {"send(Lnet/minecraft/network/protocol/Packet;)V", "m_141995_(Lnet/minecraft/network/protocol/Packet;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$filterOutbound(Packet<?> packet, CallbackInfo ci) {
        unilogin$filterOutboundInternal(packet, ci);
    }

    @Inject(method = {"send(Lnet/minecraft/network/protocol/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V",
            "m_9831_(Lnet/minecraft/network/protocol/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$filterOutboundWithListener(Packet<?> packet, GenericFutureListener<?> listener, CallbackInfo ci) {
        unilogin$filterOutboundInternal(packet, ci);
        if (!ci.isCancelled()) {
            MetadataView.record(this, packet);
        }
    }

    /**
     * task-82/93 outbound filter (1.18.2: ServerGamePacketListenerImpl.send):
     * P1-2 pre-void world-data drop; whole locked void episode other-player info channels dropped
     * and buffered; legacy ClientboundPlayerInfoPacket rewritten entry-by-entry to self;
     * join/leave/death system chat and other players' chat suppressed. Deliberate resync/clear
     * packets sent by ForgeBridge run under listSyncBypass and pass untouched.
     */
    private void unilogin$filterOutboundInternal(Packet<?> packet, CallbackInfo ci) {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (p == null || packet == null) {
                return;
            }
            if (ForgeIsolationGuard.shouldFilterPreVoidOutbound(p, packet)) {
                ci.cancel();
                return;
            }
            if (ForgeIsolationGuard.shouldFilterLockedInfo(p)) {
                UUID self = p.getUUID();
                if (packet instanceof ClientboundPlayerInfoPacket info) {
                    unilogin$filterPlayerInfo(p, self, info, ci);
                    return;
                }
                if (ForgeIsolationGuard.isJoinLeaveSystemMessage(packet)) {
                    ci.cancel();
                    return;
                }
                if (ForgeLockedPacketFilter.shouldDropLockedInfo(packet)) {
                    ci.cancel();
                    if (ForgeLockedPacketFilter.isLockedMetadataPacket(packet)) {
                        // task-212: never buffer team/objective/score/display/bossbar for replay;
                        // auth resync clears the client model and sends current state once.
                        return;
                    }
                    ForgeIsolationGuard.captureInfo(self, packet);
                    return;
                }
                if (ForgeIsolationGuard.shouldDropLockedChat(packet)) {
                    ci.cancel();
                    return;
                }
            }
        } catch (Throwable t) {
            // never let filtering fault propagate into vanilla networking
        }
    }

    /**
     * 1.18.2 legacy player-info packet (one action per packet: ADD_PLAYER / UPDATE_GAME_MODE /
     * UPDATE_LATENCY / UPDATE_DISPLAY_NAME / REMOVE_PLAYER). While locked only the player's own
     * entry may reach the client; mixed batches are dropped and (for ADD_PLAYER) re-sent with the
     * self entry only. The dropped original is buffered for the auth-time resync (task-93).
     */
    private void unilogin$filterPlayerInfo(ServerPlayer p, UUID self, ClientboundPlayerInfoPacket info, CallbackInfo ci) {
        try {
            List<ClientboundPlayerInfoPacket.PlayerUpdate> entries = info.getEntries();
            if (entries == null || entries.isEmpty()) {
                return;
            }
            boolean hasSelf = false;
            boolean hasOther = false;
            for (ClientboundPlayerInfoPacket.PlayerUpdate e : entries) {
                if (e != null && e.getProfile() != null && self.equals(e.getProfile().getId())) {
                    hasSelf = true;
                } else {
                    hasOther = true;
                }
            }
            if (!hasOther) {
                return; // only self (or no entries): allowed untouched
            }
            ci.cancel();
            ForgeIsolationGuard.captureInfo(self, info);
            if (hasSelf && info.getAction() == ClientboundPlayerInfoPacket.Action.ADD_PLAYER) {
                // Re-send only our own entry (recurses once and passes the only-self check above).
                ((ServerGamePacketListenerImpl) (Object) this).send(new ClientboundPlayerInfoPacket(
                        ClientboundPlayerInfoPacket.Action.ADD_PLAYER, p));
            } else if (hasSelf && info.getAction() == ClientboundPlayerInfoPacket.Action.REMOVE_PLAYER) {
                // A remove batch that includes self: keep our own removal only (not normally sent
                // for self during play, but must never erase the whole Tab list of another player).
                ((ServerGamePacketListenerImpl) (Object) this).send(new ClientboundPlayerInfoPacket(
                        ClientboundPlayerInfoPacket.Action.REMOVE_PLAYER, p));
            }
        } catch (Throwable ignored) {
            // the packet was already cancelled; filtering is authoritative
        }
    }

    // ------------------------------------------------------------------ movement hard freeze

    @Inject(method = {"handleMovePlayer", "m_7185_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$handleLockedMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        // task-196: HEAD runs on the Netty thread BEFORE vanilla ensureRunningOnSameThread.
        // Off-thread: return WITHOUT cancelling/teleporting/mutating state; vanilla re-dispatches
        // the packet on the server thread, where this hook runs again and only then cancels/snaps.
        ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
        net.minecraft.server.MinecraftServer srv = player == null ? null : player.getServer();
        final boolean onServerThread = srv != null && srv.isSameThread();
        if (!MoveGuardPolicy.mayHandleOnCurrentThread(onServerThread)) {
            return;
        }
        boolean handled = ForgeIsolationGuard.handleLockedMove(player, packet);
        if (MoveGuardPolicy.shouldCancel(onServerThread, handled)) {
            ci.cancel();
        }
    }

    // ------------------------------------------------------------------ late ClientSettings

    @Inject(method = {"handleClientInformation", "m_5617_"}, at = @At("TAIL"), remap = false)
    private void unilogin$onClientInformation(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        ForgeIsolationGuard.onClientSettings(((ServerGamePacketListenerImpl) (Object) this).player);
    }

    // ------------------------------------------------------------------ P0-1 C2S deny-by-default handlers

    /** P0: vanilla spectator teleport-to-entity must never run for a locked spectator. */
    @Inject(method = {"handleTeleportToEntityPacket", "m_6936_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyTeleportToEntity(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = {"handleCustomCommandSuggestions", "m_7741_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$blockLockedCommandSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = {"handleSeenAdvancements", "m_6947_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySeenAdvancements(ServerboundSeenAdvancementsPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePaddleBoat", "m_5938_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPaddleBoat(ServerboundPaddleBoatPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleEditBook", "m_6829_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyEditBook(ServerboundEditBookPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleContainerButtonClick", "m_6557_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyContainerButtonClick(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleContainerClick", "m_5914_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInventory(((ServerGamePacketListenerImpl) (Object) this).player);
        }
    }

    @Inject(method = {"handlePlayerCommand", "m_5681_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleClientCommand", "m_6272_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyClientCommand(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleContainerClose", "m_7951_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyContainerClose(ServerboundContainerClosePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePlaceRecipe", "m_7191_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlaceRecipe(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCreativeModeSlot", "m_5964_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInventory(((ServerGamePacketListenerImpl) (Object) this).player);
        }
    }

    @Inject(method = {"handleAnimate", "m_7953_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySwing(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleJigsawGenerate", "m_6449_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyJigsawGenerate(ServerboundJigsawGeneratePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePickItem", "m_7965_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPickItem(ServerboundPickItemPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePong", "m_142110_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPong(ServerboundPongPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePlayerAction", "m_7502_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedPlayerAction(((ServerGamePacketListenerImpl) (Object) this).player, packet);
        }
    }

    @Inject(method = {"handlePlayerInput", "m_5918_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerInput(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleUseItemOn", "m_6371_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedUseItemOn(((ServerGamePacketListenerImpl) (Object) this).player, packet);
        }
    }

    @Inject(method = {"handleUseItem", "m_5760_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyUseItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInventory(((ServerGamePacketListenerImpl) (Object) this).player);
        }
    }

    @Inject(method = {"handleInteract", "m_6946_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInteract(((ServerGamePacketListenerImpl) (Object) this).player, packet);
        }
    }

    @Inject(method = {"handleBlockEntityTagQuery", "m_6780_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyBlockEntityQuery(ServerboundBlockEntityTagQuery packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleEntityTagQuery", "m_7548_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyEntityQuery(ServerboundEntityTagQuery packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleRecipeBookSeenRecipePacket", "m_7411_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyRecipeSeen(ServerboundRecipeBookSeenRecipePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleRecipeBookChangeSettingsPacket", "m_7982_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyRecipeSettings(ServerboundRecipeBookChangeSettingsPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleRenameItem", "m_5591_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyRenameItem(ServerboundRenameItemPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleResourcePackResponse", "m_7529_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyResourcePack(ServerboundResourcePackPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCarriedItem", "m_7798_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetCarriedItem(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSelectTrade", "m_6321_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySelectTrade(ServerboundSelectTradePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetBeaconPacket", "m_5712_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetBeacon(ServerboundSetBeaconPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCommandBlock", "m_7192_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetCommandBlock(ServerboundSetCommandBlockPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCommandMinecart", "m_6629_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetCommandMinecart(ServerboundSetCommandMinecartPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleChangeDifficulty", "m_7477_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyChangeDifficulty(ServerboundChangeDifficultyPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleLockDifficulty", "m_7728_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyLockDifficulty(ServerboundLockDifficultyPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetJigsawBlock", "m_8019_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetJigsawBlock(ServerboundSetJigsawBlockPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePlayerAbilities", "m_6828_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerAbilities(ServerboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetStructureBlock", "m_7424_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetStructureBlock(ServerboundSetStructureBlockPacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleMoveVehicle", "m_5659_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyMoveVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSignUpdate", "m_5527_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySignUpdate(ServerboundSignUpdatePacket packet, CallbackInfo ci) {
        if (unilogin$locked()) ci.cancel();
    }
}
