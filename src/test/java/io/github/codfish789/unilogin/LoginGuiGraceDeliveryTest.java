package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * follow-up F (sec-auditor P2, same source as 1.20.4/1.20.6 task-167 follow-up): in issueChallenge's
 * suppressNextGuide branch, graceDelivered was set unconditionally. tickReminders derives
 * chatActive from graceDelivered; after /login gui switches mode to GUI and clearTitle() hides the
 * HUD, a stale graceDelivered=true made tickReminders re-send the whole persistent title/subtitle/
 * actionbar group (real client: nv_login_gui_clears_hud FAIL). Fix: graceDelivered=true only for
 * !clientCompatible (vanilla/no-hello clients); compatible clients keep it false and only
 * suppress graceStartTick. Relock/suppressNextGuide for CHAT depends on mode==CHAT, not grace.
 */
class LoginGuiGraceDeliveryTest {
    private static final Path AUTH = Path.of(
            "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");

    private static String read() throws Exception {
        return Files.readString(AUTH, StandardCharsets.UTF_8);
    }

    private static String issueChallengeBody() throws Exception {
        String src = read();
        int i = src.indexOf("void issueChallenge(");
        assertTrue(i >= 0, "issueChallenge missing");
        int e = src.indexOf("private static long clamp(", i);
        assertTrue(e > i, "issueChallenge end marker missing");
        return src.substring(i, e);
    }

    private static String suppressBlock() throws Exception {
        String body = issueChallengeBody();
        int i = body.indexOf("if (s.suppressNextGuide) {");
        assertTrue(i >= 0, "suppressNextGuide branch missing");
        int j = body.indexOf("} else {", i);
        assertTrue(j > i, "suppressNextGuide else branch missing");
        return body.substring(i, j);
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }

    @Test
    void compatibleClientIsNotMarkedGraceDeliveredWhenGuideIsSuppressed() throws Exception {
        String blk = suppressBlock();
        int guard = blk.indexOf("if (!s.clientCompatible) {");
        int assign = blk.indexOf("s.graceDelivered = true;");
        assertTrue(guard >= 0, "suppressNextGuide must guard graceDelivered with !clientCompatible");
        assertTrue(assign > guard && assign < blk.indexOf('}', guard + 1) + 1,
                "graceDelivered=true must sit inside the !clientCompatible block (compatible GUI must not re-show HUD)");
        assertEquals(1, count(blk, "s.graceDelivered = true;"), "exactly one graceDelivered=true assignment in suppress branch");
        assertTrue(blk.contains("s.graceStartTick = -1;"), "delayed no-client grace guide still suppressed");
    }

    @Test
    void vanillaNoHelloClientKeepsGraceDelivered() throws Exception {
        String blk = suppressBlock();
        int guard = blk.indexOf("if (!s.clientCompatible) {");
        assertTrue(guard >= 0);
        String guarded = blk.substring(guard);
        assertTrue(guarded.contains("s.graceDelivered = true;"), "no-hello/vanilla client (never uses GUI) keeps graceDelivered=true");
        assertTrue(!blk.substring(0, guard).contains("s.graceDelivered = true;"), "no unconditional graceDelivered=true before the guard");
    }

    @Test
    void normalGracePathStillArmsGuide() throws Exception {
        String body = issueChallengeBody();
        int s = body.indexOf("if (s.suppressNextGuide) {");
        int e = body.indexOf("} else {", s);
        String tail = body.substring(e);
        assertTrue(tail.contains("s.graceStartTick = (int) tickCount;"), "normal path still arms delayed grace guide");
        assertTrue(tail.contains("s.graceDelivered = false;"), "normal path resets graceDelivered");
    }

    @Test
    void tickRemindersDoesNotTreatCompatibleGuiModeAsChatReminder() throws Exception {
        String src = read();
        assertTrue(src.contains("boolean chatActive = s.mode != Protocol.MODE_GUI && (s.graceDelivered || s.mode == Protocol.MODE_CHAT);"),
                "chatActive derivation changed unexpectedly");
        int i = src.indexOf("boolean chatActive =");
        String region = src.substring(i, Math.min(src.length(), i + 700));
        assertTrue(region.contains("if (chatActive) {"), "chatActive gates persistent title send");
        assertTrue(region.contains("} else {") && region.contains("clearTitle(s, p);"),
                "not-chatActive must clear the HUD (GUI mode keeps cleared HUD)");
        // compatible GUI login: mode=GUI and graceDelivered stays false -> chatActive false in both branches
        assertTrue(src.contains("s.mode = Protocol.MODE_GUI") || src.contains("s.mode = Protocol.MODE_GUI;") || src.contains("MODE_GUI"),
                "GUI mode constant present");
    }
}