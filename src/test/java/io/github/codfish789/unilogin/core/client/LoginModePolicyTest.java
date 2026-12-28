package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.Test;

/** LOGIN_MODE_SPEC §2/§3: pure login-mode selection, channel switches and custom text rendering. */
class LoginModePolicyTest {
    @Test
    void helloSelectionMatrixAndReasons() {
        for (boolean guiDefault : new boolean[]{true, false}) {
            int def = guiDefault ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT;
            for (int pref = 0; pref <= 2; pref++) {
                assertEquals(pref == 0 ? def : (pref == 1 ? Protocol.UI_MODE_GUI : Protocol.UI_MODE_CHAT),
                        LoginModePolicy.helloMode("AUTO", pref, guiDefault), "AUTO pref=" + pref);
                assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.helloMode("GUI", pref, guiDefault));
                assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.helloMode("CHAT", pref, guiDefault));
            }
        }
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.helloModeReason("GUI", 2));
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.helloModeReason("CHAT", 1));
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.helloModeReason("AUTO", 0));
        assertEquals(Protocol.REASON_CLIENT_HELLO, LoginModePolicy.helloModeReason("AUTO", 1));
        assertEquals(Protocol.REASON_CLIENT_HELLO, LoginModePolicy.helloModeReason("AUTO", 2));
    }

    @Test
    void challengeDefaultDuplicateHelloAndNormalize() {
        assertEquals("GUI", LoginModePolicy.challengeDefaultUiMode("AUTO", true) == Protocol.UI_MODE_GUI ? "GUI" : "CHAT");
        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.challengeDefaultUiMode("AUTO", true));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.challengeDefaultUiMode("AUTO", false));
        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.challengeDefaultUiMode("GUI", false));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.challengeDefaultUiMode("CHAT", true));

        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.duplicateHelloMode("GUI", Protocol.UI_MODE_CHAT, true, false));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.duplicateHelloMode("CHAT", Protocol.UI_MODE_GUI, true, true));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.duplicateHelloMode("AUTO", Protocol.UI_MODE_CHAT, true, true));
        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.duplicateHelloMode("AUTO", Protocol.UI_MODE_GUI, true, false));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.duplicateHelloMode("AUTO", Protocol.UI_MODE_GUI, false, true));
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.duplicateHelloReason("GUI"));
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.duplicateHelloReason("CHAT"));
        assertEquals(Protocol.REASON_CLIENT_HELLO, LoginModePolicy.duplicateHelloReason("AUTO"));

        assertEquals("CHAT", LoginModePolicy.normalizeLoginMode(" chat "));
        assertEquals("GUI", LoginModePolicy.normalizeLoginMode("gui"));
        assertEquals("AUTO", LoginModePolicy.normalizeLoginMode("bogus"));
        assertEquals("AUTO", LoginModePolicy.normalizeLoginMode(null));
    }

    @Test
    void modeSwitchAndGuiCommandMatrix() {
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", Protocol.UI_MODE_CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", Protocol.UI_MODE_GUI));
        assertTrue(LoginModePolicy.modeSwitchAllowed("GUI", Protocol.UI_MODE_GUI));
        assertFalse(LoginModePolicy.modeSwitchAllowed("GUI", Protocol.UI_MODE_CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("CHAT", Protocol.UI_MODE_CHAT));
        assertFalse(LoginModePolicy.modeSwitchAllowed("CHAT", Protocol.UI_MODE_GUI));
        assertFalse(LoginModePolicy.modeSwitchAllowed("AUTO", 9));

        assertTrue(LoginModePolicy.guiCommandAllowed("AUTO"));
        assertTrue(LoginModePolicy.guiCommandAllowed("GUI"));
        assertFalse(LoginModePolicy.guiCommandAllowed("CHAT"));
    }

    @Test
    void reauthModeKeepsAutoAndForcesCompatibleClientsOnly() {
        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.reauthMode("AUTO", Protocol.UI_MODE_GUI, true, true, false, false));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.reauthMode("AUTO", Protocol.UI_MODE_CHAT, true, true, false, true));
        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.reauthMode("AUTO", 0, true, true, false, true));
        assertEquals(0, LoginModePolicy.reauthMode("AUTO", Protocol.UI_MODE_GUI, false, true, false, true));
        assertEquals(Protocol.UI_MODE_GUI, LoginModePolicy.reauthMode("GUI", Protocol.UI_MODE_CHAT, true, true, false, false));
        assertEquals(0, LoginModePolicy.reauthMode("GUI", Protocol.UI_MODE_CHAT, true, false, false, true));
        assertEquals(Protocol.UI_MODE_CHAT, LoginModePolicy.reauthMode("CHAT", Protocol.UI_MODE_GUI, true, true, false, true));
        assertEquals(0, LoginModePolicy.reauthMode("CHAT", Protocol.UI_MODE_GUI, true, true, true, true));
    }

    @Test
    void forcedChatChannelSwitchAndReminderMatrix() {
        assertFalse(LoginModePolicy.forcedChatChannels("AUTO", Protocol.UI_MODE_CHAT, false));
        assertFalse(LoginModePolicy.forcedChatChannels("GUI", Protocol.UI_MODE_CHAT, false));
        assertFalse(LoginModePolicy.forcedChatChannels("CHAT", Protocol.UI_MODE_GUI, false));
        assertFalse(LoginModePolicy.forcedChatChannels("CHAT", Protocol.UI_MODE_CHAT, true));
        assertTrue(LoginModePolicy.forcedChatChannels("CHAT", Protocol.UI_MODE_CHAT, false));

        for (boolean title : new boolean[]{false, true}) {
            for (boolean chat : new boolean[]{false, true}) {
                for (int interval : new int[]{0, 10}) {
                    assertTrue(LoginModePolicy.titleOn("CHAT", Protocol.UI_MODE_CHAT, false, title) == title);
                    assertTrue(LoginModePolicy.chatOn("CHAT", Protocol.UI_MODE_CHAT, false, chat) == chat);
                    boolean expected = title || (chat && interval > 0);
                    assertEquals(expected, LoginModePolicy.reminderActive("CHAT", Protocol.UI_MODE_CHAT, false,
                            title, chat, interval), "title=" + title + " chat=" + chat + " interval=" + interval);
                    assertFalse(LoginModePolicy.titleOn("AUTO", Protocol.UI_MODE_CHAT, false, title));
                    assertFalse(LoginModePolicy.chatOn("GUI", Protocol.UI_MODE_CHAT, false, chat));
                    assertFalse(LoginModePolicy.reminderActive("AUTO", Protocol.UI_MODE_CHAT, false,
                            title, chat, interval));
                }
            }
        }
    }

    @Test
    void customTitleAndChatPlaceholdersKeepUnknownAndColourCodes() {
        assertEquals("&6Hello Alice &7{unknown}", LoginModePolicy.renderTitle("&6Hello {player} &7{unknown}", "Alice"));
        assertEquals("&6Hello ", LoginModePolicy.renderTitle("&6Hello {player}", null));
        assertEquals("", LoginModePolicy.renderTitle("", "Alice"));
        assertEquals("&aAlice 12s 3/3 (6-64) {unknown} {foo}",
                LoginModePolicy.renderChat("&a{player} {seconds}s {attempts}/{attempts} ({min}-{max}) {unknown} {foo}",
                        "Alice", 12, 3, 6, 64));
        assertEquals("A{seconds} 5", LoginModePolicy.renderChat("{player} {seconds}", "A{seconds}", 5, 1, 6, 64),
                "inserted values are not re-scanned");
        assertFalse(LoginModePolicy.renderTitle("{player}", "Alice").contains("["));
        assertFalse(LoginModePolicy.renderTitle("{player}", "Alice").contains("]"));
    }

    @Test
    void chatPrefixIsAddedOnceAndDetectedThroughColourCodes() {
        String prefix = "&8[&bUniLogin&8]&r ";
        assertEquals(prefix + "&eHello", LoginModePolicy.applyChatPrefix("&eHello", prefix));
        assertEquals(prefix + "&eHello", LoginModePolicy.applyChatPrefix(prefix + "&eHello", prefix));
        assertEquals("[UniLogin] plain", LoginModePolicy.applyChatPrefix("[UniLogin] plain", prefix));
        assertEquals("&c[UniLogin] red", LoginModePolicy.applyChatPrefix("&c[UniLogin] red", prefix));
        assertEquals("", LoginModePolicy.applyChatPrefix("", prefix));
    }

    @Test
    void announcementReplacesPlayerAndPrefixOnlyAndKeepsColourCodes() {
        String prefix = "&8[&bUniLogin&8]&r ";
        assertEquals("&eWelcome Alice !", LoginModePolicy.renderAnnouncement("&eWelcome {player} {prefix}!", "Alice"));
        assertEquals("[UniLogin] &eHi Alice {unknown}",
                LoginModePolicy.applyChatPrefix(
                        LoginModePolicy.renderAnnouncement("[UniLogin] &eHi {player} {prefix}{unknown}", "Alice"),
                        prefix));
        assertEquals(prefix + "&bNews Alice", LoginModePolicy.applyChatPrefix(
                LoginModePolicy.renderAnnouncement("&bNews {player}", "Alice"), prefix));
        assertEquals("", LoginModePolicy.renderAnnouncement(null, "Alice"));
        assertEquals("", LoginModePolicy.renderAnnouncement("", "Alice"));
    }
}
