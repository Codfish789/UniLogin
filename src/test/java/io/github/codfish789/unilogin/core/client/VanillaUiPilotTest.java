package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;

import org.junit.jupiter.api.Test;

/**
 * Vanilla-style UI pilot v2 (2026-12-27; scratch/ui-style-example-v2-vanilla): native dirt
 * background, plain white 1x heading, vanilla EditBox/Button/eye, bottom status line, gold-bold
 * HUD title, non-bold aqua/gray subtitle, non-bold grey/gold actionbar, legacy chat palette and
 * en/zh six-sample copy. No aurora/hex/custom dark card.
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
        java.util.List<Object> all = new java.util.ArrayList<>(Arrays.asList(args));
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
        assertTrue(sample[0] >= 150 && sample[1] >= 70);
        int[] crowded = VanillaUiLayout.secondaryWidths(240, 4, 200, 120);
        assertTrue(crowded[0] >= 200 && crowded[1] >= 120, "never truncate labels: " + Arrays.toString(crowded));
        assertEquals(200 + 120 + 4, crowded[0] + crowded[1] + 4);
        for (int swMin : new int[]{80, 120, 150, 158, 170}) {
            for (int dMin : new int[]{50, 70, 78, 90, 100}) {
                int[] w = VanillaUiLayout.secondaryWidths(240, 4, swMin, dMin);
                assertTrue(w[0] >= swMin, "Switch label width >= font.width+16: " + Arrays.toString(w));
                assertTrue(w[1] >= dMin, "Disconnect width >= font.width+16: " + Arrays.toString(w));
                assertTrue(w[0] + w[1] + 4 >= Math.min(240, swMin + dMin + 4));
            }
        }
    }

    @Test
    void screenSourceIsVanillaNativeAndKeepsAllBehavior() throws Exception {
        String src = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")),
                StandardCharsets.UTF_8);
        assertTrue(src.contains("textures/block/dirt.png") && src.contains("Screen.renderMenuBackgroundTexture(g,"),
                "tiled vanilla block dirt menu background");
        assertTrue(src.contains("RenderSystem.setShaderColor(0.25F, 0.25F, 0.25F, 1.0F)"),
                "vanilla dirt darkened to pilot tone (0.25 on the brighter 1.20.5+ dirt texture)");
        assertFalse(src.contains("setShaderColor(0.40F"),
                "old 0.40 factor is too bright on the 1.20.5+ dirt texture (measured lum 41.5 vs 25.8)");
        assertTrue(src.contains("public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick)"),
                "1.20.5+ renderBackground override keeps the explicit dirt background above super.render");
        assertFalse(src.contains("fillGradient") || src.contains("0x050A14") || src.contains("0x0E7490")
                        || src.contains("0x22D3EE") || src.contains("aurora") || src.contains("UiStyle"),
                "no dark scrim/card/aurora/custom teal-red buttons");
        assertTrue(src.contains("setBordered(true)") && src.contains("setTextColor(VanillaUiLayout.WHITE)"),
                "vanilla bordered EditBox + white text");
        assertFalse(src.contains("setHint(") || src.contains("setSuggestion("),
                "no native hint/suggestion (manual grey placeholders only)");
        assertTrue(src.contains("Button.builder("), "all buttons use vanilla grey Button appearance");
        assertTrue(src.contains("this.font.width(switchLabel) + 16")
                        && src.contains("this.font.width(disconnectLabel) + 16")
                        && src.contains("VanillaUiLayout.secondaryWidths("),
                "secondary widths measured from font + 16 padding");
        assertTrue(src.contains("VanillaUiLayout.STATUS_Y") && src.contains("drawStatusLine("),
                "bottom status line at y~207");
        assertTrue(src.contains("unilogin.gui.label.countdown") && src.contains("unilogin.gui.label.remainingAttempts"));
        assertFalse(src.contains("Time left:") || src.contains("Attempts left:"), "no hard-coded English status");
        assertTrue(src.contains("if (this.showAttempts)"),
                "status line shows Attempts left on both Login and Register when the server count is usable");
        assertFalse(src.contains("!this.registerForm && this.showAttempts"),
                "Register form must not suppress Attempts left");
        String policy = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/core/client/ClientViewPolicy.java")),
                StandardCharsets.UTF_8);
        assertTrue(policy.contains("form == Protocol.FORM_LOGIN || form == Protocol.FORM_REGISTER"),
                "ClientViewPolicy allows attempts on Login and Register");
        assertTrue(src.contains("drawEye(") && src.contains("0xFFFF5555"), "vanilla grey eye + red hidden slash");
        assertTrue(src.contains("GLFW_KEY_ESCAPE") && src.contains("GLFW_KEY_ENTER")
                        && src.contains("GLFW_KEY_TAB") && src.contains("GLFW_KEY_KP_ENTER"),
                "Esc modal / Enter submit / Tab cycle retained");
        assertTrue(src.contains("public boolean shouldCloseOnEsc()") && src.contains("return false;"));
        assertTrue(src.contains("attemptSubmit()") && src.contains("toggleVisibility(") && src.contains("onServerForm("));
        assertTrue(src.contains("this.passwordBox.setValue(\"\")") && src.contains("this.confirmBox.setValue(\"\")"));
        assertTrue(src.contains("setMaxLength(128)"), "existing password limit retained");
        assertTrue(src.contains("inlineError != null ? this.inlineError") || src.contains("this.inlineError != null"),
                "inline error row present");
    }

    @Test
    void hudUsesGoldBoldTitleAndNonBoldLegacySubtitleActionbar() throws Exception {
        String bridge = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java")), StandardCharsets.UTF_8);
        assertTrue(bridge.contains("0xFFAA00"), "title gold #FFAA00");
        assertTrue(bridge.contains(".withBold(true)"), "title stays bold");
        assertTrue(bridge.contains("String full = \"[\" + \" \" + (text == null ? \"\" : text) + \" \" + \"]\""),
                "full [ Register ] / [ Login ] including brackets is one gold run");
        int gt = bridge.indexOf("private static net.minecraft.network.chat.MutableComponent gradientTitle");
        int sub = bridge.indexOf("public void reminderSubtitle", gt);
        String titleMethod = bridge.substring(gt, sub < 0 ? bridge.length() : sub);
        assertFalse(titleMethod.contains("gradientRgb") || titleMethod.contains("TITLE_FROM_RGB"),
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
        assertEquals("Time left: 60s  ·  Attempts left: 3",
                plain("en_us", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("剩余时间：60 秒  ·  剩余次数：3",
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
        assertEquals("[UniLogin] 尚未注册，请使用 /register <密码> <确认密码>。",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] 请登录：/login <密码>。 [窗口登录]",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("[UniLogin] 仍未注册（剩余 42 秒），请使用 /register <密码> <确认密码>。",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("Incorrect password. 2 attempts left.",
                plain("en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("密码错误，还可尝试 2 次。", plain("zh_cn", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] 登录成功，欢迎回来！",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] Logged out.", I18n.stripFormatting(chatLine("en_us", "unilogin.chat.logout.success")));
        assertEquals("[UniLogin] 已登出。", I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.logout.success")));
        // Palette anchors: yellow guide, green command, gray args, gold number, red error, aqua clickable.
        String reg = chatLine("en_us", "unilogin.chat.guide.register");
        assertTrue(reg.contains("&eNot registered. Use &a/register &7<password> <confirm>&e."), "guide palette: " + reg);
        String err = TEXT.text("en_us", "unilogin.error.invalid_password", "attempts", 2);
        assertTrue(err.startsWith("&cIncorrect password. &6") && err.contains("&c attempts left."), "error palette: " + err);
        String btn = TEXT.text("en_us", "unilogin.chat.button.gui");
        assertTrue(btn.startsWith("&b[[[Window login]|/login gui]]"), "clickable [Window login] aqua: " + btn);
        // logout must render green body followed by aqua clickable [Window login], with two spaces.
        String logout = chatLine("en_us", "unilogin.chat.logout.success") + "  " + btn;
        assertTrue(logout.contains("&aLogged out.") && logout.contains("&b[[[Window login]|/login gui]]"),
                "logout palette/clickable: " + logout);
    }

    @Test
    void authManagerAutoFillsAttemptsAndUsesTwoSpacesBeforeLogoutButton() throws Exception {
        String src = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("template.contains(\"{attempts}\")") && src.contains("hasArg(all, \"attempts\")")
                        && src.contains("ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts)"),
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

    @Test
    void guiInlineErrorsFillAllPlaceholdersAndShrinkLongMessages() throws Exception {
        for (String loc : I18n.BUILTIN) {
            String shortMsg = plain(loc, "unilogin.error.password_too_short", "min", 6);
            assertFalse(shortMsg.contains("{"), loc + " short error leaked placeholder: " + shortMsg);
            String longMsg = plain(loc, "unilogin.error.password_too_long", "max", 64);
            assertFalse(longMsg.contains("{"), loc + " long error leaked placeholder: " + longMsg);
            String wrong = plain(loc, "unilogin.error.invalid_password", "attempts", 2);
            assertFalse(wrong.contains("{"), loc + " wrong-password error leaked placeholder: " + wrong);
            assertTrue(wrong.contains("2"), loc + " attempts filled: " + wrong);
            String rate = plain(loc, "unilogin.error.rate_limited", "millis", 250);
            assertFalse(rate.contains("{"), loc + " rate-limited error leaked placeholder: " + rate);
            assertTrue(rate.contains("250"), loc + " millis filled: " + rate);
            String ban = plain(loc, "unilogin.error.account_temp_banned", "minutes", 2);
            assertFalse(ban.contains("{"), loc + " temp-ban error leaked placeholder: " + ban);
            assertTrue(ban.contains("2"), loc + " minutes filled: " + ban);
        }
        assertEquals("Password is too short: at least 6 characters required.",
                plain("en_us", "unilogin.error.password_too_short", "min", 6));
        assertEquals("密码过短：至少需要 6 位。",
                plain("zh_cn", "unilogin.error.password_too_short", "min", 6));
        assertEquals("Password is too long: at most 64 characters allowed.",
                plain("en_us", "unilogin.error.password_too_long", "max", 64));
        assertEquals("Incorrect password. 2 attempts left.",
                plain("en_us", "unilogin.error.invalid_password", "attempts", 2));
        String src = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("private static String errorText(String key)"), "GUI errors use one placeholder helper");
        assertTrue(src.contains("errorText(failure)"), "local validation errors fill {min}/{max}");
        assertTrue(src.contains("errorText(key)"), "server inline errors fill {min}/{max}/{attempts}");
        assertTrue(src.contains("\"min\", minLen(), \"max\", maxLen()")
                        && src.contains("\"attempts\", Math.max(0, ClientState.remainingAttempts)")
                        && src.contains("\"millis\", Math.max(1L, millisLeft)") && src.contains("\"minutes\", Math.max(1L, minutesLeft)"),
                "errorText supplies min/max/attempts/millis/minutes");
        assertTrue(src.contains("float scale = w > VanillaUiLayout.CONTENT_W ? (float) VanillaUiLayout.CONTENT_W / (float) w : 1.0f;")
                        && src.contains("g.pose().scale(scale, scale, 1.0f)"),
                "long inline errors shrink to the 240 content width instead of being truncated");
        assertEquals(240, VanillaUiLayout.CONTENT_W);
    }

    @Test
    void inputPlaceholdersAreManualGreyAndEmptyOnly() throws Exception {
        String src = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")),
                StandardCharsets.UTF_8);
        assertFalse(src.contains("setHint(") || src.contains("setSuggestion("),
                "native hint/suggestion removed (never appends placeholder after typed text)");
        int superRender = src.indexOf("super.render(g, mouseX, mouseY, partialTick);");
        int passwordKey = src.indexOf("unilogin.gui.placeholder.password");
        int confirmKey = src.indexOf("unilogin.gui.placeholder.confirmPassword");
        assertTrue(superRender > 0 && passwordKey > superRender && confirmKey > superRender,
                "manual placeholders are drawn after super.render, above the black EditBox fields");
        assertTrue(src.contains("this.passwordBox != null && this.passwordBox.getValue().isEmpty()"),
                "password placeholder shown for empty field in both focused and unfocused states");
        assertTrue(src.contains("this.registerForm && this.confirmBox != null && this.confirmBox.getValue().isEmpty()"),
                "confirm placeholder shown only on register form when empty");
        assertTrue(src.contains("this.contentX + 4, this.passBoxY + 6, VanillaUiLayout.HINT, false"),
                "password placeholder at contentX+4, passBoxY+6, #808080, no shadow");
        assertTrue(src.contains("this.contentX + 4, this.confirmBoxY + 6, VanillaUiLayout.HINT, false"),
                "confirm placeholder at contentX+4, confirmBoxY+6, #808080, no shadow");
        assertTrue(src.contains("float scale = w > VanillaUiLayout.CONTENT_W ? (float) VanillaUiLayout.CONTENT_W / (float) w : 1.0f;")
                        && src.contains("g.drawString(this.font, text, 0, 0, color, true)"),
                "rules/errors remain fitted to 240 logical px at 1x with shadow");
    }
}
