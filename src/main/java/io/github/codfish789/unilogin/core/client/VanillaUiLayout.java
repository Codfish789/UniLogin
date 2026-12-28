package io.github.codfish789.unilogin.core.client;

/**
 * Vanilla-style UI pilot v2 (2026-12-27; scratch/ui-style-example-v2-vanilla): pure layout and
 * colour constants for the 1.20.4-Forge native-look GUI. No Minecraft types so it is unit-testable.
 *
 * <p>All Y values are absolute logical pixels on the 427x240 reference canvas (854x480 at
 * guiScale 2); larger logical canvases are vertically centred by adding (height-240)/2.</p>
 */
public final class VanillaUiLayout {
    private VanillaUiLayout() {
    }

    public static final int REF_W = 427;
    public static final int REF_H = 240;
    public static final int CONTENT_W = 240;
    public static final int INPUT_W = 216;
    public static final int EYE_SIZE = 20;
    public static final int EYE_GAP = 4;
    public static final int BUTTON_H = 20;
    public static final int SECONDARY_GAP = 4;

    // reference Y positions (per VANILLA_PILOT_BRIEF §1 / make_vanilla_mockups.py)
    public static final int HEADING_Y = 22;
    public static final int REG_LABEL1_Y = 62;
    public static final int REG_INPUT1_Y = 72;
    public static final int REG_LABEL2_Y = 97;
    public static final int REG_INPUT2_Y = 107;
    public static final int REG_RULES_Y = 131;
    public static final int REG_PRIMARY_Y = 154;
    public static final int REG_SECONDARY_Y = 182;
    public static final int LOGIN_LABEL_Y = 88;
    public static final int LOGIN_INPUT_Y = 98;
    public static final int LOGIN_REMEMBER_Y = 124;
    public static final int LOGIN_INFO_Y = 138;
    public static final int LOGIN_PRIMARY_Y = 150;
    public static final int LOGIN_SECONDARY_Y = 178;
    public static final int STATUS_Y = 207;

    // remember-password checkbox geometry (logical px, 1x)
    public static final int REMEMBER_BOX_SIZE = 10;
    public static final int REMEMBER_LABEL_DX = 14;
    public static final int REMEMBER_HIT_TOP_PAD = 1;
    public static final int REMEMBER_HIT_BOTTOM = 12;
    public static final int REMEMBER_HIT_RIGHT_PAD = 4;

    // vanilla palette (legacy Minecraft colours; no hex/custom tokens)
    public static final int WHITE = 0xFFFFFF;
    public static final int HINT = 0x808080;
    public static final int RULES_GRAY = 0xAAAAAA;
    public static final int GRAY = 0xAAAAAA;
    public static final int DARK_GRAY = 0x555555;
    public static final int GOLD = 0xFFAA00;
    public static final int AQUA = 0x55FFFF;
    public static final int GREEN = 0x55FF55;
    public static final int YELLOW = 0xFFFF55;
    public static final int RED = 0xFF5555;
    public static final int SUCCESS = 0x55FF55;
    public static final int NOTICE = 0xFFFF55;

    // HUD vanilla palette (legacy &-codes map to these)
    public static final int HUD_TITLE_GOLD = 0xFFAA00;
    public static final int HUD_SUBTITLE_COMMAND = 0x55FFFF;
    public static final int HUD_SUBTITLE_ARGS = 0xAAAAAA;
    public static final int HUD_ACTIONBAR_LABEL = 0xAAAAAA;
    public static final int HUD_ACTIONBAR_NUMBER = 0xFFAA00;
    public static final int HUD_ACTIONBAR_SEP = 0x555555;

    /**
     * Secondary-row widths: both labels always get font.width(label) + 16 logical px; the row
     * splits at the approved 158:78 ratio for 240px content (gap 4), and widens rather than
     * truncating when measured minima do not fit.
     */
    public static int[] secondaryWidths(int total, int gap, int switchMin, int disconnectMin) {
        int targetTotal = Math.max(total, switchMin + disconnectMin + gap);
        int usable = targetTotal - gap;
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

    /**
     * Remember-password checkbox hit area: x in [boxX, boxX + 14 + textWidth + 4],
     * y in [rememberY - 1, rememberY + 12] (inclusive, logical px).
     */
    public static int rememberHitRight(int boxX, int textWidth) {
        return boxX + REMEMBER_LABEL_DX + textWidth + REMEMBER_HIT_RIGHT_PAD;
    }

    public static boolean rememberHit(int mouseX, int mouseY, int boxX, int rememberY, int textWidth) {
        return mouseX >= boxX && mouseX <= rememberHitRight(boxX, textWidth)
                && mouseY >= rememberY - REMEMBER_HIT_TOP_PAD && mouseY <= rememberY + REMEMBER_HIT_BOTTOM;
    }

    /** The five 2px gold check-mark rectangles (x1,y1,x2,y2 per rect) inside the 10x10 box. */
    public static int[] rememberCheckRects(int boxX, int rememberY) {
        return new int[]{
                boxX + 2, rememberY + 5, boxX + 4, rememberY + 7,
                boxX + 3, rememberY + 6, boxX + 5, rememberY + 8,
                boxX + 5, rememberY + 4, boxX + 7, rememberY + 6,
                boxX + 6, rememberY + 3, boxX + 8, rememberY + 5,
                boxX + 7, rememberY + 2, boxX + 9, rememberY + 4
        };
    }

    /** True when the reference rows all fit the 240 logical px tall canvas without overlap. */
    public static boolean referenceRowsFit() {
        return HEADING_Y + 9 <= REG_LABEL1_Y
                && REG_LABEL1_Y + 9 <= REG_INPUT1_Y
                && REG_INPUT1_Y + 20 <= REG_LABEL2_Y
                && REG_LABEL2_Y + 9 <= REG_INPUT2_Y
                && REG_INPUT2_Y + 20 <= REG_RULES_Y
                && REG_RULES_Y + 9 <= REG_PRIMARY_Y
                && REG_PRIMARY_Y + BUTTON_H + 4 <= REG_SECONDARY_Y
                && REG_SECONDARY_Y + BUTTON_H <= STATUS_Y
                && STATUS_Y + 9 <= REF_H
                && LOGIN_LABEL_Y + 9 <= LOGIN_INPUT_Y
                && LOGIN_INPUT_Y + 20 <= LOGIN_REMEMBER_Y
                && LOGIN_REMEMBER_Y + 12 <= LOGIN_INFO_Y
                && LOGIN_INFO_Y + 9 <= LOGIN_PRIMARY_Y
                && LOGIN_PRIMARY_Y + BUTTON_H + 4 <= LOGIN_SECONDARY_Y
                && LOGIN_SECONDARY_Y + BUTTON_H <= STATUS_Y;
    }
}
