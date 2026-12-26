package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import io.github.codfish789.unilogin.core.config.Config;

import org.junit.jupiter.api.Test;

/**
 * Unified UI style v1 pilot (2026-12-27; scratch/ui-style-example-v1): palette, fixed card geometry,
 * measured secondary-button widths and HUD weight/colour tokens.
 */
class UiStylePilotTest {
    @Test
    void paletteMatchesApprovedStyleTokens() {
        assertEquals(0x050A14, UiStyle.BG_TOP);
        assertEquals(0x0B1424, UiStyle.BG_BOTTOM);
        assertEquals(0xE6, UiStyle.SCRIM_ALPHA, "~90% opaque scrim");
        assertEquals(0x0F172A, UiStyle.PANEL);
        assertEquals(0x223247, UiStyle.PANEL_BORDER);
        assertEquals(0x020617, UiStyle.INPUT);
        assertEquals(0x475569, UiStyle.INPUT_BORDER);
        assertEquals(0x22D3EE, UiStyle.INPUT_FOCUS);
        assertEquals(0xF8FAFC, UiStyle.TEXT);
        assertEquals(0x94A3B8, UiStyle.MUTED);
        assertEquals(0x64748B, UiStyle.SUBTLE);
        assertEquals(0x334155, UiStyle.LINE);
        assertEquals(0xFBBF24, UiStyle.GOLD);
        assertEquals(0x67E8F9, UiStyle.CYAN);
        assertEquals(0x4ADE80, UiStyle.GREEN);
        assertEquals(0xF87171, UiStyle.RED);
        assertEquals(0xFDE68A, UiStyle.AMBER);
        assertEquals(0x0E7490, UiStyle.PRIMARY);
        assertEquals(0x22D3EE, UiStyle.PRIMARY_BORDER);
        assertEquals(0x1E293B, UiStyle.SECONDARY);
        assertEquals(0x475569, UiStyle.SECONDARY_BORDER);
        assertEquals(0x3B1D24, UiStyle.DANGER_BG);
        assertEquals(0x7F1D1D, UiStyle.DANGER_BORDER);
        assertEquals(0xFCA5A5, UiStyle.DANGER_TEXT);
        assertTrue(Arrays.equals(new int[]{0x5EEAD4, 0x38BDF8, 0x818CF8, 0xC084FC}, UiStyle.auroraStops()),
                "approved aurora stops: teal -> sky -> indigo -> violet");
    }

    @Test
    void auroraGradientSpansPaletteIncludingSkyStop() {
        int[] stops = UiStyle.AURORA;
        assertEquals(stops[0], UiStyle.auroraRgb(0, 9));
        assertEquals(stops[3], UiStyle.auroraRgb(8, 9));
        assertEquals(stops[0], UiStyle.auroraRgb(0, 4));
        assertEquals(0x38BDF8, UiStyle.auroraRgb(1, 4), "second aurora stop is sky #38BDF8");
        assertEquals(0x818CF8, UiStyle.auroraRgb(2, 4));
        assertEquals(stops[3], UiStyle.auroraRgb(3, 4));
        assertEquals(UiStyle.auroraRgb(-5, 9), UiStyle.auroraRgb(0, 9));
        assertEquals(UiStyle.auroraRgb(99, 9), UiStyle.auroraRgb(8, 9));
        assertEquals(0x5EEAD4, ReminderStyle.TITLE_FROM_RGB);
        assertEquals(0xC084FC, ReminderStyle.TITLE_TO_RGB);
        assertEquals(0x5EEAD4, ReminderStyle.gradientRgb(0, 4));
        assertEquals(0x38BDF8, ReminderStyle.gradientRgb(1, 4), "HUD title/prefix share the aurora stops");
        assertEquals(0x818CF8, ReminderStyle.gradientRgb(2, 4));
        assertEquals(0xC084FC, ReminderStyle.gradientRgb(3, 4));
        assertNotEquals(ReminderStyle.gradientRgb(0, 5), ReminderStyle.gradientRgb(4, 5));
    }

    @Test
    void fixedCardGeometryFits854x480And1280x720() {
        assertEquals(427, UiStyle.CANVAS_W);
        assertEquals(240, UiStyle.CANVAS_H);
        assertEquals(288, UiStyle.CARD_W);
        assertEquals(208, UiStyle.CARD_H);
        assertEquals(70, Math.round((UiStyle.CANVAS_W - UiStyle.CARD_W) / 2.0f));
        assertEquals(16, Math.round((UiStyle.CANVAS_H - UiStyle.CARD_H) / 2.0f));
        assertTrue(UiStyle.fitsCanvas(427, 240), "854x480 @ guiScale 2 logical canvas");
        assertTrue(UiStyle.fitsCanvas(640, 360), "1280x720 @ guiScale 2 logical canvas");
        assertEquals(176, Math.round((640 - UiStyle.CARD_W) / 2.0f));
        assertEquals(76, Math.round((360 - UiStyle.CARD_H) / 2.0f));
        assertTrue(UiStyle.REL_STATUS + 9 <= UiStyle.CARD_H, "status line stays inside the card bottom");
        // Register rows: no overlap, ordered, all inside the fixed card.
        assertTrue(UiStyle.REL_REG_LABEL_1 + 9 <= UiStyle.REL_REG_INPUT_1);
        assertTrue(UiStyle.REL_REG_INPUT_1 + 20 <= UiStyle.REL_REG_LABEL_2);
        assertTrue(UiStyle.REL_REG_LABEL_2 + 9 <= UiStyle.REL_REG_INPUT_2);
        assertTrue(UiStyle.REL_REG_INPUT_2 + 20 <= UiStyle.REL_REG_RULES);
        assertTrue(UiStyle.REL_REG_RULES + 9 <= UiStyle.REL_REG_PRIMARY);
        assertTrue(UiStyle.REL_REG_PRIMARY + 21 + 4 <= UiStyle.REL_REG_SECONDARY);
        assertTrue(UiStyle.REL_REG_SECONDARY + 21 <= UiStyle.REL_STATUS);
        // Login rows: info row (y~112) sits between the input and the primary button.
        assertTrue(UiStyle.REL_LOGIN_LABEL + 9 <= UiStyle.REL_LOGIN_INPUT);
        assertTrue(UiStyle.REL_LOGIN_INPUT + 20 <= UiStyle.REL_LOGIN_INFO);
        assertTrue(UiStyle.REL_LOGIN_INFO + 9 <= UiStyle.REL_LOGIN_PRIMARY);
        assertTrue(UiStyle.REL_LOGIN_PRIMARY + 21 + 4 <= UiStyle.REL_LOGIN_SECONDARY);
        assertTrue(UiStyle.REL_LOGIN_SECONDARY + 21 <= UiStyle.REL_STATUS);
    }

    @Test
    void secondaryButtonWidthsUseMeasuredMinimumsAndApprovedSplit() {
        int[] widths = UiStyle.secondaryWidths(240, 4, 150, 70);
        assertTrue(Arrays.equals(new int[]{158, 78}, widths),
                "approved sample split when text minima fit: " + Arrays.toString(widths));
        assertEquals(240, widths[0] + widths[1] + 4);
        assertTrue(widths[0] >= 150 && widths[1] >= 70);

        // Minimums that do not fit must widen the row, never shrink or truncate labels.
        int[] crowded = UiStyle.secondaryWidths(240, 4, 200, 120);
        assertTrue(crowded[0] >= 200 && crowded[1] >= 120, "measured minima honoured: " + Arrays.toString(crowded));
        assertEquals(200 + 120 + 4, crowded[0] + crowded[1] + 4);

        // Short labels (e.g. zh_cn) get the same total row and remain above their minima.
        int[] zh = UiStyle.secondaryWidths(240, 4, 100, 60);
        assertEquals(240, zh[0] + zh[1] + 4);
        assertTrue(zh[0] >= 100 && zh[1] >= 60);
        for (int total : new int[]{240, 260, 300}) {
            for (int swMin : new int[]{80, 120, 150, 158}) {
                for (int dMin : new int[]{50, 70, 78, 90}) {
                    int[] w = UiStyle.secondaryWidths(total, 4, swMin, dMin);
                    assertTrue(w[0] >= swMin, "switch label never clipped: " + Arrays.toString(w));
                    assertTrue(w[1] >= dMin, "disconnect label never clipped: " + Arrays.toString(w));
                    assertTrue(w[0] + w[1] + 4 >= Math.min(total, swMin + dMin + 4));
                }
            }
        }
    }

    @Test
    void screenSourceUsesFixedCardCustomPaintAndPreservesBehavior() throws Exception {
        String src = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")),
                StandardCharsets.UTF_8);
        assertTrue(src.contains("g.fillGradient(0, 0, this.width, this.height"), "full-screen dark scrim");
        assertFalse(src.contains("renderBackground(g)"), "vanilla dirt background must be gone");
        assertTrue(src.contains("UiStyle.CARD_W") && src.contains("UiStyle.CARD_H"), "fixed card size");
        assertTrue(src.contains("UiStyle.REL_TITLE") && src.contains("UiStyle.REL_DIVIDER"));
        assertTrue(src.contains("drawGradientTitle") && src.contains("scale(2.0f, 2.0f, 1.0f)"),
                "2x aurora gradient heading");
        assertTrue(src.contains("setBordered(false)") && src.contains("setTextColor(UiStyle.TEXT)"),
                "hidden vanilla input borders + #F8FAFC text");
        assertTrue(src.contains("drawInputFrame") && src.contains("UiStyle.INPUT_FOCUS"),
                "custom input background + cyan focus border");
        assertTrue(src.contains("unilogin.gui.placeholder.password")
                        && src.contains("unilogin.gui.placeholder.confirmPassword"),
                "localized placeholders when empty");
        assertTrue(src.contains("UiStyle.secondaryWidths(CONTENT_W")
                        && src.contains("this.font.width(switchLabel) + 16")
                        && src.contains("this.font.width(disconnectLabel) + 16"),
                "secondary buttons use measured font widths + 16 padding");
        assertTrue(src.contains("StyledButton") && src.contains("ChatFormatting.BOLD"), "custom-drawn bold buttons");
        assertTrue(src.contains("drawStatusLine") && src.contains("unilogin.gui.label.countdown")
                        && src.contains("unilogin.gui.label.remainingAttempts"),
                "bottom status line uses localized countdown/attempts labels");
        assertFalse(src.contains("Time left:") || src.contains("Attempts left:"),
                "GUI status must not hardcode English");
        assertTrue(src.contains("ChatFormatting.RED") || src.contains("UiStyle.RED"));
        assertTrue(src.contains("GLFW_KEY_ESCAPE") && src.contains("GLFW_KEY_ENTER")
                        && src.contains("GLFW_KEY_TAB") && src.contains("GLFW_KEY_KP_ENTER"),
                "Esc modal / Enter submit / Tab field cycle retained");
        assertTrue(src.contains("public boolean shouldCloseOnEsc()") && src.contains("return false;"));
        assertTrue(src.contains("attemptSubmit()") && src.contains("toggleVisibility(") && src.contains("onServerForm("));
        assertTrue(src.contains("this.passwordBox.setValue(\"\")") && src.contains("this.confirmBox.setValue(\"\")"),
                "password fields cleared on error/close/removed");
        assertTrue(src.contains("setMaxLength(128)"), "existing password length limit retained");
    }

    @Test
    void defaultTimeoutAndAttemptsMatchApproved60SecondsAnd3() {
        Config c = Config.defaults();
        assertEquals(60, c.protocol.authTimeoutSeconds);
        assertEquals(3, c.auth.maxFailuresPerConnection);
    }
}
