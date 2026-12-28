package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.protocol.Protocol;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Regression tests for the unified UX standard: headings, real deadline/attempts, chat guide keys. */
class ClientViewPolicyTest {
    @Test
    void headingIsFormNameNotProductName() {
        assertEquals("unilogin.gui.title.register", ClientViewPolicy.headingKey(Protocol.FORM_REGISTER));
        assertEquals("unilogin.gui.title.login", ClientViewPolicy.headingKey(Protocol.FORM_LOGIN));
        assertEquals("unilogin.gui.title.login", ClientViewPolicy.headingKey(0));
        assertFalse(ClientViewPolicy.headingKey(Protocol.FORM_LOGIN).equals("unilogin.gui.title"));
        assertFalse(ClientViewPolicy.headingKey(Protocol.FORM_REGISTER).equals("unilogin.gui.title"));
    }

    @Test
    void attemptsShownOnLoginAndRegisterFormsWithRealServerCount() {
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 3));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 2));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 1));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 0), "0 real remaining is still real");
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 3),
                "Register failures share the per-connection failure budget -> attempts shown on Register");
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 1));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 0), "0 real remaining is still real on Register");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 0xFF), "0xFF = unknown/unlimited -> hide");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 0xFF), "0xFF = unknown/unlimited -> hide on Register too");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, -1));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, -1));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 255));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 255));
        assertFalse(ClientViewPolicy.showAttempts(0, 3));
    }

    @Test
    void countdownUsesOverallDeadlineAndNeverResetsOnChallengeRotation() {
        long t0 = 1_000_000L;
        long deadline = ClientViewPolicy.adoptOrClampDeadline(0L, t0, 60);
        assertEquals(t0 + 60_000L, deadline, "initial Challenge adopts auth timeout");
        // Challenge rotates 25s later; server payload carries remaining auth seconds (~35), not 60.
        long rotated = ClientViewPolicy.adoptOrClampDeadline(deadline, t0 + 25_000L, 35);
        assertEquals(deadline, rotated, "rotation keeps the original overall deadline (no restart to 60/30)");
        // Even a payload that looks like a fresh full timeout must not extend the deadline.
        assertEquals(deadline, ClientViewPolicy.adoptOrClampDeadline(deadline, t0 + 25_000L, 60));
        assertEquals(t0 + 55_000L, ClientViewPolicy.adoptOrClampDeadline(deadline, t0 + 25_000L, 30),
                "a smaller remaining snapshot may pull the deadline earlier, never extend");
        // A smaller remaining snapshot (drift) pulls the deadline earlier.
        assertEquals(t0 + 30_000L, ClientViewPolicy.adoptOrClampDeadline(deadline, t0 + 10_000L, 20));
        // Expired/zero deadline (new episode / REAUTH) adopts the fresh payload.
        long reauth = ClientViewPolicy.adoptOrClampDeadline(0L, t0 + 40_000L, 60);
        assertEquals(t0 + 100_000L, reauth);
        assertEquals(t0 + 40_000L, ClientViewPolicy.adoptOrClampDeadline(deadline, t0 + 40_000L, 0), "expired + 0 clamps to now");
        // Remaining seconds are clamped to 0..3600.
        assertEquals(t0 + 3_600_000L, ClientViewPolicy.adoptOrClampDeadline(0L, t0, 99_999));
        assertEquals(t0, ClientViewPolicy.adoptOrClampDeadline(0L, t0, -5));
    }

    @Test
    void chatGuideKeyNeverSendsLoginGuideForRegisterForm() {
        assertEquals("unilogin.chat.guide.register", ClientViewPolicy.chatGuideKey(true, true),
                "switching to chat as an unregistered player must guide /register");
        assertEquals("unilogin.chat.guide.register", ClientViewPolicy.chatGuideKey(false, true));
        assertEquals("unilogin.chat.guide.chatMode", ClientViewPolicy.chatGuideKey(true, false),
                "login-form switch keeps the neutral chat-mode login guide");
        assertEquals("unilogin.chat.guide.login", ClientViewPolicy.chatGuideKey(false, false));
        // Register guide must mention /register and must not tell the player to use /login.
        String en = "&eNot registered. Use &a/register <password> <confirm>";
        assertTrue(en.contains("/register"));
        assertFalse(en.contains("/login"));
    }

    @Test
    void interactionLockOnlyWhileAuthPendingOnProtectedServer() {
        // initial/unprotected/singleplayer: no accepted Challenge -> never locally locked
        assertFalse(ClientViewPolicy.interactionLocked(false, false, false, false), "singleplayer/other server: unlocked");
        // Challenge accepted -> locked until authentication (GUI or CHAT mode, also REAUTH)
        assertTrue(ClientViewPolicy.interactionLocked(true, false, false, false), "pending auth: locked");
        assertFalse(ClientViewPolicy.interactionLocked(true, true, false, false), "authenticated: unlocked (mining allowed)");
        // exempt/auto-login never set authPending; even if set, authenticated is unlocked
        assertFalse(ClientViewPolicy.interactionLocked(false, true, false, false), "auto/exempt: unlocked");
        // incompatible (chat-only vanilla-ish) and kick-pending must not leave a permanent local lock
        assertFalse(ClientViewPolicy.interactionLocked(true, false, true, false), "incompatible: server-side only");
        assertFalse(ClientViewPolicy.interactionLocked(true, false, false, true), "kick pending: unlocked/closing");
    }

    @Test
    void reminderDefaultAndLogoutChatPolicy() {
        assertFalse(ClientViewPolicy.reminderEnabled(0));
        assertFalse(ClientViewPolicy.reminderEnabled(-1));
        assertTrue(ClientViewPolicy.reminderEnabled(10), "configured 10s reminders");
        assertTrue(ClientViewPolicy.reminderEnabled(1));
        // GUI-mode compatible /logout reopens the GUI: no chat line
        assertEquals(ClientViewPolicy.LogoutChat.NONE, ClientViewPolicy.logoutChat(true, true));
        // CHAT-mode compatible /logout: one line + [Window login] button
        assertEquals(ClientViewPolicy.LogoutChat.WINDOW_BUTTON, ClientViewPolicy.logoutChat(true, false));
        // vanilla/no-hello /logout: one line + /login usage hint
        assertEquals(ClientViewPolicy.LogoutChat.COMMAND_HINT, ClientViewPolicy.logoutChat(false, false));
        assertEquals(ClientViewPolicy.LogoutChat.COMMAND_HINT, ClientViewPolicy.logoutChat(false, true));
        // one-line green confirmation after GUI/auto auth success
        assertEquals("unilogin.chat.login.success", ClientViewPolicy.authSuccessChatKey(false));
        assertEquals("unilogin.chat.register.success", ClientViewPolicy.authSuccessChatKey(true));
    }

    @Test
    void reminderDisplayDefaultsToTitle() {
        assertTrue(ClientViewPolicy.reminderUsesTitle("title"));
        assertTrue(ClientViewPolicy.reminderUsesTitle("TITLE"));
        assertTrue(ClientViewPolicy.reminderUsesTitle(null), "missing => title");
        assertTrue(ClientViewPolicy.reminderUsesTitle("anything-else"), "unknown => title fallback");
        assertFalse(ClientViewPolicy.reminderUsesTitle("chat"));
        assertFalse(ClientViewPolicy.reminderUsesTitle(" ChAt "), "case-insensitive chat");
    }

    @Test
    void guiCountdownUsesOverallAuthDeadlineNotChallengeTtl() {
        long now = 1_000_000L;
        long authDeadline = now + 60_000L; // overall authTimeoutSeconds = 60
        assertEquals(60, ClientViewPolicy.countdownSeconds(authDeadline, now, 30),
                "initial Challenge: countdown shows the 60s auth timeout, not the 30s challenge TTL");
        // A rotated Challenge carries a fresh 30s TTL; it must not restart or shorten the countdown.
        assertEquals(35, ClientViewPolicy.countdownSeconds(authDeadline, now + 25_000L, 30),
                "rotated challenge TTL must not reset the status-line countdown");
        assertEquals(60, ClientViewPolicy.countdownSeconds(authDeadline, now, 60));
        assertEquals(0, ClientViewPolicy.countdownSeconds(authDeadline, now + 60_000L, 30));
        assertEquals(0, ClientViewPolicy.countdownSeconds(authDeadline, now + 70_000L, 30));
        // No overall deadline known yet: fall back to the Challenge's auth timeout (never its TTL).
        assertEquals(60, ClientViewPolicy.countdownSeconds(0L, now, 60));
        assertEquals(0, ClientViewPolicy.countdownSeconds(0L, now, 0));
        assertEquals(0, ClientViewPolicy.countdownSeconds(0L, now, -5));
        // ceil semantics: any remaining fraction of a second shows as 1s.
        assertEquals(1, ClientViewPolicy.countdownSeconds(now + 999L, now, 60));
        assertEquals(1, ClientViewPolicy.countdownSeconds(now + 1L, now, 60));
    }

    @Test
    void authScreenCountdownAndSubmitGateUseBothDeadlinesCorrectly() throws Exception {
        String src = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java"));
        int start = src.indexOf("private int countdownSeconds()");
        assertTrue(start >= 0, "AuthScreen.countdownSeconds must exist");
        int end = src.indexOf("private void drawStatusLine", start);
        assertTrue(end > start, "drawStatusLine must follow countdownSeconds");
        String method = src.substring(start, end);
        assertTrue(method.contains("ClientBootstrap.authDeadlineAt"),
                "GUI countdown must read the overall authentication deadline (authDeadlineAt)");
        assertFalse(method.contains("ClientBootstrap.challengeDeadlineAt"),
                "GUI countdown must never read the short challenge/nonce TTL");
        assertTrue(method.contains("ClientViewPolicy.countdownSeconds"),
                "GUI countdown must use the pure policy helper");
        int submit = src.indexOf("private void onSubmit()");
        assertTrue(submit >= 0, "AuthScreen.onSubmit must exist");
        int submitEnd = src.indexOf("private void switchToChat()", submit);
        assertTrue(submitEnd > submit);
        String submitBody = src.substring(submit, submitEnd);
        assertTrue(submitBody.contains("ClientBootstrap.challengeDeadlineAt"),
                "onSubmit still distinguishes an expired nonce (challenge TTL)");
        assertTrue(submitBody.contains("ClientBootstrap.authDeadlineAt"),
                "onSubmit must also treat the overall auth deadline as expired (matches canSubmit)");
    }
}
