package io.github.codfish789.unilogin.forge;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.world.BossEvent;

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

    /** Observe definitions only after the outbound privacy filter has allowed the packet. */
    public static void record(Object listener, Packet<?> packet) {
        if (packet instanceof ClientboundSetPlayerTeamPacket) {
            ClientboundSetPlayerTeamPacket team = (ClientboundSetPlayerTeamPacket) packet;
            ClientboundSetPlayerTeamPacket.Action action = team.getTeamAction();
            if (action != null) {
                team(listener, team.getName(), action == ClientboundSetPlayerTeamPacket.Action.ADD);
            }
        } else if (packet instanceof ClientboundSetObjectivePacket) {
            ClientboundSetObjectivePacket objective = (ClientboundSetObjectivePacket) packet;
            int method = objective.getMethod();
            if (method == ClientboundSetObjectivePacket.METHOD_ADD || method == ClientboundSetObjectivePacket.METHOD_REMOVE) {
                objective(listener, objective.getObjectiveName(), method == ClientboundSetObjectivePacket.METHOD_ADD);
            }
        } else if (packet instanceof ClientboundBossEventPacket) {
            ((ClientboundBossEventPacket) packet).dispatch(new ClientboundBossEventPacket.Handler() {
                @Override
                public void add(UUID id, Component name, float progress, BossEvent.BossBarColor color,
                                BossEvent.BossBarOverlay overlay, boolean darken, boolean music, boolean fog) {
                    boss(listener, id, true);
                }

                @Override
                public void remove(UUID id) {
                    boss(listener, id, false);
                }
            });
        } else if (packet instanceof ClientboundBundlePacket) {
            for (Packet<?> element : ((ClientboundBundlePacket) packet).subPackets()) {
                record(listener, element);
            }
        }
    }
}
