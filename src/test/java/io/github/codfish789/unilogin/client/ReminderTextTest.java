package io.github.codfish789.unilogin.client;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Vanilla UI style v2: 1.7.10 HUD title/actionbar policy (no Minecraft types needed).
 * Title is one gold bold "[ Register ]"/"[ Login ]" string (no gradient); subtitle and
 * actionbar are NOT bold; actionbar carries real seconds and real attempts above the hotbar.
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
    public void actionbarTemplateFillsSecondsAndAttemptsWithoutBold() {
        // Vanilla v2: no &l anywhere; labels &7 grey, numbers &6 gold, separator &8 dark grey.
        String en = "&7Time left: &6{seconds}&r&7s &8\u00b7 &7Attempts left: &6{attempts}&r&7";
        assertFalse("vanilla v2 actionbar must not be bold", en.contains("&l"));
        assertEquals("\u00a77Time left: \u00a76117\u00a7r\u00a77s \u00a78\u00b7 \u00a77Attempts left: \u00a763\u00a7r\u00a77",
                ReminderText.format(en, 117, 3));
        assertEquals("\u00a77Time left: \u00a760\u00a7r\u00a77s \u00a78\u00b7 \u00a77Attempts left: \u00a760\u00a7r\u00a77",
                ReminderText.format(en, -5, -1));
        String zh = "&7\u5269\u4f59\u65f6\u95f4\uff1a&6{seconds}&r&7 \u79d2 &8\u00b7 &7\u5269\u4f59\u6b21\u6570\uff1a&6{attempts}&r&7";
        assertFalse("vanilla v2 actionbar must not be bold", zh.contains("&l"));
        assertEquals("\u00a77\u5269\u4f59\u65f6\u95f4\uff1a\u00a7658\u00a7r\u00a77 \u79d2 \u00a78\u00b7 \u00a77\u5269\u4f59\u6b21\u6570\uff1a\u00a762\u00a7r\u00a77",
                ReminderText.format(zh, 58, 2));
        assertEquals("", ReminderText.format(null, 1, 1));
        // subtitle is command-only and not bold: no {seconds}/{attempts} placeholders, no &l
        String sub = "&b/register&r &7<password> <confirm>";
        assertFalse(sub.contains("{seconds}"));
        assertFalse(sub.contains("{attempts}"));
        assertFalse(sub.contains("&l"));
        assertEquals("\u00a7b/register\u00a7r \u00a77<password> <confirm>",
                ReminderText.formatSubtitle(sub));
    }

    @Test
    public void titleIsOneGoldBoldBracketStringWithoutGradient() {
        // Vanilla v2: whole [ Register ] / [ Login ] is gold #FFAA00 + bold, brackets included.
        assertEquals("[ Register ]", ReminderText.titleText("Register"));
        assertEquals("[ Login ]", ReminderText.titleText("Login"));
        assertEquals("[  ]", ReminderText.titleText(""));
        assertEquals("[  ]", ReminderText.titleText(null));
        assertEquals(0xFFAA00, UiTheme.HUD_TITLE_GOLD);
        assertEquals(0xFFAA00, UiTheme.GOLD);
    }
}
