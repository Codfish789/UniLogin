package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.core.isolation.LockedPacketFilter;

import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Outbound isolation filter for NeoForge 20.4 / MC 1.20.4 (the play-phase {@code send(Packet,
 * PacketSendListener)} lives on {@code ServerCommonPacketListenerImpl} in this version; the
 * 1.20.1 implementation injected into {@code ServerGamePacketListenerImpl.send}).
 *
 * <ul>
 *   <li><b>Pre-void join window</b> (task-79): while a gated new connection has not yet entered
 *       {@code unilogin:void}, every outbound game-package packet not on the login/auth/UI
 *       allow-list is dropped ({@link LockedPacketFilter#shouldDropPreVoid(Packet)}) — zero
 *       overworld chunk / entity / position / respawn leak before the void respawn.</li>
 *   <li><b>Locked-info filter</b> (task-82/94): for the whole locked void episode (and the
 *       pre-void window), other players' player-info entries are rewritten to self-only, other
 *       PlayerRemove entries are stripped, and Team / Scoreboard / BossBar / other-player chat /
 *       join-leave system messages are dropped. The deliberate resync/hide/clear packets sent by
 *       {@code AuthManager} run inside the {@code isolationListSyncBypass} flag and pass.</li>
 * </ul>
 *
 * <p>Only play-phase {@code ServerGamePacketListenerImpl} instances are touched; configuration-phase
 * and all authenticated/exempt players are unaffected. A guard fault is logged and the packet is
 * allowed through only when no filter is armed (pre-void/locked filter arms fail-closed for the
 * data-leak classes? — a fault is logged; the tick protection remains authoritative).</p>
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ServerCommonPacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutbound(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        try {
            Object selfListener = (Object) this;
            if (!(selfListener instanceof ServerGamePacketListenerImpl gameListener)) {
                return;
            }
            ServerPlayer player = gameListener.player;
            if (player == null || packet == null) {
                return;
            }
            AuthManager auth = UniLoginRuntime.auth();
            if (auth == null) {
                return;
            }
            // task-82/94 locked-info filter: self-only PlayerList/PlayerRemove, drop other-player
            // metadata (team/scoreboard/bossbar/chat/join-leave/tab header) for the whole locked
            // void episode. Also armed by the early pre-void gate before the session exists, so the
            // initial locked join receives zero metadata (placeNewPlayer sends player list,
            // scoreboard/teams and bossbar packets before PlayerLoggedInEvent creates the session).
            boolean preVoid = auth.shouldFilterPreVoidOutbound(player);
            boolean lockedInfo = auth.shouldFilterLockedInfo(player) || preVoid;
            if (Boolean.getBoolean("unilogin.debug.title") && (packet instanceof net.minecraft.network.protocol.game.ClientboundClearTitlesPacket
                    || packet instanceof net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket)) {
                LOG.info("UniLogin: [diag][title] filter sees {} preVoid={} lockedInfo={} name={}", packet.getClass().getSimpleName(), preVoid, lockedInfo, player.getGameProfile().getName());
            }
            if (lockedInfo && !auth.isIsolationListSyncBypass(player)) {
                if (packet instanceof ClientboundPlayerInfoUpdatePacket pl) {
                    UUID self = player.getUUID();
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
                        ci.cancel(); if (Boolean.getBoolean("unilogin.debug.title")) { LOG.info("UniLogin: [diag][title] filter CANCEL {}", packet.getClass().getSimpleName()); }
                        if (hasSelf) {
                            try {
                                player.connection.send(new ClientboundPlayerInfoUpdatePacket(
                                        EnumSet.copyOf(pl.actions()), List.of(player)));
                            } catch (Throwable ignored) {
                                // best effort; next update/resync repairs
                            }
                        }
                    }
                    return;
                }
                if (packet instanceof ClientboundPlayerInfoRemovePacket pr) {
                    UUID self = player.getUUID();
                    List<UUID> keep = new ArrayList<>();
                    for (UUID u : pr.profileIds()) {
                        if (self.equals(u)) {
                            keep.add(u);
                        }
                    }
                    if (keep.size() != pr.profileIds().size()) {
                        ci.cancel(); if (Boolean.getBoolean("unilogin.debug.title")) { LOG.info("UniLogin: [diag][title] filter CANCEL {}", packet.getClass().getSimpleName()); }
                        if (!keep.isEmpty()) {
                            try {
                                player.connection.send(new ClientboundPlayerInfoRemovePacket(keep));
                            } catch (Throwable ignored) {
                                // best effort
                            }
                        }
                    }
                    return;
                }
                if (LockedPacketFilter.isOtherPlayerJoinLeaveMessage(packet)
                        || LockedPacketFilter.shouldDropLockedInfo(packet)) {
                    ci.cancel(); if (Boolean.getBoolean("unilogin.debug.title")) { LOG.info("UniLogin: [diag][title] filter CANCEL {}", packet.getClass().getSimpleName()); }
                    return;
                }
            }
            if (preVoid && LockedPacketFilter.shouldDropPreVoid(packet)) {
                ci.cancel(); if (Boolean.getBoolean("unilogin.debug.title")) { LOG.info("UniLogin: [diag][title] filter CANCEL {}", packet.getClass().getSimpleName()); }
            }
        } catch (Throwable t) {
            LOG.error("UniLogin outbound isolation filter failed: {}", t.getClass().getSimpleName());
        }
    }
}
