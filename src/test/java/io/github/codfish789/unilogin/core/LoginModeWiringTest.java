package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LOGIN_MODE_SPEC §6.3 source pins for the NeoForge server (UniLoginServer is not unit-testable without
 * Minecraft): forced HELLO / duplicate HELLO / ModeSwitch / /login gui / reauth / forced-CHAT channels /
 * reload, plus the new i18n key in all 10 locales.
 */
class LoginModeWiringTest {
    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Path.of(rel)), StandardCharsets.UTF_8);
    }

    private static final String US = "src/main/java/io/github/codfish789/unilogin/neoforge/UniLoginServer.java";
    private static final String CMDS = "src/main/java/io/github/codfish789/unilogin/neoforge/NeoForgeCommands.java";

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    @Test
    void challengeDefaultUiModeAndHelloSelectionUsePolicy() throws Exception {
        String us = src(US);
        assertTrue(us.contains("return LoginModePolicy.challengeDefaultUiMode(config.ui.loginMode, config.ui.defaultUiMode);"),
                "Challenge.defaultUiMode forced value");
        assertTrue(us.contains("int effective = LoginModePolicy.effectiveMode(config.ui.loginMode, config.ui.defaultUiMode, pref);"));
        assertTrue(us.contains("int reason = LoginModePolicy.modeReason(config.ui.loginMode, pref);"));
        int dup = us.indexOf("if (s.hello) {", us.indexOf("private void handleClientHello("));
        assertTrue(dup > 0, "duplicate ClientHello branch present");
        String dupBlock = us.substring(dup, us.indexOf("s.hello = true;", dup));
        assertTrue(dupBlock.contains("LoginModePolicy.duplicateHelloMode(config.ui.loginMode, s.mode, config.ui.defaultUiMode)"),
                "G1: duplicate ClientHello returns the forced mode");
        assertTrue(dupBlock.contains("LoginModePolicy.duplicateHelloReason(config.ui.loginMode)"),
                "G1: duplicate ClientHello returns SERVER_DEFAULT in forced modes");
    }

    @Test
    void modeSwitchForcedBranchesDoNotUseLegacyChatOrCooldown() throws Exception {
        String us = src(US);
        assertTrue(us.contains("LoginModePolicy.SwitchAction action = LoginModePolicy.modeSwitch(config.ui.loginMode, ms.requestedMode());"));
        int ms = us.indexOf("private void handleModeSwitch(");
        String body = us.substring(ms, us.indexOf("// ------------------------------------------------------------------ AuthSubmit", ms));
        int gui = body.indexOf("FORCE_GUI_REOPEN");
        int chat = body.indexOf("FORCE_CHAT_REJECT");
        assertTrue(gui > 0 && chat > gui, "both forced branches present before the legacy branches");
        String guiBlock = body.substring(gui, chat);
        assertTrue(guiBlock.contains("sendModeState(s, ProtocolConstants.UI_GUI, true, ProtocolConstants.MODE_REASON_SERVER_DEFAULT);"),
                "forced GUI: ModeState(GUI,true,SERVER_DEFAULT)");
        assertTrue(guiBlock.contains("ProtocolConstants.OPEN_REASON_CLIENT_REQUEST"), "forced GUI: OpenGui(CLIENT_REQUEST)");
        assertTrue(guiBlock.contains("s.mode = ProtocolConstants.UI_GUI;"), "forced GUI stays GUI");
        assertFalse(guiBlock.contains("sendChatGuide"), "forced GUI must not send a chat guide");
        assertFalse(guiBlock.contains("guiReopenCooldownMs"), "forced GUI reject does not wait for cooldown");
        String chatBlock = body.substring(chat, body.indexOf("if (ms.requestedMode() == ProtocolConstants.UI_CHAT)", chat));
        assertTrue(chatBlock.contains("sendModeState(s, ProtocolConstants.UI_CHAT, false, ProtocolConstants.MODE_REASON_SERVER_DEFAULT);"),
                "forced CHAT: ModeState(CHAT,false,SERVER_DEFAULT)");
        assertFalse(chatBlock.contains("new Messages.OpenGui("), "forced CHAT ModeSwitch(GUI) must not send OpenGui");
        assertTrue(chatBlock.contains("s.mode = ProtocolConstants.UI_CHAT;"));
    }

    @Test
    void loginGuiCommandRejectedInForcedChatViaTheNewI18nKey() throws Exception {
        String us = src(US);
        int m = us.indexOf("public void cmdLoginGui(ServerPlayer player, boolean fromLogin) {");
        assertTrue(m > 0);
        String body = us.substring(m, us.indexOf("public void cmdSubmitPassword(", m));
        int reject = body.indexOf("if (!LoginModePolicy.guiCommandAllowed(config.ui.loginMode)) {");
        int openGui = body.indexOf("new Messages.OpenGui(");
        int compatibleCheck = body.indexOf("if (!s.hello || !s.clientCompatible) {");
        assertTrue(reject > 0, "forced-CHAT reject before any GUI open");
        assertTrue(reject < openGui, "reject must precede the OpenGui call");
        assertTrue(reject < compatibleCheck, "reject applies regardless of hello/compat (command feedback)");
        assertTrue(body.contains("chat(player, \"unilogin.cmd.gui.disabled\", Map.of());"), "reject replies unilogin.cmd.gui.disabled");
        assertTrue(body.contains("unilogin.cmd.gui.unavailable"), "non-forced incompatible fallback preserved");
        String cmds = src(CMDS);
        assertTrue(cmds.contains("s.cmdLoginGui(p, true);"), "/login gui entry");
        assertTrue(cmds.contains("s.cmdLoginGui(p, false);"), "/unilogin gui entry");
    }

    @Test
    void reauthUsesForcedModeAndForcedChatLogoutOnlyRearmsChannels() throws Exception {
        String us = src(US);
        assertTrue(us.contains("s.mode = LoginModePolicy.reauthMode(config.ui.loginMode, prevMode, wasCompatible);"),
                "reauth initial mode forced for compatible sessions (AUTO keeps prevMode)");
        int relock = us.indexOf("private void relockAfterLogout(");
        String body = us.substring(relock, us.indexOf("private int determineForm(", relock));
        assertTrue(body.contains("if (forcedChatChannels(sess)) {"), "forced-CHAT logout branch");
        int forced = body.indexOf("if (forcedChatChannels(sess)) {");
        String forcedBlock = body.substring(forced, body.indexOf("} else {", forced));
        assertTrue(forcedBlock.contains("config.ui.chatLogin.showTitle") && forcedBlock.contains("config.ui.chatLogin.showChat"),
                "showTitle/showChat control the re-armed channels");
        assertTrue(forcedBlock.contains("sess.chatReminderAt ="), "forced-CHAT chat reminder schedule");
        assertFalse(forcedBlock.contains("sendChatGuide"), "G7: /logout must not send an extra first guide");
        int logoutLine = body.indexOf("sendLogoutLine(sess, player, kind);");
        assertTrue(logoutLine > 0 && logoutLine < forced, "logout line is sent regardless of showChat");
        // Forced GUI (and AUTO prevMode=GUI) compatible reauth still reopens the GUI through REAUTH.
        assertTrue(body.contains("boolean guiMode = sess.mode != ProtocolConstants.UI_CHAT;"), "reauth guiMode derives from the forced mode");
        assertTrue(body.contains("if (wasCompatible && guiMode) {"), "compatible forced-GUI reauth branch preserved");
        assertTrue(body.contains("ProtocolConstants.MODE_REASON_REAUTH") && body.contains("ProtocolConstants.OPEN_REASON_REAUTH"),
                "forced-GUI reauth uses ModeState/OpenGui REAUTH");
    }

    @Test
    void forcedChatChannelsUseShowTitleShowChatIndependentlyOfLegacyDisplay() throws Exception {
        String us = src(US);
        int guide = us.indexOf("private void sendChatGuide(AuthSession s, boolean chatModeSwitch) {");
        String g = us.substring(guide, us.indexOf("private void sendLogoutLine(", guide));
        assertTrue(g.contains("if (forcedChatChannels(s)) {"), "forced-CHAT guide path");
        assertTrue(g.contains("boolean showChat = config.ui.chatLogin.showChat;"), "chatOn = showChat");
        assertTrue(g.contains("boolean showTitle = config.ui.chatLogin.showTitle;"), "titleOn = showTitle");
        assertTrue(g.contains("LoginModePolicy.chatReminderActive(config.ui.loginMode, showTitle, showChat, reminderInterval)"));
        assertTrue(g.contains("s.chatReminderAt = (showChat && reminderInterval > 0) ? now + reminderInterval * 1000L : Long.MAX_VALUE;"),
                "chat reminder schedule only when showChat && interval>0");
        assertTrue(g.contains("if (showTitle) {") && g.contains("sendPersistentTitleStart(s, p);"),
                "title uses sendPersistentTitleStart regardless of interval/display");
        String legacyPart = g.substring(g.indexOf("// ---- AUTO/GUI legacy behaviour"));
        assertTrue(legacyPart.contains("ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, reminderInterval)"),
                "legacy AUTO/GUI reminder logic untouched");
        int tick = us.indexOf("if (forcedChatChannels(s)) {", us.indexOf("public void onTick("));
        int tickEnd = us.indexOf("if (showChat && reminderInterval > 0 && now >= s.chatReminderAt) {", tick);
        assertTrue(tickEnd > tick, "forced tick chat schedule");
        String tickBlock = us.substring(tick, us.indexOf("} else {", tickEnd)); // forced branch only (legacy else follows)
        assertTrue(tickBlock.contains("if (showChat && reminderInterval > 0 && now >= s.chatReminderAt) {"), "forced tick chat schedule");
        assertTrue(tickBlock.contains("if (showTitle) {"), "forced tick title independent of interval");
        assertFalse(tickBlock.contains("persistentTitleEnabled"), "forced tick must not consult chatReminderDisplay/interval for title");
        int rem = us.indexOf("private void sendChatReminder(");
        String r = us.substring(rem, us.indexOf("private void onReminderConfigChanged", rem));
        assertTrue(r.contains("if (!config.ui.chatLogin.showChat) {"), "showChat=false sends no chat reminder");
        assertTrue(r.contains("String custom = config.ui.chatLogin.chatText;"), "custom chatText replaces guide/reminder");
        int tt = us.indexOf("private Component reminderTitleComponent(");
        String t = us.substring(tt, us.indexOf("private Component reminderSubtitleComponent(", tt));
        assertTrue(t.contains("String custom = config.ui.chatLogin.titleText;"), "custom titleText replaces the main title");
        assertTrue(t.contains("LoginModePolicy.titleText(custom, s.username)"), "titleText only replaces {player}, no [ ] wrapping");
    }

    @Test
    void forcedChatGuideHidesGuiButtonAndAnnouncementFollowsShowChat() throws Exception {
        String us = src(US);
        int guide = us.indexOf("private void sendChatGuide(AuthSession s, boolean chatModeSwitch) {");
        String g = us.substring(guide, us.indexOf("private void sendLogoutLine(", guide));
        String forcedBlock = g.substring(g.indexOf("if (forcedChatChannels(s)) {"), g.indexOf("// ---- AUTO/GUI legacy behaviour"));
        String legacyPart = g.substring(g.indexOf("// ---- AUTO/GUI legacy behaviour"));
        assertTrue(forcedBlock.contains("args.put(\"guiButton\", \"\");"),
                "forced CHAT built-in guide must not show the [Window login] button");
        assertFalse(forcedBlock.contains("guiButtonFor(s)"), "forced CHAT never fills the GUI button");
        assertTrue(legacyPart.contains("args.put(\"guiButton\", guiButtonFor(s));"), "AUTO/GUI legacy keeps the GUI button");
        int showChat = forcedBlock.indexOf("if (showChat) {");
        int ann = forcedBlock.indexOf("i18n.announcement()");
        int guideLine = forcedBlock.indexOf("chat(p, key, args);");
        assertTrue(showChat > 0 && ann > showChat, "serverAnnouncement is sent only inside showChat");
        assertTrue(ann > 0 && guideLine > ann, "announcement precedes the first chat guide");
        assertTrue(forcedBlock.contains("return;"), "forced branch ends before the legacy code");
    }

    @Test
    void reloadAppliesChannelsImmediatelyAndKeepsLegacyWhenNotForcedChat() throws Exception {
        String us = src(US);
        int m = us.indexOf("private void onReminderConfigChanged() {");
        String body = us.substring(m, us.indexOf("// ------------------------------------------------------------------ inbound frames", m));
        assertTrue(body.contains("if (forcedChatChannels(s)) {"), "forced-CHAT reload branch");
        int forced = body.indexOf("if (forcedChatChannels(s)) {");
        String fb = body.substring(forced, body.indexOf("// AUTO/GUI legacy behaviour", forced));
        assertTrue(fb.contains("sendPersistentTitleStart(s, p);") && fb.contains("clearTitle(s, p);"), "showTitle on -> restart title, off -> clear");
        assertTrue(fb.contains("s.chatReminderAt = (showChat && interval > 0) ? now + interval * 1000L : Long.MAX_VALUE;"), "chat schedule reconfigured");
        assertTrue(body.contains("boolean titleMode = ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval);"),
                "AUTO legacy titleMode decision unchanged");
        String lg = body.substring(body.indexOf("// AUTO/GUI legacy behaviour"));
        assertTrue(lg.contains("else if (titleMode) {") && lg.contains("s.reminderActive = true;"),
                "AUTO legacy reload branch unchanged");
        int reload = us.indexOf("public UniLoginConfig.LoadResult doReload() {");
        String doReload = us.substring(reload, us.indexOf("// ------------------------------------------------------------------ API backend", reload));
        assertTrue(doReload.contains("onReminderConfigChanged();"), "reload hook present in doReload");
    }

    @Test
    void protocolMismatchKeepsLegacyAndGraceFallbackUsesForcedChannelsWhenChatForced() throws Exception {
        String us = src(US);
        int mismatch = us.indexOf("private void onProtocolMismatch(");
        String mm = us.substring(mismatch, us.indexOf("private void violation(", mismatch));
        assertTrue(mm.indexOf("s.incompatible = true;") < mm.indexOf("sendChatGuide(s, false);"),
                "incompatible is set before the guide -> forced channels are skipped (legacy fallback)");
        String policy = src("src/main/java/io/github/codfish789/unilogin/core/client/LoginModePolicy.java");
        assertTrue(policy.contains("return CHAT.equals(loginMode) && sessionMode == ProtocolConstants.UI_CHAT && !incompatible;"));
        int tick = us.indexOf("s.graceDegraded = true;", us.indexOf("public void onTick("));
        String grace = us.substring(tick, tick + 400);
        assertTrue(grace.contains("s.mode = ProtocolConstants.UI_CHAT;"), "grace fallback switches mode to CHAT");
        assertTrue(grace.contains("sendChatGuide(s, false);"), "grace fallback enters the shared guide (forced channels only when forced CHAT)");
    }

    @Test
    void forcedChatModeNeverSendsOpenGuiOnAnyPath() throws Exception {
        String us = src(US);
        // Forced CHAT: handleClientHello only opens the GUI inside the effective==GUI branch (policy never returns GUI).
        int hello = us.indexOf("private void handleClientHello(");
        String helloBody = us.substring(hello, us.indexOf("private void handleModeSwitch(", hello));
        int guiBranch = helloBody.indexOf("if (effective == ProtocolConstants.UI_GUI) {");
        int open = helloBody.indexOf("new Messages.OpenGui(");
        assertTrue(guiBranch > 0 && open > guiBranch, "hello OpenGui stays inside the effective==GUI branch");
        // Registration success/failure rotation reopen only when s.mode==GUI (forced CHAT never sets it).
        assertEquals(2, count(us, "if (s.hello && s.mode == ProtocolConstants.UI_GUI"), "GUI reopen after auth/register retry gated by s.mode==GUI");
        // Reauth opens the GUI only for a compatible session whose forced/prev mode is GUI.
        int relock = us.indexOf("private void relockAfterLogout(");
        String relockBody = us.substring(relock, us.indexOf("private int determineForm(", relock));
        assertTrue(relockBody.contains("boolean guiMode = sess.mode != ProtocolConstants.UI_CHAT;")
                && relockBody.contains("if (wasCompatible && guiMode) {"), "reauth OpenGui gated by forced mode");
        // Every OpenGui sender in the file is accounted for: helper + hello + ModeSwitch x2 + /login gui.
        assertEquals(5, count(us, "new Messages.OpenGui("), "unexpected new OpenGui site in UniLoginServer");
        assertEquals(3, count(us, "sendOpenGui(") - 1, "sendOpenGui call sites: register success, register failure retry, reauth");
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
            assertEquals(Set.of("prefix"), ph, loc + " placeholder set must be only {prefix}");
            assertTrue(line.contains("&a/login"), loc + " mentions /login");
        }
    }

    @Test
    void forcedChatWithoutChatSuppressesChallengeWelcomeAnnouncement() throws Exception {
        String us = src(US).replace("\r\n", "\n");
        // LOGIN_MODE §3: serverAnnouncement / Challenge.welcome only follows the first chat guide
        // (chatOn); forced CHAT + showChat=false + compatible => empty; AUTO/GUI/incompatible keep legacy.
        int c = us.indexOf("Messages.Challenge ch = new Messages.Challenge(");
        assertTrue(c > 0, "sendChallenge builds Messages.Challenge");
        String call = us.substring(c, us.indexOf("send(s, ch);", c));
        assertTrue(call.contains("LoginModePolicy.isForcedChat(config.ui.loginMode) && !config.ui.chatLogin.showChat\n"
                        + "                        && !s.incompatible ? \"\" : i18n.welcomeFor(locale, s.username));"),
                "forced CHAT + showChat=false empties Challenge.welcome; AUTO/GUI/incompatible keep legacy");
        assertFalse(call.contains("i18n.titleFor(locale), i18n.welcomeFor(locale, s.username));"),
                "unconditional welcome projection must be gone");
        assertTrue(us.contains("import io.github.codfish789.unilogin.core.client.LoginModePolicy;"),
                "LoginModePolicy import present");
        // Truth table of the same condition (isForcedChat && !showChat && !incompatible).
        assertTrue(welcomeEmpty("CHAT", false, false), "forced CHAT + showChat=false => welcome empty");
        assertFalse(welcomeEmpty("CHAT", true, false), "forced CHAT + showChat=true => announcement kept");
        assertFalse(welcomeEmpty("AUTO", false, false), "AUTO keeps legacy announcement");
        assertFalse(welcomeEmpty("GUI", false, false), "forced GUI keeps legacy announcement");
        assertFalse(welcomeEmpty("CHAT", false, true), "incompatible session keeps legacy announcement");
    }

    /** Mirrors UniLoginServer.sendChallenge's Challenge.welcome suppression condition. */
    private static boolean welcomeEmpty(String loginMode, boolean showChat, boolean incompatible) {
        return LoginModePolicy.isForcedChat(loginMode) && !showChat && !incompatible;
    }
}
