package io.github.codfish789.unilogin.core.client;

import java.util.Arrays;

/**
 * Shared UI style tokens/layout for the 2026-12-27 unified UI pilot (1.20.1-Forge).
 *
 * <p>Values mirror scratch/ui-style-example-v1 (STYLE_EXAMPLE_v1.md + make_mockups.py): a fixed
 * 288x208 dark card on the 427x240 logical canvas (854x480 at guiScale 2; also centered at
 * 1280x720), aurora accents, measured button widths, and the same palette used by HUD/chat.
 * Pure constants + arithmetic so layout/palette are unit-testable without Minecraft classes.</p>
 */
public final class UiStyle {
    private UiStyle() {
    }

    // ---------------------------------------------------------------- palette (0xRRGGBB)
    public static final int BG_TOP = 0x050A14;
    public static final int BG_BOTTOM = 0x0B1424;
    public static final int SCRIM_ALPHA = 0xE6;
    public static final int PANEL = 0x0F172A;
    public static final int PANEL_BORDER = 0x223247;
    public static final int INPUT = 0x020617;
    public static final int INPUT_BORDER = 0x475569;
    public static final int INPUT_FOCUS = 0x22D3EE;
    public static final int TEXT = 0xF8FAFC;
    public static final int MUTED = 0x94A3B8;
    public static final int SUBTLE = 0x64748B;
    public static final int LINE = 0x334155;
    public static final int GOLD = 0xFBBF24;
    public static final int CYAN = 0x67E8F9;
    public static final int GREEN = 0x4ADE80;
    public static final int RED = 0xF87171;
    public static final int AMBER = 0xFDE68A;
    public static final int PRIMARY = 0x0E7490;
    public static final int PRIMARY_HOVER = 0x0F8EAD;
    public static final int PRIMARY_DISABLED = 0x15414F;
    public static final int PRIMARY_BORDER = 0x22D3EE;
    public static final int PRIMARY_HIGHLIGHT = 0x67E8F9;
    public static final int SECONDARY = 0x1E293B;
    public static final int SECONDARY_HOVER = 0x27364D;
    public static final int SECONDARY_BORDER = 0x475569;
    public static final int SECONDARY_TEXT = 0xE2E8F0;
    public static final int DANGER_BG = 0x3B1D24;
    public static final int DANGER_HOVER = 0x4A242C;
    public static final int DANGER_BORDER = 0x7F1D1D;
    public static final int DANGER_TEXT = 0xFCA5A5;
    public static final int EYE_BG = 0x1E293B;
    public static final int EYE_BORDER = 0x334155;
    public static final int EYE_FG = 0x94A3B8;
    public static final int EYE_SLASH = 0xF87171;

    /** Aurora gradient stops (title, prefix, top card bar): teal -> sky -> indigo -> violet. */
    public static final int[] AURORA = {0x5EEAD4, 0x38BDF8, 0x818CF8, 0xC084FC};

    // ---------------------------------------------------------------- layout (logical px)
    public static final int CANVAS_W = 427;
    public static final int CANVAS_H = 240;
    public static final int CARD_W = 288;
    public static final int CARD_H = 208;
    public static final int CARD_X_427 = 70;
    public static final int CARD_Y_240 = 16;
    public static final int CONTENT_X_OFFSET = 24;
    public static final int CONTENT_W = 240;
    public static final int INPUT_W = 216;
    public static final int EYE_SIZE = 20;
    public static final int EYE_GAP = 4;
    public static final int BUTTON_H = 21;
    public static final int SECONDARY_GAP = 4;

    // positions relative to the card top (absolute canvas = +16 on 427x240, as in mockups)
    public static final int REL_TITLE = 9;
    public static final int REL_DIVIDER = 42;
    public static final int REL_REG_LABEL_1 = 52;
    public static final int REL_REG_INPUT_1 = 62;
    public static final int REL_REG_LABEL_2 = 87;
    public static final int REL_REG_INPUT_2 = 97;
    public static final int REL_REG_RULES = 121;
    public static final int REL_REG_PRIMARY = 134;
    public static final int REL_REG_SECONDARY = 163;
    public static final int REL_LOGIN_LABEL = 78;
    public static final int REL_LOGIN_INPUT = 88;
    public static final int REL_LOGIN_INFO = 112;
    public static final int REL_LOGIN_PRIMARY = 124;
    public static final int REL_LOGIN_SECONDARY = 152;
    public static final int REL_STATUS = 187;

    /** 2px aurora top bar; a 50-logical-px divider (matches the mock's half-title rule). */
    public static final int TOP_BAR_H = 2;
    public static final int DIVIDER_W = 50;

    /** Returns the aurora RGB for codepoint {@code index} of a run of {@code length}. */
    public static int auroraRgb(int index, int length) {
        if (length <= 1) {
            return AURORA[0];
        }
        int i = Math.max(0, Math.min(length - 1, index));
        double pos = ((double) i / (double) (length - 1)) * (AURORA.length - 1);
        int seg = Math.min(AURORA.length - 2, (int) Math.floor(pos));
        double t = Math.max(0.0, Math.min(1.0, pos - seg));
        return lerp(AURORA[seg], AURORA[seg + 1], t);
    }

    private static int lerp(int a, int b, double t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) Math.round(ar + (br - ar) * t);
        int g = (int) Math.round(ag + (bg - ag) * t);
        int bl = (int) Math.round(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** ARGB helper. */
    public static int argb(int alpha, int rgb) {
        return ((alpha & 0xFF) << 24) | (rgb & 0xFFFFFF);
    }

    /**
     * Secondary-row widths: always honour {@code min >= font.width(label) + 16} for both buttons,
     * split the 240 content row at the approved 158:78 ratio when possible, and never truncate.
     *
     * @param total         content row width (240)
     * @param gap           gap between the two buttons (4)
     * @param switchMin     measured minimum for "Switch to chat commands"
     * @param disconnectMin measured minimum for "Disconnect"
     * @return {switchWidth, disconnectWidth}; if the minima cannot fit in {@code total}, the row
     *         is widened to the minima (caller should widen content; current locales all fit).
     */
    public static int[] secondaryWidths(int total, int gap, int switchMin, int disconnectMin) {
        int targetTotal = Math.max(total, switchMin + disconnectMin + gap);
        int usable = targetTotal - gap;
        // Approved example split: 158 / 78 for a 236 usable row.
        int sw = (int) Math.round(usable * (158.0 / 236.0));
        int dw = usable - sw;
        if (sw < switchMin) {
            sw = switchMin;
            dw = usable - sw;
        }
        if (dw < disconnectMin) {
            dw = disconnectMin;
            sw = usable - dw;
        }
        if (sw < switchMin) {
            sw = switchMin;
        }
        return new int[]{sw, dw};
    }

    /** Bounds check used by tests: does the fixed 288x208 card (with all rows) fit a logical canvas? */
    public static boolean fitsCanvas(int logicalWidth, int logicalHeight) {
        int x = Math.round((logicalWidth - CARD_W) / 2.0f);
        int y = Math.round((logicalHeight - CARD_H) / 2.0f);
        return x >= 0 && y >= 0 && x + CARD_W <= logicalWidth && y + CARD_H <= logicalHeight
                && REL_STATUS + 9 <= CARD_H;
    }

    /** Debug view of the aurora stops (tests). */
    public static int[] auroraStops() {
        return Arrays.copyOf(AURORA, AURORA.length);
    }
}
