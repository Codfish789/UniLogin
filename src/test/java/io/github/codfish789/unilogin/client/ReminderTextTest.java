package io.github.codfish789.unilogin.client;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * task-83: 1.7.10 HUD actionbar retrofit policy (no Minecraft types needed). The actionbar
 * is drawn above the hotbar with real seconds and real attempts; the subtitle has no seconds.
 */
public class ReminderTextTest {

    @Test
    public void actionbarUsesNativeReferencePositionClearOfChatAndHotbar() {
        // task-88: native overlay-message reference sh-59. 854x480@2 -> logical 427x240:
        // y=181 (text 181..189 + shadow/backing to 191); vanilla chat last line ~199..208;
        // hotbar top 218. No overlap with the chat last line, still above the hotbar.
        assertEquals(59, ReminderText.ACTIONBAR_BOTTOM_OFFSET);
        assertEquals(181, ReminderText.actionbarY(240));
        assertEquals(301, ReminderText.actionbarY(360));
        assertEquals(ReminderText.ACTIONBAR_MIN_Y, ReminderText.actionbarY(20));
        assertTrue("actionbar must stay above the chat last line", ReminderText.actionbarY(240) + 10 <= 240 - ReminderText.CHAT_LAST_LINE_TOP_OFFSET);
        assertTrue("actionbar must stay above the hotbar", ReminderText.actionbarY(240) + 10 < 240 - ReminderText.HOTBAR_HEIGHT);
        assertTrue("actionbar must stay on screen", ReminderText.actionbarY(240) >= 0);
        // old overlapping position (sh-22-12) must no longer be used
        assertTrue(ReminderText.actionbarY(240) < 240 - 22 - 12);
    }

    @Test
    public void attemptsUseRealServerValuesAndUnknownIsZero() {
        assertEquals(3, ReminderText.attemptsForDisplay(3));
        assertEquals(2, ReminderText.attemptsForDisplay(2));
        assertEquals(1, ReminderText.attemptsForDisplay(1));
        assertEquals(0, ReminderText.attemptsForDisplay(0));
        assertEquals(0, ReminderText.attemptsForDisplay(0xFF)); // unknown / post-auth sentinel
        assertEquals(0, ReminderText.attemptsForDisplay(-1));
        assertEquals(0, ReminderText.attemptsForDisplay(255));
        assertEquals(254, ReminderText.attemptsForDisplay(254));
    }

    @Test
    public void actionbarTemplateFillsSecondsAndAttemptsWithStyles() {
        String en = "&7Time left: &6&l{seconds}s &8\u00b7 &7Attempts left: &6&l{attempts}";
        assertEquals("\u00a77Time left: \u00a76\u00a7l117s \u00a78\u00b7 \u00a77Attempts left: \u00a76\u00a7l3",
                ReminderText.format(en, 117, 3));
        assertEquals("\u00a77Time left: \u00a76\u00a7l0s \u00a78\u00b7 \u00a77Attempts left: \u00a76\u00a7l0",
                ReminderText.format(en, -5, -1));
        String zh = "&7\u5269\u4f59\u65f6\u95f4\uff1a&6&l{seconds} \u79d2 &8\u00b7 &7\u5269\u4f59\u6b21\u6570\uff1a&6&l{attempts}";
        assertEquals("\u00a77\u5269\u4f59\u65f6\u95f4\uff1a\u00a76\u00a7l58 \u79d2 \u00a78\u00b7 \u00a77\u5269\u4f59\u6b21\u6570\uff1a\u00a76\u00a7l2",
                ReminderText.format(zh, 58, 2));
        assertEquals("", ReminderText.format(null, 1, 1));
        // subtitle is command-only: no {seconds}/{attempts} placeholders
        String sub = "&b&l/register&r &7<password> <confirm>";
        assertFalse(sub.contains("{seconds}"));
        assertFalse(sub.contains("{attempts}"));
        assertEquals("\u00a7b\u00a7l/register\u00a7r \u00a77<password> <confirm>",
                ReminderText.formatSubtitle(sub));
    }
}
