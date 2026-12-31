package io.github.codfish789.unilogin.server;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Source-pin coverage for 1.7.10 server-enforced login mode and forced-CHAT channels.
 * 1.7.10 has no server title packet: the title channel is the client HUD (titleText is not
 * applicable) and showTitle controls the HUD hint; chatText applies to server chat lines.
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
        has(hello, "scheduleForcedChat(s, cfg, now)", "forced CHAT chat schedule");
        has(hello, "sendTitleHint(s)", "forced CHAT HUD hint");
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
        int chatRejectEnd = ms.indexOf("boolean cooling =", chatReject);
        assertTrue(chatRejectEnd > chatReject);
        String chatRejectBlock = ms.substring(chatReject, chatRejectEnd);
        has(chatRejectBlock, "new Frames.ModeState(Frames.UI_CHAT, false", "CHAT reject ModeState");
        has(chatRejectBlock, "Frames.REASON_SERVER_DEFAULT", "CHAT reject SERVER_DEFAULT");
        assertFalse("CHAT reject must not send a real GUI OpenGui", chatRejectBlock.contains("new Frames.OpenGui"));
        has(chatRejectBlock, "cfg.ui.chatLogin.showChat", "CHAT reject guide showChat guard");
        has(chatRejectBlock, "sendForcedChatGuide", "CHAT reject guide");
        has(chatRejectBlock, "sendTitleHint(s)", "CHAT reject re-arms 1.7.10 HUD hint");
        assertTrue("sendTitleHint is the 1.7.10 CHAT-mode HUD hint (OpenGui frame)", chatRejectBlock.contains("sendTitleHint"));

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
        has(logout, "if (reason != LogoutReason.COMMAND_LOGOUT)", "only non-/logout relock sends guide");
        has(logout, "sendForcedChatGuide(ss, live)", "non-/logout relock guide");
        has(logout, "scheduleForcedChat(ss, live, n)", "reauth reattaches forced chat/title schedule");
        has(logout, "sendTitleHint(ss)", "reauth reattaches 1.7.10 HUD");
        has(logout, "reauthGui", "logout line suppression follows effective reauth mode");
        has(logout, "unilogin.chat.logout.success", "logout line remains command feedback");
        has(logout, "else if (liveForcedChat)", "forced CHAT pure-vanilla relock branch");

        String challenge = block(src, "private void sendChallenge(", "private void rotateAndSendChallenge(");
        has(challenge, "LoginModePolicy.challengeDefaultUiMode", "Challenge.defaultUiMode forced");
        has(challenge, "!LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "forced CHAT suppresses Challenge.welcome");
    }

    @Test
    public void sourcePinsHudTitleChatChannelsReloadAndTick() throws Exception {
        String src = runtimeSource();
        String hud = block(src, "private boolean titleHudActive(", "private void sendTitleHint(");
        int forcedHud = hud.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacyHud = hud.indexOf("return \"title\".equals(cfg.protocol.chatReminderDisplay)");
        assertTrue("forced HUD branch before legacy", forcedHud >= 0 && legacyHud > forcedHud);
        String fh = hud.substring(forcedHud, legacyHud);
        has(fh, "s.hello && s.clientCompatible && cfg.ui.chatLogin.showTitle", "forced HUD depends only on showTitle + capability");
        assertFalse("forced HUD ignores chatReminderDisplay", fh.contains("\"title\".equals"));
        assertFalse("forced HUD ignores interval", fh.contains("cfg.protocol."));
        assertTrue("legacy HUD still gated by display+interval", legacyHud > 0);
        assertFalse("1.7.10 ignores ui.chatLogin.titleText", src.contains("chatLogin.titleText"));

        String guide = block(src, "private void sendForcedChatGuide(", "private void sendLiteralChat(");
        has(guide, "if (!cfg.ui.chatLogin.showChat)", "showChat guard (also suppresses announcement)");
        has(guide, "s.chatAnnouncementSent", "announcement only once");
        has(guide, "cfg.language.serverAnnouncement", "serverAnnouncement with first guide");
        has(guide, "LoginModePolicy.renderTitleText(ann, s.name)", "announcement {player}");
        has(guide, "cfg.ui.chatLogin.chatText", "custom chatText");
        has(guide, "LoginModePolicy.renderChatText", "chatText placeholders");
        has(guide, "sendLiteralChat(s, rendered)", "custom chat line");
        has(guide, "ph.put(\"guiButton\", \"\")", "forced CHAT blanks built-in guide guiButton");
        has(guide, "Map<String, String> ph = prefixPh(s);", "built-in guide prefix placeholders");
        has(guide, "sendChat(s, key, ph)", "built-in guide path");
        assertFalse("forced guide must not use prefixPlusButton", guide.contains("prefixPlusButton"));

        String literal = block(src, "private void sendLiteralChat(", "private void sendForcedChatReminder(");
        has(literal, "i18n.renderLiteralChat", "literal chat rendering with prefix once + literal braces");
        has(literal, "sendBypassPacket", "literal chat send through outbound bypass");

        String reminder = block(src, "private void sendForcedChatReminder(", "private void scheduleForcedChat(");
        has(reminder, "if (!cfg.ui.chatLogin.showChat)", "forced reminder showChat guard");
        has(reminder, "LoginModePolicy.renderChatText", "custom chat reminder placeholders");
        has(reminder, "sendLiteralChat", "custom chat reminder send");
        has(reminder, "unilogin.chat.guide.reminderRegister", "built-in reminder fallback");

        String sched = block(src, "private void scheduleForcedChat(", "private void sendGuide(");
        has(sched, "LoginModePolicy.chatChatOn", "chat schedule gated by showChat");
        has(sched, "s.reminderNextAt", "chat reminder timer");
        has(sched, "s.reminderActive", "reminderActive state");
        has(sched, "LoginModePolicy.chatReminderActive", "reminderActive formula");

        String tick = block(src, "// 3. grace period -> no-client chat fallback", "// 5. protection");
        has(tick, "scheduleForcedChat(s, cfg, now)", "forced CHAT grace fallback scheduling");
        int forcedTick = tick.indexOf("LoginModePolicy.isForcedChat(cfg.ui.loginMode)");
        int legacyTick = tick.indexOf("s.reminderActive = false;", forcedTick);
        assertTrue("forced tick branch before legacy", forcedTick >= 0 && legacyTick > forcedTick);
        String ft = tick.substring(forcedTick, legacyTick);
        has(ft, "LoginModePolicy.chatChatOn", "forced tick chatOn");
        has(ft, "LoginModePolicy.chatReminderActive", "forced tick reminderActive");
        has(ft, "sendReminder(s, now)", "forced tick chat reminder");
        has(ft, "chatOn && interval > 0", "forced tick chatOn+interval");
        assertFalse("forced tick chat independent of titleHudActive", ft.contains("titleHudActive"));
        assertTrue("legacy tick still uses titleHudActive", tick.indexOf("!titleHudActive(s, cfg)") > forcedTick);

        String reload = block(src, "private void refreshReminderHudOnReload()", "private static final class PendingPurge");
        has(reload, "LoginModePolicy.isForcedChat(cfg.ui.loginMode)", "reload forced branch");
        has(reload, "Frames.ModeState(Frames.UI_CHAT, false", "reload ModeState clears HUD");
        has(reload, "sendTitleHint(s)", "reload re-arms HUD only when showTitle");
        has(reload, "scheduleForcedChat(s, cfg, now)", "reload reconfigures chat channel");
        has(reload, "s.reminderActive = false", "reload resets reminderActive for non-CHAT/legacy");
        has(reload, "s.reminderNextAt = now + cfg.protocol.chatReminderIntervalSeconds * 1000L", "legacy reload schedule intact");

        String sendRem = block(src, "private void sendReminder(", "private void sendForcedChatGuide(");
        has(sendRem, "if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode))", "sendReminder forced dispatch");
        has(sendRem, "sendForcedChatReminder(s, cfg, now)", "sendReminder forced custom/builtin");
    }
}
