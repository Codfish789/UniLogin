package io.github.codfish789.unilogin.forge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.netty.buffer.Unpooled;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.IPacket;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SChatPacket;
import net.minecraft.network.play.server.SCombatPacket;
import net.minecraft.network.play.server.SDisplayObjectivePacket;
import net.minecraft.network.play.server.SPlayerListHeaderFooterPacket;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.network.play.server.SScoreboardObjectivePacket;
import net.minecraft.network.play.server.STeamsPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket.Operation;
import net.minecraft.network.play.server.SUpdateScorePacket;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.ServerScoreboard;
import net.minecraft.util.text.StringTextComponent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** The view belongs to one play connection, including the period before PlayerLoggedInEvent. */
public final class LockedPlayerView {
    public interface Holder {
        LockedPlayerView unilogin$view();
    }

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final ThreadLocal<IPacket<?>> OWN = new ThreadLocal<>();

    // Vanilla only exposes the packet getters on the physical client. Keep the last ADD and
    // one update per operation for each bar actually addressed to this connection.
    private final Map<UUID, EnumMap<Operation, SUpdateBossInfoPacket>> bars = new LinkedHashMap<>();
    private SPlayerListHeaderFooterPacket header;

    static boolean privatePacket(IPacket<?> packet) {
        return packet instanceof SChatPacket || packet instanceof SPlayerListItemPacket
                || packet instanceof SPlayerListHeaderFooterPacket || packet instanceof STeamsPacket
                || packet instanceof SScoreboardObjectivePacket || packet instanceof SDisplayObjectivePacket
                || packet instanceof SUpdateScorePacket || packet instanceof SUpdateBossInfoPacket
                || packet instanceof SCombatPacket;
    }

    /** Permit exactly this packet. Nested sends by a different mod still pass through the filter. */
    static void sendOwned(ServerPlayerEntity viewer, IPacket<?> packet) {
        IPacket<?> previous = OWN.get();
        OWN.set(packet);
        try {
            viewer.connection.sendPacket(packet);
        } finally {
            if (previous == null) {
                OWN.remove();
            } else {
                OWN.set(previous);
            }
        }
    }

    public boolean suppress(ServerPlayerEntity viewer, IPacket<?> packet) {
        if (viewer == null || !privatePacket(packet) || packet == OWN.get()) {
            return false;
        }
        AuthManager auth = UniLoginMod.runtime();
        if (auth == null) {
            return false;
        }
        try {
            if (packet instanceof SUpdateBossInfoPacket) {
                remember((SUpdateBossInfoPacket) packet);
            } else if (packet instanceof SPlayerListHeaderFooterPacket) {
                header = (SPlayerListHeaderFooterPacket) packet;
            }
            UUID id = viewer.getUniqueID();
            // The vanilla roster, teams and scoreboard arrive before Forge fires the join event.
            return auth.isLocked(id) || (!auth.isAuthenticated(id)
                    && !ForgeEvents.isExemptJoin(viewer.getServer(), viewer.getScoreboardName(), auth.config()));
        } catch (Exception e) {
            LOG.warn("UniLogin could not filter player metadata: {}", e.getClass().getSimpleName());
            return true;
        }
    }

    synchronized void remember(SUpdateBossInfoPacket packet) throws IOException {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            packet.writePacketData(buffer);
            UUID id = buffer.readUniqueId();
            Operation op = buffer.readEnumValue(Operation.class);
            if (op == Operation.REMOVE) {
                bars.remove(id);
            } else if (op == Operation.ADD) {
                EnumMap<Operation, SUpdateBossInfoPacket> current = new EnumMap<>(Operation.class);
                current.put(op, packet);
                bars.put(id, current);
            } else if (bars.containsKey(id)) {
                bars.get(id).put(op, packet);
            }
        } finally {
            buffer.release();
        }
    }

    synchronized List<IPacket<?>> bossPackets(boolean locked) throws IOException {
        List<IPacket<?>> result = new ArrayList<>();
        for (Map.Entry<UUID, EnumMap<Operation, SUpdateBossInfoPacket>> entry : bars.entrySet()) {
            if (!locked) {
                result.addAll(entry.getValue().values());
                continue;
            }
            PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
            try {
                buffer.writeUniqueId(entry.getKey());
                buffer.writeEnumValue(Operation.REMOVE);
                SUpdateBossInfoPacket remove = new SUpdateBossInfoPacket();
                remove.readPacketData(buffer);
                result.add(remove);
            } finally {
                buffer.release();
            }
        }
        return result;
    }

    static SPlayerListHeaderFooterPacket emptyHeader() throws IOException {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            buffer.writeTextComponent(new StringTextComponent(""));
            buffer.writeTextComponent(new StringTextComponent(""));
            SPlayerListHeaderFooterPacket reset = new SPlayerListHeaderFooterPacket();
            reset.readPacketData(buffer);
            return reset;
        } finally {
            buffer.release();
        }
    }

    /** Clear only this viewer on re-lock. Restore from the current world on successful auth. */
    void sync(ServerPlayerEntity viewer, boolean locked) {
        try {
            List<ServerPlayerEntity> others = new ArrayList<>(viewer.getServer().getPlayerList().getPlayers());
            others.remove(viewer);
            if (!others.isEmpty()) {
                sendOwned(viewer, new SPlayerListItemPacket(locked ? SPlayerListItemPacket.Action.REMOVE_PLAYER
                        : SPlayerListItemPacket.Action.ADD_PLAYER, others));
            }
            if (header != null) {
                sendOwned(viewer, locked ? emptyHeader() : header);
            }
            ServerScoreboard board = viewer.getServer().getScoreboard();
            for (ScorePlayerTeam team : board.getTeams()) {
                sendOwned(viewer, new STeamsPacket(team, locked ? 1 : 0));
            }
            if (locked) {
                // getDestroyPackets would advertise the still-active server display slots.
                for (int slot = 0; slot < 19; slot++) {
                    if (board.getObjectiveInDisplaySlot(slot) != null) {
                        sendOwned(viewer, new SDisplayObjectivePacket(slot, null));
                    }
                }
            }
            for (ScoreObjective obj : VisibleObjectives.from(board)) {
                if (locked) {
                    sendOwned(viewer, new SScoreboardObjectivePacket(obj, 1));
                } else {
                    for (IPacket<?> packet : board.getCreatePackets(obj)) {
                        sendOwned(viewer, packet);
                    }
                }
            }
            for (IPacket<?> packet : bossPackets(locked)) {
                sendOwned(viewer, packet);
            }
        } catch (Exception e) {
            LOG.error("UniLogin player metadata synchronization failed: {}", e.getClass().getSimpleName());
            if (locked) {
                viewer.connection.disconnect(new StringTextComponent("UniLogin: please reconnect."));
            }
        }
    }
}
