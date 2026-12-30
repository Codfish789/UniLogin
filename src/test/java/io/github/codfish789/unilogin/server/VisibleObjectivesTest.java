package io.github.codfish789.unilogin.server;

import net.minecraft.scoreboard.ScoreObjectiveCriteria;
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
        ScoreObjective shown = board.func_96535_a("shown", ScoreObjectiveCriteria.field_96641_b);
        ScoreObjective hidden = board.func_96535_a("hidden", ScoreObjectiveCriteria.field_96641_b);
        assertTrue(VisibleObjectives.from(board).isEmpty());
        board.func_96530_a(1, shown);
        board.func_96530_a(2, shown);
        assertEquals(1, VisibleObjectives.from(board).size());
        assertTrue(VisibleObjectives.from(board).contains(shown));
        assertFalse(VisibleObjectives.from(board).contains(hidden));
        board.func_96530_a(1, null);
        assertTrue(VisibleObjectives.from(board).contains(shown));
        board.func_96530_a(2, null);
        assertTrue(VisibleObjectives.from(board).isEmpty());
    }
}
