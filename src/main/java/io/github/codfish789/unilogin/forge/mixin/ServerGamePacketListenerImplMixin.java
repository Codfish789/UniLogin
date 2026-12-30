package io.github.codfish789.unilogin.forge.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.codfish789.unilogin.forge.ForgeIsolationGuard;
import io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter;
import io.github.codfish789.unilogin.forge.ForgeLoginGuard;
import io.github.codfish789.unilogin.forge.MetadataView;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundBlockEntityTagQuery;
import net.minecraft.network.protocol.game.ServerboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-78 server-side network guards for locked (unauthenticated) players on 1.20.1-Forge:
 *
 * <ul>
 *   <li><b>P1-2 outbound:</b> {@code send(Packet)} drops world-data/entity/position packets while
 *       the locked player is still in the pre-void join window (or returning from void), before
 *       any overworld chunk/entity/position reaches the client.</li>
 *   <li><b>P0-1 C2S allow-list:</b> the vanilla spectator-teleport-to-entity packet and every
 *       other movement/world-read/interaction/creative/query handler is denied at HEAD for locked
 *       players. Only auth/chat-command/chat/keep-alive/teleport-ack/custom-payload/settings (and
 *       the existing suggestion guard) remain reachable; see
 *       {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy}.</li>
 *   <li><b>Movement hard freeze:</b> position-changing move packets are cancelled and snapped back
 *       immediately preserving the current look; look-only packets pass to vanilla. Vanilla/no-mod
 *       clients are frozen by the server exactly like client-Mod players.</li>
 * </ul>
 *
 * Chat commands still pass the existing whitelist; normal chat is cancelled by the existing chat
 * guard; keep-alive, teleport acknowledgement, ClientSettings and the UniLogin custom payload stay
 * allowed. All handlers check the player's live lock state per packet and never cache it.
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

    /**
     * task-199 P0/P2: @Inject(HEAD) handlers run on the Netty thread before vanilla's
     * PacketUtils.ensureRunningOnSameThread. Side-effecting guards (teleport/snap, inventory or
     * block resyncs) must never run there: they return without cancelling and vanilla re-dispatches
     * the handler onto the server thread, where this method is true and the guard runs again.
     */
    private boolean unilogin$onServerThread() {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            return p != null && p.getServer() != null && p.getServer().isSameThread();
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ P1-2 outbound filter

    @Inject(method = {"send(Lnet/minecraft/network/protocol/Packet;)V", "m_9829_(Lnet/minecraft/network/protocol/Packet;)V"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$filterPreVoidOutbound(Packet<?> packet, CallbackInfo ci) {
        unilogin$filterOutbound(packet, ci);
    }

    @Inject(method = {"send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V", "m_243119_(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$filterPreVoidOutboundWithListener(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        unilogin$filterOutbound(packet, ci);
        if (!ci.isCancelled()) {
            MetadataView.record(this, packet);
        }
    }

    /**
     * task-82/93 outbound filter (1.20.1-Forge: send lives on ServerGamePacketListenerImpl):
     * P1-2 pre-void world-data drop; for the whole locked void episode other-player info channels
     * are dropped and buffered, player-list/remove packets are rewritten entry-by-entry to self,
     * and join/leave system messages are suppressed. Deliberate resync/hide/clear packets sent by
     * the server run under listSyncBypass and pass untouched.
     */
    private void unilogin$filterOutbound(Packet<?> packet, CallbackInfo ci) {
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
                if (packet instanceof ClientboundPlayerInfoUpdatePacket pl) {
                    boolean hasSelf = false;
                    boolean hasOther = false;
                    for (ClientboundPlayerInfoUpdatePacket.Entry e : pl.entries()) {
                        if (self.equals(e.profileId())) {
                            hasSelf = true;
                        } else {
                            hasOther = true;
                        }
                    }
                    if (hasOther) {
                        ci.cancel();
                        ForgeIsolationGuard.captureInfo(self, pl);
                        if (hasSelf) {
                            ((ServerGamePacketListenerImpl) (Object) this).send(
                                    new ClientboundPlayerInfoUpdatePacket(pl.actions(), List.of(p)));
                        }
                    }
                    return;
                }
                if (packet instanceof ClientboundPlayerInfoRemovePacket pr) {
                    List<UUID> keep = new ArrayList<>();
                    for (UUID u : pr.profileIds()) {
                        if (self.equals(u)) {
                            keep.add(u);
                        }
                    }
                    if (keep.size() != pr.profileIds().size()) {
                        ci.cancel();
                        ForgeIsolationGuard.captureInfo(self, pr);
                        if (!keep.isEmpty()) {
                            ((ServerGamePacketListenerImpl) (Object) this).send(new ClientboundPlayerInfoRemovePacket(keep));
                        }
                    }
                    return;
                }
                if (ForgeIsolationGuard.isJoinLeaveSystemMessage(packet)) {
                    ci.cancel();
                    return;
                }
                if (ForgeLockedPacketFilter.shouldDropLockedInfo(packet)) {
                    ci.cancel();
                    // task-213: metadata is drop-only while locked and never enters the replay
                    // queue; resyncMetadataAfterAuth clears + sends the current state exactly once
                    // after auth (prevents duplicate ADD / "already exists" Network Protocol Error).
                    if (ForgeLockedPacketFilter.isLockedMetadataPacket(packet)) {
                        return;
                    }
                    ForgeIsolationGuard.captureInfo(self, packet);
                    return;
                }
            }
        } catch (Throwable t) {
            // never let filtering fault propagate into vanilla networking
        }
    }

    // ------------------------------------------------------------------ [H-01] signed chat & command guards

    /**
     * [H-01] Suppresses outbound signed player chat for locked players BEFORE vanilla increments
     * {@code nextChatIndex} or appends to {@code lastSeenMessages.addPending()}, preventing chat
     * signature chain desync on subsequent messages.
     */
    @Inject(method = {"sendPlayerChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            "m_245431_(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/network/chat/ChatType$Bound;)V"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$suppressLockedPlayerChat(PlayerChatMessage message, ChatType.Bound boundChatType, CallbackInfo ci) {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeIsolationGuard.shouldFilterLockedInfo(p)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // never break vanilla signed chat state
        }
    }

    /**
     * [H-01] Intercepts disallowed signed commands on the server thread AFTER vanilla has already
     * validated last-seen messages and consumed signed arguments, just before dispatch.
     */
    @Inject(method = {"performChatCommand(Lnet/minecraft/network/protocol/game/ServerboundChatCommandPacket;Lnet/minecraft/network/chat/LastSeenMessages;)V",
            "m_246958_(Lnet/minecraft/network/protocol/game/ServerboundChatCommandPacket;Lnet/minecraft/network/chat/LastSeenMessages;)V"},
            at = {
                    @At(value = "INVOKE", target = "Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)I"),
                    @At(value = "INVOKE", target = "Lnet/minecraft/commands/Commands;m_242674_(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)I")
            }, cancellable = true, remap = false)
    private void unilogin$blockLockedSignedCommand(ServerboundChatCommandPacket packet, LastSeenMessages lastSeen, CallbackInfo ci) {
        try {
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeIsolationGuard.shouldBlockLockedCommand(p, packet == null ? null : packet.command())) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.error("UniLogin signed command guard failed: {}", t.getClass().getName());
            if (unilogin$locked()) {
                ci.cancel();
            }
        }
    }

    // ------------------------------------------------------------------ movement hard freeze

    @Inject(method = {"handleMovePlayer", "m_7185_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$handleLockedMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P0: Netty thread -> vanilla ensureRunningOnSameThread re-dispatches
        }
        if (ForgeIsolationGuard.handleLockedMove(((ServerGamePacketListenerImpl) (Object) this).player, packet)) {
            ci.cancel();
        }
    }

    // ------------------------------------------------------------------ late ClientSettings

    @Inject(method = {"handleClientInformation", "m_5617_"}, at = @At("TAIL"), remap = false)
    private void unilogin$onClientInformation(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        ForgeIsolationGuard.onClientSettings(((ServerGamePacketListenerImpl) (Object) this).player);
    }

    // ------------------------------------------------------------------ P0-1 C2S deny-list

    /** P0: vanilla spectator teleport-to-entity must never run for a locked spectator. */
    @Inject(method = {"handleTeleportToEntityPacket", "m_6936_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyTeleportToEntity(ServerboundTeleportToEntityPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = {"handleCustomCommandSuggestions", "m_7741_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$blockLockedCommandSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = {"handleSeenAdvancements", "m_6947_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySeenAdvancements(ServerboundSeenAdvancementsPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePaddleBoat", "m_5938_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPaddleBoat(ServerboundPaddleBoatPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleEditBook", "m_6829_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyEditBook(ServerboundEditBookPacket packet, CallbackInfo ci) {
        // vanilla handler does NOT call PacketUtils.ensureRunningOnSameThread: it runs on
        // the Netty thread. This guard is cancel-only (no teleport/resync/state mutation), so
        // cancel directly while locked (task-199 audit exception).
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleContainerButtonClick", "m_6557_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyContainerButtonClick(ServerboundContainerButtonClickPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleContainerClick", "m_5914_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyContainerClick(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P2: never resync inventory on the Netty thread
        }
        if (unilogin$locked()) {
            ci.cancel();
            ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
            ForgeIsolationGuard.onBlockedInventory(p);
        }
    }

    @Inject(method = {"handlePlayerCommand", "m_5681_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleClientCommand", "m_6272_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyClientCommand(ServerboundClientCommandPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleContainerClose", "m_7951_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyContainerClose(ServerboundContainerClosePacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePlaceRecipe", "m_7191_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlaceRecipe(ServerboundPlaceRecipePacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCreativeModeSlot", "m_5964_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyCreativeSlot(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P2: never resync inventory on the Netty thread
        }
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInventory(((ServerGamePacketListenerImpl) (Object) this).player);
        }
    }

    @Inject(method = {"handleAnimate", "m_7953_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySwing(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleJigsawGenerate", "m_6449_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyJigsawGenerate(ServerboundJigsawGeneratePacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePickItem", "m_7965_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPickItem(ServerboundPickItemPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePong", "m_142110_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPong(ServerboundPongPacket packet, CallbackInfo ci) {
        // vanilla handler does NOT call PacketUtils.ensureRunningOnSameThread: it runs on
        // the Netty thread. This guard is cancel-only (no teleport/resync/state mutation), so
        // cancel directly while locked (task-199 audit exception).
        if (unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePlayerAction", "m_7502_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P2: never resync block/inventory on the Netty thread
        }
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedPlayerAction(((ServerGamePacketListenerImpl) (Object) this).player, packet);
        }
    }

    @Inject(method = {"handlePlayerInput", "m_5918_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerInput(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleUseItemOn", "m_6371_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyUseItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P2: never resync block/inventory on the Netty thread
        }
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedUseItemOn(((ServerGamePacketListenerImpl) (Object) this).player, packet);
        }
    }

    @Inject(method = {"handleUseItem", "m_5760_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyUseItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P2: never resync inventory on the Netty thread
        }
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInventory(((ServerGamePacketListenerImpl) (Object) this).player);
        }
    }

    @Inject(method = {"handleInteract", "m_6946_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyInteract(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (!unilogin$onServerThread()) {
            return; // task-199 P2: never resync inventory on the Netty thread
        }
        if (unilogin$locked()) {
            ci.cancel();
            ForgeIsolationGuard.onBlockedInteract(((ServerGamePacketListenerImpl) (Object) this).player, packet);
        }
    }

    @Inject(method = {"handleBlockEntityTagQuery", "m_6780_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyBlockEntityQuery(ServerboundBlockEntityTagQuery packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleEntityTagQuery", "m_7548_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyEntityQuery(ServerboundEntityTagQuery packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleRecipeBookSeenRecipePacket", "m_7411_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyRecipeSeen(ServerboundRecipeBookSeenRecipePacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleRecipeBookChangeSettingsPacket", "m_7982_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyRecipeSettings(ServerboundRecipeBookChangeSettingsPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleRenameItem", "m_5591_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyRenameItem(ServerboundRenameItemPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleResourcePackResponse", "m_7529_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyResourcePack(ServerboundResourcePackPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCarriedItem", "m_7798_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetCarriedItem(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSelectTrade", "m_6321_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySelectTrade(ServerboundSelectTradePacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetBeaconPacket", "m_5712_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetBeacon(ServerboundSetBeaconPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCommandBlock", "m_7192_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetCommandBlock(ServerboundSetCommandBlockPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetCommandMinecart", "m_6629_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetCommandMinecart(ServerboundSetCommandMinecartPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleChangeDifficulty", "m_7477_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyChangeDifficulty(ServerboundChangeDifficultyPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleLockDifficulty", "m_7728_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyLockDifficulty(ServerboundLockDifficultyPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetJigsawBlock", "m_8019_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetJigsawBlock(ServerboundSetJigsawBlockPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handlePlayerAbilities", "m_6828_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyPlayerAbilities(ServerboundPlayerAbilitiesPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSetStructureBlock", "m_7424_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySetStructureBlock(ServerboundSetStructureBlockPacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleMoveVehicle", "m_5659_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denyMoveVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        if (unilogin$onServerThread() && unilogin$locked()) ci.cancel();
    }

    @Inject(method = {"handleSignUpdate", "m_5527_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void unilogin$denySignUpdate(ServerboundSignUpdatePacket packet, CallbackInfo ci) {
        // vanilla handler does NOT call PacketUtils.ensureRunningOnSameThread: it runs on
        // the Netty thread. This guard is cancel-only (no teleport/resync/state mutation), so
        // cancel directly while locked (task-199 audit exception).
        if (unilogin$locked()) ci.cancel();
    }
}
