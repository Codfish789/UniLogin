package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * task-240 (real 1.16.5 Forge client 57 PASS / 10 FAIL): the reminder HUD clear left GuiIngame.title
 * stale ([ Register ] / [ Login ]) while the actionbar cleared. In 1.16.5 STitlePacket.read fills
 * text/times only for TITLE/SUBTITLE/ACTIONBAR/TIMES, so a CLEAR packet is decoded as text=null with
 * fade/stay=0 and ClientPlayNetHandler.handleSetTitles falls into the default setTitles(null,null,
 * 0,0,0) branch: that does NOT null GuiIngame.title/subtitle (only the RESET action maps to
 * setTitles(null,null,-1,-1,-1) + resetTitleTimes()). Fix: clearReminderTitle sends Type.RESET
 * followed by an empty ACTIONBAR. This test pins that packet choice (and the clearTitle gate /
 * auth+GUI+logout call sites remain).
 */
class TitleClearPacketTest {
    private static final Path BRIDGE = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java");
    private static final Path AUTH = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java");

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String method(String src, String sig, String endNeedle) {
        int i = src.indexOf(sig);
        assertTrue(i >= 0, "missing " + sig);
        int e = src.indexOf(endNeedle, i + sig.length());
        return e > i ? src.substring(i, e) : src.substring(i);
    }

    @Test
    void clearReminderTitleUsesResetNotClearAndEmptiesActionbar() throws Exception {
        String src = read(BRIDGE);
        String m = method(src, "public void clearReminderTitle(UUID playerId)", "// ------------------------------------------------------------------ UX_STANDARD void isolation");
        assertTrue(m.contains("new STitlePacket(STitlePacket.Type.RESET, null)"),
                "1.16.5 must send Type.RESET (CLEAR leaves GuiIngame.title stale because read() sets fade/stay=0)");
        assertFalse(m.contains("STitlePacket.Type.CLEAR"),
                "CLEAR is unreliable on 1.16.5 (decoded fade/stay=0 -> default setTitles branch)");
        assertTrue(m.contains("STitlePacket.Type.ACTIONBAR"), "empty ACTIONBAR clear still sent");
        assertTrue(m.indexOf("Type.RESET") < m.indexOf("Type.ACTIONBAR"), "RESET first, then empty actionbar");
        assertTrue(m.contains("runOnMain("), "clear still scheduled on main thread");
    }

    @Test
    void reminderTitleStillSendsTimesTitleSubtitleAndClearIsGatedByTitleActive() throws Exception {
        String src = read(BRIDGE);
        String m = method(src, "public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy)", "private static ITextComponent gradientTitle");
        assertTrue(m.contains("STitlePacket.Type.TITLE") && m.contains("STitlePacket.Type.SUBTITLE"),
                "title/subtitle packets unchanged");
        String a = read(AUTH);
        int ci = a.indexOf("private void clearTitle(Session s)");
        assertTrue(ci >= 0);
        String cb = a.substring(ci, Math.min(a.length(), ci + 420));
        assertTrue(cb.contains("if (s.titleActive)") && cb.contains("bridge.clearReminderTitle(s.key)"),
                "clearTitle keeps its titleActive gate and calls the bridge clear");
        assertTrue(cb.contains("s.titleActive = false"), "titleActive flag is reset");
        int clears = 0; int k = 0;
        while ((k = a.indexOf("clearTitle(s);", k)) >= 0) { clears++; k += 10; }
        assertTrue(clears >= 10, "clearTitle call sites (auth/GUI/loginGUI/logout/login/kick...) remain: " + clears);
    }
}