package io.github.codfish789.unilogin.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import io.github.codfish789.unilogin.core.client.UiTheme;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Vanilla UI style v2 rollout (1.13.2-Fabric): approved layout metrics, measured secondary button
 * widths, original dirt/white/grey palette (no dark theme/aurora), default 60s/3, HUD title gold
 * bold (no gradient) and the legacy {@code &8[&bUniLogin&8]&r } chat prefix.
 */
class VanillaUiStyleTest {
    @TempDir
    Path tmp;

    private static String src(String rel) throws Exception {
        Path p = Paths.get(rel);
        if (!Files.isRegularFile(p)) {
            p = Paths.get("1.13.2-Fabric", rel);
        }
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void approvedVanillaLayoutMetricsArePinned() {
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
    void guiSourceIsVanillaAndHasNoDarkThemeAurora() throws Exception {
        String screen = src("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        assertTrue(screen.contains("this.renderDirtBackground(0)"),
                "vanilla dirt menu background (1.13.2 renderDirtBackground, not in-world renderBackground)");
        assertFalse(screen.contains("this.renderBackground()"),
                "must not call renderBackground(): in-world it darkens the world instead of drawing dirt");
        assertTrue(screen.contains("setHasBorder(true)"), "native TextFieldWidget look");
        assertTrue(screen.contains("UiTheme.STATUS_Y"), "bottom status line pinned");
        assertTrue(screen.contains("UiTheme.secondaryWidths"), "measured secondary button widths");
        assertTrue(screen.contains("extends ButtonWidget") && screen.contains("this.addButton("),
                "native vanilla ButtonWidget buttons (vanilla texture/hover/disabled)");
        assertTrue(screen.contains("public void method_18374(double mouseX, double mouseY)"),
                "1.13.2 Yarn ButtonWidget press hook");
        assertTrue(screen.contains("super.render(mouseX, mouseY, partialTicks)"),
                "native buttons rendered by Screen.render");
        assertFalse(screen.contains("drawVanillaButton"), "self-drawn flat grey button gradient removed");
        assertFalse(screen.contains("drawEyeButton"), "self-drawn eye button background removed");
        assertFalse(screen.contains("0xFFBBBBD8") || screen.contains("0xFF9FA0CC") || screen.contains("0xFF7E80B8"),
                "no hand-painted button bevel palette");
        assertTrue(screen.contains("UiTheme.PLACEHOLDER"), "gray placeholder #808080");
        // Manual grey placeholders: no-shadow draw, x+4, only while empty; never appended after text.
        assertTrue(screen.contains("this.textRenderer.method_18355(ClientState.text(\"unilogin.gui.placeholder.password\")")
                        && screen.contains("this.textRenderer.method_18355(ClientState.text(\"unilogin.gui.placeholder.confirmPassword\")"),
                "placeholders drawn without shadow (no-shadow TextRenderer draw)");
        assertTrue(screen.contains("this.contentX + 4") && screen.contains("this.passBoxY + 6")
                        && screen.contains("this.confirmBoxY + 6") && screen.contains("getText().isEmpty()"),
                "manual #808080 placeholders at contentX+4, boxY+6, only while empty");
        assertFalse(screen.contains("drawWithShadow(ClientState.text(\"unilogin.gui.placeholder"),
                "placeholders must not use drawWithShadow");
        assertFalse(screen.contains("this.contentX + 6"), "old x+6 placeholder offset removed");
        // rules/errors use fitted shadowed scaling (max 240 logical px, never truncated).
        assertTrue(screen.contains("private void drawCenteredFit(") && screen.contains("UiTheme.CONTENT_W / (float) w")
                        && screen.contains("GlStateManager.scale(scale, scale, 1.0f)"), "fitted shadowed rules/errors");
        assertTrue(screen.contains("this.drawCenteredFit(info, cx, this.infoY, infoColor)")
                        && screen.contains("this.drawCenteredFit(ClientState.text(\"unilogin.gui.label.passwordRules\""),
                "error and rules use drawCenteredFit");
        assertTrue(src("src/main/resources/assets/unilogin/i18n/en_us.json").contains("Length {min}\u2013{max}; allowed:"),
                "en_us rules use en dash {min}\u2013{max}");
        for (String banned : new String[]{"0xFF2F6F9F", "0xFF234E70", "0xFF3A3F4B", "0xFF23262E",
                "drawGradientRect", "aurora", "0xFF7FD4FF"}) {
            assertFalse(screen.contains(banned), "vanilla v2 screen must not use dark-theme token: " + banned);
        }
    }

    @Test
    void defaultsAre60SecondsAnd3Attempts() {
        Config c = Config.defaults();
        assertEquals(60, c.protocol.authTimeoutSeconds, "default auth timeout 60s (UI shows the real value)");
        assertEquals(3, c.auth.maxFailuresPerConnection, "default attempts 3");
    }

    @Test
    void i18nVanillaPaletteAndLegacyPrefixArePinned() {
        I18n i18n = new I18n("en_us", tmp, null);
        for (String loc : I18n.BUILTIN) {
            assertEquals("&8[&bUniLogin&8]&r ", i18n.text(loc, "unilogin.chat.prefix"),
                    loc + " keeps the original vanilla prefix (no gradient/hex)");
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.register").contains("&l"), loc + " subtitle not bold");
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.login").contains("&l"), loc + " subtitle not bold");
            String bar = i18n.text(loc, "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3);
            assertFalse(bar.contains("&l"), loc + " actionbar not bold");
            assertFalse(bar.contains("#"), loc + " no hex colors: " + bar);
            String inv = i18n.text(loc, "unilogin.error.invalid_password", "attempts", 2);
            assertTrue(inv.contains("2"), loc + " invalid_password gets attempts: " + inv);
            assertFalse(inv.contains("{prefix}") || inv.contains("{attempts}"), loc + " rendered error leaked placeholder: " + inv);
        }
        assertEquals("{prefix}&eNot registered. Use &a/register &7<password> <confirm>&e.",
                i18n.text("en_us", "unilogin.chat.guide.register"));
        assertEquals("{prefix}&ePlease log in: &a/login &7<password>&e. {guiButton}",
                i18n.text("en_us", "unilogin.chat.guide.login"));
        assertEquals("&cIncorrect password. &62&c attempts left.",
                i18n.text("en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("{prefix}&aLogin successful. Welcome back!", i18n.text("en_us", "unilogin.chat.login.success"));
        I18n zh = new I18n("zh_cn", tmp, null);
        assertEquals("{prefix}&e请登录：&a/login &7<密码>&e。 {guiButton}", zh.text("zh_cn", "unilogin.chat.guide.login"));
        assertEquals("&c密码错误，还可尝试 &62&c 次。", zh.text("zh_cn", "unilogin.error.invalid_password", "attempts", 2));
    }

    @Test
    void hudTitleIsSingleGoldBoldNoGradient() throws Exception {
        String comp = src("src/main/java/io/github/codfish789/unilogin/fabric/Components.java");
        int a = comp.indexOf("public static Text gradientTitle(String text) {");
        assertTrue(a > 0, "gradientTitle present");
        int b = comp.indexOf("static Formatting gradientFormatting(int rgb) {", a);
        String body = comp.substring(a, b);
        assertTrue(body.contains("Formatting.GOLD") && body.contains("setBold(Boolean.TRUE)"),
                "title is gold bold single colour: " + body);
        assertFalse(body.contains("gradientRgb"), "title must not use the aurora gradient any more");
    }

    @Test
    void chatPrefixIsAutoAddedOnceAndNeverForConsole() {
        assertEquals("&8[&bUniLogin&8]&r &cIncorrect password. &62&c attempts left.",
                FabricBridge.withChatPrefix("&cIncorrect password. &62&c attempts left."));
        String prefixed = "&8[&bUniLogin&8]&r &ePlease log in: &a/login &7<password>&e.";
        assertEquals(prefixed, FabricBridge.withChatPrefix(prefixed), "existing prefix is not duplicated");
        assertEquals("", FabricBridge.withChatPrefix(""));
        assertEquals("&8[&bUniLogin&8]&r &aOK", FabricBridge.withChatPrefix("&aOK"));
    }
}
