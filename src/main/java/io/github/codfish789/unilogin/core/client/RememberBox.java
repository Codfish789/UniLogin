package io.github.codfish789.unilogin.core.client;

/**
 * REMEMBER_PASSWORD_SPEC §4.2: pure geometry for the Login-form "Remember password" checkbox.
 *
 * <p>The box is 10x10 logical pixels at {@code (boxX, rememberY)} (boxX = contentX, rememberY =
 * top/offsetY + LOGIN_REMEMBER_Y). The label starts at {@code boxX + 14, rememberY + 1} and the
 * hover/click hit area is {@code [boxX, boxX + 14 + textWidth + 4] x [rememberY - 1,
 * rememberY + 12]}. Colours come from the layout palette (WHITE, RULES_GRAY/MUTED, GOLD); the box
 * interior is opaque black. No Minecraft types so the geometry is unit-testable.</p>
 */
public final class RememberBox {
    private RememberBox() {
    }

    public static final int SIZE = 10;
    public static final int LABEL_DX = 14;
    public static final int LABEL_DY = 1;
    public static final int HIT_RIGHT_PAD = 4;
    public static final int HIT_TOP_PAD = 1;
    public static final int HIT_BOTTOM_PAD = 2;

    /**
     * Gold check-mark fill rectangles ({x1, y1, x2, y2} relative to the box origin), 2px each:
     * (2,5)-(4,7), (3,6)-(5,8), (5,4)-(7,6), (6,3)-(8,5), (7,2)-(9,4).
     */
    public static final int[][] CHECK_RECTS = {
            {2, 5, 4, 7},
            {3, 6, 5, 8},
            {5, 4, 7, 6},
            {6, 3, 8, 5},
            {7, 2, 9, 4},
    };

    /** Right edge (inclusive) of the hover/click hit area for a label of the given font width. */
    public static int hitRight(int boxX, int labelWidth) {
        return boxX + LABEL_DX + labelWidth + HIT_RIGHT_PAD;
    }

    /** True when the logical mouse point is inside the box + label hit area (spec §4.2). */
    public static boolean hit(int mouseX, int mouseY, int boxX, int rememberY, int labelWidth) {
        return mouseX >= boxX && mouseX <= hitRight(boxX, labelWidth)
                && mouseY >= rememberY - HIT_TOP_PAD && mouseY <= rememberY + SIZE + HIT_BOTTOM_PAD;
    }
}
