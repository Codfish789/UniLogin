package io.github.codfish789.unilogin.server;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Source-pin coverage for 1.6.4 chat-only forced login mode: always CHAT, forced CHAT uses the
 * compact two-line title block (showTitle, titleText replaces the title segment) and the
 * single-line chat guide/reminder (showChat, chatText); report/relock/reload paths included.
 */
public class LoginModeRuntimeTest {

    private static final String RUNTIME =
            "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java";
    private static final String COMPACT =
            "src/main/java/io/github/codfish789/unilogin/server/LegacyReminder.java";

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
    public void sourcePinsChatOnlyHelloModeSwitchCommandsAndReauth() throws Exception {
        String src = runtimeSource();
        String hello = block(src, "private void handleClientHello(", "private void handleModeSwitch(");
        has(hello, "LoginModePolicy.helloModeReason", "forced/auto hello reason");
        has(hello, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT hello branch");
        has(hello, "enterForcedChat(s, cfg, now, true)", "forced CHAT hello guide+title");
        has(hello, "sendInitialGuide(s)", "AUTO/GUI legacy hello guide");
        has(hello, "scheduleNextReminder(s, now)", "AUTO/GUI legacy schedule");
        has(hello, "s.uiMode = AuthSession.MODE_CHAT;", "1.6.4 is always chat-only");
        has(hello, "first || !s.guideSent", "duplicate ClientHello does not re-send first guide");

        String ms = block(src, "private void handleModeSwitch(", "private void handleAuthSubmit(");
        has(ms, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT mode switch branch");
        has(ms, "enterForcedChat(s, cfg, now, true)", "forced CHAT switch-to-chat reattaches channels");
        has(ms, "Frames.REASON_SERVER_DEFAULT", "forced mode SERVER_DEFAULT");
        int forcedGuiReject = ms.indexOf("// Forced CHAT rejects ModeSwitch(GUI)");
        assertTrue("forced CHAT GUI rejection marker", forcedGuiReject >= 0);
        int legacyError = ms.indexOf("ResultCode.ERR_UNSUPPORTED_ACTION", forcedGuiReject);
        assertTrue("legacy GUI refusal still sends unsupported action", legacyError > forcedGuiReject);
        String rejectBlock = ms.substring(forcedGuiReject, legacyError);
        has(rejectBlock, "new Frames.ModeState(Frames.UI_CHAT, false", "CHAT reject ModeState");
        has(rejectBlock, "Frames.REASON_SERVER_DEFAULT", "CHAT reject SERVER_DEFAULT");
        has(rejectBlock, "cfg.ui.chatLogin.showChat", "CHAT reject guide showChat guard");
        has(rejectBlock, "sendForcedChatGuide", "CHAT reject guide");
        assertFalse("forced CHAT GUI rejection sends no error line", rejectBlock.contains("ResultCode.ERR_"));
        assertFalse("1.6.4 has no OpenGui send", src.contains("new Frames.OpenGui"));

        String cmdLogin = block(src, "private void cmdLogin(", "private void applyCommandLoginOutcome(");
        int guiBranch = cmdLogin.indexOf("args.length == 1 && \"gui\".equalsIgnoreCase(args[0])");
        int disabled = cmdLogin.indexOf("unilogin.cmd.gui.disabled");
        int guiBranchReturn = cmdLogin.indexOf("return;", disabled);
        assertTrue("cmdLogin has gui branch", guiBranch >= 0);
        assertTrue("cmdLogin forced-CHAT gui reply only in gui branch", disabled > guiBranch && guiBranchReturn > disabled);
        has(cmdLogin, "LoginModePolicy.isForcedChat(config().ui.loginMode)", "cmdLogin forced CHAT check");
        has(cmdLogin, "runLoginTask", "plain /login password path remains");
        assertTrue("plain /login path is not blocked by forced CHAT",
                cmdLogin.indexOf("runLoginTask") > guiBranchReturn);
        String cmdUnilogin = block(src, "private void cmdUnilogin(", "private boolean isAdmin(");
        has(cmdUnilogin, "\"gui\".equals(sub)", "cmdUnilogin gui branch");
        has(cmdUnilogin, "LoginModePolicy.isForcedChat(config().ui.loginMode)", "cmdUnilogin forced CHAT check");
        has(cmdUnilogin, "unilogin.cmd.gui.disabled", "cmdUnilogin forced CHAT reply");
        has(cmdUnilogin, "unilogin.cmd.gui.unavailable", "cmdUnilogin legacy reply");

        String after = block(src, "private void sendChallengeAfterKey(", "private void sendChallenge(");
        has(after, "s.forcedChatReauthPending", "pending reauth channels flag");
        has(after, "enterForcedChat(s, live, System.currentTimeMillis(), guide)", "post-challenge channel attach");
        String logout = block(src, "private void doLogout(", "private void cmdChangePasswordSelf(");
        has(logout, "if (!LoginModePolicy.isForcedChat(cfg.ui.loginMode))", "forced CHAT defers reauth channels");
        has(logout, "s.forcedChatReauthPending = true;", "set pending reauth");
        has(logout, "s.forcedChatReauthGuide = reason != LogoutReason.COMMAND_LOGOUT;", "/logout no extra guide; other relocks guide");
        has(logout, "unilogin.chat.logout.success", "logout line remains normal command feedback");
        has(logout, "scheduleNextReminder(s, now);", "legacy logout reminder schedule kept");
        has(logout, "s.reminderActive = false;", "forced logout resets reminderActive");

        String challenge = block(src, "private void sendChallenge(", "private void rotateAndSendChallenge(");
        has(challenge, "!LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT suppresses Challenge.welcome");
    }

    @Test
    public void sourcePinsCompactTitleChatChannelsReloadAndTick() throws Exception {
        String src = runtimeSource();
        String compact = block(src, "private void sendCompactReminder(", "private void refreshCompactReminder(");
        has(compact, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "compact title applies only in forced CHAT");
        has(compact, "cfg.ui.chatLogin.titleText", "compact title uses titleText");
        has(compact, "LoginModePolicy.renderTitleText", "titleText {player}");
        has(compact, "i18n.renderLiteral", "titleText & codes rendered");
        has(compact, "&6&l", "existing gold+bold default when custom title has no colour codes");
        has(compact, "LegacyReminder.compactLines", "compact block renderer");
        has(compact, "customTitleLegacy", "title segment override passed");
        String legacyReminder = new String(Files.readAllBytes(Paths.get(COMPACT)), StandardCharsets.UTF_8);
        has(legacyReminder, "customTitleLegacy + \"\\u00a7r  \" + subtitle", "custom title replaces only title; command subtitle stays built-in");
        has(legacyReminder, "GOLD_BOLD + \"[\" + \" \" + title + \" \" + \"]\"", "empty titleText keeps built-in [ Login ]/[ Register ]");
        has(legacyReminder, "unilogin.reminder.actionbar", "time/attempts line stays built-in/localized");

        String enter = block(src, "private void enterForcedChat(", "private void sendForcedChatGuide(");
        has(enter, "s.guideSent = true;", "guideSent set even when chat channel is off (failure refresh works)");
        has(enter, "LoginModePolicy.chatReminderActive", "reminderActive formula");
        has(enter, "s.reminderNextAt", "interval schedule");
        has(enter, "sendGuide && chatOn", "first guide only when showChat");
        has(enter, "if (titleOn)", "compact title only when showTitle");
        has(enter, "sendCompactReminder(s, now)", "compact block on entry even if interval=0");

        String guide = block(src, "private void sendForcedChatGuide(", "private void sendLiteralChat(");
        has(guide, "if (!cfg.ui.chatLogin.showChat)", "showChat guard (also suppresses announcement)");
        has(guide, "s.chatAnnouncementSent", "announcement only once");
        has(guide, "cfg.ui.chatLogin.chatText", "custom chatText");
        has(guide, "LoginModePolicy.renderChatText", "chatText placeholders");
        has(guide, "sendLiteralChat(s, rendered)", "custom chat line");
        has(guide, "ph.put(\"guiButton\", \"\")", "forced CHAT chat guide has no automatic GUI button");
        has(guide, "unilogin.chat.guide.register", "built-in register guide");
        has(guide, "unilogin.chat.guide.login", "built-in login guide");

        String literal = block(src, "private void sendLiteralChat(", "private void sendForcedChatReminder(");
        has(literal, "i18n.renderLiteralChat", "literal chat rendering with prefix once + literal braces");
        has(literal, "sendComponent", "literal chat send");

        String reminder = block(src, "private void sendForcedChatReminder(", "private void sendInitialGuide(");
        has(reminder, "if (!cfg.ui.chatLogin.showChat)", "forced reminder showChat guard");
        has(reminder, "LoginModePolicy.renderChatText", "custom chat reminder placeholders");
        has(reminder, "sendLiteralChat", "custom chat reminder send");
        has(reminder, "unilogin.chat.guide.reminderRegister", "built-in reminder fallback");

        String refresh = block(src, "private void refreshCompactReminder(", "private void sendReminder(");
        int forcedRefresh = refresh.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacyRefresh = refresh.indexOf("if (!compactReminderMode(cfg))", forcedRefresh);
        assertTrue("forced refresh branch before legacy", forcedRefresh >= 0 && legacyRefresh > forcedRefresh);
        String fr = refresh.substring(forcedRefresh, legacyRefresh);
        has(fr, "if (!cfg.ui.chatLogin.showTitle)", "failure refresh respects showTitle");
        has(fr, "sendCompactReminder(s, now)", "failure refresh re-sends compact block");
        has(fr, "scheduleNextReminder(s, now)", "failure refresh advances interval when >0");
        assertTrue("legacy failure refresh preserved", legacyRefresh > 0);

        String sendRem = block(src, "private void sendReminder(", "private void sendInitialGuide(");
        int forcedSend = sendRem.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacySend = sendRem.indexOf("if (compactReminderMode(cfg))", forcedSend);
        assertTrue("forced sendReminder before legacy", forcedSend >= 0 && legacySend > forcedSend);
        String fs = sendRem.substring(forcedSend, legacySend);
        has(fs, "cfg.ui.chatLogin.showTitle", "forced send title switch");
        has(fs, "sendCompactReminder(s, now)", "forced send compact block");
        has(fs, "cfg.ui.chatLogin.showChat", "forced send chat switch");
        has(fs, "sendForcedChatReminder", "forced send chat line");
        assertTrue("legacy sendReminder preserved", legacySend > 0);

        String tick = block(src, "private void tickSession(", "private void scheduleNextReminder(");
        has(tick, "enterForcedChat(s, cfg, now, true)", "grace fallback forced CHAT channels");
        int forcedTick = tick.indexOf("if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode))", tick.indexOf("if (s.uiMode == AuthSession.MODE_CHAT && !s.inFlight)"));
        assertTrue("forced periodic branch", forcedTick >= 0);
        String ft = tick.substring(forcedTick);
        has(ft, "LoginModePolicy.chatReminderActive", "forced reminderActive");
        has(ft, "sendReminder(s, now)", "forced tick sends title/chat channels");
        has(ft, "scheduleNextReminder(s, now)", "forced tick schedules interval");
        has(ft, "else if (cfg.protocol.chatReminderIntervalSeconds > 0", "legacy periodic branch kept");

        String reload = block(src, "private void refreshRemindersAfterReload()", "// ==================================================================");
        has(reload, "if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode))", "forced reload branch");
        has(reload, "s.reminderActive = LoginModePolicy.chatReminderActive", "forced reload reminderActive");
        has(reload, "s.reminderNextAt = (interval > 0 && (titleOn || chatOn))", "forced reload interval schedule");
        has(reload, "if (titleOn) {", "forced reload showTitle guard");
        has(reload, "sendCompactReminder(s, now)", "forced reload restarts compact title immediately");
        has(reload, "continue;", "forced reload skips legacy display logic");
        has(reload, "if (compactReminderMode(cfg) && s.guideSent)", "legacy reload path intact");

        String poll = block(src, "private void pollClientLocale(", "private static final class PendingPurge");
        has(poll, "if (cfg.ui.chatLogin.showTitle) {", "locale refresh compact title only when showTitle");
        has(poll, "sendCompactReminder(s, now)", "locale refresh re-sends compact title");
        has(poll, "if (compactReminderMode(cfg)", "legacy locale refresh kept");
    }
}
