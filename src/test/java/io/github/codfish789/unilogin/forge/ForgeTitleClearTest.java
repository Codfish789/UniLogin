package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * task-240 equivalent for 1.15.2: STitlePacket.Type.CLEAR falls into displayTitle(null,null,0,0,0)
 * in 1.15.2's ClientPlayNetHandler.handleTitle and leaves displayedTitle/displayedSubTitle stale.
 * RESET maps to displayTitle(null,null,-1,-1,-1) + setDefaultTitlesTimes() and actually clears both.
 */
class ForgeTitleClearTest {
    private static final Path BRIDGE = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java");

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void clearReminderTitleUsesResetNotClear() throws Exception {
        String src = read(BRIDGE);
        int i = src.indexOf("public void clearReminderTitle(UUID playerId)");
        assertTrue(i >= 0, "clearReminderTitle missing");
        int e = src.indexOf("// ------------------------------------------------------------------ UX_STANDARD void isolation", i);
        String m = e > i ? src.substring(i, e) : src.substring(i);
        assertTrue(m.contains("new STitlePacket(STitlePacket.Type.RESET, null)"),
                "1.15.2 must send Type.RESET (CLEAR leaves displayedTitle/SubTitle stale)");
        assertFalse(m.contains("STitlePacket.Type.CLEAR"), "CLEAR must not be used for clearing");
        assertTrue(m.contains("runOnMain("), "clear still scheduled on main thread");
    }
}
