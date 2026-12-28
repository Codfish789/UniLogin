package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.Test;

class LoginModePolicyTest {
    private static final int GUI = Protocol.UI_MODE_GUI;
    private static final int CHAT = Protocol.UI_MODE_CHAT;

    @Test
    void initialModeMatrixForcedPrefAndCompatibility() {
        assertEquals(GUI, LoginModePolicy.initialMode("AUTO", "GUI", 0, true));
        assertEquals(CHAT, LoginModePolicy.initialMode("AUTO", "CHAT", 0, true));
        assertEquals(GUI, LoginModePolicy.initialMode("AUTO", "CHAT", 1, true));
        assertEquals(CHAT, LoginModePolicy.initialMode("AUTO", "GUI", 2, true));
        for (int pref : new int[]{0, 1, 2}) {
            assertEquals(GUI, LoginModePolicy.initialMode("GUI", "CHAT", pref, true), "forced GUI pref " + pref);
            assertEquals(CHAT, LoginModePolicy.initialMode("CHAT", "GUI", pref, true), "forced CHAT pref " + pref);
            assertEquals(CHAT, LoginModePolicy.initialMode("GUI", "GUI", pref, false), "incompatible -> chat");
            assertEquals(CHAT, LoginModePolicy.initialMode("CHAT", "GUI", pref, false), "incompatible -> chat");
        }
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.modeStateReason("AUTO", 0));
        assertEquals(Protocol.REASON_CLIENT_HELLO, LoginModePolicy.modeStateReason("AUTO", 1));
        assertEquals(Protocol.REASON_CLIENT_HELLO, LoginModePolicy.modeStateReason("AUTO", 2));
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.modeStateReason("GUI", 2));
        assertEquals(Protocol.REASON_SERVER_DEFAULT, LoginModePolicy.modeStateReason("CHAT", 1));
        assertEquals(GUI, LoginModePolicy.defaultUiModeValue("AUTO", "GUI"));
        assertEquals(CHAT, LoginModePolicy.defaultUiModeValue("AUTO", "CHAT"));
        assertEquals(GUI, LoginModePolicy.defaultUiModeValue("GUI", "CHAT"));
        assertEquals(CHAT, LoginModePolicy.defaultUiModeValue("CHAT", "GUI"));
    }

    @Test
    void modeSwitchAndLoginGuiMatrix() {
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", GUI));
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("GUI", GUI));
        assertFalse(LoginModePolicy.modeSwitchAllowed("GUI", CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("CHAT", CHAT));
        assertFalse(LoginModePolicy.modeSwitchAllowed("CHAT", GUI));
        assertTrue(LoginModePolicy.loginGuiAllowed("AUTO"));
        assertTrue(LoginModePolicy.loginGuiAllowed("GUI"));
        assertFalse(LoginModePolicy.loginGuiAllowed("CHAT"));
    }

    @Test
    void forcedChatChannelMatrixIsIndependentOfIntervalAndLegacyDisplay() {
        for (int interval : new int[]{0, 10}) {
            assertTrue(LoginModePolicy.reminderActive("CHAT", true, true, interval));
            assertTrue(LoginModePolicy.reminderActive("CHAT", true, false, interval));
            assertTrue(LoginModePolicy.reminderActive("CHAT", false, true, interval > 0 ? 10 : 0) == (interval > 0));
            assertFalse(LoginModePolicy.reminderActive("CHAT", false, false, interval));
            assertTrue(LoginModePolicy.chatTitleOn("CHAT", true));
            assertFalse(LoginModePolicy.chatTitleOn("CHAT", false));
            assertTrue(LoginModePolicy.chatChatOn("CHAT", true));
            assertFalse(LoginModePolicy.chatChatOn("CHAT", false));
            assertFalse(LoginModePolicy.chatTitleOn("AUTO", true), "chatLogin ignored under AUTO");
            assertFalse(LoginModePolicy.chatTitleOn("GUI", true), "chatLogin ignored under GUI");
            assertFalse(LoginModePolicy.chatChatOn("AUTO", true));
            assertFalse(LoginModePolicy.chatChatOn("GUI", true));
            assertFalse(LoginModePolicy.reminderActive("AUTO", true, true, interval));
            assertFalse(LoginModePolicy.reminderActive("GUI", true, true, interval));
        }
        assertTrue(LoginModePolicy.serverAnnouncementOn("CHAT", true));
        assertFalse(LoginModePolicy.serverAnnouncementOn("CHAT", false));
        assertTrue(LoginModePolicy.serverAnnouncementOn("AUTO", false), "legacy AUTO announcement unaffected");
        assertTrue(LoginModePolicy.serverAnnouncementOn("GUI", false));
    }

    @Test
    void customTextRenderingPreservesColorsUnknownPlaceholdersAndPrefixDedup() {
        assertEquals("&6Hello Steve {other}", LoginModePolicy.renderTitleText("&6Hello {player} {other}", "Steve"));
        assertEquals("", LoginModePolicy.renderTitleText(null, "Steve"));
        assertEquals("&eHi Steve 42 2 6 64 {unknown}",
                LoginModePolicy.renderChatText("&eHi {player} {seconds} {attempts} {min} {max} {unknown}",
                        "Steve", 42, 2, 6, 64));
        String prefix = "&8[&bUniLogin&8]&r ";
        assertEquals(prefix + "&eHello", LoginModePolicy.withChatPrefix(prefix, "&eHello"));
        assertEquals("&e[UniLogin] Hi", LoginModePolicy.withChatPrefix(prefix, "&e[UniLogin] Hi"));
    }

    @Test
    void announcementFallbackTruthTableKeepsIncompatibleLegacyWelcome() throws Exception {
        // Source pin: protocol-incompatible legacy fallback must not be muted by forced-CHAT showChat=false.
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(
                "src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        String normalized = src.replaceAll("\\s+", " ");
        assertTrue(normalized.contains("String welcome = (s.incompatible || LoginModePolicy.serverAnnouncementOn(config.ui.loginMode, config.ui.chatLogin.showChat))"),
                "AuthManager welcome must keep the incompatible exception");
        // Truth table: incompatible always preserves the announcement; normal forced CHAT obeys showChat;
        // AUTO/GUI always preserve legacy welcome.
        boolean[][] cases = {
                // loginMode, showChat, incompatible, expected
                {true, false, false}, // placeholder rows replaced below
        };
        assertEquals(false, ans("CHAT", false, false), "forced CHAT + showChat=false (compatible/normal) -> muted");
        assertEquals(true, ans("CHAT", false, true), "forced CHAT + showChat=false + incompatible -> preserved");
        assertEquals(true, ans("CHAT", true, false), "forced CHAT + showChat=true -> preserved");
        assertEquals(true, ans("CHAT", true, true), "forced CHAT + showChat=true + incompatible -> preserved");
        assertEquals(true, ans("AUTO", false, false), "AUTO + showChat=false (chatLogin ignored) -> preserved");
        assertEquals(true, ans("AUTO", false, true), "AUTO + incompatible -> preserved");
        assertEquals(true, ans("GUI", false, false), "forced GUI + showChat=false (chatLogin ignored) -> preserved");
        assertEquals(true, ans("GUI", false, true), "forced GUI + incompatible -> preserved");
    }

    private static boolean ans(String loginMode, boolean showChat, boolean incompatible) {
        return incompatible || LoginModePolicy.serverAnnouncementOn(loginMode, showChat);
    }
}
