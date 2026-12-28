package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LOGIN_MODE_SPEC §6.3 source pins for 1.13.2-Fabric (old AuthManager architecture; chat-only client,
 * no client Mod change): forced HELLO / duplicate HELLO / ModeSwitch / /login gui / relock / forced-CHAT
 * title+chat channels / reload, plus the new i18n key in all 10 locales.
 */
class LoginModeWiringTest {
    private static final String AM = "src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java";

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8).replace("\uFEFF", "");
    }

    @Test
    void challengeDefaultAndHelloSelectionUsePolicy() throws Exception {
        String am = src(AM);
        assertTrue(am.contains("int defaultMode = LoginModePolicy.challengeDefaultUiMode(config.ui.loginMode, config.ui.defaultUiMode);"),
                "Challenge.defaultUiMode forced value");
        assertTrue(am.contains("int effective = LoginModePolicy.effectiveMode(config.ui.loginMode, config.ui.defaultUiMode,"),
                "ClientHello effective mode via policy");
        assertTrue(am.contains("int reason = LoginModePolicy.modeReason(config.ui.loginMode, hello.preferredUiMode);"));
        int hello = am.indexOf("private void onClientHello(");
        int dup = am.indexOf("if (s.hello) {", hello);
        assertTrue(dup > 0);
        String dupBlock = am.substring(dup, am.indexOf("if (!s.loaded)", dup));
        assertTrue(dupBlock.contains("LoginModePolicy.duplicateHelloMode(config.ui.loginMode, s.mode, config.ui.defaultUiMode)"),
                "G1: duplicate ClientHello returns the forced mode");
        assertTrue(dupBlock.contains("LoginModePolicy.duplicateHelloReason(config.ui.loginMode)"),
                "G1: duplicate ClientHello returns SERVER_DEFAULT in forced modes");
        assertTrue(am.contains("if (s.form == Protocol.FORM_REGISTER && !config.registration.allowRegistration) {"),
                "existing register-disabled fallback to chat preserved");
    }

    @Test
    void modeSwitchForcedBranchesNeverOpenTheWrongMode() throws Exception {
        String am = src(AM);
        int ms = am.indexOf("private void onModeSwitch(");
        String body = am.substring(ms, am.indexOf("private void ensureChallenge(", ms));
        int gui = body.indexOf("FORCE_GUI_REOPEN");
        int chat = body.indexOf("FORCE_CHAT_REJECT");
        assertTrue(gui > 0 && chat > gui, "both forced branches present before the legacy branches");
        assertTrue(body.contains("LoginModePolicy.SwitchAction action = LoginModePolicy.modeSwitch(config.ui.loginMode, ms.requestedMode);"));
        String guiBlock = body.substring(gui, chat);
        assertTrue(guiBlock.contains("sendModeState(s, 1, Protocol.REASON_SERVER_DEFAULT);"), "forced GUI: ModeState(GUI,true,SERVER_DEFAULT)");
        assertTrue(guiBlock.contains("Protocol.GUI_REASON_CLIENT_REQUEST"), "forced GUI: OpenGui(CLIENT_REQUEST)");
        assertFalse(guiBlock.contains("sendGuide"), "forced GUI must not send a chat guide");
        String chatBlock = body.substring(chat, body.indexOf("if (ms.requestedMode == Protocol.UI_MODE_CHAT)", chat));
        assertTrue(chatBlock.contains("sendModeState(s, 0, Protocol.REASON_SERVER_DEFAULT);"), "forced CHAT: ModeState(CHAT,false,SERVER_DEFAULT)");
        assertFalse(chatBlock.contains("S2C_OPEN_GUI"), "forced CHAT ModeSwitch(GUI) must not send OpenGui");
        assertTrue(chatBlock.contains("s.mode = Protocol.UI_MODE_CHAT;"));
    }

    @Test
    void loginGuiCommandRejectedInForcedChatViaTheNewI18nKey() throws Exception {
        String am = src(AM);
        assertTrue(am.contains("openGuiRequest(s, Protocol.GUI_REASON_COMMAND)"), "cmdLogin gui (and other commands) route via openGuiRequest(COMMAND)");
        int og = am.indexOf("private void openGuiRequest(");
        String body = am.substring(og, am.indexOf("private void onAuthSubmit(", og));
        int forced = body.indexOf("if (LoginModePolicy.isForcedChat(config.ui.loginMode)) {");
        int open = body.indexOf("ProtocolCodec.openGui(");
        assertTrue(forced > 0, "forced-CHAT reject branch in openGuiRequest");
        assertTrue(open < 0 || forced < open, "reject precedes the OpenGui call");
        assertTrue(body.contains("chat(s, \"unilogin.cmd.gui.disabled\", \"prefix\", prefix);"), "reject replies unilogin.cmd.gui.disabled");
        int clientReq = body.indexOf("if (reason == Protocol.GUI_REASON_CLIENT_REQUEST) {", forced);
        String rej = body.substring(clientReq, body.indexOf("return;", clientReq));
        assertTrue(rej.contains("sendModeState(s, 0, Protocol.REASON_SERVER_DEFAULT);"), "ModeSwitch(GUI) rejected with ModeState(CHAT,false,SERVER_DEFAULT)");
        assertFalse(rej.contains("S2C_OPEN_GUI"), "client-request reject sends no OpenGui");
    }

    @Test
    void reauthUsesForcedModeAndForcedChatLogoutOnlyRearmsChannels() throws Exception {
        String am = src(AM);
        int relock = am.indexOf("private void relockAfterLogout(");
        String body = am.substring(relock, am.indexOf("private void cmdUnregister(", relock));
        assertTrue(body.contains("int forcedRelockMode = LoginModePolicy.forcedMode(config.ui.loginMode);"), "reauth initial mode forced for compatible sessions");
        assertTrue(body.contains("boolean guiRelock = s.hello && s.clientCompatible && s.mode == Protocol.UI_MODE_GUI;"), "GUI relock uses forced mode");
        assertTrue(body.contains("if (forcedChatChannels(s) && reason != LogoutReason.COMMAND_LOGOUT) {"), "non-logout relock re-sends guide via forced channels");
        int logoutBranch = body.indexOf("} else if (forcedChatChannels(s)) {");
        assertTrue(logoutBranch > 0, "forced-CHAT /logout branch");
        String lb = body.substring(logoutBranch, body.indexOf("} else {", logoutBranch));
        assertFalse(lb.contains("sendGuide("), "G7: /logout must not send an extra first guide");
        assertTrue(lb.contains("config.ui.chatLogin.showTitle") && lb.contains("config.ui.chatLogin.showChat"), "showTitle/showChat control the re-armed channels");
        assertTrue(lb.contains("s.nextReminderAt = (showChat && interval > 0) ?"), "chat reminder schedule");
    }

    @Test
    void forcedChatChannelsUseShowTitleShowChatIndependentlyOfLegacyDisplay() throws Exception {
        String am = src(AM);
        int guide = am.indexOf("private void sendGuide(Session s, boolean reminder) {");
        String g = am.substring(guide, am.indexOf("private void sendChatReminder(", guide));
        assertTrue(g.contains("if (forcedChatChannels(s)) {"), "forced-CHAT guide path");
        assertTrue(g.indexOf("if (forcedChatChannels(s)) {") < g.indexOf("// ---- AUTO/GUI legacy behaviour"), "forced branch before legacy");
        String fb = g.substring(g.indexOf("if (forcedChatChannels(s)) {"), g.indexOf("// ---- AUTO/GUI legacy behaviour"));
        assertTrue(fb.contains("boolean showTitle = config.ui.chatLogin.showTitle;"));
        assertTrue(fb.contains("boolean showChat = config.ui.chatLogin.showChat;"));
        assertTrue(fb.contains("\"guiButton\", \"\""), "forced CHAT built-in guide has an empty {guiButton} (no [Window login] button)");
        assertTrue(fb.contains("config.ui.chatLogin.chatText"), "custom chatText replaces the guide");
        assertTrue(fb.contains("LoginModePolicy.chatReminderActive(config.ui.loginMode, showTitle, showChat, reminderInterval)"));
        assertTrue(fb.contains("startPersistentTitle(s, now);") && fb.contains("clearTitle(s);"), "title uses showTitle regardless of interval");
        String legacy = g.substring(g.indexOf("// ---- AUTO/GUI legacy behaviour"));
        assertTrue(legacy.contains("ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval)"),
                "legacy AUTO/GUI reminder logic untouched");
        // tick forced block
        int tick = am.indexOf("if (forcedChatChannels(s)) {", am.indexOf("private void tickSession("));
        String tickBlock = am.substring(tick, am.indexOf("if (!s.chatGuided || s.incompatible) {", tick));
        assertTrue(tickBlock.contains("s.titleForm != s.form"), "G4: title restarted on form change");
        assertTrue(tickBlock.contains("if (showChat && forcedInterval > 0 && now >= s.nextReminderAt"), "forced tick chat schedule");
        assertFalse(tickBlock.contains("persistentTitleEnabled"), "forced tick must not consult chatReminderDisplay for title");
        // custom title
        int sp = am.indexOf("private void startPersistentTitle(Session s, long now) {");
        String st = am.substring(sp, am.indexOf("private void refreshActionbar(", sp));
        assertTrue(st.contains("bridge.reminderCustomTitle(s.key, legacy, reminderSubtitle(s, loc, register));"), "custom titleText uses custom title bridge (no [ ] / gradient)");
        assertTrue(st.contains("LoginModePolicy.titleText(custom, s.username)"), "titleText only replaces {player}");
        int reminder = am.indexOf("private void sendChatReminder(Session s) {");
        String rem = am.substring(reminder, am.indexOf("private String reminderSubtitle(", reminder));
        assertTrue(rem.contains("i18n.text(loc, key, \"prefix\", i18n.text(loc, \"unilogin.chat.prefix\")"), "legacy reminder body intact");
    }

    @Test
    void reloadAppliesChannelsImmediatelyAndKeepsLegacyWhenNotForcedChat() throws Exception {
        String am = src(AM);
        int ar = am.indexOf("private void adminReload(");
        assertTrue(am.indexOf("onLoginModeConfigChanged(); // LOGIN_MODE", ar) > 0, "reload hook called");
        int m = am.indexOf("private void onLoginModeConfigChanged() {");
        String body = am.substring(m, am.indexOf("private void adminReload(", m));
        assertTrue(body.contains("if (forcedChat) {"), "forced-CHAT reload branch");
        assertTrue(body.contains("startPersistentTitle(s, now);") && body.contains("clearTitle(s);"), "showTitle on -> restart title, off -> clear");
        assertTrue(body.contains("s.nextReminderAt = (showChat && interval > 0) ? now + interval * 1000L : Long.MAX_VALUE;"), "chat schedule reconfigured");
        assertTrue(body.contains("boolean legacyTitleMode = ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval);"), "AUTO legacy reload unchanged");
        assertTrue(body.contains("s.mode != Protocol.UI_MODE_CHAT"), "loginMode reload never forces/switches the current session mode");
    }

    @Test
    void protocolMismatchKeepsLegacyWhileGraceFallbackUsesForcedChannelsWhenChatForced() throws Exception {
        String am = src(AM);
        String policy = src("src/main/java/io/github/codfish789/unilogin/core/client/LoginModePolicy.java");
        assertTrue(policy.contains("return CHAT.equals(loginMode) && sessionMode == Protocol.UI_MODE_CHAT && !incompatible;"));
        // forced channels helper requires unauthenticated + is used by guide/tick; incompatible sessions do not match
        int h = am.indexOf("private boolean forcedChatChannels(Session s) {");
        String helper = am.substring(h, am.indexOf("private String customChatRendered(", h));
        assertTrue(helper.contains("LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible)"));
        assertTrue(am.contains("if (!s.hello && !s.incompatible && !s.chatGuided && now >= s.graceDeadline) {"), "grace fallback preserved");
        assertTrue(am.contains("sendGuide(s, false);"), "grace fallback enters the shared guide (forced channels only when forced CHAT)");
        int gd = am.indexOf("private void sendGuide(Session s, boolean reminder) {");
        String g = am.substring(gd, gd + 900);
        assertTrue(g.contains("if (s.incompatible || s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {"), "incompatible sessions skip the forced guide");
    }

    @Test
    void forcedChatWithoutChatSuppressesChallengeWelcomeAnnouncement() throws Exception {
        String am = src(AM).replace("\r\n", "\n");
        // LOGIN_MODE §3: Challenge.welcome follows language.serverAnnouncement only while the chat
        // channel is on; forced CHAT + showChat=false + compatible => empty; AUTO/GUI and
        // incompatible (legacy) sessions keep plainAnnouncementProjection.
        assertTrue(am.contains("String welcome = LoginModePolicy.isForcedChat(config.ui.loginMode) && !config.ui.chatLogin.showChat\n"
                        + "                && !s.incompatible ? \"\" : plainAnnouncementProjection(config.language.serverAnnouncement, s.username);"),
                "forced CHAT + showChat=false empties Challenge.welcome; AUTO/GUI/incompatible keep legacy");
        assertFalse(am.contains("String welcome = plainAnnouncementProjection(config.language.serverAnnouncement, s.username);"),
                "unconditional welcome projection must be gone");
        // Truth table of the same condition (isForcedChat && !showChat && !incompatible).
        assertTrue(welcomeEmpty("CHAT", false, false), "forced CHAT + showChat=false => welcome empty");
        assertFalse(welcomeEmpty("CHAT", true, false), "forced CHAT + showChat=true => announcement kept");
        assertFalse(welcomeEmpty("AUTO", false, false), "AUTO keeps legacy announcement");
        assertFalse(welcomeEmpty("GUI", false, false), "forced GUI keeps legacy announcement");
        assertFalse(welcomeEmpty("CHAT", false, true), "incompatible session keeps legacy announcement");
    }

    /** Mirrors AuthManager's Challenge.welcome suppression condition. */
    private static boolean welcomeEmpty(String loginMode, boolean showChat, boolean incompatible) {
        return LoginModePolicy.isForcedChat(loginMode) && !showChat && !incompatible;
    }

    @Test
    void forcedChatAnnouncementChatLineIsSentOnceBeforeFirstGuide() throws Exception {
        String am = src(AM).replace("\r\n", "\n");
        assertTrue(am.contains("public boolean chatAnnouncementSent;"), "session flag chatAnnouncementSent present");
        int h = am.indexOf("private void sendForcedChatAnnouncement(Session s) {");
        assertTrue(h > 0, "sendForcedChatAnnouncement helper present");
        String helper = am.substring(h, am.indexOf("private void sendGuide(Session s, boolean reminder) {", h));
        assertTrue(helper.contains("if (s.chatAnnouncementSent) {\n            return;\n        }"),
                "announcement is guarded to once per connection");
        assertTrue(helper.contains("s.chatAnnouncementSent = true;"), "flag set on the first attempt");
        assertTrue(helper.contains("String announcement = config.language.serverAnnouncement;"),
                "uses language.serverAnnouncement");
        assertTrue(helper.contains(".replace(\"{player}\", s.username == null ? \"\" : s.username)"),
                "{player} replaced with the player name");
        assertTrue(helper.contains(".replace(\"{prefix}\", \"\");"), "{prefix} emptied");
        assertTrue(helper.contains("bridge.chat(s.key, withChatPrefix(s, rendered));"),
                "standard [UniLogin] prefix applied without duplication");
        int g = am.indexOf("private void sendGuide(Session s, boolean reminder) {");
        int forced = am.indexOf("if (forcedChatChannels(s)) {", g);
        int legacy = am.indexOf("// ---- AUTO/GUI legacy behaviour", forced);
        assertTrue(forced > g && legacy > forced, "forced-CHAT branch delimited");
        String block = am.substring(forced, legacy);
        int first = block.indexOf("if (!s.chatGuided) {");
        int showChat = block.indexOf("if (showChat) {", first);
        int call = block.indexOf("sendForcedChatAnnouncement(s);", showChat);
        int custom = block.indexOf("String custom = config.ui.chatLogin.chatText;", showChat);
        int guide = block.indexOf("ClientViewPolicy.chatGuideKey(", showChat);
        int nextReminder = block.indexOf("s.nextReminderAt = (showChat && reminderInterval > 0)", first);
        assertTrue(first > 0 && showChat > first && call > showChat, "announcement inside the showChat first-guide branch");
        assertTrue(call < custom && custom < guide, "announcement sent before custom chatText and built-in guide");
        assertTrue(nextReminder > call, "announcement belongs to the first-guide block only");
        int legacyGuide = am.indexOf("// ---- AUTO/GUI legacy behaviour", forced);
        String legacyBlock = am.substring(legacyGuide, am.indexOf("private void sendChatReminder(", legacyGuide));
        assertFalse(legacyBlock.contains("sendForcedChatAnnouncement"), "AUTO/GUI/incompatible legacy guide untouched");
        int relock = am.indexOf("if (forcedChatChannels(s) && reason != LogoutReason.COMMAND_LOGOUT) {");
        String relockBlock = am.substring(relock, am.indexOf("} else if (forcedChatChannels(s)) {", relock));
        assertFalse(relockBlock.contains("sendForcedChatAnnouncement"), "relock re-guides without an announcement call");
    }

    @Test
    void allTenLocalesHaveTheNewGuiDisabledKeyWithOnlyPrefixPlaceholder() throws Exception {
        String[] locales = {"en_us", "zh_cn", "zh_tw", "ja_jp", "ko_kr", "ru_ru", "de_de", "fr_fr", "es_es", "pt_br"};
        for (String loc : locales) {
            String json = src("src/main/resources/assets/unilogin/i18n/" + loc + ".json");
            assertTrue(json.contains("\"unilogin.cmd.gui.disabled\""), loc + " missing unilogin.cmd.gui.disabled");
            int k = json.indexOf("\"unilogin.cmd.gui.disabled\"");
            String line = json.substring(k, json.indexOf('\n', k));
            Set<String> ph = new LinkedHashSet<>();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{([a-zA-Z0-9_]+)\\}").matcher(line);
            while (m.find()) {
                ph.add(m.group(1));
            }
            assertEquals(new LinkedHashSet<String>(java.util.Arrays.asList("prefix")), ph, loc + " placeholder set must be only {prefix}");
            assertTrue(line.contains("&a/login"), loc + " mentions /login");
        }
    }
}
