package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * task-232 follow-up (same defect as 1.20.6 task-167 / 1.20.4 76f60c5): after a CHAT /logout the
 * issueChallenge suppressNextGuide branch must NOT flag graceDelivered for compatible clients.
 * tickReminders computes chatActive = graceDelivered || mode == MODE_CHAT; a stale
 * graceDelivered=true made it re-send the persistent title/subtitle/actionbar group after
 * /login gui had switched to GUI and clearTitle() hid the HUD (nv_login_gui_clears_hud).
 */
final class LoginGuiHudClearTest {
    private static final String AUTH = "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java";

    @Test
    void suppressNextGuideOnlyFlagsGraceDeliveredForNonCompatibleClients() throws Exception {
        String code = Files.readString(Path.of(AUTH));
        String n = code.replaceAll("\\s+", " ");
        int rot = code.indexOf("if (!rotation) {");
        assertTrue(rot > 0, "issueChallenge !rotation block anchor");
        String rotBlock = code.substring(rot, Math.min(code.length(), rot + 1400)).replaceAll("\\s+", " ");
        assertTrue(rotBlock.contains("if (s.suppressNextGuide) {"), "suppressNextGuide branch present in issueChallenge");
        assertTrue(rotBlock.contains("if (!s.clientCompatible) { s.graceDelivered = true; }"),
                "graceDelivered=true only for !clientCompatible (vanilla/no-hello) clients");
        assertFalse(Pattern.compile("graceStartTick = -1;\\s*s\\.graceDelivered = true;").matcher(rotBlock).find(),
                "no unconditional graceDelivered=true after CHAT /logout");
        // the reason the guard matters: tickReminders treats graceDelivered as chat reminder active
        assertTrue(n.contains("boolean chatActive = s.graceDelivered || s.mode == Protocol.MODE_CHAT;"),
                "tickReminders chatActive definition kept");
        // /login gui opening the GUI still clears the HUD first (the clear that used to be undone)
        int openGui = code.indexOf("private void sendOpenGui(Session s, int form, int reason)");
        assertTrue(openGui > 0, "sendOpenGui anchor");
        String og = code.substring(openGui, Math.min(code.length(), openGui + 1600));
        assertTrue(og.contains("clearTitle(s, p)"), "sendOpenGui clears title/HUD");
    }
}