package io.github.codfish789.unilogin.core.client;

/**
 * Vanilla UI style v2 (approved 2026-12-27): original Minecraft dirt background, native grey
 * {@code GuiButton}s, native {@code GuiTextField}s, white 1x text, no custom dark theme/aurora.
 *
 * <p>Pure constants + measured button-width policy, so the vanilla layout is unit-testable
 * without a Minecraft client. All y values below are for the 427x240 logical canvas; other
 * window heights centre the whole block vertically via {@link #verticalOffset(int)}.</p>
 */
public final class UiTheme {
    private UiTheme() {
    }

    // ---- vanilla legacy palette (1.13.2 has only 16 chat colours; GUI text uses RGB) ----
    public static final int WHITE = 0xFFFFFF;
    public static final int MUTED = 0xAAAAAA;
    public static final int RULES_GRAY = MUTED;
    public static final int PLACEHOLDER = 0x808080;
    public static final int GOLD = 0xFFAA00;
    public static final int SEPARATOR = 0x555555;
    public static final int SUCCESS = 0x55FF55;
    public static final int ERROR = 0xFF5555;
    public static final int NOTICE = 0xFFFF55;
    public static final int EYE_LIGHT = 0xE0E0E0;
    public static final int EYE_RED = 0xFF5555;

    // ---- layout (logical pixels; approved mockup canvas 427x240) ----
    public static final int BASE_HEIGHT = 240;
    public static final int CONTENT_W = 240;
    public static final int INPUT_W = 216;
    public static final int INPUT_H = 20;
    public static final int EYE_SIZE = 20;
    public static final int EYE_GAP = 4;
    public static final int BUTTON_H = 20;
    public static final int SECONDARY_GAP = 4;
    public static final int SECONDARY_SWITCH_TARGET = 158;
    public static final int SECONDARY_DISCONNECT_TARGET = 78;
    /** Minimum logical padding around the measured label (8 left + 8 right). */
    public static final int BUTTON_TEXT_PADDING = 16;
    public static final int REMEMBER_BOX_SIZE = 10;
    public static final int REMEMBER_LABEL_OFFSET_X = 14;
    public static final int REMEMBER_LABEL_OFFSET_Y = 1;
    public static final int REMEMBER_HIT_PAD_RIGHT = 4;
    public static final int REMEMBER_HIT_TOP_OFFSET = -1;
    public static final int REMEMBER_HIT_BOTTOM_OFFSET = 12;

    public static final int TITLE_Y = 22;
    public static final int REGISTER_LABEL1_Y = 62;
    public static final int REGISTER_INPUT1_Y = 72;
    public static final int REGISTER_LABEL2_Y = 97;
    public static final int REGISTER_INPUT2_Y = 107;
    public static final int REGISTER_RULES_Y = 131;
    public static final int REGISTER_PRIMARY_Y = 154;
    public static final int REGISTER_SECONDARY_Y = 182;
    public static final int LOGIN_LABEL_Y = 88;
    public static final int LOGIN_INPUT_Y = 98;
    public static final int LOGIN_REMEMBER_Y = 124;
    public static final int LOGIN_INFO_Y = 138;
    public static final int LOGIN_PRIMARY_Y = 150;
    public static final int LOGIN_SECONDARY_Y = 178;
    public static final int STATUS_Y = 207;

    /** Vertical offset to centre the 427x240-style vanilla block in a taller logical canvas. */
    public static int verticalOffset(int screenHeight) {
        return Math.max(0, (screenHeight - BASE_HEIGHT) / 2);
    }

    /** Inclusive remember-password checkbox row hit region for hover and left-click. */
    public static boolean rememberHit(int mouseX, int mouseY, int boxX, int rememberY, int labelWidth) {
        return mouseX >= boxX
                && mouseX <= boxX + REMEMBER_LABEL_OFFSET_X + labelWidth + REMEMBER_HIT_PAD_RIGHT
                && mouseY >= rememberY + REMEMBER_HIT_TOP_OFFSET
                && mouseY <= rememberY + REMEMBER_HIT_BOTTOM_OFFSET;
    }

    /** Label colour: white when checked/hovered, otherwise #AAAAAA. */
    public static int rememberTextColor(boolean checked, boolean hover) {
        return checked || hover ? WHITE : RULES_GRAY;
    }

    /** True when the 427x240 reference rows (including the new remember row) fit without overlap. */
    public static boolean referenceRowsFit() {
        return TITLE_Y + 9 <= REGISTER_LABEL1_Y
                && REGISTER_LABEL1_Y + 9 <= REGISTER_INPUT1_Y
                && REGISTER_INPUT1_Y + 20 <= REGISTER_LABEL2_Y
                && REGISTER_LABEL2_Y + 9 <= REGISTER_INPUT2_Y
                && REGISTER_INPUT2_Y + 20 <= REGISTER_RULES_Y
                && REGISTER_RULES_Y + 9 <= REGISTER_PRIMARY_Y
                && REGISTER_PRIMARY_Y + BUTTON_H + 4 <= REGISTER_SECONDARY_Y
                && REGISTER_SECONDARY_Y + BUTTON_H <= STATUS_Y
                && STATUS_Y + 9 <= BASE_HEIGHT
                && LOGIN_LABEL_Y + 9 <= LOGIN_INPUT_Y
                && LOGIN_INPUT_Y + 20 <= LOGIN_REMEMBER_Y
                && LOGIN_REMEMBER_Y + 12 <= LOGIN_INFO_Y
                && LOGIN_INFO_Y + 9 <= LOGIN_PRIMARY_Y
                && LOGIN_PRIMARY_Y + 20 <= LOGIN_SECONDARY_Y
                && LOGIN_SECONDARY_Y + 20 <= STATUS_Y;
    }

    /**
     * Allocate secondary-button widths from measured font widths: target 158 + 4 + 78 = 240.
     * Each button is always at least label width + 16 logical px whenever both minima fit.
     * If both minima do not fit in the content width, the returned minima expose the overflow
     * (caller must widen rather than clip); no label is truncated.
     *
     * @return {switchWidth, disconnectWidth}
     */
    public static int[] secondaryWidths(int contentWidth, int gap, int switchTextWidth, int disconnectTextWidth) {
        int needSwitch = switchTextWidth + BUTTON_TEXT_PADDING;
        int needDisconnect = disconnectTextWidth + BUTTON_TEXT_PADDING;
        int available = contentWidth - gap;
        if (needSwitch + needDisconnect > available) {
            return new int[]{needSwitch, needDisconnect};
        }
        int switchWidth = Math.max(needSwitch, Math.min(SECONDARY_SWITCH_TARGET, available - needDisconnect));
        int disconnectWidth = available - switchWidth;
        return new int[]{switchWidth, disconnectWidth};
    }
}
