package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 1.13.2 UiTheme remember-password layout constants, invariants, hit region and colour rules. */
class RememberPasswordLayoutTest {
    @Test
    void loginRowsMoveDownWhileRegisterAndStatusStayUnchanged() {
        assertEquals(124, UiTheme.LOGIN_REMEMBER_Y);
        assertEquals(138, UiTheme.LOGIN_INFO_Y);
        assertEquals(150, UiTheme.LOGIN_PRIMARY_Y);
        assertEquals(178, UiTheme.LOGIN_SECONDARY_Y);
        assertEquals(207, UiTheme.STATUS_Y);
        assertEquals(22, UiTheme.TITLE_Y);
        assertEquals(88, UiTheme.LOGIN_LABEL_Y);
        assertEquals(98, UiTheme.LOGIN_INPUT_Y);
        assertEquals(62, UiTheme.REGISTER_LABEL1_Y);
        assertEquals(72, UiTheme.REGISTER_INPUT1_Y);
        assertEquals(97, UiTheme.REGISTER_LABEL2_Y);
        assertEquals(107, UiTheme.REGISTER_INPUT2_Y);
        assertEquals(131, UiTheme.REGISTER_RULES_Y);
        assertEquals(154, UiTheme.REGISTER_PRIMARY_Y);
        assertEquals(182, UiTheme.REGISTER_SECONDARY_Y);
        assertTrue(UiTheme.referenceRowsFit(), "reference rows and invariant checks all fit");
        assertTrue(UiTheme.LOGIN_INPUT_Y + 20 <= UiTheme.LOGIN_REMEMBER_Y);
        assertTrue(UiTheme.LOGIN_REMEMBER_Y + 12 <= UiTheme.LOGIN_INFO_Y);
        assertTrue(UiTheme.LOGIN_INFO_Y + 9 <= UiTheme.LOGIN_PRIMARY_Y);
        assertTrue(UiTheme.LOGIN_PRIMARY_Y + 20 <= UiTheme.LOGIN_SECONDARY_Y);
        assertTrue(UiTheme.LOGIN_SECONDARY_Y + 20 <= UiTheme.STATUS_Y);
    }

    @Test
    void checkboxHitRegionIsInclusiveAndCoversLabel() {
        int boxX = 100;
        int rememberY = 124;
        int labelWidth = 60;
        int right = boxX + 14 + labelWidth + 4;
        assertTrue(UiTheme.rememberHit(boxX, rememberY - 1, boxX, rememberY, labelWidth), "top-left inclusive");
        assertTrue(UiTheme.rememberHit(right, rememberY + 12, boxX, rememberY, labelWidth), "bottom-right inclusive");
        assertTrue(UiTheme.rememberHit(boxX + 5, rememberY + 5, boxX, rememberY, labelWidth), "inside box");
        assertTrue(UiTheme.rememberHit(boxX + 30, rememberY + 3, boxX, rememberY, labelWidth), "label area");
        assertFalse(UiTheme.rememberHit(boxX - 1, rememberY, boxX, rememberY, labelWidth), "left outside");
        assertFalse(UiTheme.rememberHit(right + 1, rememberY, boxX, rememberY, labelWidth), "right outside");
        assertFalse(UiTheme.rememberHit(boxX, rememberY - 2, boxX, rememberY, labelWidth), "above");
        assertFalse(UiTheme.rememberHit(boxX, rememberY + 13, boxX, rememberY, labelWidth), "below");
        assertEquals(10, UiTheme.REMEMBER_BOX_SIZE);
        assertEquals(14, UiTheme.REMEMBER_LABEL_OFFSET_X);
        assertEquals(1, UiTheme.REMEMBER_LABEL_OFFSET_Y);
    }

    @Test
    void labelColourIsWhiteWhenCheckedOrHoveredOtherwiseRulesGray() {
        assertEquals(UiTheme.MUTED, UiTheme.rememberTextColor(false, false));
        assertEquals(UiTheme.WHITE, UiTheme.rememberTextColor(false, true));
        assertEquals(UiTheme.WHITE, UiTheme.rememberTextColor(true, false));
        assertEquals(UiTheme.WHITE, UiTheme.rememberTextColor(true, true));
    }
}
