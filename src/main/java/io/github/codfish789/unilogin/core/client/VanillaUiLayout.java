package io.github.codfish789.unilogin.core.client;

/**
 * Vanilla-style UI pilot v2 (2026-12-27; scratch/ui-style-example-v2-vanilla): pure layout and
 * colour constants for the 1.20.1-Forge native-look GUI. No Minecraft types so it is unit-testable.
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

    /** Remember-password checkbox geometry (1x logical pixels; spec REMEMBER_PASSWORD §4.2). */
    public static final int REMEMBER_BOX = 10;
    public static final int REMEMBER_LABEL_GAP = 14;
    public static final int REMEMBER_HIT_RIGHT_PAD = 4;

    /** Inclusive hit region: x in [boxX, boxX + 14 + textWidth + 4], y in [rememberY - 1, rememberY + 12]. */
    public static boolean rememberHit(int mouseX, int mouseY, int boxX, int rememberY, int textWidth) {
        return mouseX >= boxX && mouseX <= boxX + REMEMBER_LABEL_GAP + textWidth + REMEMBER_HIT_RIGHT_PAD
                && mouseY >= rememberY - 1 && mouseY <= rememberY + 12;
    }

    /**
     * Init-state rule for the remember checkbox: only a brand-new LOGIN screen may autofill
     * (checked iff a saved record exists); Register always clears; a non-first init (window
     * resize / rebuild / form switch) keeps the player's current choice and never re-reads/fills.
     */
    public static boolean rememberCheckedForInit(boolean firstInit, boolean register,
                                                 boolean currentChecked, boolean hasSaved) {
        if (register) {
            return false;
        }
        if (firstInit) {
            return hasSaved;
        }
        return currentChecked;
    }

    /** Vertical offset to centre the 427x240-style vanilla block in a taller logical canvas. */
    public static int verticalOffset(int screenHeight) {
        return Math.max(0, (screenHeight - REF_H) / 2);
    }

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

    /**
     * Status-line attempts rule: show a real server count (0..254) on BOTH Register and Login;
     * 0xFF (unknown / not applicable) and negative values are hidden. registerForm is retained
     * in the signature to mirror the GUI call site.
     */
    public static boolean showAttempts(boolean registerForm, int remainingAttempts) {
        return remainingAttempts >= 0 && remainingAttempts <= 0xFE;
    }

    /**
     * Index of the first visible UTF-16 unit of a single-line text field: characters are dropped
     * from the front until the remaining suffix fits {@code maxWidth}, so the newest input stays
     * visible inside the field instead of running over the eye button. {@code charWidths[i]} is
     * the rendered width of {@code text.charAt(i)}. Returns {@code charWidths.length} when no
     * character fits.
     */
    public static int visibleTailStart(int[] charWidths, int maxWidth) {
        if (charWidths == null) {
            return 0;
        }
        int start = charWidths.length;
        if (maxWidth <= 0) {
            return start;
        }
        int width = 0;
        while (start > 0 && width + charWidths[start - 1] <= maxWidth) {
            width += charWidths[start - 1];
            start--;
        }
        return start;
    }

    /**
     * End index (exclusive) of the visible window when the caret sits before the tail window:
     * the window begins at {@code startIndex} (the caret) and extends right only as far as
     * {@code maxWidth} allows, keeping the caret visible while editing earlier characters.
     */
    public static int visiblePrefixEnd(int[] charWidths, int startIndex, int maxWidth) {
        if (charWidths == null) {
            return 0;
        }
        int start = Math.max(0, Math.min(charWidths.length, startIndex));
        if (maxWidth <= 0) {
            return start;
        }
        int end = start;
        int width = 0;
        while (end < charWidths.length && width + charWidths[end] <= maxWidth) {
            width += charWidths[end];
            end++;
        }
        return end;
    }
}
