package io.github.codfish789.unilogin.server;

import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;

/** Vanilla clients only track objectives assigned to display slots, once per objective. */
final class VisibleObjectives {
    private VisibleObjectives() {
    }

    static Set<ScoreObjective> from(Scoreboard board) {
        Set<ScoreObjective> shown = new LinkedHashSet<ScoreObjective>();
        for (int slot = 0; slot < 19; slot++) {
            ScoreObjective objective = board.getObjectiveInDisplaySlot(slot);
            if (objective != null) {
                shown.add(objective);
            }
        }
        return shown;
    }
}
