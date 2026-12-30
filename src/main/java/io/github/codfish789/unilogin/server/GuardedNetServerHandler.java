package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.util.Log;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetServerHandler;
import net.minecraft.network.NetworkListenThread;
import net.minecraft.network.packet.Packet102WindowClick;
import net.minecraft.network.packet.Packet106Transaction;
import net.minecraft.network.packet.Packet107CreativeSetSlot;
import net.minecraft.network.packet.Packet108EnchantItem;
import net.minecraft.network.packet.Packet130UpdateSign;
import net.minecraft.network.packet.Packet14BlockDig;
import net.minecraft.network.packet.Packet15Place;
import net.minecraft.network.packet.Packet19EntityAction;
import net.minecraft.network.packet.Packet202PlayerAbilities;
import net.minecraft.network.packet.Packet205ClientCommand;
import net.minecraft.network.packet.Packet250CustomPayload;
import net.minecraft.network.packet.Packet27PlayerInput;
import net.minecraft.network.packet.Packet7UseEntity;
import net.minecraft.network.packet.Packet9Respawn;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * 1.6.4 inbound C2S allowlist/deny for locked (unauthenticated) players.
 *
 * <p>1.6.4 has no Netty inbound pipeline or packet event. The vanilla {@code NetServerHandler}
 * created during login is replaced (on the first server tick after the player appears,
 * before any precheck result) by this subclass: the same {@code INetworkManager} and
 * {@code EntityPlayerMP} are rewired through the {@code NetServerHandler} constructor,
 * the connection state fields (last position, keep-alive counters, tick counters, pending
 * transaction map) are copied, and the handler is swapped into
 * {@code NetworkListenThread.connections} so network ticking continues on this instance.</p>
 *
 * <p>While locked, all state-changing inbound packets are dropped before vanilla handles
 * them: block dig/place, use entity, window click, creative set slot, enchant, sign update,
 * transaction confirm, entity action (sneak/sprint/ride), client command (respawn) and
 * player input. Block dig/place additionally trigger a Packet53BlockChange resync so a
 * client-predicted ghost block is rolled back. Allowed while locked: keep-alive, chat
 * (still gated by the Forge ServerChatEvent + command manager), custom payload (the
 * {@code unilogin} auth channel and FML), client info (locale refresh), auto-complete
 * (filtered by the command wrapper), animation, held item switch, close window and flying
 * (position is immediately clamped back by the tick anchor; look-only updates are kept).
 * Authenticated/exempt players go straight to {@code super}.</p>
 */
final class GuardedNetServerHandler extends NetServerHandler {

    private static final Log LOG = Log.getLogger("UniLogin");

    private final UniLoginRuntime runtime;
    private final String nameLower;

    GuardedNetServerHandler(UniLoginRuntime runtime, MinecraftServer server,
                            net.minecraft.network.INetworkManager manager, EntityPlayerMP player) {
        super(server, manager, player);
        this.runtime = runtime;
        this.nameLower = player.getCommandSenderName().toLowerCase(java.util.Locale.ROOT);
    }

    private boolean locked() {
        return runtime.isLocked(nameLower);
    }

    // The normal tick poll observes departures only after vanilla has saved the player.
    @Override
    public void kickPlayerFromServer(String reason) {
        runtime.restoreBeforeDisconnect(playerEntity, nameLower);
        super.kickPlayerFromServer(reason);
    }

    @Override
    public void handleErrorMessage(String message, Object[] args) {
        runtime.restoreBeforeDisconnect(playerEntity, nameLower);
        super.handleErrorMessage(message, args);
    }

    private void deny(String label) {
        runtime.noteLockedPacketDenied(nameLower, label);
    }

    @Override
    public void handleBlockDig(Packet14BlockDig pkt) {
        if (locked()) {
            deny("BlockDig");
            runtime.resyncBlock(playerEntity, pkt.xPosition, pkt.yPosition, pkt.zPosition);
            return;
        }
        super.handleBlockDig(pkt);
    }

    @Override
    public void handlePlace(Packet15Place pkt) {
        if (locked()) {
            deny("Place");
            int x = pkt.getXPosition();
            int y = pkt.getYPosition();
            int z = pkt.getZPosition();
            runtime.resyncBlock(playerEntity, x, y, z);
            // face-adjacent block where the client predicted a placed block
            int dx = 0, dy = 0, dz = 0;
            int d = pkt.getDirection();
            if (d == 0) dy = -1;
            else if (d == 1) dy = 1;
            else if (d == 2) dz = -1;
            else if (d == 3) dz = 1;
            else if (d == 4) dx = -1;
            else if (d == 5) dx = 1;
            runtime.resyncBlock(playerEntity, x + dx, y + dy, z + dz);
            return;
        }
        super.handlePlace(pkt);
    }

    @Override
    public void handleUseEntity(Packet7UseEntity pkt) {
        if (locked()) {
            deny("UseEntity");
            return;
        }
        super.handleUseEntity(pkt);
    }

    @Override
    public void handleWindowClick(Packet102WindowClick pkt) {
        if (locked()) {
            deny("WindowClick");
            return;
        }
        super.handleWindowClick(pkt);
    }

    @Override
    public void handleCreativeSetSlot(Packet107CreativeSetSlot pkt) {
        if (locked()) {
            deny("CreativeSetSlot");
            return;
        }
        super.handleCreativeSetSlot(pkt);
    }

    @Override
    public void handleEnchantItem(Packet108EnchantItem pkt) {
        if (locked()) {
            deny("EnchantItem");
            return;
        }
        super.handleEnchantItem(pkt);
    }

    @Override
    public void handleUpdateSign(Packet130UpdateSign pkt) {
        if (locked()) {
            deny("UpdateSign");
            return;
        }
        super.handleUpdateSign(pkt);
    }

    @Override
    public void handleTransaction(Packet106Transaction pkt) {
        if (locked()) {
            deny("Transaction");
            return;
        }
        super.handleTransaction(pkt);
    }

    @Override
    public void handleEntityAction(Packet19EntityAction pkt) {
        if (locked()) {
            deny("EntityAction");
            return;
        }
        super.handleEntityAction(pkt);
    }

    @Override
    public void handleClientCommand(Packet205ClientCommand pkt) {
        if (locked()) {
            deny("ClientCommand");
            return;
        }
        super.handleClientCommand(pkt);
    }

    @Override
    public void handleRespawn(Packet9Respawn pkt) {
        if (locked()) {
            deny("Respawn");
            return;
        }
        super.handleRespawn(pkt);
    }

    @Override
    public void func_110774_a(Packet27PlayerInput pkt) {
        if (locked()) {
            deny("PlayerInput");
            return;
        }
        super.func_110774_a(pkt);
    }

    @Override
    public void handlePlayerAbilities(Packet202PlayerAbilities pkt) {
        if (locked()) {
            deny("PlayerAbilities");
            return;
        }
        super.handlePlayerAbilities(pkt);
    }

    @Override
    public void handleCustomPayload(Packet250CustomPayload pkt) {
        if (locked() && !isAllowedCustomPayloadChannel(pkt == null ? null : pkt.channel)) {
            deny("CustomPayload");
            return;
        }
        super.handleCustomPayload(pkt);
    }

    /** Strict custom-payload channel allowlist while locked (C-04). */
    static boolean isAllowedCustomPayloadChannel(String channel) {
        return NetworkChannel.CHANNEL.equals(channel)
                || "FML".equals(channel)
                || "FML|HS".equals(channel)
                || "REGISTER".equals(channel)
                || "UNREGISTER".equals(channel);
    }

    // ------------------------------------------------------------------
    // Installation
    // ------------------------------------------------------------------

    /**
     * Replaces the vanilla handler for this player on the server thread. Idempotent.
     * Returns true when the guard is active (installed now or previously).
     */
    static boolean install(UniLoginRuntime runtime, EntityPlayerMP p) {
        if (p == null || p.playerNetServerHandler == null) {
            return false;
        }
        if (p.playerNetServerHandler instanceof GuardedNetServerHandler) {
            return true;
        }
        try {
            NetServerHandler old = p.playerNetServerHandler;
            GuardedNetServerHandler guard = new GuardedNetServerHandler(runtime,
                    MinecraftServer.getServer(), old.netManager, p);
            // Preserve live connection state (last position, keep-alive ids/timers, tick and
            // spam counters, pending transaction map). Constructor already wired the same
            // manager/server/player, so only differing values need copying.
            for (Field f : NetServerHandler.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    Object oldVal = f.get(old);
                    Object newVal = f.get(guard);
                    if (oldVal != newVal) {
                        f.set(guard, oldVal);
                    }
                } catch (Throwable ignored) {
                    // best effort field copy
                }
            }
            p.playerNetServerHandler = guard;
            boolean swapped = false;
            NetworkListenThread nt = MinecraftServer.getServer().getNetworkThread();
            if (nt != null) {
                for (Field f : NetworkListenThread.class.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) {
                        continue;
                    }
                    f.setAccessible(true);
                    List list = (List) f.get(nt);
                    if (list == null) {
                        continue;
                    }
                    synchronized (list) {
                        int idx = list.indexOf(old);
                        if (idx >= 0) {
                            list.set(idx, guard);
                            swapped = true;
                        }
                    }
                }
            }
            if (!swapped) {
                LOG.warn("UniLogin: inbound guard installed but old handler not found in network thread list; "
                        + "connection may stop ticking");
            }
            LOG.info("UniLogin inbound guard installed for '{}' (locked C2S allowlist active)", p.getCommandSenderName());
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: could not install inbound guard ({})", t.getClass().getSimpleName());
            return false;
        }
    }
}
