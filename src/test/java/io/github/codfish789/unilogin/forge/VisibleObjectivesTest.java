package io.github.codfish789.unilogin.forge;

import net.minecraft.scoreboard.ScoreCriteria;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.text.StringTextComponent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class VisibleObjectivesTest {
    @Test
    public void neverExposeUndisplayedObjectivesOrRepeatSharedSlots() {
        Scoreboard board = new Scoreboard();
        ScoreObjective shown = board.addObjective("shown", ScoreCriteria.DUMMY, new StringTextComponent("Shown"), ScoreCriteria.RenderType.INTEGER);
        ScoreObjective hidden = board.addObjective("hidden", ScoreCriteria.DUMMY, new StringTextComponent("Hidden"), ScoreCriteria.RenderType.INTEGER);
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
