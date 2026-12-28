package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.core.LoginModePolicy;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Follow-up: protocol-incompatible (legacy fallback) sessions must keep the original
 * Challenge.welcome/serverAnnouncement even when ui.loginMode=CHAT. Compatible forced-CHAT
 * sessions still deliver serverAnnouncement only via the first chat guide when showChat=true.
 */
public class LoginModeWelcomeTest {

    private static final String RUNTIME =
            "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java";

    private static String runtimeSource() throws Exception {
        return new String(Files.readAllBytes(Paths.get(RUNTIME)), StandardCharsets.UTF_8);
    }

    @Test
    public void welcomeTruthTable() {
        // AUTO / GUI always keep Challenge.welcome, regardless of showChat or compatibility.
        for (String mode : new String[]{"AUTO", "GUI", "AUTO ", " gui "}) {
            for (boolean showChat : new boolean[]{true, false}) {
                assertTrue(mode + "/showChat=" + showChat,
                        LoginModePolicy.challengeWelcomeAllowed(mode, showChat, false));
                assertTrue(mode + "/showChat=" + showChat + "/incompatible",
                        LoginModePolicy.challengeWelcomeAllowed(mode, showChat, true));
            }
        }
        // Forced CHAT compatible: welcome is suppressed; announcement goes through the first
        // chat guide only when showChat=true. Both showChat values give an empty Challenge.welcome.
        for (boolean showChat : new boolean[]{true, false}) {
            assertFalse("forced CHAT compatible, showChat=" + showChat,
                    LoginModePolicy.challengeWelcomeAllowed("CHAT", showChat, false));
        }
        // Forced CHAT but protocol-incompatible legacy fallback: keep legacy welcome/announcement.
        for (boolean showChat : new boolean[]{true, false}) {
            assertTrue("forced CHAT incompatible, showChat=" + showChat,
                    LoginModePolicy.challengeWelcomeAllowed("CHAT", showChat, true));
        }
        // Invalid/missing login mode normalizes to AUTO (legacy welcome kept).
        assertTrue(LoginModePolicy.challengeWelcomeAllowed(null, false, false));
        assertTrue(LoginModePolicy.challengeWelcomeAllowed("bogus", false, false));
    }

    @Test
    public void sendChallengeConditionKeepsIncompatibleLegacyWelcome() throws Exception {
        String src = runtimeSource();
        int a = src.indexOf("private void sendChallenge(");
        int b = src.indexOf("private void rotateAndSendChallenge(", a);
        assertTrue("sendChallenge method present", a >= 0 && b > a);
        String challenge = src.substring(a, b);
        String condition = "(!LoginModePolicy.isForcedChat(cfg.ui.loginMode) || s.incompatibleProtocol)";
        assertTrue("welcome condition must include the incompatible-protocol exception",
                challenge.contains(condition));
        int cond = challenge.indexOf(condition);
        int welcome = challenge.indexOf("i18n.plainProjection(cfg.language.serverAnnouncement", cond);
        assertTrue("legacy welcome projection still reached under the exception", welcome > cond);
        assertTrue("ordinary forced CHAT still suppresses Challenge.welcome",
                challenge.contains("cfg.language.serverAnnouncement != null"));
        // The forced-CHAT chat-line announcement logic is intentionally unchanged.
        assertTrue("forced CHAT announcement still sent with the first chat guide",
                src.contains("sendLiteralChat(s, LoginModePolicy.renderTitleText(ann, s.name))"));
    }
}
