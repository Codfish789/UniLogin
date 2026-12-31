package io.github.codfish789.unilogin.core;

import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

/** Scoreboard definitions sent to a connection. Never carry them across reconnects. */
public final class MetadataView {
    private static final WeakHashMap<Object, MetadataView> VIEWS = new WeakHashMap<>();
    private final Set<String> teams = new HashSet<>();
    private final Set<String> objectives = new HashSet<>();

    private MetadataView() {}

    public static synchronized void team(Object listener, String name, boolean added) {
        change(listener, name, added, true);
    }

    public static synchronized void objective(Object listener, String name, boolean added) {
        change(listener, name, added, false);
    }

    private static void change(Object listener, String name, boolean added, boolean team) {
        MetadataView view = added ? VIEWS.computeIfAbsent(listener, key -> new MetadataView()) : VIEWS.get(listener);
        if (view == null) {
            return;
        }
        Set<String> names = team ? view.teams : view.objectives;
        if (added) {
            names.add(name);
        } else {
            names.remove(name);
            if (view.teams.isEmpty() && view.objectives.isEmpty()) {
                VIEWS.remove(listener);
            }
        }
    }

    static synchronized boolean hasDefinitions(Object listener) {
        return VIEWS.containsKey(listener);
    }

    static synchronized boolean hasTeam(Object listener, String name) {
        MetadataView view = VIEWS.get(listener);
        return view != null && view.teams.contains(name);
    }

    static synchronized boolean hasObjective(Object listener, String name) {
        MetadataView view = VIEWS.get(listener);
        return view != null && view.objectives.contains(name);
    }
}
