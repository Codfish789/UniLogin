package io.github.codfish789.unilogin.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-Java tests for the unified post-preview UX standard policy (docs/UX_STANDARD.md):
 * reminder display selection, register-form chat guide, single-line logout kind, real
 * monotonic auth deadline countdown and attempts-row visibility.
 */
public class UxPolicyTest {

    @Test
    public void reminderDisplaySelectionMatchesStandard() {
        // interval 0 disables periodic reminders of every display kind
        assertFalse(UxPolicy.remindersEnabled(0));
        assertTrue(UxPolicy.remindersEnabled(10));
        assertFalse(UxPolicy.titleMode("title", 0));
        assertFalse(UxPolicy.chatMode("chat", 0));

        // default display is title
        assertTrue(UxPolicy.titleMode("title", 10));
        assertFalse(UxPolicy.chatMode("title", 10));
        assertTrue(UxPolicy.reminderUsesTitle(null));
        assertTrue(UxPolicy.reminderUsesTitle("bogus")); // validated values fall back to title
        assertTrue(UxPolicy.titleMode("  TITLE ", 10));

        // chat display is case-insensitive / trimmed
        assertTrue(UxPolicy.chatMode("chat", 10));
        assertTrue(UxPolicy.chatMode("  ChAt ", 10));
        assertFalse(UxPolicy.titleMode("  ChAt ", 10));
        assertFalse(UxPolicy.reminderUsesTitle("chat"));
    }

    @Test
    public void registerFormAlwaysGetsRegisterGuideEvenAfterChatSwitch() {
        assertEquals("unilogin.chat.guide.register", UxPolicy.chatGuideKey(true, false));
        assertEquals("unilogin.chat.guide.register", UxPolicy.chatGuideKey(true, true));
        assertEquals("unilogin.chat.guide.login", UxPolicy.chatGuideKey(false, false));
        assertEquals("unilogin.chat.guide.chatMode", UxPolicy.chatGuideKey(false, true));
    }

    @Test
    public void logoutProducesAtMostOneChatLineKind() {
        // GUI-mode compatible clients get no chat line: the Login GUI reopens directly.
        assertEquals(UxPolicy.LOGOUT_NONE, UxPolicy.logoutChat(true, true));
        // CHAT-mode compatible clients get "Logged out." + clickable [Window login].
        assertEquals(UxPolicy.LOGOUT_WINDOW_BUTTON, UxPolicy.logoutChat(true, false));
        // Vanilla / no compatible client: one line + /login usage hint.
        assertEquals(UxPolicy.LOGOUT_USAGE_HINT, UxPolicy.logoutChat(false, true));
        assertEquals(UxPolicy.LOGOUT_USAGE_HINT, UxPolicy.logoutChat(false, false));
    }

    @Test
    public void deadlineAdoptsOnceThenOnlyTightens() {
        long now = 1_000_000L;
        // first Challenge / REAUTH: no live deadline -> adopt now + remaining
        long d = UxPolicy.adoptOrClampDeadline(0L, now, 50, 0L);
        assertEquals(now + 50_000L, d);
        // rotated Challenge that claims a larger remaining time must NOT extend the deadline
        assertEquals(now + 50_000L, UxPolicy.adoptOrClampDeadline(d, now + 5_000L, 50, 0L));
        // rotated Challenge with a smaller remaining time pulls it earlier
        assertEquals(now + 5_000L + 30_000L, UxPolicy.adoptOrClampDeadline(d, now + 5_000L, 30, 0L));
        // ModeState/OpenGui snapshot can only pull it earlier too
        long d2 = now + 40_000L;
        assertEquals(now + 10_000L + 12_000L, UxPolicy.adoptOrClampDeadline(d2, now + 10_000L, 12, 0L));
        assertEquals(d2, UxPolicy.adoptOrClampDeadline(d2, now + 10_000L, 45, 0L));
        // an expired deadline (e.g. after reauth) adopts the fresh candidate
        assertEquals(now + 3_000L + 60_000L, UxPolicy.adoptOrClampDeadline(now + 3_000L, now + 3_000L, 60, 0L));
        // hard maximum is honoured
        long capped = UxPolicy.adoptOrClampDeadline(0L, now, 500_000, 3_600_000L);
        assertEquals(now + 3_600_000L, capped);
        // negative/over-range seconds are clamped to 0..3600
        assertEquals(now, UxPolicy.adoptOrClampDeadline(0L, now, -5, 0L));
        assertEquals(now + 3_600_000L, UxPolicy.adoptOrClampDeadline(0L, now, 99_999, 0L));
    }

    @Test
    public void remainingSecondsCeilsAndNeverGoesNegative() {
        assertEquals(50, UxPolicy.remainingSeconds(50_000L, 0L));
        assertEquals(1, UxPolicy.remainingSeconds(1L, 0L));
        assertEquals(1, UxPolicy.remainingSeconds(999L, 0L));
        assertEquals(1, UxPolicy.remainingSeconds(1_000L, 0L));
        assertEquals(1, UxPolicy.remainingSeconds(1_001L, 1_000L)); // 1ms left rounds up to 1s
        assertEquals(0, UxPolicy.remainingSeconds(1_000L, 1_000L));
        assertEquals(0, UxPolicy.remainingSeconds(-500L, 0L));
    }

    @Test
    public void attemptsRowShownOnBothFormsWithRealServerCount() {
        assertTrue(UxPolicy.showAttempts(true, 2));    // Register form shows real attempts too
        assertTrue(UxPolicy.showAttempts(true, 0));
        assertTrue(UxPolicy.showAttempts(true, 254));
        assertFalse(UxPolicy.showAttempts(true, 0xFF)); // unknown/0xFF hidden
        assertFalse(UxPolicy.showAttempts(true, -1));
        assertTrue(UxPolicy.showAttempts(false, 2));
        assertTrue(UxPolicy.showAttempts(false, 0));
        assertTrue(UxPolicy.showAttempts(false, 254));
        assertFalse(UxPolicy.showAttempts(false, 0xFF)); // unknown/0xFF hidden
        assertFalse(UxPolicy.showAttempts(false, -1));
    }

    @Test
    public void actionbarAttemptsShownForBothFormsAndFallsBackWhenUnknown() {
        // 2026-12-25 clarification: the actionbar "Attempts left" is shown on Register and Login.
        assertEquals(3, UxPolicy.actionbarAttempts(3, 5));
        assertEquals(2, UxPolicy.actionbarAttempts(2, 5));
        assertEquals(1, UxPolicy.actionbarAttempts(1, 5));
        assertEquals(0, UxPolicy.actionbarAttempts(0, 5));
        assertEquals(254, UxPolicy.actionbarAttempts(254, 5));
        // unknown / invalid wire value falls back to the configured max attempts
        assertEquals(5, UxPolicy.actionbarAttempts(0xFF, 5));
        assertEquals(5, UxPolicy.actionbarAttempts(-1, 5));
        assertEquals(0, UxPolicy.actionbarAttempts(0xFF, -3));
        assertEquals(254, UxPolicy.actionbarAttempts(0xFF, 999));
    }

    @Test
    public void reminderBlockRestartsOnFormOrLocaleChange() {
        // not shown yet -> start
        assertTrue(UxPolicy.titleNeedsRestart(false, -1, 1, null, "en_us"));
        // shown, same form + same locale -> only the actionbar needs refreshing
        assertFalse(UxPolicy.titleNeedsRestart(true, 1, 1, "en_us", "en_us"));
        // form changed (Register <-> Login) -> resend title+subtitle+actionbar
        assertTrue(UxPolicy.titleNeedsRestart(true, 2, 1, "en_us", "en_us"));
        // late ClientSettings / language switch -> resend title+subtitle+actionbar in new locale
        assertTrue(UxPolicy.titleNeedsRestart(true, 1, 1, "en_us", "zh_cn"));
        // unknown previous locale also restarts
        assertTrue(UxPolicy.titleNeedsRestart(true, 1, 1, null, "en_us"));
    }

    @Test
    public void registerStatusLineShowsAttempts() throws Exception {
        String gui = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue("status line shows attempts on Register too", gui.contains("if (showAttempts(registerForm())) {"));
        assertFalse("old login-only gate removed", gui.contains("!registerForm() && showAttempts(false)"));
        assertTrue("status line still uses localized attempts label", gui.contains("\"unilogin.gui.label.remainingAttempts\""));
    }
}
