package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;

import org.junit.jupiter.api.Test;

/**
 * Vanilla UI style v2 rollout (2026-12-27; scratch/ui-style-example-v2-vanilla): native dirt GUI
 * (white 1x heading/labels, vanilla TextFieldWidget/Button/eye, bottom status line, measured
 * secondary widths), gold-bold HUD title, non-bold aqua/gray subtitle + grey/gold actionbar,
 * legacy chat palette and en/zh six-sample copy. No dark scrim/card/aurora/hex.
 */
class VanillaUiPilotTest {
    private static final I18n TEXT = new I18n("en_us", null, null);
    private static final String REF = "&8[&bUniLogin&8]&r ";

    private static String plain(String loc, String key, Object... args) {
        return I18n.stripFormatting(TEXT.text(loc, key, args));
    }

    private static String chatLine(String loc, String key, Object... args) {
        String prefix = TEXT.text(loc, "unilogin.chat.prefix");
        String button = TEXT.text(loc, "unilogin.chat.button.gui");
        List<Object> all = new ArrayList<>(Arrays.asList(args));
        all.add("prefix");
        all.add(prefix);
        all.add("guiButton");
        all.add(button);
        return TEXT.text(loc, key, all.toArray());
    }

    @Test
    void paletteAndLayoutAreNativeVanillaTokens() {
        assertEquals(0xFFFFFF, VanillaUiLayout.WHITE);
        assertEquals(0x808080, VanillaUiLayout.HINT);
        assertEquals(0xAAAAAA, VanillaUiLayout.GRAY);
        assertEquals(0x555555, VanillaUiLayout.DARK_GRAY);
        assertEquals(0xFFAA00, VanillaUiLayout.GOLD);
        assertEquals(0x55FFFF, VanillaUiLayout.AQUA);
        assertEquals(0x55FF55, VanillaUiLayout.GREEN);
        assertEquals(0xFFFF55, VanillaUiLayout.YELLOW);
        assertEquals(0xFF5555, VanillaUiLayout.RED);
        assertEquals(0xFFAA00, VanillaUiLayout.HUD_TITLE_GOLD);
        assertEquals(0x55FFFF, VanillaUiLayout.HUD_SUBTITLE_COMMAND);
        assertEquals(0xAAAAAA, VanillaUiLayout.HUD_SUBTITLE_ARGS);
        assertEquals(0xAAAAAA, VanillaUiLayout.HUD_ACTIONBAR_LABEL);
        assertEquals(0xFFAA00, VanillaUiLayout.HUD_ACTIONBAR_NUMBER);
        assertEquals(0x555555, VanillaUiLayout.HUD_ACTIONBAR_SEP);
        assertEquals(240, VanillaUiLayout.CONTENT_W);
        assertEquals(216, VanillaUiLayout.INPUT_W);
        assertEquals(20, VanillaUiLayout.EYE_SIZE);
        assertEquals(4, VanillaUiLayout.EYE_GAP);
        assertEquals(20, VanillaUiLayout.BUTTON_H);
        assertEquals(4, VanillaUiLayout.SECONDARY_GAP);
        assertEquals(22, VanillaUiLayout.HEADING_Y);
        assertEquals(207, VanillaUiLayout.STATUS_Y);
        assertTrue(VanillaUiLayout.referenceRowsFit(), "v2 reference rows fit 427x240 without overlap");
    }

    @Test
    void secondaryWidthsHonourMeasuredTextPlus16And158By78Sample() {
        int[] sample = VanillaUiLayout.secondaryWidths(240, 4, 150, 70);
        assertTrue(Arrays.equals(new int[]{158, 78}, sample), "approved 158 / 78 sample: " + Arrays.toString(sample));
        assertEquals(240, sample[0] + sample[1] + 4);
        int[] crowded = VanillaUiLayout.secondaryWidths(240, 4, 200, 120);
        assertTrue(crowded[0] >= 200 && crowded[1] >= 120, "never truncate labels: " + Arrays.toString(crowded));
        assertEquals(200 + 120 + 4, crowded[0] + crowded[1] + 4);
        for (int swMin : new int[]{80, 120, 150, 158, 170}) {
            for (int dMin : new int[]{50, 70, 78, 90, 100}) {
                int[] w = VanillaUiLayout.secondaryWidths(240, 4, swMin, dMin);
                assertTrue(w[0] >= swMin, "Switch label width >= font.width+16: " + Arrays.toString(w));
                assertTrue(w[1] >= dMin, "Disconnect width >= font.width+16: " + Arrays.toString(w));
            }
        }
    }

    @Test
    void screenSourceIsVanillaNativeAndKeepsAllBehavior() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("this.renderDirtBackground(0)"), "vanilla dirt menu background");
        assertFalse(src.contains("fillGradient") || src.contains("0x050A14") || src.contains("0x0E7490")
                        || src.contains("0x22D3EE") || src.contains("aurora") || src.contains("UiStyle"),
                "no dark scrim/card/aurora/custom teal-red buttons");
        assertTrue(src.contains("setEnableBackgroundDrawing(true)") && src.contains("setTextColor(VanillaUiLayout.WHITE)"),
                "vanilla EditBox/TextFieldWidget black border + white text");
        assertTrue(src.contains("TextFieldWidget") && src.contains("new Button("), "native TextFieldWidget/Button classes");
        assertTrue(src.contains("this.font.getStringWidth(switchLabel) + 16")
                        && src.contains("this.font.getStringWidth(disconnectLabel) + 16")
                        && src.contains("VanillaUiLayout.secondaryWidths("),
                "secondary widths measured from font + 16 padding");
        assertTrue(src.contains("VanillaUiLayout.STATUS_Y") && src.contains("drawStatusLine("),
                "bottom status line at y~207");
        assertTrue(src.contains("unilogin.gui.label.countdown") && src.contains("unilogin.gui.label.remainingAttempts"));
        assertFalse(src.contains("\"Time left:\"") || src.contains("\"Attempts left:\""), "no hard-coded English status literals");
        assertTrue(src.contains("drawEye(") && src.contains("0xFFFF5555"), "vanilla grey eye + red hidden slash");
        assertTrue(src.contains("unilogin.gui.placeholder.password")
                        && src.contains("unilogin.gui.placeholder.confirmPassword"), "localized #808080 placeholders");
        String compact = src.replaceAll("\\s+", " ");
        assertTrue(compact.contains("if (this.passwordBox != null && this.passwordBox.getText().isEmpty()) { this.font.drawString(ClientState.text(\"unilogin.gui.placeholder.password\"), (float) (this.contentX + 4), (float) (this.passBoxY + 6), VanillaUiLayout.HINT); }"),
                "manual password placeholder: contentX+4, passBoxY+6, #808080, no shadow");
        assertTrue(compact.contains("if (this.registerForm && this.confirmBox != null && this.confirmBox.getText().isEmpty()) { this.font.drawString(ClientState.text(\"unilogin.gui.placeholder.confirmPassword\"), (float) (this.contentX + 4), (float) (this.confirmBoxY + 6), VanillaUiLayout.HINT); }"),
                "manual confirm placeholder: contentX+4, confirmBoxY+6, #808080, no shadow");
        assertFalse(src.contains("drawStringWithShadow(ClientState.text(\"unilogin.gui.placeholder"), "placeholder must be drawn without shadow");
        assertFalse(src.contains("this.contentX + 6"), "no old contentX+6 placeholder position");
        assertTrue(compact.contains("this.drawCenteredFit(rules, this.width / 2, this.rulesY, VanillaUiLayout.RULES_GRAY)"), "rules line centred/fitted");
        assertTrue(src.contains("private void drawCenteredFit") && src.contains("VanillaUiLayout.CONTENT_W")
                        && src.contains("this.font.drawStringWithShadow(text"), "rules/errors fitted to 240 with shadow");
        assertEquals("Length 6–64; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?",
                TEXT.text("en_us", "unilogin.gui.label.passwordRules", "min", 6, "max", 64));

        assertTrue(src.contains("GLFW_KEY_ESCAPE") && src.contains("GLFW_KEY_ENTER")
                        && src.contains("GLFW_KEY_TAB") && src.contains("GLFW_KEY_KP_ENTER"),
                "Esc modal / Enter submit / Tab cycle retained");
        assertTrue(src.contains("public boolean shouldCloseOnEsc()") && src.contains("return false;"));
        assertTrue(src.contains("attemptSubmit()") && src.contains("toggleVisibility(") && src.contains("onServerForm("));
        assertTrue(src.contains("clearSecrets()") && src.contains("setMaxStringLength(128)"));
    }

    @Test
    void hudUsesGoldBoldTitleAndNonBoldLegacySubtitleActionbar() throws Exception {
        String bridge = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java")), StandardCharsets.UTF_8);
        assertTrue(bridge.contains("TextFormatting.GOLD"), "title gold GOLD (#FFAA00)");
        assertTrue(bridge.contains(".setBold(true)"), "title stays bold");
        assertTrue(bridge.contains("String full = \"[\" + \" \" + (text == null ? \"\" : text) + \" \" + \"]\""),
                "full [ Register ] / [ Login ] including brackets is one gold run");
        int gt = bridge.indexOf("private static ITextComponent gradientTitle");
        int sub = bridge.indexOf("reminderSubtitle", gt);
        int bar = bridge.indexOf("reminderActionbar", gt);
        int end = sub > 0 && (bar < 0 || sub < bar) ? sub : bar;
        String titleMethod = bridge.substring(gt, end < 0 ? bridge.length() : end);
        assertFalse(titleMethod.contains("gradientRgb") || titleMethod.contains("gradientFormatting"),
                "no aurora gradient in HUD title anymore");
        for (String loc : I18n.BUILTIN) {
            Map<String, String> m = TEXT.snapshot(loc);
            String sr = m.get("unilogin.reminder.subtitle.register");
            String sl = m.get("unilogin.reminder.subtitle.login");
            String ab = m.get("unilogin.reminder.actionbar");
            for (String s : new String[]{sr, sl, ab}) {
                assertFalse(s.contains("&l"), loc + " HUD template must not be bold: " + s);
                assertFalse(s.contains("&#"), loc + " HUD must not use hex tokens: " + s);
            }
            assertTrue(sr.startsWith("&b/register&r &7"), loc + " subtitle register aqua command + gray args: " + sr);
            assertTrue(sl.startsWith("&b/login&r &7"), loc + " subtitle login aqua command + gray args: " + sl);
            assertTrue(ab.contains("&7") && ab.contains("&6") && ab.contains("&8"),
                    loc + " actionbar gray/gold/dark-gray: " + ab);
        }
        assertEquals("Time left: 60s  \u00b7  Attempts left: 3",
                plain("en_us", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("\u5269\u4f59\u65f6\u95f4\uff1a60 \u79d2  \u00b7  \u5269\u4f59\u6b21\u6570\uff1a3",
                plain("zh_cn", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("/register <password> <confirm>", plain("en_us", "unilogin.reminder.subtitle.register"));
        assertEquals("/login <password>", plain("en_us", "unilogin.reminder.subtitle.login"));
    }

    @Test
    void chatCopyAndPaletteMatchVanillaV2SamplesWithoutHexOrAurora() {
        assertEquals(REF, TEXT.snapshot("en_us").get("unilogin.chat.prefix"));
        for (String loc : I18n.BUILTIN) {
            for (Map.Entry<String, String> e : TEXT.snapshot(loc).entrySet()) {
                assertFalse(e.getValue().contains("&#"), loc + " must not use hex tokens: " + e.getKey());
                assertFalse(e.getValue().contains("aurora"), loc + " must not use aurora: " + e.getKey());
            }
            String err = TEXT.snapshot(loc).get("unilogin.error.invalid_password");
            assertTrue(err.contains("{attempts}") && err.contains("&c") && err.contains("&6"),
                    loc + " invalid_password red + gold attempts: " + err);
        }
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] \u5c1a\u672a\u6ce8\u518c\uff0c\u8bf7\u4f7f\u7528 /register <\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>\u3002",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] \u8bf7\u767b\u5f55\uff1a/login <\u5bc6\u7801>\u3002 [\u7a97\u53e3\u767b\u5f55]",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("[UniLogin] \u4ecd\u672a\u6ce8\u518c\uff08\u5269\u4f59 42 \u79d2\uff09\uff0c\u8bf7\u4f7f\u7528 /register <\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>\u3002",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("Incorrect password. 2 attempts left.",
                plain("en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("\u5bc6\u7801\u9519\u8bef\uff0c\u8fd8\u53ef\u5c1d\u8bd5 2 \u6b21\u3002", plain("zh_cn", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] \u767b\u5f55\u6210\u529f\uff0c\u6b22\u8fce\u56de\u6765\uff01",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] Logged out.", I18n.stripFormatting(chatLine("en_us", "unilogin.chat.logout.success")));
        assertEquals("[UniLogin] \u5df2\u767b\u51fa\u3002", I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.logout.success")));
        String reg = chatLine("en_us", "unilogin.chat.guide.register");
        assertTrue(reg.contains("&eNot registered. Use &a/register &7<password> <confirm>&e."), "guide palette: " + reg);
        String err = TEXT.text("en_us", "unilogin.error.invalid_password", "attempts", 2);
        assertTrue(err.startsWith("&cIncorrect password. &6") && err.contains("&c attempts left."), "error palette: " + err);
        String btn = TEXT.text("en_us", "unilogin.chat.button.gui");
        assertTrue(btn.startsWith("&b[[[Window login]|/login gui]]"), "clickable [Window login] aqua: " + btn);
    }

    @Test
    void authManagerAutoFillsAttemptsAndUsesTwoSpacesBeforeLogoutButton() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("template.contains(\"{attempts}\")") && src.contains("hasArg(all, \"attempts\")")
                        && src.contains("remaining < 0 || remaining > 254 ? 0 : remaining"),
                "missing attempts args are filled from the session (no literal placeholder leaks)");
        assertTrue(src.contains("line = line + \"  \" + i18n.text(loc, \"unilogin.chat.button.gui\")"),
                "two spaces before [Window login] in the logout line");
    }

    @Test
    void default60SecondsAnd3AttemptsRemainUnchanged() {
        Config c = Config.defaults();
        assertEquals(60, c.protocol.authTimeoutSeconds);
        assertEquals(3, c.auth.maxFailuresPerConnection);
        assertNotNull(TEXT.snapshot("en_us").get("unilogin.gui.label.countdown"));
    }
}
