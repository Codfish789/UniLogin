package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.protocol.Protocol;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** LOGIN_MODE_SPEC §6.2: pure policy matrix for ui.loginMode and forced-CHAT title/chat channels. */
class LoginModePolicyTest {
    private static final int GUI = Protocol.UI_MODE_GUI;
    private static final int CHAT = Protocol.UI_MODE_CHAT;
    private static final int SERVER = Protocol.REASON_SERVER_DEFAULT;
    private static final int HELLO = Protocol.REASON_CLIENT_HELLO;

    @Test
    void effectiveModeMatrixAutoGuiChatTimesPref() {
        // AUTO: pref 0 -> defaultUiMode (GUI preferred); pref 1 -> GUI; pref 2 -> CHAT
        assertEquals(GUI, LoginModePolicy.effectiveMode("AUTO", "GUI", 0));
        assertEquals(GUI, LoginModePolicy.effectiveMode("AUTO", "GUI", 1));
        assertEquals(CHAT, LoginModePolicy.effectiveMode("AUTO", "GUI", 2));
        assertEquals(CHAT, LoginModePolicy.effectiveMode("AUTO", "CHAT", 0));
        assertEquals(GUI, LoginModePolicy.effectiveMode("AUTO", "CHAT", 1));
        assertEquals(CHAT, LoginModePolicy.effectiveMode("AUTO", "CHAT", 2));
        // forced modes ignore pref and defaultUiMode
        for (int pref = 0; pref <= 2; pref++) {
            assertEquals(GUI, LoginModePolicy.effectiveMode("GUI", "CHAT", pref), "forced GUI pref=" + pref);
            assertEquals(CHAT, LoginModePolicy.effectiveMode("CHAT", "GUI", pref), "forced CHAT pref=" + pref);
        }
    }

    @Test
    void modeReasonIsServerDefaultForForcedModes() {
        assertEquals(SERVER, LoginModePolicy.modeReason("AUTO", 0));
        assertEquals(HELLO, LoginModePolicy.modeReason("AUTO", 1));
        assertEquals(HELLO, LoginModePolicy.modeReason("AUTO", 2));
        for (int pref = 0; pref <= 2; pref++) {
            assertEquals(SERVER, LoginModePolicy.modeReason("GUI", pref));
            assertEquals(SERVER, LoginModePolicy.modeReason("CHAT", pref));
        }
    }

    @Test
    void duplicateClientHelloForcedReturnsForcedModeAndServerDefault() {
        // forced GUI: pref/current state ignored
        assertEquals(GUI, LoginModePolicy.duplicateHelloMode("GUI", CHAT, "CHAT"));
        assertEquals(GUI, LoginModePolicy.duplicateHelloMode("GUI", 0, "CHAT"));
        assertEquals(SERVER, LoginModePolicy.duplicateHelloReason("GUI"));
        // forced CHAT: pref/current state ignored
        assertEquals(CHAT, LoginModePolicy.duplicateHelloMode("CHAT", GUI, "GUI"));
        assertEquals(CHAT, LoginModePolicy.duplicateHelloMode("CHAT", 0, "GUI"));
        assertEquals(SERVER, LoginModePolicy.duplicateHelloReason("CHAT"));
        // AUTO: current mode (or defaultUiMode when 0) + CLIENT_HELLO
        assertEquals(GUI, LoginModePolicy.duplicateHelloMode("AUTO", GUI, "CHAT"));
        assertEquals(CHAT, LoginModePolicy.duplicateHelloMode("AUTO", CHAT, "GUI"));
        assertEquals(GUI, LoginModePolicy.duplicateHelloMode("AUTO", 0, "GUI"));
        assertEquals(CHAT, LoginModePolicy.duplicateHelloMode("AUTO", 0, "CHAT"));
        assertEquals(HELLO, LoginModePolicy.duplicateHelloReason("AUTO"));
    }

    @Test
    void challengeDefaultUiModeIsForcedValue() {
        assertEquals(GUI, LoginModePolicy.challengeDefaultUiMode("AUTO", "GUI"));
        assertEquals(CHAT, LoginModePolicy.challengeDefaultUiMode("AUTO", "CHAT"));
        assertEquals(GUI, LoginModePolicy.challengeDefaultUiMode("GUI", "CHAT"));
        assertEquals(CHAT, LoginModePolicy.challengeDefaultUiMode("CHAT", "GUI"));
    }

    @Test
    void modeSwitchMatrix() {
        // AUTO: both directions allowed via the legacy paths
        assertEquals(LoginModePolicy.SwitchAction.CHAT_SWITCH, LoginModePolicy.modeSwitch("AUTO", CHAT));
        assertEquals(LoginModePolicy.SwitchAction.GUI_OPEN, LoginModePolicy.modeSwitch("AUTO", GUI));
        // forced GUI: CHAT request rejected -> reopen GUI; GUI request is normal
        assertEquals(LoginModePolicy.SwitchAction.FORCE_GUI_REOPEN, LoginModePolicy.modeSwitch("GUI", CHAT));
        assertEquals(LoginModePolicy.SwitchAction.GUI_OPEN, LoginModePolicy.modeSwitch("GUI", GUI));
        // forced CHAT: GUI request rejected -> stay CHAT; CHAT request stays CHAT
        assertEquals(LoginModePolicy.SwitchAction.FORCE_CHAT_REJECT, LoginModePolicy.modeSwitch("CHAT", GUI));
        assertEquals(LoginModePolicy.SwitchAction.CHAT_SWITCH, LoginModePolicy.modeSwitch("CHAT", CHAT));
    }

    @Test
    void forcedModeMapsGuiAndChatAndZeroForAuto() {
        assertEquals(GUI, LoginModePolicy.forcedMode("GUI"));
        assertEquals(CHAT, LoginModePolicy.forcedMode("CHAT"));
        assertEquals(0, LoginModePolicy.forcedMode("AUTO"));
    }

    @Test
    void loginGuiCommandRejectedOnlyInForcedChat() {
        assertTrue(LoginModePolicy.guiCommandAllowed("AUTO"));
        assertTrue(LoginModePolicy.guiCommandAllowed("GUI"));
        assertFalse(LoginModePolicy.guiCommandAllowed("CHAT"));
    }

    @Test
    void reauthModeMatrix() {
        // AUTO keeps prevMode for compatible sessions; incompatible -> 0 (grace/chat fallback)
        assertEquals(GUI, LoginModePolicy.reauthMode("AUTO", GUI, true));
        assertEquals(CHAT, LoginModePolicy.reauthMode("AUTO", CHAT, true));
        assertEquals(GUI, LoginModePolicy.reauthMode("AUTO", 0, true));
        assertEquals(0, LoginModePolicy.reauthMode("AUTO", CHAT, false));
        // forced modes override prevMode for compatible sessions; incompatible still falls back
        assertEquals(GUI, LoginModePolicy.reauthMode("GUI", CHAT, true));
        assertEquals(GUI, LoginModePolicy.reauthMode("GUI", 0, true));
        assertEquals(CHAT, LoginModePolicy.reauthMode("CHAT", GUI, true));
        assertEquals(CHAT, LoginModePolicy.reauthMode("CHAT", 0, true));
        assertEquals(0, LoginModePolicy.reauthMode("GUI", GUI, false));
        assertEquals(0, LoginModePolicy.reauthMode("CHAT", CHAT, false));
    }

    @Test
    void forcedChatChannelMatrixTitleChatAndInterval() {
        for (int interval : new int[]{0, 10}) {
            // titleOn = showTitle (independent of interval / chatReminderDisplay)
            assertTrue(LoginModePolicy.chatTitleOn("CHAT", true));
            assertFalse(LoginModePolicy.chatTitleOn("CHAT", false));
            assertFalse(LoginModePolicy.chatTitleOn("AUTO", true));
            // reminderActive = titleOn || (chatOn && interval>0)
            assertTrue(LoginModePolicy.chatReminderActive("CHAT", true, true, interval), "T/T i=" + interval);
            assertTrue(LoginModePolicy.chatReminderActive("CHAT", true, false, interval), "T/F i=" + interval);
            assertEquals(interval > 0, LoginModePolicy.chatReminderActive("CHAT", false, true, interval), "F/T i=" + interval);
            assertFalse(LoginModePolicy.chatReminderActive("CHAT", false, false, interval), "F/F i=" + interval);
            assertFalse(LoginModePolicy.chatReminderActive("AUTO", true, true, interval), "AUTO never uses forced channels");
            assertFalse(LoginModePolicy.chatReminderActive("GUI", true, true, interval));
        }
        assertTrue(LoginModePolicy.chatChatOn("CHAT", true));
        assertFalse(LoginModePolicy.chatChatOn("CHAT", false));
        assertFalse(LoginModePolicy.chatChatOn("AUTO", true));
    }

    @Test
    void forcedChannelsExcludeIncompatibleSessionsAndNonChatMode() {
        assertTrue(LoginModePolicy.forcedChatChannels("CHAT", CHAT, false));
        assertFalse(LoginModePolicy.forcedChatChannels("CHAT", CHAT, true), "protocol mismatch keeps legacy reminders");
        assertFalse(LoginModePolicy.forcedChatChannels("CHAT", GUI, false));
        assertFalse(LoginModePolicy.forcedChatChannels("AUTO", CHAT, false));
        assertFalse(LoginModePolicy.forcedChatChannels("GUI", CHAT, false));
    }

    @Test
    void customTextPlaceholdersColoursAndUnknowns() {
        assertEquals("&6Steve &eWelcome", LoginModePolicy.titleText("&6{player} &eWelcome", "Steve"));
        assertEquals("{other} &a", LoginModePolicy.titleText("{other} &a", "Steve"), "only {player} replaced; unknown kept; & kept");
        assertEquals("", LoginModePolicy.titleText("", "Steve"), "empty -> built-in title");
        String chat = LoginModePolicy.chatText("&e{player}: {seconds}s, {attempts} left ({min}-{max}) {unknown}", "Steve", 42, 2, 6, 64);
        assertEquals("&eSteve: 42s, 2 left (6-64) {unknown}", chat);
        assertEquals("", LoginModePolicy.chatText("", "Steve", 42, 2, 6, 64), "empty -> built-in chat");
    }
}
