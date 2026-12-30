package io.github.codfish789.unilogin.server;

import net.minecraft.scoreboard.IScoreObjectiveCriteria;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VisibleObjectivesTest {
    @Test
    public void neverExposeUndisplayedObjectivesOrRepeatSharedSlots() {
        Scoreboard board = new Scoreboard();
        ScoreObjective shown = board.addScoreObjective("shown", IScoreObjectiveCriteria.DUMMY);
        ScoreObjective hidden = board.addScoreObjective("hidden", IScoreObjectiveCriteria.DUMMY);
        assertTrue(VisibleObjectives.from(board).isEmpty());
        board.setObjectiveInDisplaySlot(1, shown);
        board.setObjectiveInDisplaySlot(18, shown);
        assertEquals(1, VisibleObjectives.from(board).size());
        assertTrue(VisibleObjectives.from(board).contains(shown));
        assertFalse(VisibleObjectives.from(board).contains(hidden));
        board.setObjectiveInDisplaySlot(1, null);
        assertTrue(VisibleObjectives.from(board).contains(shown));
        board.setObjectiveInDisplaySlot(18, null);
        assertTrue(VisibleObjectives.from(board).isEmpty());
    }
}
