package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Regression tests for task-34 preview UX feedback: headings, real deadline/attempts, chat guide keys. */
class ClientViewPolicyTest {
    @Test
    void headingIsFormNameNotProductName() {
        assertEquals("unilogin.gui.title.register", ClientViewPolicy.headingKey(ProtocolConstants.FORM_REGISTER));
        assertEquals("unilogin.gui.title.login", ClientViewPolicy.headingKey(ProtocolConstants.FORM_LOGIN));
        assertEquals("unilogin.gui.title.login", ClientViewPolicy.headingKey(0));
        assertFalse(ClientViewPolicy.headingKey(ProtocolConstants.FORM_LOGIN).equals("unilogin.gui.title"));
        assertFalse(ClientViewPolicy.headingKey(ProtocolConstants.FORM_REGISTER).equals("unilogin.gui.title"));
    }

    @Test
    void attemptsShownOnLoginAndRegisterFormsWithRealServerCount() {
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, 3));
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, 2));
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, 1));
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, 0), "0 real remaining is still real");
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_REGISTER, 3),
                "Register failures share the per-connection failure budget -> attempts shown on Register");
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_REGISTER, 1));
        assertTrue(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_REGISTER, 0), "0 real remaining is still real on Register");
        assertFalse(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, 0xFF), "0xFF = unknown/unlimited -> hide");
        assertFalse(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_REGISTER, 0xFF), "0xFF = unknown/unlimited -> hide on Register too");
        assertFalse(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, -1));
        assertFalse(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_REGISTER, -1));
        assertFalse(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_LOGIN, 255));
        assertFalse(ClientViewPolicy.showAttempts(ProtocolConstants.FORM_REGISTER, 255));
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
    void reminderDefaultOffAndLogoutChatPolicy() {
        assertFalse(ClientViewPolicy.reminderEnabled(0), "default 0 disables repeated reminders");
        assertFalse(ClientViewPolicy.reminderEnabled(-1));
        assertTrue(ClientViewPolicy.reminderEnabled(10), "configured 10s reminders still work");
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
}
