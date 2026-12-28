package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import io.github.codfish789.unilogin.core.i18n.I18n;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Vanilla UI style v2 (approved 2026-12-27): layout metrics, measured buttons, vanilla copy. */
class VanillaUiStyleTest {
    @TempDir
    Path tmp;

    @Test
    void approvedVanillaLayoutMetricsArePinned() {
        // 427x240 logical mock: heading top 22; register/login y positions; status 207 at bottom.
        assertEquals(22, UiTheme.TITLE_Y);
        assertEquals(62, UiTheme.REGISTER_LABEL1_Y);
        assertEquals(72, UiTheme.REGISTER_INPUT1_Y);
        assertEquals(97, UiTheme.REGISTER_LABEL2_Y);
        assertEquals(107, UiTheme.REGISTER_INPUT2_Y);
        assertEquals(131, UiTheme.REGISTER_RULES_Y);
        assertEquals(154, UiTheme.REGISTER_PRIMARY_Y);
        assertEquals(182, UiTheme.REGISTER_SECONDARY_Y);
        assertEquals(88, UiTheme.LOGIN_LABEL_Y);
        assertEquals(98, UiTheme.LOGIN_INPUT_Y);
        assertEquals(124, UiTheme.LOGIN_REMEMBER_Y);
        assertEquals(138, UiTheme.LOGIN_INFO_Y);
        assertEquals(150, UiTheme.LOGIN_PRIMARY_Y);
        assertEquals(178, UiTheme.LOGIN_SECONDARY_Y);
        assertEquals(207, UiTheme.STATUS_Y);
        assertEquals(0, UiTheme.verticalOffset(240));
        assertEquals(60, UiTheme.verticalOffset(360));
        assertEquals(240, UiTheme.CONTENT_W);
        assertEquals(216, UiTheme.INPUT_W);
        assertEquals(20, UiTheme.INPUT_H);
        assertEquals(20, UiTheme.EYE_SIZE);
        assertEquals(20, UiTheme.BUTTON_H);
        assertEquals(0xFFAA00, UiTheme.GOLD);
        assertEquals(0xAAAAAA, UiTheme.MUTED);
        assertEquals(0x555555, UiTheme.SEPARATOR);
        assertEquals(0x808080, UiTheme.PLACEHOLDER);
    }

    @Test
    void secondaryButtonsUseMeasuredWidthPlusPaddingWithoutClipping() {
        int[] target = UiTheme.secondaryWidths(240, 4, 100, 45);
        assertEquals(158, target[0], "switch sample target");
        assertEquals(78, target[1], "disconnect sample target");
        assertEquals(240, target[0] + 4 + target[1]);

        int[] measured = UiTheme.secondaryWidths(240, 4, 130, 70);
        assertTrue(measured[0] >= 130 + 16, "switch >= text width + 16");
        assertTrue(measured[1] >= 70 + 16, "disconnect >= text width + 16");
        assertEquals(240, measured[0] + 4 + measured[1]);

        int[] overflow = UiTheme.secondaryWidths(240, 4, 150, 100);
        assertEquals(166, overflow[0]);
        assertEquals(116, overflow[1]);
        assertTrue(overflow[0] + 4 + overflow[1] > 240, "overflow explicitly reported, not clipped");
    }

    @Test
    void screenSourceIsVanillaAndHasNoDarkThemeAurora() throws Exception {
        String screen = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
        assertTrue(screen.contains("drawDefaultBackground()"), "vanilla dirt background");
        assertTrue(screen.contains("extends GuiButton"), "native grey GuiButton widgets");
        assertTrue(screen.contains("setEnableBackgroundDrawing(true)"), "native GuiTextField look");
        assertTrue(screen.contains("drawStringWithShadow"), "white text with shadow");
        assertTrue(screen.contains("UiTheme.STATUS_Y"), "bottom status line pinned");
        assertTrue(screen.contains("UiTheme.secondaryWidths"), "measured secondary button widths");
        String compact = screen.replaceAll("\\s+", " ");
        assertTrue(compact.contains("if (this.passwordBox.getText().isEmpty()) { this.fontRenderer.drawString(ClientState.text(\"unilogin.gui.placeholder.password\"), this.contentX + 4, this.passBoxY + 6, 0xFF000000 | UiTheme.PLACEHOLDER); }"),
                "manual password placeholder: contentX+4, passBoxY+6, #808080, no shadow");
        assertTrue(compact.contains("if (this.confirmBox.getText().isEmpty()) { this.fontRenderer.drawString(ClientState.text(\"unilogin.gui.placeholder.confirmPassword\"), this.contentX + 4, this.confirmBoxY + 6, 0xFF000000 | UiTheme.PLACEHOLDER); }"),
                "manual confirm placeholder: contentX+4, confirmBoxY+6, #808080, no shadow");
        assertFalse(compact.contains("drawStringWithShadow(ClientState.text(\"unilogin.gui.placeholder"), "placeholders must be no-shadow");
        assertFalse(screen.contains("this.contentX + 6"), "no old contentX+6 placeholder position");
        assertTrue(compact.contains("this.drawFittedCentered(rules, cx, this.rulesY, UiTheme.CONTENT_W, 0xFF000000 | UiTheme.MUTED, true);"),
                "rules line is shadowed and fitted to 240");
        for (String banned : new String[]{"drawGradientRect", "050A14", "0F172A", "22D3EE"}) {
            assertFalse(screen.contains(banned), "vanilla v2 screen must not use dark-theme token: " + banned);
        }
    }

    @Test
    void enAndZhVanillaCopyPaletteAndLegacyPrefixArePinned() {
        I18n i18n = new I18n("en_us", tmp, null);
        for (String loc : I18n.BUILTIN) {
            assertEquals("&8[&bUniLogin&8]&r ", i18n.text(loc, "unilogin.chat.prefix"),
                    loc + " keeps the original vanilla prefix (no gradient/hex)");
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.register").contains("&l"), loc + " subtitle not bold");
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.login").contains("&l"), loc + " subtitle not bold");
            String bar = i18n.text(loc, "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3);
            assertFalse(bar.contains("&l"), loc + " actionbar not bold");
            String inv = i18n.text(loc, "unilogin.error.invalid_password", "attempts", 2);
            assertTrue(inv.contains("{attempts}") || inv.contains("2"), loc + " invalid_password gets attempts: " + inv);
            assertFalse(inv.contains("{prefix}") || inv.contains("{attempts}"), loc + " rendered error leaked placeholder: " + inv);
        }
        assertEquals("{prefix}&eNot registered. Use &a/register &7<password> <confirm>&e.",
                i18n.text("en_us", "unilogin.chat.guide.register"));
        assertEquals("{prefix}&ePlease log in: &a/login &7<password>&e. {guiButton}",
                i18n.text("en_us", "unilogin.chat.guide.login"));
        assertEquals("{prefix}&eNot registered yet (&659s&7 left)&e. Use &a/register &7<password> <confirm>&e.",
                i18n.text("en_us", "unilogin.chat.guide.reminderRegister", "seconds", 59));
        assertEquals("&cIncorrect password. &62&c attempts left.",
                i18n.text("en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("{prefix}&aLogin successful. Welcome back!", i18n.text("en_us", "unilogin.chat.login.success"));
        assertEquals("{prefix}&aLogged out.", i18n.text("en_us", "unilogin.chat.logout.success"));
        assertEquals("Length 6–64; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?",
                i18n.text("en_us", "unilogin.gui.label.passwordRules", "min", 6, "max", 64),
                "en_us rules line uses en dash (pilot)");

        I18n zh = new I18n("zh_cn", tmp, null);
        assertEquals("{prefix}&e请登录：&a/login &7<密码>&e。 {guiButton}", zh.text("zh_cn", "unilogin.chat.guide.login"));
        assertEquals("{prefix}&e尚未注册，请使用 &a/register &7<密码> <确认密码>&e。", zh.text("zh_cn", "unilogin.chat.guide.register"));
        assertEquals("&c密码错误，还可尝试 &62&c 次。", zh.text("zh_cn", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("{prefix}&a登录成功，欢迎回来！", zh.text("zh_cn", "unilogin.chat.login.success"));
        assertEquals("{prefix}&a已登出。", zh.text("zh_cn", "unilogin.chat.logout.success"));
    }
}
