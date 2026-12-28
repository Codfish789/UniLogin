package io.github.codfish789.unilogin.client;

/**
 * Vanilla UI style v2 (approved 2026-12-27, pilot: 1.20.1-Forge / 1.13.2-Forge): original
 * Minecraft dirt menu background, native grey {@code GuiButton}s, native {@code GuiTextField}s,
 * white 1x text, no custom dark theme/aurora/gradient/hex.
 *
 * <p>Pure constants + measured secondary-button width policy, so the vanilla layout is
 * unit-testable without a Minecraft client. All y values below are for the 427x240 logical
 * canvas (854x480 at guiScale 2); taller canvases centre the whole block vertically through
 * {@link #verticalOffset(int)}.</p>
 */
public final class UiTheme {
    private UiTheme() {
    }

    // ---- vanilla legacy palette (GUI text uses RGB; chat uses legacy & colour codes only) ----
    public static final int WHITE = 0xFFFFFF;
    public static final int MUTED = 0xAAAAAA;
    public static final int PLACEHOLDER = 0x808080;
    public static final int GOLD = 0xFFAA00;
    public static final int SEPARATOR = 0x555555;
    public static final int SUCCESS = 0x55FF55;
    public static final int ERROR = 0xFF5555;
    public static final int NOTICE = 0xFFFF55;
    public static final int EYE_LIGHT = 0xE0E0E0;
    public static final int EYE_RED = 0xFF5555;
    /** Vanilla gold used for the HUD title [ Register ] / [ Login ] (whole string, bold). */
    public static final int HUD_TITLE_GOLD = 0xFFAA00;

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
        return Math.max(0, (screenHeight - BASE_HEIGHT) / 2);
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
