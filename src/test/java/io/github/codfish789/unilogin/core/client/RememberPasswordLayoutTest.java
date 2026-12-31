package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Remember-password layout constants, invariants, checkbox hit region and colour rules. */
class RememberPasswordLayoutTest {
    @Test
    void loginRowsMoveDownWhileRegisterAndStatusStayUnchanged() {
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertEquals(138, VanillaUiLayout.LOGIN_INFO_Y);
        assertEquals(150, VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertEquals(178, VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertEquals(207, VanillaUiLayout.STATUS_Y);
        assertEquals(22, VanillaUiLayout.HEADING_Y);
        assertEquals(88, VanillaUiLayout.LOGIN_LABEL_Y);
        assertEquals(98, VanillaUiLayout.LOGIN_INPUT_Y);
        assertEquals(62, VanillaUiLayout.REG_LABEL1_Y);
        assertEquals(72, VanillaUiLayout.REG_INPUT1_Y);
        assertEquals(97, VanillaUiLayout.REG_LABEL2_Y);
        assertEquals(107, VanillaUiLayout.REG_INPUT2_Y);
        assertEquals(131, VanillaUiLayout.REG_RULES_Y);
        assertEquals(154, VanillaUiLayout.REG_PRIMARY_Y);
        assertEquals(182, VanillaUiLayout.REG_SECONDARY_Y);
        assertTrue(VanillaUiLayout.referenceRowsFit(), "reference rows and invariant checks all fit");
        assertTrue(VanillaUiLayout.LOGIN_INPUT_Y + 20 <= VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertTrue(VanillaUiLayout.LOGIN_REMEMBER_Y + 12 <= VanillaUiLayout.LOGIN_INFO_Y);
        assertTrue(VanillaUiLayout.LOGIN_INFO_Y + 9 <= VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_PRIMARY_Y + 20 <= VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_SECONDARY_Y + 20 <= VanillaUiLayout.STATUS_Y);
    }

    @Test
    void checkboxHitRegionIsInclusiveAndCoversLabel() {
        int boxX = 100;
        int rememberY = 124;
        int labelWidth = 60;
        int right = boxX + 14 + labelWidth + 4;
        assertTrue(VanillaUiLayout.rememberHit(boxX, rememberY - 1, boxX, rememberY, labelWidth), "top-left inclusive");
        assertTrue(VanillaUiLayout.rememberHit(right, rememberY + 12, boxX, rememberY, labelWidth), "bottom-right inclusive");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 5, rememberY + 5, boxX, rememberY, labelWidth), "inside box");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 30, rememberY + 3, boxX, rememberY, labelWidth), "label area");
        assertFalse(VanillaUiLayout.rememberHit(boxX - 1, rememberY, boxX, rememberY, labelWidth), "left outside");
        assertFalse(VanillaUiLayout.rememberHit(right + 1, rememberY, boxX, rememberY, labelWidth), "right outside");
        assertFalse(VanillaUiLayout.rememberHit(boxX, rememberY - 2, boxX, rememberY, labelWidth), "above");
        assertFalse(VanillaUiLayout.rememberHit(boxX, rememberY + 13, boxX, rememberY, labelWidth), "below");
        assertEquals(10, VanillaUiLayout.REMEMBER_BOX_SIZE);
        assertEquals(14, VanillaUiLayout.REMEMBER_LABEL_OFFSET_X);
        assertEquals(1, VanillaUiLayout.REMEMBER_LABEL_OFFSET_Y);
    }

    @Test
    void labelColourIsWhiteWhenCheckedOrHoveredOtherwiseRulesGray() {
        assertEquals(VanillaUiLayout.RULES_GRAY, VanillaUiLayout.rememberTextColor(false, false));
        assertEquals(VanillaUiLayout.WHITE, VanillaUiLayout.rememberTextColor(false, true));
        assertEquals(VanillaUiLayout.WHITE, VanillaUiLayout.rememberTextColor(true, false));
        assertEquals(VanillaUiLayout.WHITE, VanillaUiLayout.rememberTextColor(true, true));
    }
}
