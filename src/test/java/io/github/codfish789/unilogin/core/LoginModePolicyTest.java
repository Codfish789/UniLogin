package io.github.codfish789.unilogin.core;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Pure matrix tests for server-enforced login presentation and forced-CHAT title/chat channels. */
public class LoginModePolicyTest {

    @Test
    public void loginModeNormalizationAndValidation() {
        assertTrue(LoginModePolicy.isValidLoginMode("AUTO"));
        assertTrue(LoginModePolicy.isValidLoginMode("  gui "));
        assertTrue(LoginModePolicy.isValidLoginMode("Chat"));
        assertFalse(LoginModePolicy.isValidLoginMode("foo"));
        assertFalse(LoginModePolicy.isValidLoginMode(""));
        assertFalse(LoginModePolicy.isValidLoginMode(null));
        assertEquals("AUTO", LoginModePolicy.normalizeLoginMode(null));
        assertEquals("AUTO", LoginModePolicy.normalizeLoginMode("foo"));
        assertEquals("GUI", LoginModePolicy.normalizeLoginMode("  gui "));
        assertEquals("CHAT", LoginModePolicy.normalizeLoginMode(" Chat "));
    }

    @Test
    public void helloSelectionMatrix() {
        // AUTO: pref 0 -> defaultUiMode, pref 1 -> GUI, pref 2 -> CHAT.
        assertEquals(LoginModePolicy.MODE_GUI, LoginModePolicy.selectHelloMode("AUTO", 0, "GUI", true));
        assertEquals(LoginModePolicy.MODE_CHAT, LoginModePolicy.selectHelloMode("AUTO", 0, "CHAT", true));
        assertEquals(LoginModePolicy.MODE_GUI, LoginModePolicy.selectHelloMode("AUTO", 1, "CHAT", true));
        assertEquals(LoginModePolicy.MODE_CHAT, LoginModePolicy.selectHelloMode("AUTO", 2, "GUI", true));
        // GUI forced: always GUI, ignoring every preference and defaultUiMode.
        for (int pref = 0; pref <= 2; pref++) {
            assertEquals(LoginModePolicy.MODE_GUI,
                    LoginModePolicy.selectHelloMode("GUI", pref, "CHAT", true));
            assertEquals(LoginModePolicy.REASON_SERVER_DEFAULT,
                    LoginModePolicy.helloModeReason("GUI", pref));
        }
        // CHAT forced: always CHAT, ignoring every preference and defaultUiMode.
        for (int pref = 0; pref <= 2; pref++) {
            assertEquals(LoginModePolicy.MODE_CHAT,
                    LoginModePolicy.selectHelloMode("CHAT", pref, "GUI", true));
            assertEquals(LoginModePolicy.REASON_SERVER_DEFAULT,
                    LoginModePolicy.helloModeReason("CHAT", pref));
        }
        // Incompatible/no hello: chat fallback in every mode.
        for (String lm : Arrays.asList("AUTO", "GUI", "CHAT")) {
            assertEquals(LoginModePolicy.MODE_CHAT,
                    LoginModePolicy.selectHelloMode(lm, 1, "GUI", false));
        }
        // AUTO reasons: pref 0 SERVER_DEFAULT, remembered pref CLIENT_HELLO.
        assertEquals(LoginModePolicy.REASON_SERVER_DEFAULT, LoginModePolicy.helloModeReason("AUTO", 0));
        assertEquals(LoginModePolicy.REASON_CLIENT_HELLO, LoginModePolicy.helloModeReason("AUTO", 1));
        assertEquals(LoginModePolicy.REASON_CLIENT_HELLO, LoginModePolicy.helloModeReason("AUTO", 2));
    }

    @Test
    public void duplicateHelloKeepsForcedModeAndUsesServerDefaultReason() {
        assertEquals(LoginModePolicy.MODE_GUI,
                LoginModePolicy.duplicateHelloMode("GUI", LoginModePolicy.MODE_CHAT, 2, "CHAT", true));
        assertEquals(LoginModePolicy.REASON_SERVER_DEFAULT, LoginModePolicy.duplicateHelloReason("GUI"));
        assertEquals(LoginModePolicy.MODE_CHAT,
                LoginModePolicy.duplicateHelloMode("CHAT", LoginModePolicy.MODE_GUI, 1, "GUI", true));
        assertEquals(LoginModePolicy.REASON_SERVER_DEFAULT, LoginModePolicy.duplicateHelloReason("CHAT"));
        // AUTO keeps the session's current mode/reason.
        assertEquals(LoginModePolicy.MODE_CHAT,
                LoginModePolicy.duplicateHelloMode("AUTO", LoginModePolicy.MODE_CHAT, 1, "GUI", true));
        assertEquals(LoginModePolicy.REASON_CLIENT_HELLO, LoginModePolicy.duplicateHelloReason("AUTO"));
    }

    @Test
    public void challengeDefaultModeIsForcedForGuiAndChat() {
        assertEquals(LoginModePolicy.UI_GUI, LoginModePolicy.challengeDefaultUiMode("GUI", "CHAT"));
        assertEquals(LoginModePolicy.UI_CHAT, LoginModePolicy.challengeDefaultUiMode("CHAT", "GUI"));
        assertEquals(LoginModePolicy.UI_GUI, LoginModePolicy.challengeDefaultUiMode("AUTO", "GUI"));
        assertEquals(LoginModePolicy.UI_CHAT, LoginModePolicy.challengeDefaultUiMode("AUTO", "CHAT"));
    }

    @Test
    public void modeSwitchAndGuiCommandMatrix() {
        // AUTO allows both directions and /login gui.
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", LoginModePolicy.UI_CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", LoginModePolicy.UI_GUI));
        assertFalse(LoginModePolicy.guiCommandDisabled("AUTO"));
        // Forced GUI: CHAT request rejected, GUI request allowed, /login gui allowed.
        assertFalse(LoginModePolicy.modeSwitchAllowed("GUI", LoginModePolicy.UI_CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("GUI", LoginModePolicy.UI_GUI));
        assertFalse(LoginModePolicy.guiCommandDisabled("GUI"));
        // Forced CHAT: GUI request rejected, CHAT request allowed, /login gui rejected.
        assertTrue(LoginModePolicy.modeSwitchAllowed("CHAT", LoginModePolicy.UI_CHAT));
        assertFalse(LoginModePolicy.modeSwitchAllowed("CHAT", LoginModePolicy.UI_GUI));
        assertTrue(LoginModePolicy.guiCommandDisabled("CHAT"));
        assertFalse(LoginModePolicy.modeSwitchAllowed("CHAT", 0));
    }

    @Test
    public void forcedChatChannelMatrixCoversShowSwitchesAndInterval() {
        // loginMode != CHAT never applies ui.chatLogin.*.
        assertFalse(LoginModePolicy.chatTitleOn("AUTO", true));
        assertFalse(LoginModePolicy.chatChatOn("GUI", true));
        assertFalse(LoginModePolicy.chatReminderActive("AUTO", true, true, 10));
        assertFalse(LoginModePolicy.chatPeriodicReminder("GUI", true, 10));
        // All four showTitle/showChat combinations x interval 0 / >0.
        boolean[][] combos = {{true, true}, {true, false}, {false, true}, {false, false}};
        for (int interval : new int[]{0, 10}) {
            for (boolean[] c : combos) {
                boolean titleOn = c[0];
                boolean chatOn = c[1];
                assertEquals("titleOn independent of interval", titleOn,
                        LoginModePolicy.chatTitleOn("CHAT", titleOn));
                assertEquals(chatOn, LoginModePolicy.chatChatOn("CHAT", chatOn));
                assertEquals("reminderActive = titleOn || (chatOn && interval > 0)",
                        titleOn || (chatOn && interval > 0),
                        LoginModePolicy.chatReminderActive("CHAT", titleOn, chatOn, interval));
                assertEquals(chatOn && interval > 0,
                        LoginModePolicy.chatPeriodicReminder("CHAT", chatOn, interval));
            }
        }
        // titleOn is independent of protocol.chatReminderDisplay (policy has no display input).
        assertTrue(LoginModePolicy.chatTitleOn("CHAT", true));
    }

    @Test
    public void customTextPlaceholdersAndColourCodesArePreserved() {
        assertEquals("Welcome Steve!",
                LoginModePolicy.renderTitleText("Welcome {player}!", "Steve"));
        // titleText supports only {player}; other tokens and & codes stay literal for the renderer.
        assertEquals("&6[VIP] Steve &c{seconds}",
                LoginModePolicy.renderTitleText("&6[VIP] {player} &c{seconds}", "Steve"));
        assertEquals("",
                LoginModePolicy.renderTitleText("", "Steve"));

        String out = LoginModePolicy.renderChatText(
                "&a{player}&7 {seconds}s {attempts} left {min}..{max} {unknown} {prefix}", "Alex", 42, 2, 6, 64);
        assertEquals("&aAlex&7 42s 2 left 6..64 {unknown} {prefix}", out);
        assertEquals("", LoginModePolicy.renderChatText("", "Alex", 42, 2, 6, 64));
        assertEquals("&c0", LoginModePolicy.renderChatText("&c{seconds}", "Alex", -1, 0, 6, 64));
    }
}
