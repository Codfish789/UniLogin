package io.github.codfish789.unilogin.forge;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import io.netty.buffer.Unpooled;
import net.minecraft.network.IPacket;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SScoreboardObjectivePacket;
import net.minecraft.network.play.server.STeamsPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;

/** Definitions actually sent to one client. A reconnect starts with an empty local model. */
public final class MetadataView {
    private static final WeakHashMap<Object, MetadataView> VIEWS = new WeakHashMap<>();
    private final Set<String> teams = new HashSet<>();
    private final Set<String> objectives = new HashSet<>();
    private final Set<UUID> bars = new HashSet<>();

    private MetadataView() {
    }

    private static <T> void change(Object listener, T name, boolean added,
                                   java.util.function.Function<MetadataView, Set<T>> select) {
        synchronized (VIEWS) {
            MetadataView view = added ? VIEWS.computeIfAbsent(listener, key -> new MetadataView()) : VIEWS.get(listener);
            if (view == null) {
                return;
            }
            Set<T> names = select.apply(view);
            if (added) {
                names.add(name);
            } else {
                names.remove(name);
                if (view.teams.isEmpty() && view.objectives.isEmpty() && view.bars.isEmpty()) {
                    VIEWS.remove(listener);
                }
            }
        }
    }

    static void team(Object listener, String name, boolean added) {
        change(listener, name, added, view -> view.teams);
    }

    static void objective(Object listener, String name, boolean added) {
        change(listener, name, added, view -> view.objectives);
    }

    static void boss(Object listener, UUID id, boolean added) {
        change(listener, id, added, view -> view.bars);
    }

    static boolean hasTeam(Object listener, String name) {
        synchronized (VIEWS) {
            MetadataView view = VIEWS.get(listener);
            return view != null && view.teams.contains(name);
        }
    }

    static boolean hasObjective(Object listener, String name) {
        synchronized (VIEWS) {
            MetadataView view = VIEWS.get(listener);
            return view != null && view.objectives.contains(name);
        }
    }

    static boolean hasBoss(Object listener, UUID id) {
        synchronized (VIEWS) {
            MetadataView view = VIEWS.get(listener);
            return view != null && view.bars.contains(id);
        }
    }

    /** The dedicated 1.16.5 server strips the client-side packet getters. Read the wire prefix. */
    public static void record(Object listener, IPacket<?> packet) {
        if (!(packet instanceof STeamsPacket) && !(packet instanceof SScoreboardObjectivePacket)
                && !(packet instanceof SUpdateBossInfoPacket)) {
            return;
        }
        PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
        try {
            packet.write(buf);
            if (packet instanceof SUpdateBossInfoPacket) {
                UUID id = buf.readUUID();
                SUpdateBossInfoPacket.Operation action = buf.readEnum(SUpdateBossInfoPacket.Operation.class);
                if (action == SUpdateBossInfoPacket.Operation.ADD || action == SUpdateBossInfoPacket.Operation.REMOVE) {
                    boss(listener, id, action == SUpdateBossInfoPacket.Operation.ADD);
                }
            } else {
                String name = buf.readUtf(32767);
                int action = buf.readUnsignedByte();
                if (action == 0 || action == 1) {
                    if (packet instanceof STeamsPacket) {
                        team(listener, name, action == 0);
                    } else {
                        objective(listener, name, action == 0);
                    }
                }
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Could not inspect scoreboard metadata", ex);
        } finally {
            buf.release();
        }
    }
}
