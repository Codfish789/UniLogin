package io.github.codfish789.unilogin.server;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Source-pin coverage for the server-enforced login-mode branches that cannot be driven without
 * a live Minecraft server in this suite. Pure decision logic is covered by LoginModePolicyTest;
 * these assertions pin the runtime wiring/order (hello, duplicate hello, ModeSwitch rejects,
 * /login gui and /unilogin gui, reauth, forced CHAT channels, reload).
 */
public class LoginModeRuntimeTest {

    private static final String RUNTIME =
            "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java";

    private static String runtimeSource() throws Exception {
        return new String(Files.readAllBytes(Paths.get(RUNTIME)), StandardCharsets.UTF_8);
    }

    private static String block(String src, String startSig, String nextSig) {
        int a = src.indexOf(startSig);
        assertTrue("missing method " + startSig, a >= 0);
        int b = src.indexOf(nextSig, a + startSig.length());
        assertTrue("missing next method " + nextSig, b > a);
        return src.substring(a, b);
    }

    private static void has(String haystack, String needle, String label) {
        assertTrue(label + " :: missing " + needle, haystack.contains(needle));
    }

    @Test
    public void sourcePinsHelloModeSwitchCommandsAndReauth() throws Exception {
        String src = runtimeSource();
        String hello = block(src, "private void handleClientHello(", "private void handleModeSwitch(");
        has(hello, "LoginModePolicy.duplicateHelloMode", "hello duplicate mode");
        has(hello, "LoginModePolicy.duplicateHelloReason", "hello duplicate reason");
        has(hello, "LoginModePolicy.selectHelloMode", "hello initial mode");
        has(hello, "LoginModePolicy.helloModeReason", "hello initial reason");
        has(hello, "enterForcedChat(s, cfg, now, true, null)", "forced CHAT hello guide/title");
        has(hello, "sendGuide(s, null, \"unilogin.chat.guide.chatMode\")", "AUTO legacy hello guide");
        has(hello, "Frames.REASON_INITIAL", "initial OpenGui reason");
        int autoGuide = hello.indexOf("sendGuide(s, null, \"unilogin.chat.guide.chatMode\")");
        int forcedEntry = hello.indexOf("enterForcedChat(s, cfg, now, true, null)");
        assertTrue("forced CHAT branch must be separate from legacy guide", forcedEntry > 0 && autoGuide > 0);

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
        assertTrue("forced CHAT disabled reply must come before any GUI/unavailable path", disabled > 0 && unavailable > disabled);
        assertTrue("/login gui routes through cmdGui", src.contains("cmdGui(cs, s, true)"));
        assertTrue("/unilogin gui routes through cmdGui", src.contains("cmdGui(cs, s, false)"));
        String cmdLogin = block(src, "private void cmdLogin(", "private void applyCommandLoginOutcome(");
        assertFalse("plain /login must not be rejected by the forced-CHAT gui guard",
                cmdLogin.contains("unilogin.cmd.gui.disabled"));
        String ul = block(src, "private void cmdUnilogin(", "private void cmdGui(");
        assertFalse("plain /unilogin must not be rejected by the forced-CHAT gui guard",
                ul.contains("unilogin.cmd.gui.disabled"));

        String logout = block(src, "private void doLogout(", "private void cmdChangePasswordSelf(");
        has(logout, "LoginModePolicy.isForcedGui(cfg.ui.loginMode)", "reauth forced GUI decision");
        has(logout, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "reauth forced CHAT decision");
        has(logout, "boolean liveForcedGui = LoginModePolicy.isForcedGui(live.ui.loginMode);", "reauth live GUI");
        has(logout, "boolean liveForcedChat = LoginModePolicy.isForcedChat(live.ui.loginMode);", "reauth live CHAT");
        has(logout, "if (liveForcedChat && reason != LogoutReason.COMMAND_LOGOUT)", "only non-/logout relock sends guide");
        int nonLogoutGuide = logout.indexOf("if (liveForcedChat && reason != LogoutReason.COMMAND_LOGOUT)");
        int nonLogoutGuideEnd = logout.indexOf("beginChatReminders(ss, n);", nonLogoutGuide);
        assertTrue(nonLogoutGuide >= 0 && nonLogoutGuideEnd > nonLogoutGuide);
        has(logout.substring(nonLogoutGuide, nonLogoutGuideEnd), "sendForcedChatGuide", "non-/logout relock guide");
        has(logout, "beginChatReminders(ss, n);", "reauth reattaches title/chat reminders");

        String challenge = block(src, "private void sendChallenge(", "private void rotateAndSendChallenge(");
        has(challenge, "LoginModePolicy.challengeDefaultUiMode", "Challenge.defaultUiMode forced");
        has(challenge, "!LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT suppresses Challenge.welcome");
        String rotate = block(src, "private void rotateAndSendChallenge(", "private int clampRetry(");
        has(rotate, "s.uiMode == AuthSession.MODE_GUI && s.hello", "challenge rotation only reopens GUI in GUI mode");
    }

    @Test
    public void sourcePinsForcedChatChannelsTitleChatAndReload() throws Exception {
        String src = runtimeSource();
        String guide = block(src, "private void sendForcedChatGuide(", "private void sendGuide(");
        has(guide, "if (!cfg.ui.chatLogin.showChat)", "showChat guard (also suppresses announcement)");
        has(guide, "s.chatAnnouncementSent", "announcement only once");
        has(guide, "cfg.language.serverAnnouncement", "serverAnnouncement with first guide");
        has(guide, "LoginModePolicy.renderTitleText(ann, s.name)", "announcement {player}");
        has(guide, "cfg.ui.chatLogin.chatText", "custom chatText");
        has(guide, "LoginModePolicy.renderChatText", "chatText placeholders");
        has(guide, "sendLiteralChat(s, rendered)", "custom chat line");
        has(guide, "Map<String, String> ph = prefixPh(s);", "built-in guide prefix placeholders");
        has(guide, "ph.put(\"guiButton\", \"\");", "forced CHAT blanks built-in guide guiButton");
        has(guide, "sendChat(s, key, ph)", "built-in guide path without GUI button");
        assertFalse("built-in forced guide must not use prefixPlusButton/GUI button", guide.contains("prefixPlusButton"));

        String literal = block(src, "private void sendLiteralChat(", "private void enterForcedChat(");
        has(literal, "i18n.renderLiteralChat", "literal chat rendering keeps unknown braces/prefix");
        String reminder = block(src, "private void sendForcedChatReminder(", "private void sendLiteralChat(");
        has(reminder, "if (!cfg.ui.chatLogin.showChat)", "forced reminder showChat guard");
        has(reminder, "LoginModePolicy.renderChatText", "custom chat reminder placeholders");
        has(reminder, "sendLiteralChat", "custom chat reminder send");
        has(reminder, "unilogin.chat.guide.reminderRegister", "built-in reminder fallback");

        String begin = block(src, "private void beginChatReminders(", "private void tickChatReminders(");
        int forcedBegin = begin.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacyBegin = begin.indexOf("UxPolicy.titleMode(");
        assertTrue("forced branch before legacy in beginChatReminders", forcedBegin >= 0 && legacyBegin > forcedBegin);
        has(begin.substring(forcedBegin, legacyBegin), "LoginModePolicy.chatTitleOn", "forced titleOn independent of interval/display");
        has(begin.substring(forcedBegin, legacyBegin), "sendPersistentTitleStart(s, now)", "forced title start");
        has(begin.substring(forcedBegin, legacyBegin), "clearTitle(s)", "showTitle=false clears title");
        has(begin.substring(forcedBegin, legacyBegin), "reminderNextAt", "forced reminder scheduling");
        assertTrue("legacy UxPolicy.titleMode path remains", legacyBegin > 0);

        String tick = block(src, "private void tickChatReminders(", "private ITextComponent reminderTitleComponent(");
        int forcedTick = tick.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacyTick = tick.indexOf("UxPolicy.titleMode(");
        assertTrue("forced branch before legacy in tickChatReminders", forcedTick >= 0 && legacyTick > forcedTick);
        String ft = tick.substring(forcedTick, legacyTick);
        has(ft, "LoginModePolicy.chatTitleOn", "forced tick titleOn");
        has(ft, "LoginModePolicy.chatReminderActive", "forced reminderActive");
        has(ft, "cfg.ui.chatLogin.showChat && interval > 0", "chat reminders gated by showChat + interval");
        has(ft, "sendPersistentTitleStart(s, now)", "tick restarts title on form/locale change");
        has(ft, "sendTitleSubtitleRefresh(s, now)", "per-second actionbar refresh");
        has(ft, "sendReminder(s, now)", "forced chat reminder send");
        assertFalse("forced tick must not consult chatReminderDisplay", ft.contains("chatReminderDisplay"));
        assertTrue("legacy tick branch remains", legacyTick > 0);

        String titleComp = block(src, "private ITextComponent reminderTitleComponent(", "private ITextComponent reminderSubtitleComponent(");
        has(titleComp, "LoginModePolicy.renderTitleText", "titleText {player}");
        has(titleComp, "i18n.renderLiteral", "titleText & codes rendered literally");
        has(titleComp, "&6&l", "existing gold+bold default when custom title has no colour codes");
        has(titleComp, "[ \" + word + \" ]", "empty titleText keeps built-in [ Login ]/[ Register ]");

        String reload = block(src, "private void refreshReminderMode()", "private static final class PendingPurge");
        has(reload, "clearTitle(s)", "reload clears old title");
        has(reload, "beginChatReminders(s, now)", "reload reapplies forced/legacy channels");
        has(reload, "s.reminderActive = false", "non-CHAT reload resets reminderActive");

        String logout = block(src, "private void doLogout(", "private void cmdChangePasswordSelf(");
        has(logout, "reauthGui", "logout line suppression follows effective reauth mode");
        assertTrue("forced CHAT /logout line remains normal command feedback", logout.contains("unilogin.chat.logout.success"));
    }
}
