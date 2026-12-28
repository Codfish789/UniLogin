package io.github.codfish789.unilogin.server;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Source-pin coverage for the server-enforced login-mode branches and forced-CHAT title/chat
 * channels of the 1.8.9-1.11.2 reminder architecture (sendTitleHint/scheduleReminders).
 * Pure decision logic is covered by LoginModePolicyTest.
 */
public class LoginModeRuntimeTest {

    private static final String RUNTIME =
            "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java";

    private static String runtimeSource() throws Exception {
        return new String(Files.readAllBytes(Paths.get(RUNTIME)), StandardCharsets.UTF_8);
    }

    private static String block(String src, String startSig, String nextSig) {
        int a = src.indexOf(startSig);
        assertTrue("missing marker " + startSig, a >= 0);
        int b = src.indexOf(nextSig, a + startSig.length());
        assertTrue("missing next marker " + nextSig, b > a);
        return src.substring(a, b);
    }

    private static void has(String haystack, String needle, String label) {
        assertTrue(label + " :: missing " + needle, haystack.contains(needle));
    }

    @Test
    public void sourcePinsHelloModeSwitchCommandsAndReauth() throws Exception {
        String src = runtimeSource();
        String hello = block(src, "private void handleClientHello(", "private void handleModeSwitch(");
        has(hello, "LoginModePolicy.duplicateHelloMode", "duplicate hello mode");
        has(hello, "LoginModePolicy.duplicateHelloReason", "duplicate hello reason");
        has(hello, "LoginModePolicy.selectHelloMode", "hello initial mode");
        has(hello, "LoginModePolicy.helloModeReason", "hello initial reason");
        has(hello, "sendForcedChatGuide(s, cfg)", "forced CHAT hello guide");
        has(hello, "scheduleReminders(s, now)", "hello channel scheduling");
        has(hello, "sendGuide(s, null, \"unilogin.chat.guide.chatMode\")", "AUTO legacy hello guide");
        has(hello, "Frames.REASON_INITIAL", "initial OpenGui reason");

        String ms = block(src, "private void handleModeSwitch(", "private void handleAuthSubmit(");
        has(ms, "LoginModePolicy.isForcedGui(cfg.ui.loginMode)", "forced GUI branch");
        has(ms, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT branch");
        has(ms, "Frames.REASON_SERVER_DEFAULT", "forced ModeState reason");
        has(ms, "Frames.REASON_CLIENT_REQUEST", "forced GUI reopen reason");
        int guiReject = ms.indexOf("if (LoginModePolicy.isForcedGui(cfg.ui.loginMode))");
        int guiRejectEnd = ms.indexOf("s.uiMode = AuthSession.MODE_CHAT;", guiReject);
        assertTrue(guiReject >= 0 && guiRejectEnd > guiReject);
        String guiRejectBlock = ms.substring(guiReject, guiRejectEnd);
        has(guiRejectBlock, "Frames.REASON_SERVER_DEFAULT", "GUI reject SERVER_DEFAULT");
        has(guiRejectBlock, "Frames.REASON_CLIENT_REQUEST", "GUI reject CLIENT_REQUEST");
        has(guiRejectBlock, "new Frames.OpenGui", "GUI reject reopens GUI");
        assertFalse("GUI reject must not send a chat guide", guiRejectBlock.contains("sendGuide"));
        assertFalse("GUI reject must not switch to CHAT mode", guiRejectBlock.contains("s.uiMode = AuthSession.MODE_CHAT"));
        int chatReject = ms.indexOf("// CHAT is server-enforced");
        assertTrue("forced CHAT rejection marker", chatReject >= 0);
        int chatRejectEnd = ms.indexOf("clearTitle(s);", chatReject);
        assertTrue(chatRejectEnd > chatReject);
        String chatRejectBlock = ms.substring(chatReject, chatRejectEnd);
        has(chatRejectBlock, "new Frames.ModeState(Frames.UI_CHAT, false", "CHAT reject ModeState");
        has(chatRejectBlock, "Frames.REASON_SERVER_DEFAULT", "CHAT reject SERVER_DEFAULT");
        assertFalse("CHAT reject must not send OpenGui", chatRejectBlock.contains("new Frames.OpenGui"));
        has(chatRejectBlock, "cfg.ui.chatLogin.showChat", "CHAT reject guide showChat guard");
        has(chatRejectBlock, "sendForcedChatGuide", "CHAT reject guide");

        String cmdGui = block(src, "private void cmdGui(", "private void adminRegister(");
        int disabled = cmdGui.indexOf("unilogin.cmd.gui.disabled");
        int unavailable = cmdGui.indexOf("unilogin.cmd.gui.unavailable");
        has(cmdGui, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "cmdGui forced CHAT guard");
        assertTrue("forced CHAT disabled reply before GUI/unavailable", disabled > 0 && unavailable > disabled);
        assertTrue("/login gui routes through cmdGui", src.contains("cmdGui(cs, s, true)"));
        assertTrue("/unilogin gui routes through cmdGui", src.contains("cmdGui(cs, s, false)"));
        String cmdLogin = block(src, "private void cmdLogin(", "private void applyCommandLoginOutcome(");
        assertFalse("plain /login must not be rejected", cmdLogin.contains("unilogin.cmd.gui.disabled"));
        String ul = block(src, "private void cmdUnilogin(", "private void cmdGui(");
        assertFalse("plain /unilogin must not be rejected", ul.contains("unilogin.cmd.gui.disabled"));

        String logout = block(src, "private void doLogout(", "private void cmdChangePasswordSelf(");
        has(logout, "LoginModePolicy.isForcedGui(cfg.ui.loginMode)", "reauth forced GUI decision");
        has(logout, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "reauth forced CHAT decision");
        has(logout, "boolean liveForcedGui = LoginModePolicy.isForcedGui(live.ui.loginMode);", "reauth live GUI");
        has(logout, "boolean liveForcedChat = LoginModePolicy.isForcedChat(live.ui.loginMode);", "reauth live CHAT");
        has(logout, "if (liveForcedChat && reason != LogoutReason.COMMAND_LOGOUT)", "only non-/logout relock sends guide");
        int nonLogoutGuide = logout.indexOf("if (liveForcedChat && reason != LogoutReason.COMMAND_LOGOUT)");
        int nonLogoutGuideEnd = logout.indexOf("scheduleReminders(ss, n);", nonLogoutGuide);
        assertTrue(nonLogoutGuide >= 0 && nonLogoutGuideEnd > nonLogoutGuide);
        has(logout.substring(nonLogoutGuide, nonLogoutGuideEnd), "sendForcedChatGuide", "non-/logout relock guide");
        has(logout, "scheduleReminders(ss, n);", "reauth reattaches title/chat reminders");
        has(logout, "reauthGui", "logout line suppression follows effective reauth mode");
        has(logout, "unilogin.chat.logout.success", "logout line remains command feedback");

        String challenge = block(src, "private void sendChallenge(", "private void rotateAndSendChallenge(");
        has(challenge, "LoginModePolicy.challengeDefaultUiMode", "Challenge.defaultUiMode forced");
        has(challenge, "!LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT suppresses Challenge.welcome");
    }

    @Test
    public void sourcePinsForcedChatChannelsTitleChatReloadAndTick() throws Exception {
        String src = runtimeSource();
        String guide = block(src, "private void sendForcedChatGuide(", "private void sendGuide(");
        has(guide, "if (!cfg.ui.chatLogin.showChat)", "showChat guard (also suppresses announcement)");
        has(guide, "s.chatAnnouncementSent", "announcement only once");
        has(guide, "cfg.language.serverAnnouncement", "serverAnnouncement with first guide");
        has(guide, "LoginModePolicy.renderTitleText(ann, s.name)", "announcement {player}");
        has(guide, "cfg.ui.chatLogin.chatText", "custom chatText");
        has(guide, "LoginModePolicy.renderChatText", "chatText placeholders");
        has(guide, "sendLiteralChat(s, rendered)", "custom chat line");
        has(guide, "ph.put(\"guiButton\", \"\")", "forced CHAT blanks built-in guide guiButton");
        has(guide, "Map<String, String> ph = prefixPh(s);", "built-in guide prefix placeholders");
        has(guide, "sendChat(s, key, ph)", "built-in guide path without GUI button");
        assertFalse("forced guide must not use prefixPlusButton", guide.contains("prefixPlusButton"));

        String literal = block(src, "private void sendLiteralChat(", "private void sendForcedChatGuide(");
        has(literal, "i18n.renderLiteralChat", "literal chat rendering keeps unknown braces + standard prefix");
        has(literal, "runOwnChatOnEventLoop", "literal chat bypasses locked outbound filter");
        String reminder = block(src, "private void sendForcedChatReminder(", "private void sendLiteralChat(");
        has(reminder, "if (!cfg.ui.chatLogin.showChat)", "forced reminder showChat guard");
        has(reminder, "LoginModePolicy.renderChatText", "custom chat reminder placeholders");
        has(reminder, "sendLiteralChat", "custom chat reminder send");
        has(reminder, "unilogin.chat.guide.reminderRegister", "built-in reminder fallback");

        String sched = block(src, "private void scheduleReminders(", "styledReminderText(");
        int forcedSched = sched.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacySched = sched.indexOf("s.reminderNextAt = now + Math.max(1,");
        assertTrue("forced schedule branch before legacy", forcedSched >= 0 && legacySched > forcedSched);
        has(sched, "LoginModePolicy.chatTitleOn", "forced titleOn independent of display/interval");
        has(sched, "s.chatLoginNextAt", "separate forced chat timer");
        has(sched, "sendTitleHint(s)", "forced title start");
        has(sched, "clearTitle(s)", "showTitle=false clears title");
        has(sched.substring(forcedSched, legacySched), "reminderActive", "forced reminderActive");
        assertFalse("forced schedule ignores display/interval title gating",
                sched.substring(forcedSched, legacySched).contains("persistentTitleEnabled"));
        String tce = block(src, "private boolean titleChannelsEnabled(", "private void scheduleReminders(");
        has(tce, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "titleChannelsEnabled forced check");
        has(tce, "cfg.ui.chatLogin.showTitle", "titleChannelsEnabled uses showTitle");
        has(tce, "persistentTitleEnabled(cfg)", "titleChannelsEnabled legacy fallback");

        String tick = block(src, "// 4. chat reminder", "// 5. protection");
        int forcedTick = tick.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacyTick = tick.indexOf("else if (persistentTitleEnabled(cfg))");
        assertTrue("forced tick branch before legacy", forcedTick >= 0 && legacyTick > forcedTick);
        String ft = tick.substring(forcedTick, legacyTick);
        has(ft, "LoginModePolicy.chatTitleOn", "forced tick titleOn");
        has(ft, "LoginModePolicy.chatReminderActive", "forced reminderActive");
        has(ft, "sendTitleHint(s)", "forced tick self-heals title");
        has(ft, "refreshReminderActionbar(s)", "forced tick per-second actionbar");
        has(ft, "s.chatLoginNextAt", "forced tick independent chat timer");
        has(ft, "sendReminder(s, now)", "forced tick chat reminder");
        has(ft, "chatOn && interval > 0", "chat channel gated by showChat+interval");
        assertFalse("forced tick must not consult chatReminderDisplay", ft.contains("chatReminderDisplay"));

        String titleComp = block(src, "reminderTitleComponent(AuthSession s)", "reminderSubtitleComponent(AuthSession s)");
        has(titleComp, "LoginModePolicy.renderTitleText", "titleText {player}");
        has(titleComp, "i18n.renderLiteral", "titleText & codes rendered literally");
        has(titleComp, "&6&l", "existing gold+bold default when custom title has no colour codes");
        has(titleComp, "[ \" + word + \" ]", "empty titleText keeps built-in [ Login ]/[ Register ]");

        String titleHint = block(src, "private void sendTitleHint(", "private void refreshReminderActionbar(");
        has(titleHint, "titleChannelsEnabled(s, cfg)", "sendTitleHint forced title switch");
        assertFalse("sendTitleHint must not gate forced CHAT on interval/display", titleHint.contains("persistentTitleEnabled(cfg)"));
        String actionbar = block(src, "private void sendActionbar(", "private void resendReminderTrio(");
        has(actionbar, "titleChannelsEnabled(s, config())", "sendActionbar forced title switch");
        String locale = block(src, "public void onClientLocale(", "static boolean localeRefreshApplies(");
        has(locale, "titleChannelsEnabled(target, cfg)", "locale refresh forced title switch");

        String reload = block(src, "private void refreshReminderHudOnReload()", "private static final class PendingPurge");
        has(reload, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "reload forced branch");
        has(reload, "s.reminderActive = false", "non-CHAT reload resets reminderActive");
        has(reload, "LoginModePolicy.chatReminderActive", "reload recomputes reminderActive");
        has(reload, "s.chatLoginNextAt", "reload resets chat timer");
        has(reload, "clearTitle(s)", "reload clears old title before restart");
        has(reload, "sendTitleHint(s)", "reload restarts title with new titleText");
        has(reload, "s.reminderNextAt = 0L", "showTitle=false clears old title timer");
        has(reload, "continue;", "forced reload skips legacy display/interval logic");
    }
}
