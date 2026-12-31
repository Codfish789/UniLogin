package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.I18n;
import io.github.codfish789.unilogin.core.McText;
import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import io.github.codfish789.unilogin.protocol.Protocol;

import org.junit.jupiter.api.Test;

/**
 * Login mode configuration and behavior. config keys, pure forced-mode policy, custom text rendering,
 * i18n and AuthManager wiring pins for the NeoForge server-enforced login mode + independent
 * title/chat channels.
 */
class LoginModeTest {
    private static final String AUTH = "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java";
    private static final String I18N_DIR = "src/main/resources/assets/unilogin/i18n/";
    private static final String[] LOCALES = {
            "en_us", "zh_cn", "zh_tw", "ja_jp", "ko_kr", "ru_ru", "de_de", "fr_fr", "es_es", "pt_br" };
    private static final Map<String, String> GUI_DISABLED = new LinkedHashMap<>();

    static {
        GUI_DISABLED.put("en_us", "{prefix}&eWindow login is disabled by the server. Please use &a/login &7<password>&e.");
        GUI_DISABLED.put("zh_cn", "{prefix}&e\u670d\u52a1\u5668\u5df2\u7981\u7528\u7a97\u53e3\u767b\u5f55\uff0c\u8bf7\u4f7f\u7528 &a/login &7<\u5bc6\u7801>&e\u3002");
        GUI_DISABLED.put("zh_tw", "{prefix}&e\u4f3a\u670d\u5668\u5df2\u505c\u7528\u8996\u7a97\u767b\u5165\uff0c\u8acb\u4f7f\u7528 &a/login &7<\u5bc6\u78bc>&e\u3002");
        GUI_DISABLED.put("ja_jp", "{prefix}&e\u30a6\u30a3\u30f3\u30c9\u30a6\u30ed\u30b0\u30a4\u30f3\u306f\u30b5\u30fc\u30d0\u30fc\u3067\u7121\u52b9\u3067\u3059\u3002&a/login &7<password>&e \u3092\u4f7f\u7528\u3057\u3066\u304f\u3060\u3055\u3044\u3002");
        GUI_DISABLED.put("ko_kr", "{prefix}&e\ucc3d \ub85c\uadf8\uc778\uc774 \uc11c\ubc84\uc5d0\uc11c \ube44\ud65c\uc131\ud654\ub418\uc5c8\uc2b5\ub2c8\ub2e4. &a/login &7<password>&e \ub97c \uc0ac\uc6a9\ud558\uc138\uc694.");
        GUI_DISABLED.put("ru_ru", "{prefix}&e\u0412\u0445\u043e\u0434 \u0447\u0435\u0440\u0435\u0437 \u043e\u043a\u043d\u043e \u043e\u0442\u043a\u043b\u044e\u0447\u0451\u043d \u0441\u0435\u0440\u0432\u0435\u0440\u043e\u043c. \u0418\u0441\u043f\u043e\u043b\u044c\u0437\u0443\u0439\u0442\u0435 &a/login &7<password>&e.");
        GUI_DISABLED.put("de_de", "{prefix}&eFenster-Login ist vom Server deaktiviert. Bitte &a/login &7<password>&e verwenden.");
        GUI_DISABLED.put("fr_fr", "{prefix}&eLa connexion par fen\u00eatre est d\u00e9sactiv\u00e9e par le serveur. Utilisez &a/login &7<password>&e.");
        GUI_DISABLED.put("es_es", "{prefix}&eEl inicio de sesi\u00f3n por ventana est\u00e1 desactivado por el servidor. Usa &a/login &7<password>&e.");
        GUI_DISABLED.put("pt_br", "{prefix}&eO login por janela est\u00e1 desativado pelo servidor. Use &a/login &7<password>&e.");
    }

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }

    private static Config parse(String json, List<String> invalid) {
        return ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid,
                org.slf4j.LoggerFactory.getLogger("UniLoginLoginModeTest"));
    }

    private static String squashed(String s) {
        return s.replaceAll("\\s+", " ");
    }

    private static String method(String src, String signature) {
        int i = src.indexOf(signature);
        assertTrue(i >= 0, "method not found: " + signature);
        int b = src.indexOf('{', i);
        int d = 0;
        for (int k = b; k < src.length(); k++) {
            if (src.charAt(k) == '{') {
                d++;
            } else if (src.charAt(k) == '}') {
                d--;
                if (d == 0) {
                    return src.substring(i, k + 1);
                }
            }
        }
        throw new AssertionError("unclosed method: " + signature);
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static int leaves(JsonObject o) {
        int n = 0;
        for (String k : o.keySet()) {
            var v = o.get(k);
            if (v.isJsonObject()) {
                n += leaves(v.getAsJsonObject());
            } else {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ ?1 configuration

    @Test
    void defaultConfigHasFiveNewKeysInOrderAnd113Leaves() {
        List<String> invalid = new ArrayList<>();
        Config c = parse(Config.DEFAULT_JSON, invalid);
        assertTrue(invalid.isEmpty(), "default config invalid keys: " + invalid);
        assertEquals("GUI", c.defaultUiMode);
        assertEquals("AUTO", c.loginMode);
        assertTrue(c.chatLoginShowTitle);
        assertTrue(c.chatLoginShowChat);
        assertEquals("", c.chatLoginTitleText);
        assertEquals("", c.chatLoginChatText);
        assertEquals(1, JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject().get("configVersion").getAsInt());

        JsonObject ui = JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject().getAsJsonObject("ui");
        assertEquals(List.of("defaultUiMode", "loginMode", "chatLogin"), new ArrayList<>(ui.keySet()));
        JsonObject chat = ui.getAsJsonObject("chatLogin");
        assertEquals(List.of("showTitle", "showChat", "titleText", "chatText"), new ArrayList<>(chat.keySet()));
        assertEquals(113, leaves(JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject()),
                "108 -> 113 config leaves");
    }

    @Test
    void oldConfigWithoutNewKeysLoadsDefaultsSilentlyAndWritesNewKeys() throws Exception {
        JsonObject oldRoot = JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject();
        oldRoot.getAsJsonObject("ui").remove("loginMode");
        oldRoot.getAsJsonObject("ui").remove("chatLogin");
        String old = oldRoot.toString();
        assertEquals(108, leaves(JsonParser.parseString(old).getAsJsonObject()));
        List<String> invalid = new ArrayList<>();
        Config c = parse(old, invalid);
        assertTrue(invalid.isEmpty(), "old config must not warn for missing new keys: " + invalid);
        assertEquals("AUTO", c.loginMode);
        assertTrue(c.chatLoginShowTitle);
        assertTrue(c.chatLoginShowChat);
        assertEquals("", c.chatLoginTitleText);
        assertEquals("", c.chatLoginChatText);
        // The generated default template (written for new installs) contains all five keys.
        for (String needle : List.of("\"loginMode\": \"AUTO\"", "\"showTitle\": true", "\"showChat\": true",
                "\"titleText\": \"\"", "\"chatText\": \"\"")) {
            assertTrue(Config.DEFAULT_JSON.contains(needle), "default json writes " + needle);
        }
    }

    @Test
    void loginModeValidationTrimsUppercasesAndRejectsInvalid() {
        String base = Config.DEFAULT_JSON;
        for (String[] tc : new String[][] { { "\" chat \"", "CHAT" }, { "\"gui\"", "GUI" }, { "\"AUTO\"", "AUTO" } }) {
            List<String> invalid = new ArrayList<>();
            Config c = parse(base.replace("\"loginMode\": \"AUTO\"", "\"loginMode\": " + tc[0]), invalid);
            assertEquals(tc[1], c.loginMode);
            assertTrue(invalid.isEmpty(), "valid loginMode " + tc[0] + " must not warn: " + invalid);
        }
        for (String raw : new String[] { "\"foo\"", "\"\"", "123", "true" }) {
            List<String> invalid = new ArrayList<>();
            Config c = parse(base.replace("\"loginMode\": \"AUTO\"", "\"loginMode\": " + raw), invalid);
            assertEquals("AUTO", c.loginMode, "invalid loginMode falls back to AUTO: " + raw);
            assertTrue(invalid.contains("ui.loginMode"), "bad key ui.loginMode for " + raw + ": " + invalid);
        }
    }

    @Test
    void chatLoginBooleanAndCustomTextValidation() {
        String base = Config.DEFAULT_JSON;
        List<String> invalid = new ArrayList<>();
        Config flipped = parse(base.replace("\"showTitle\": true", "\"showTitle\": false")
                .replace("\"showChat\": true", "\"showChat\": false"), invalid);
        assertFalse(flipped.chatLoginShowTitle);
        assertFalse(flipped.chatLoginShowChat);
        assertTrue(invalid.isEmpty(), "valid booleans must not warn: " + invalid);

        for (String[] bad : new String[][] { { "showTitle", "\"yes\"" }, { "showChat", "1" } }) {
            List<String> inv = new ArrayList<>();
            Config c = parse(base.replace("\"" + bad[0] + "\": true", "\"" + bad[0] + "\": " + bad[1]), inv);
            assertTrue(c.chatLoginShowTitle, "showTitle type error -> true");
            assertTrue(c.chatLoginShowChat, "showChat type error -> true");
            assertTrue(inv.contains("ui.chatLogin." + bad[0]), "bad key " + bad[0] + ": " + inv);
        }

        String title128 = "&c" + "x".repeat(126);
        String chat256 = "&a" + "y".repeat(254);
        invalid.clear();
        Config ok = parse(base.replace("\"titleText\": \"\"", "\"titleText\": \"" + title128 + "\"")
                .replace("\"chatText\": \"\"", "\"chatText\": \"" + chat256 + "\""), invalid);
        assertEquals(title128, ok.chatLoginTitleText);
        assertEquals(chat256, ok.chatLoginChatText);
        assertTrue(invalid.isEmpty(), "128/256 chars accepted: " + invalid);

        invalid.clear();
        Config custom = parse(base
                .replace("\"titleText\": \"\"", "\"titleText\": \"&c{player} &6Welcome {unknown}\"")
                .replace("\"chatText\": \"\"", "\"chatText\": \"&a{player}/{seconds}/{attempts}/{min}/{max} {x}\""), invalid);
        assertEquals("&c{player} &6Welcome {unknown}", custom.chatLoginTitleText);
        assertEquals("&a{player}/{seconds}/{attempts}/{min}/{max} {x}", custom.chatLoginChatText);
        assertTrue(invalid.isEmpty(), "& codes and placeholders are kept: " + invalid);

        String tooLongTitle = "a".repeat(129);
        String tooLongChat = "b".repeat(257);
        for (String[] tc : new String[][] {
                { "\"titleText\": \"\"", "\"titleText\": \"" + tooLongTitle + "\"", "ui.chatLogin.titleText" },
                { "\"titleText\": \"\"", "\"titleText\": \"line1\\nline2\"", "ui.chatLogin.titleText" },
                { "\"titleText\": \"\"", "\"titleText\": \"bad\\u0007bell\"", "ui.chatLogin.titleText" },
                { "\"chatText\": \"\"", "\"chatText\": \"" + tooLongChat + "\"", "ui.chatLogin.chatText" },
                { "\"chatText\": \"\"", "\"chatText\": \"cr\\rlf\"", "ui.chatLogin.chatText" },
                { "\"chatText\": \"\"", "\"chatText\": \"del\\u007f\"", "ui.chatLogin.chatText" } }) {
            List<String> inv = new ArrayList<>();
            Config c = parse(base.replace(tc[0], tc[1]), inv);
            assertEquals("", tc[2].endsWith("titleText") ? c.chatLoginTitleText : c.chatLoginChatText);
            assertTrue(inv.contains(tc[2]), "bad key " + tc[2] + ": " + inv);
        }

        List<String> invObj = new ArrayList<>();
        Config objBad = parse(base.replace("\"chatLogin\": {", "\"chatLogin\": \"oops\", \"x\": {"), invObj);
        assertTrue(objBad.chatLoginShowTitle && objBad.chatLoginShowChat);
        assertEquals("", objBad.chatLoginTitleText);
        assertTrue(invObj.contains("ui.chatLogin"), "wrong chatLogin type is a bad key: " + invObj);
    }

    // ------------------------------------------------------------------ ?2 pure policy

    @Test
    void forcedModeSelectionMatrixAndChallengeDefault() {
        for (String loginMode : List.of("AUTO", "GUI", "CHAT", " chat ", "gui")) {
            boolean forced = !"AUTO".equals(LoginModePolicy.normalizeLoginMode(loginMode));
            for (int pref = 0; pref <= 2; pref++) {
                for (boolean guiDefault : new boolean[] { true, false }) {
                    int expectedMode;
                    int expectedReason;
                    if ("CHAT".equals(LoginModePolicy.normalizeLoginMode(loginMode))) {
                        expectedMode = Protocol.MODE_CHAT;
                        expectedReason = 4;
                    } else if ("GUI".equals(LoginModePolicy.normalizeLoginMode(loginMode))) {
                        expectedMode = Protocol.MODE_GUI;
                        expectedReason = 4;
                    } else {
                        expectedMode = pref == 0 ? (guiDefault ? Protocol.MODE_GUI : Protocol.MODE_CHAT)
                                : (pref == 1 ? Protocol.MODE_GUI : Protocol.MODE_CHAT);
                        expectedReason = pref == 0 ? 4 : 1;
                    }
                    assertEquals(expectedMode, LoginModePolicy.resolveMode(loginMode, pref, guiDefault),
                            loginMode + "/pref" + pref + "/guiDefault=" + guiDefault);
                    assertEquals(expectedReason, LoginModePolicy.entryReason(loginMode, pref));
                    assertEquals(expectedMode, LoginModePolicy.helloMode(loginMode, true, pref, guiDefault));
                    assertEquals(expectedReason, LoginModePolicy.helloReason(loginMode, true, pref));
                    assertEquals(Protocol.MODE_CHAT, LoginModePolicy.helloMode(loginMode, false, pref, guiDefault),
                            "no-hello / incompatible always falls back to CHAT");
                    assertEquals(4, LoginModePolicy.helloReason(loginMode, false, pref));
                    assertEquals(forced ? expectedMode : (guiDefault ? Protocol.MODE_GUI : Protocol.MODE_CHAT),
                            LoginModePolicy.challengeDefaultMode(loginMode, guiDefault));
                }
            }
        }
        assertEquals(0, LoginModePolicy.forcedMode("AUTO"));
        assertEquals(Protocol.MODE_GUI, LoginModePolicy.forcedMode("gui"));
        assertEquals(Protocol.MODE_CHAT, LoginModePolicy.forcedMode(" chat "));
        assertFalse(LoginModePolicy.isValidLoginMode("foo"));
        assertTrue(LoginModePolicy.isValidLoginMode(" chat "));
    }

    @Test
    void modeSwitchAndCommandGuiMatrix() {
        // AUTO allows both directions; GUI allows GUI only; CHAT allows CHAT only.
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", Protocol.MODE_GUI));
        assertTrue(LoginModePolicy.modeSwitchAllowed("AUTO", Protocol.MODE_CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("GUI", Protocol.MODE_GUI));
        assertFalse(LoginModePolicy.modeSwitchAllowed("GUI", Protocol.MODE_CHAT));
        assertTrue(LoginModePolicy.modeSwitchAllowed("CHAT", Protocol.MODE_CHAT));
        assertFalse(LoginModePolicy.modeSwitchAllowed("CHAT", Protocol.MODE_GUI));
        assertFalse(LoginModePolicy.modeSwitchAllowed("AUTO", 9));

        assertFalse(LoginModePolicy.commandGuiDisabled("AUTO"));
        assertFalse(LoginModePolicy.commandGuiDisabled("GUI"));
        assertTrue(LoginModePolicy.commandGuiDisabled("CHAT"));
        assertTrue(LoginModePolicy.commandGuiDisabled(" chat "));

        // Forced CHAT built-in guides must not carry the clickable [Window login] {guiButton};
        // AUTO/GUI (including their chat fallbacks) keep it.
        assertTrue(LoginModePolicy.chatGuideButtonEnabled("AUTO"));
        assertTrue(LoginModePolicy.chatGuideButtonEnabled("GUI"));
        assertFalse(LoginModePolicy.chatGuideButtonEnabled("CHAT"));
        assertFalse(LoginModePolicy.chatGuideButtonEnabled(" chat "));
    }

    @Test
    void forcedChatChannelMatrixIndependentOfIntervalAndLegacyDisplay() {
        // showTitle x showChat x interval{0,>0}: titleOn is independent of interval; reminderActive
        // = titleOn || (chatOn && interval > 0).
        for (boolean showTitle : new boolean[] { true, false }) {
            for (boolean showChat : new boolean[] { true, false }) {
                for (int interval : new int[] { 0, 10 }) {
                    boolean titleOn = LoginModePolicy.titleOn("CHAT", showTitle, false, Protocol.MODE_CHAT);
                    boolean chatOn = LoginModePolicy.chatOn("CHAT", showChat, false, Protocol.MODE_CHAT);
                    boolean active = LoginModePolicy.reminderActive("CHAT", showTitle, showChat, interval,
                            false, Protocol.MODE_CHAT);
                    assertEquals(showTitle, titleOn, "titleOn is independent of interval");
                    assertEquals(showChat, chatOn);
                    assertEquals(showTitle || (showChat && interval > 0), active,
                            "reminderActive showTitle=" + showTitle + " showChat=" + showChat + " interval=" + interval);
                }
            }
        }
        // Title still shows with interval=0 and legacy display=chat (policy has no display input).
        assertTrue(LoginModePolicy.titleOn("CHAT", true, false, Protocol.MODE_CHAT));
        assertTrue(LoginModePolicy.reminderActive("CHAT", true, true, 0, false, Protocol.MODE_CHAT));
        assertFalse(LoginModePolicy.reminderActive("CHAT", false, true, 0, false, Protocol.MODE_CHAT));
        // AUTO / GUI / incompatible protocol / GUI mode never use the forced channels.
        assertFalse(LoginModePolicy.forcedChatChannels("AUTO", false, Protocol.MODE_CHAT));
        assertFalse(LoginModePolicy.forcedChatChannels("GUI", false, Protocol.MODE_CHAT));
        assertFalse(LoginModePolicy.forcedChatChannels("CHAT", true, Protocol.MODE_CHAT));
        assertFalse(LoginModePolicy.forcedChatChannels("CHAT", false, Protocol.MODE_GUI));
        assertFalse(LoginModePolicy.titleOn("AUTO", true, false, Protocol.MODE_CHAT));
        assertFalse(LoginModePolicy.reminderActive("GUI", true, true, 10, false, Protocol.MODE_CHAT));
        // No-hello forced CHAT fallback still uses the forced channels.
        assertTrue(LoginModePolicy.forcedChatChannels("CHAT", false, Protocol.MODE_CHAT));
        // serverAnnouncement follows the first chat guide; showChat=false suppresses it only in forced CHAT.
        assertTrue(LoginModePolicy.serverAnnouncementAllowed("CHAT", true));
        assertFalse(LoginModePolicy.serverAnnouncementAllowed("CHAT", false));
        assertTrue(LoginModePolicy.serverAnnouncementAllowed("AUTO", false));
        assertTrue(LoginModePolicy.serverAnnouncementAllowed("GUI", false));
    }

    @Test
    void customTextRenderingKeepsFormattingAndUnknownPlaceholders() {
        String title = LoginModePolicy.renderTitleText("&c{player}&r &6Welcome {unknown} &z", "Alex");
        assertEquals("&cAlex&r &6Welcome {unknown} &z", title);
        assertFalse(LoginModePolicy.titleTemplateForRender("&cHi {player}", "Alex").startsWith("&6&l"));
        assertTrue(LoginModePolicy.titleTemplateForRender("Welcome {player}", "Alex").startsWith("&6&l"),
                "no formatting code -> existing gold bold fallback style (no brackets)");
        assertFalse(LoginModePolicy.titleTemplateForRender("Welcome {player}", "Alex").contains("["));
        assertEquals("&6&lAlex", LoginModePolicy.titleTemplateForRender("{player}", "Alex"));

        String chat = LoginModePolicy.renderChatText(
                "&a{player}&r {seconds}s/{attempts} tries {min}-{max} {unknown} {prefix}", "Alex", 42, 3, 6, 64);
        assertEquals("&aAlex&r 42s/3 tries 6-64 {unknown} {prefix}", chat);
        assertTrue(LoginModePolicy.validCustomText("plain", 128));
        assertFalse(LoginModePolicy.validCustomText("x".repeat(129), 128));
        assertFalse(LoginModePolicy.validCustomText("a\tb", 128));
        assertFalse(LoginModePolicy.validCustomText("a\u007fb", 128));
        assertFalse(LoginModePolicy.validCustomText("a\u0000b", 128));

        // Standard chat prefix: added when missing, not duplicated when the text already shows [UniLogin].
        assertEquals("&8[&bUniLogin&8]&r &aHello", I18n.withChatPrefix("&aHello"));
        assertEquals("&a[UniLogin] Hello", I18n.withChatPrefix("&a[UniLogin] Hello"), "existing [UniLogin] prefix is not duplicated");
        assertEquals("&8[&bUniLogin&8]&r &aHello", I18n.withChatPrefix("&aHello"));
    }

    // ------------------------------------------------------------------ ?2/?3 AuthManager wiring

    @Test
    void authManagerPinsForcedEntryModeSwitchAndCommandGui() throws Exception {
        String src = read(AUTH);
        String squashed = squashed(src);

        String hello = squashed(method(src, "private void handleClientHello(Session s, byte[] appFrame)"));
        assertTrue(hello.contains("int effectiveMode = LoginModePolicy.resolveMode(cfg.loginMode, hello.preferredUiMode, cfg.isGuiDefault());"));
        assertTrue(hello.contains("int reason = LoginModePolicy.entryReason(cfg.loginMode, hello.preferredUiMode);"));
        assertTrue(hello.contains("sendModeState(s, effectiveMode, canOpen ? 1 : 0, reason);"));
        assertTrue(hello.contains("sendOpenGui(s, s.form, 0);"));
        assertTrue(hello.contains("sendGuide(s, s.form == Protocol.FORM_REGISTER ? \"unilogin.chat.guide.register\" : \"unilogin.chat.guide.login\");"));
        // G1 duplicate ClientHello resends current (forced) mode with SERVER_DEFAULT=4.
        assertTrue(hello.contains("if (s.hello) { // duplicate hello: ignore, idempotently resend current MODE_STATE if (s.mode != 0) { sendModeState(s, s.mode, 0, 4); } return; }"));
        assertFalse(hello.contains("cfg.isGuiDefault() ? Protocol.MODE_GUI : Protocol.MODE_CHAT"), "hello must route pref/default through the forced-mode policy");

        String sw = squashed(method(src, "private void handleModeSwitch(Session s, byte[] appFrame)"));
        int chatBranch = sw.indexOf("if (ms.requestedMode == Protocol.MODE_CHAT) {");
        int normalChat = sw.indexOf("s.mode = Protocol.MODE_CHAT; s.lastGuiOpenAt = now;", chatBranch);
        String rejectChatAsGui = sw.substring(chatBranch, normalChat);
        assertTrue(rejectChatAsGui.contains("if (LoginModePolicy.guiForced(cfg.loginMode))"));
        assertTrue(rejectChatAsGui.contains("sendModeState(s, Protocol.MODE_GUI, 1, LoginModePolicy.REASON_SERVER_DEFAULT);"));
        assertTrue(rejectChatAsGui.contains("sendOpenGui(s, s.form, LoginModePolicy.OPEN_GUI_CLIENT_REQUEST);"));
        assertFalse(rejectChatAsGui.contains("sendGuide("), "forced GUI ModeSwitch(CHAT) must not send a chat guide");
        assertFalse(rejectChatAsGui.contains("MODE_CHAT, 0, 2"), "forced GUI ModeSwitch(CHAT) must not send a CHAT ModeState");
        assertTrue(rejectChatAsGui.indexOf("sendOpenGui") > rejectChatAsGui.indexOf("sendModeState"),
                "forced GUI reject re-opens the GUI after ModeState");

        int guiBranch = sw.indexOf("// requested GUI");
        int cooldown = sw.indexOf("long cooldown = cfg.guiReopenCooldownMs;", guiBranch);
        String rejectGuiAsChat = sw.substring(guiBranch, cooldown);
        assertTrue(rejectGuiAsChat.contains("if (LoginModePolicy.chatForced(cfg.loginMode))"));
        assertTrue(rejectGuiAsChat.contains("s.mode = Protocol.MODE_CHAT;"));
        assertTrue(rejectGuiAsChat.contains("sendModeState(s, Protocol.MODE_CHAT, 0, LoginModePolicy.REASON_SERVER_DEFAULT);"));
        assertTrue(rejectGuiAsChat.contains("if (cfg.chatLoginShowChat) { sendGuide(s, ClientViewPolicy.chatGuideKey(true, s.form == Protocol.FORM_REGISTER)); }"));
        assertFalse(rejectGuiAsChat.contains("sendOpenGui("), "forced CHAT ModeSwitch(GUI) must never send OpenGui");

        String gui = squashed(method(src, "public void requestGuiFromCommand(ServerPlayer player)"));
        assertTrue(gui.contains("if (LoginModePolicy.commandGuiDisabled(cfg.loginMode)) { // Forced CHAT: both /login gui and /unilogin gui share this helper. Never open the GUI. sendChat(s, \"unilogin.cmd.gui.disabled\", java.util.Collections.emptyMap()); return; }"));
        assertTrue(gui.indexOf("commandGuiDisabled") < gui.indexOf("alreadyAuthenticated"),
                "forced CHAT /login gui reply comes before authenticated/unavailable checks");
        assertEquals(2, count(gui, "sendOpenGui("), "AUTO/GUI path keeps both GUI-open sites");
        assertTrue(gui.contains("sendChat(s, \"unilogin.cmd.gui.disabled\", java.util.Collections.emptyMap());"));
        String commands = read("src/main/java/io/github/codfish789/unilogin/core/UniLoginCommands.java");
        assertEquals(2, count(commands, "a.requestGuiFromCommand(p);"), "both /login gui and /unilogin gui share the helper");

        assertTrue(squashed.contains("c.defaultUiMode = LoginModePolicy.challengeDefaultMode(cfg.loginMode, cfg.isGuiDefault());"));
        assertTrue(squashed.contains("c.welcome = (s.incompatible || LoginModePolicy.serverAnnouncementAllowed(cfg.loginMode, cfg.chatLoginShowChat)) ? i18n.welcomePlain(s.locale, s.username) : \"\";"));
    }

    @Test
    void authManagerPinsTitleChatChannelsAndReload() throws Exception {
        String src = read(AUTH);
        String squashed = squashed(src);

        String guide = squashed(method(src, "private void sendGuide(Session s, String key)"));
        assertTrue(guide.contains("if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode) && isChatGuideKey(key))"));
        assertTrue(guide.contains("if (cfg.chatLoginShowChat) { if (isFirstChatGuideKey(key)) { sendForcedChatAnnouncement(s); } if (!cfg.chatLoginChatText.isEmpty()) { sendCustomChat(s, cfg.chatLoginChatText); } else { sendChat(s, key, params); } }"));
        assertTrue(guide.contains("startReminderAfterGuide(s); return;"));
        String button = squashed(method(src, "private String guideButton(Session s)"));
        assertTrue(button.contains("if (!LoginModePolicy.chatGuideButtonEnabled(cfg.loginMode)) { // Forced CHAT disables GUI login: never show the clickable [Window login] guide button. return \"\"; }"));
        assertTrue(button.contains("return i18n.template(s.locale, \"unilogin.chat.button.gui\");"), "AUTO/GUI guide button unchanged");
        String custom = squashed(method(src, "private void sendCustomChat(Session s, String template)"));
        assertTrue(custom.contains("LoginModePolicy.renderChatText(template, s.username, remainingTimeoutSeconds(s), ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts), cfg.minPasswordLength, cfg.maxPasswordLength)"));
        assertTrue(custom.contains("I18n.withChatPrefix(rendered)"));
        assertTrue(custom.contains("McText.chatColored(i18n, s.locale, colored)"));
        assertEquals(2, count(src, "sendCustomChat("), "custom chatText is only used by the chat-guide sender");
        assertTrue(squashed.contains("private static boolean isChatGuideKey(String key) { return \"unilogin.chat.guide.login\".equals(key) || \"unilogin.chat.guide.register\".equals(key) || \"unilogin.chat.guide.reminder\".equals(key) || \"unilogin.chat.guide.reminderRegister\".equals(key) || \"unilogin.chat.guide.chatMode\".equals(key); }"));

        String tick = squashed(method(src, "private void tickReminders(Session s, ServerPlayer p, long now)"));
        int forcedIdx = tick.indexOf("LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode)");
        int legacyIntervalIdx = tick.indexOf("if (!ClientViewPolicy.reminderEnabled(interval))");
        assertTrue(forcedIdx >= 0 && legacyIntervalIdx > forcedIdx,
                "forced CHAT branch must run before the legacy interval gate (interval=0 still shows title)");
        assertTrue(tick.contains("tickForcedChatReminders(s, p, now);"));
        String forcedTick = squashed(method(src, "private void tickForcedChatReminders(Session s, ServerPlayer p, long now)"));
        assertTrue(forcedTick.contains("if (cfg.chatLoginShowTitle) { if (!s.titleShown || s.titleForm != s.form) { sendPersistentTitleStart(s, p); } else if (now >= s.nextReminderAt) { sendActionbarRefresh(s, p); } } else { clearTitle(s, p); s.nextReminderAt = 0; }"));
        assertTrue(forcedTick.contains("if (cfg.chatLoginShowChat && interval > 0) { if (s.nextChatReminderAt > 0 && now >= s.nextChatReminderAt) {"));
        assertTrue(forcedTick.contains("\"unilogin.chat.guide.reminderRegister\" : \"unilogin.chat.guide.reminder\""));
        assertTrue(forcedTick.contains("s.nextChatReminderAt = now + interval * 1000L;"));
        assertTrue(forcedTick.contains("s.nextChatReminderAt = 0;"));

        String start = squashed(method(src, "private void startReminderAfterGuide(Session s)"));
        assertTrue(start.contains("if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode)) {"));
        assertTrue(start.contains("if (cfg.chatLoginShowTitle) { if (!s.titleShown || s.titleForm != s.form) { sendPersistentTitleStart(s, p); } } else { clearTitle(s, p); s.nextReminderAt = 0; }"));
        assertTrue(start.contains("s.nextChatReminderAt = (cfg.chatLoginShowChat && interval > 0) ? System.currentTimeMillis() + interval * 1000L : 0;"));
        // Forced title refresh must not be gated by persistentTitleEnabled/chatReminderDisplay.
        int forcedStart = start.indexOf("LoginModePolicy.forcedChatChannels");
        int legacyStart = start.indexOf("if (s.incompatible || !ClientViewPolicy.reminderEnabled(interval))");
        assertTrue(forcedStart >= 0 && legacyStart > forcedStart);
        assertFalse(start.substring(forcedStart, legacyStart).contains("persistentTitleEnabled"));

        String refresh = squashed(method(src, "private void refreshActionbarNow(Session s)"));
        assertTrue(refresh.contains("if (!LoginModePolicy.titleOn(cfg.loginMode, cfg.chatLoginShowTitle, s.incompatible, s.mode) && !ClientViewPolicy.persistentTitleEnabled(cfg.chatReminderDisplay, cfg.chatReminderIntervalSeconds)) { return; }"));

        String locale = squashed(method(src, "private void maybeRefreshTitleOnLocaleChange(Session s, ServerPlayer p)"));
        assertTrue(locale.contains("boolean forcedTitle = LoginModePolicy.titleOn(cfg.loginMode, cfg.chatLoginShowTitle, s.incompatible, s.mode)"));
        assertTrue(locale.contains("if (forcedTitle || active) { sendPersistentTitleStart(s, p); }"));

        String title = squashed(method(src, "private Component reminderTitleComponent(Session s, boolean register)"));
        assertTrue(title.contains("if (LoginModePolicy.titleOn(cfg.loginMode, cfg.chatLoginShowTitle, s.incompatible, s.mode) && !cfg.chatLoginTitleText.isEmpty()) {"));
        assertTrue(title.contains("LoginModePolicy.titleTemplateForRender(cfg.chatLoginTitleText, s.username)"));
        assertTrue(title.contains("return McText.coloredText(i18n, s.locale, colored);"));
        assertTrue(title.contains("withColor(TextColor.fromRgb(0xFFAA00)).withBold(true)"), "empty titleText keeps the built-in gold-bold [ Login ]/[ Register ]");
        assertFalse(title.contains("titleTemplateForRender") && title.contains("[" + " \" + word"), "no automatic brackets for custom titleText");

        String open = squashed(method(src, "private void sendOpenGui(Session s, int form, int reason)"));
        assertTrue(open.contains("s.nextReminderAt = 0; s.nextChatReminderAt = 0; }"));
        String begin = squashed(method(src, "private void beginEpisode(Session s, AuthLogic.ArrivalPlan plan)"));
        assertTrue(begin.contains("s.nextReminderAt = 0; s.nextChatReminderAt = 0; s.lastGuiOpenAt = 0;"));

        String reload = squashed(method(src, "public ConfigLoader.ReloadOutcome reloadConfig()"));
        assertTrue(reload.contains("Config oldConfig = cfg;"));
        assertTrue(reload.contains("onLoginModeConfigReloaded(oldConfig);"));
        String hook = squashed(method(src, "private void onLoginModeConfigReloaded(Config oldConfig)"));
        assertTrue(hook.contains("if (!oldForced && !newForced) { return; }"), "AUTO legacy reload path untouched");
        assertTrue(hook.contains("s.nextChatReminderAt = (cfg.chatLoginShowChat && interval > 0) ? now + interval * 1000L : 0;"));
        assertTrue(hook.contains("if (cfg.chatLoginShowTitle) { sendPersistentTitleStart(s, p); } else { clearTitle(s, p); s.nextReminderAt = 0; }"));
        assertFalse(java.util.regex.Pattern.compile("\\bs\\.mode\\s*=[^=]").matcher(hook).find(), "loginMode reload must not switch the online session's current mode");
        assertTrue(hook.contains("ClientViewPolicy.reminderEnabled(interval)"));
        assertTrue(hook.contains("ClientViewPolicy.persistentTitleEnabled(cfg.chatReminderDisplay, interval)"));
    }

    @Test
    void authManagerPinsRelockReauthForcedModeAndChannelRearm() throws Exception {
        String src = read(AUTH);
        String squashed = squashed(src);

        String relock = squashed(method(src, "public void relockAfterLogout(Session s, LogoutReason reason, boolean sendChatLogout, boolean kick)"));
        assertTrue(relock.contains("int forcedMode = LoginModePolicy.forcedMode(cfg.loginMode); if (!wasCompatible) { s.mode = 0; } else if (forcedMode != 0) { s.mode = forcedMode; } else { s.mode = prevMode == Protocol.MODE_CHAT ? Protocol.MODE_CHAT : Protocol.MODE_GUI; }"));
        assertTrue(relock.contains("s.nextReminderAt = 0; s.nextChatReminderAt = 0; s.suppressNextGuide = false;"));
        assertTrue(relock.contains("if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode)) { int interval = cfg.chatReminderIntervalSeconds; if (cfg.chatLoginShowTitle) { sendPersistentTitleStart(s, p); } else { clearTitle(s, p); s.nextReminderAt = 0; } s.nextChatReminderAt = (cfg.chatLoginShowChat && interval > 0) ? now + interval * 1000L : 0; }"));
        assertTrue(relock.contains("if (wasCompatible && s.mode == Protocol.MODE_GUI) {"), "GUI forced reauth must not emit a logout chat line");
        assertTrue(relock.contains("sendLogoutLine(s, p, kind); s.suppressNextGuide = true;"), "logout line remains even when showChat=false");
        assertTrue(relock.contains("if (!wasCompatible) { s.graceDelivered = true; s.mode = Protocol.MODE_CHAT; }"));

        String rsa = squashed(method(src, "private void requestRsa(Session s, int epoch)"));
        assertTrue(rsa.contains("LoginModePolicy.forcedMode(cfg.loginMode) != 0 ? LoginModePolicy.REASON_SERVER_DEFAULT : LoginModePolicy.REASON_CLIENT_HELLO"));
        assertTrue(rsa.contains("if (s.hello && s.mode == Protocol.MODE_GUI && s.state == State.UNAUTHENTICATED) { sendModeState(s, Protocol.MODE_GUI, 1,"));
        assertTrue(rsa.contains("} else if (s.hello && s.mode == Protocol.MODE_CHAT && s.state == State.UNAUTHENTICATED) { if (s.suppressNextGuide) {"));
        assertTrue(rsa.contains("sendGuide(s, s.form == Protocol.FORM_REGISTER ? \"unilogin.chat.guide.register\" : \"unilogin.chat.guide.login\");"));
    }

    // ------------------------------------------------------------------ ?4 i18n

    @Test
    void protocolIncompatibleAnnouncementPolicyTruthTable() {
        // Forced CHAT + showChat=false suppresses serverAnnouncement for ordinary sessions, but a
        // protocol-incompatible legacy fallback keeps the original welcome/announcement (mirrors
        // AuthManager's (s.incompatible || serverAnnouncementAllowed(...)) conditional).
        for (String loginMode : List.of("AUTO", "GUI", "CHAT", " chat ")) {
            for (boolean showChat : new boolean[] { true, false }) {
                for (boolean incompatible : new boolean[] { false, true }) {
                    boolean allowed = incompatible
                            || LoginModePolicy.serverAnnouncementAllowed(loginMode, showChat);
                    boolean forcedChatSuppressed = LoginModePolicy.chatForced(loginMode) && !showChat && !incompatible;
                    assertEquals(!forcedChatSuppressed, allowed,
                            "announcement " + loginMode + "/showChat=" + showChat + "/incompatible=" + incompatible);
                    if (incompatible) {
                        assertTrue(allowed, "protocol-incompatible fallback keeps original welcome/announcement");
                    }
                    if (LoginModePolicy.chatForced(loginMode) && !showChat && !incompatible) {
                        assertFalse(allowed, "forced CHAT + !showChat normal session sends no announcement");
                    }
                    if (!LoginModePolicy.chatForced(loginMode)) {
                        assertTrue(allowed, "AUTO/GUI keep announcement");
                    }
                }
            }
        }
    }

    @Test
    void forcedChatAnnouncementIsSentOnceBeforeFirstGuide() throws Exception {
        // Truth table: only an ordinary forced-CHAT session with showChat=true and no earlier
        // announcement sends the chat line. A second guide on the same connection does not repeat it.
        assertTrue(LoginModePolicy.shouldSendForcedAnnouncement("CHAT", false, Protocol.MODE_CHAT, true, false));
        assertFalse(LoginModePolicy.shouldSendForcedAnnouncement("CHAT", false, Protocol.MODE_CHAT, true, true),
                "second guide on the same connection must not repeat the announcement");
        assertFalse(LoginModePolicy.shouldSendForcedAnnouncement("CHAT", false, Protocol.MODE_CHAT, false, false),
                "showChat=false sends neither guide nor announcement");
        assertFalse(LoginModePolicy.shouldSendForcedAnnouncement("CHAT", true, Protocol.MODE_CHAT, true, false),
                "protocol-incompatible legacy fallback keeps the existing welcome instead");
        assertFalse(LoginModePolicy.shouldSendForcedAnnouncement("AUTO", false, Protocol.MODE_CHAT, true, false));
        assertFalse(LoginModePolicy.shouldSendForcedAnnouncement("GUI", false, Protocol.MODE_CHAT, true, false));
        assertFalse(LoginModePolicy.shouldSendForcedAnnouncement("CHAT", false, Protocol.MODE_GUI, true, false));

        // Rendering: {player} replaced, {prefix} cleared, & codes and unknown placeholders kept;
        // the standard chat prefix is added unless the text already starts with [UniLogin].
        String rendered = LoginModePolicy.renderAnnouncement("&aWelcome {player}!{prefix} &7See {unknown}", "Alex");
        assertEquals("&aWelcome Alex! &7See {unknown}", rendered);
        assertEquals("&8[&bUniLogin&8]&r &aWelcome Alex! &7See {unknown}", I18n.withChatPrefix(rendered));
        assertEquals("&a[UniLogin] Welcome Alex",
                I18n.withChatPrefix(LoginModePolicy.renderAnnouncement("&a[UniLogin] Welcome {player}", "Alex")),
                "existing [UniLogin] prefix is not duplicated");

        String src = read(AUTH);
        String squashed = squashed(src);
        assertTrue(squashed.contains("boolean chatAnnouncementSent;"), "per-connection announcement flag in Session");
        assertFalse(squashed.contains("chatAnnouncementSent = false"), "flag must never reset between guides/relock");
        assertEquals(1, count(src, "chatAnnouncementSent = true"), "announcement flag set on first eligible guide");
        assertEquals(2, count(src, "sendForcedChatAnnouncement("), "helper definition + one first-guide call site");
        String firstKeys = squashed(method(src, "private static boolean isFirstChatGuideKey(String key)"));
        assertTrue(firstKeys.contains("\"unilogin.chat.guide.login\".equals(key)"));
        assertTrue(firstKeys.contains("\"unilogin.chat.guide.register\".equals(key)"));
        assertTrue(firstKeys.contains("\"unilogin.chat.guide.chatMode\".equals(key)"));
        assertFalse(firstKeys.contains("reminder"), "periodic reminders never send the first-guide announcement");
        String announce = squashed(method(src, "private void sendForcedChatAnnouncement(Session s)"));
        assertTrue(announce.contains("if (!LoginModePolicy.shouldSendForcedAnnouncement(cfg.loginMode, s.incompatible, s.mode, cfg.chatLoginShowChat, s.chatAnnouncementSent)) { return; }"));
        assertTrue(announce.contains("s.chatAnnouncementSent = true;"));
        assertTrue(announce.contains("String announcement = cfg.serverAnnouncement;"));
        assertTrue(announce.contains("LoginModePolicy.renderAnnouncement(announcement, s.username)"));
        assertTrue(announce.contains("I18n.withChatPrefix(rendered)"));
        assertTrue(announce.contains("McText.chatColored(i18n, s.locale, colored)"));
        String guideSender = squashed(method(src, "private void sendGuide(Session s, String key)"));
        assertTrue(guideSender.contains("if (cfg.chatLoginShowChat) { if (isFirstChatGuideKey(key)) { sendForcedChatAnnouncement(s); } if (!cfg.chatLoginChatText.isEmpty()) { sendCustomChat(s, cfg.chatLoginChatText); } else { sendChat(s, key, params); } }"),
                "announcement must be sent before the custom/builtin guide line");
        assertTrue(guideSender.indexOf("sendForcedChatAnnouncement(s)") < guideSender.indexOf("sendCustomChat(s, cfg.chatLoginChatText)"),
                "announcement precedes custom chatText (custom text must not swallow it)");
        assertTrue(guideSender.indexOf("sendForcedChatAnnouncement(s)") < guideSender.indexOf("sendChat(s, key, params)"),
                "announcement precedes the builtin guide line");
    }

    @Test
    void guiDisabledKeyExistsInAllTenLocalesWithOnlyPrefixPlaceholder() throws Exception {
        for (String loc : LOCALES) {
            String json = read(I18N_DIR + loc + ".json");
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            assertTrue(root.has("unilogin.cmd.gui.disabled"), loc + " missing unilogin.cmd.gui.disabled");
            assertEquals(GUI_DISABLED.get(loc), root.get("unilogin.cmd.gui.disabled").getAsString(),
                    loc + " translation must match LOGIN_MODE_SPEC ?4");
            String value = root.get("unilogin.cmd.gui.disabled").getAsString();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{[^}]+\\}").matcher(value);
            List<String> placeholders = new ArrayList<>();
            while (m.find()) {
                placeholders.add(m.group());
            }
            assertEquals(List.of("{prefix}"), placeholders, loc + " gui.disabled must carry only {prefix}");
            assertEquals(170, root.size(), loc + " keeps all existing keys + remember + GUI IP-limit labels");
        }
        // I18n engine sees the new key in every builtin locale (parity preserved).
        Path dir = Files.createTempDirectory("unilogin-login-mode-i18n");
        try {
            Config cfg = ConfigLoader.loadOrCreate(dir, org.slf4j.LoggerFactory.getLogger("UniLoginLoginModeTest"));
            I18n i18n = new I18n(dir, cfg);
            assertTrue(i18n.isComplete(), "10 locales must keep matching keys/placeholders");
            for (String loc : LOCALES) {
                assertEquals(GUI_DISABLED.get(loc), i18n.template(loc, "unilogin.cmd.gui.disabled"));
            }
        } finally {
            // best effort cleanup
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (Exception ignored) {
                    }
                });
            }
        }
    }
}
