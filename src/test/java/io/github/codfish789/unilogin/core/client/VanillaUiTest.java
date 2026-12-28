package io.github.codfish789.unilogin.core.client;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.i18n.I18n;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vanilla UI style v2 rollout (2026-12-27; scratch/ui-style-example-v2-vanilla): native dirt
 * background, plain white 1x heading, vanilla EditBox/Button/eye, bottom status line, gold-bold
 * HUD title, non-bold aqua/gray subtitle, non-bold grey/gold actionbar, legacy chat palette +
 * prefix and en/zh six-sample copy. No aurora/hex/custom dark card. No Minecraft types are loaded.
 */
class VanillaUiTest {
    private static final String REF = "&8[&bUniLogin&8]&r ";

    @TempDir
    Path tmp;

    private I18n i18n() {
        return new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
    }

    private static String src(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    private static String plain(I18n t, String loc, String key, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return I18n.stripColors(t.format(loc, key, m));
    }

    private static String plainChat(String s) {
        String e = I18n.expandButtons(s);
        e = e.replaceAll("\\] \\(/[^)]*\\)", "]");
        return I18n.stripColors(e);
    }

    private static String chatLine(I18n t, String loc, String key, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        m.put("guiButton", t.format(loc, "unilogin.chat.button.gui", Map.of()));
        return t.format(loc, key, m);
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
        // remember-password round: LOGIN rows pushed down by the checkbox row, REG_* unchanged.
        assertEquals(88, VanillaUiLayout.LOGIN_LABEL_Y);
        assertEquals(98, VanillaUiLayout.LOGIN_INPUT_Y);
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertEquals(138, VanillaUiLayout.LOGIN_INFO_Y);
        assertEquals(150, VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertEquals(178, VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertEquals(62, VanillaUiLayout.REG_LABEL1_Y);
        assertEquals(72, VanillaUiLayout.REG_INPUT1_Y);
        assertEquals(97, VanillaUiLayout.REG_LABEL2_Y);
        assertEquals(107, VanillaUiLayout.REG_INPUT2_Y);
        assertEquals(131, VanillaUiLayout.REG_RULES_Y);
        assertEquals(154, VanillaUiLayout.REG_PRIMARY_Y);
        assertEquals(182, VanillaUiLayout.REG_SECONDARY_Y);
        assertEquals(10, VanillaUiLayout.REMEMBER_BOX_SIZE);
        assertEquals(14, VanillaUiLayout.REMEMBER_LABEL_DX);
        assertEquals(4, VanillaUiLayout.REMEMBER_HIT_RIGHT_PAD);
        assertTrue(VanillaUiLayout.referenceRowsFit(), "v2 reference rows fit 427x240 without overlap");
    }

    @Test
    void rememberCheckboxRowFitsBetweenInputAndInfoAndHitAreaMatchesSpec() {
        assertTrue(VanillaUiLayout.referenceRowsFit(), "LOGIN_REMEMBER_Y is part of the row invariants");
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertTrue(VanillaUiLayout.LOGIN_INPUT_Y + 20 <= VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertTrue(VanillaUiLayout.LOGIN_REMEMBER_Y + 12 <= VanillaUiLayout.LOGIN_INFO_Y);
        assertTrue(VanillaUiLayout.LOGIN_INFO_Y + 9 <= VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_PRIMARY_Y + VanillaUiLayout.BUTTON_H + 4 <= VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_SECONDARY_Y + VanillaUiLayout.BUTTON_H <= VanillaUiLayout.STATUS_Y);
        int boxX = 100;
        int rememberY = 40;
        int labelWidth = 60;
        assertTrue(VanillaUiLayout.rememberHit(boxX, rememberY, boxX, rememberY, labelWidth), "box top-left hit");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 10, rememberY + 10, boxX, rememberY, labelWidth), "box bottom-right hit");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 14 + labelWidth, rememberY + 11, boxX, rememberY, labelWidth), "label end hit");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 14 + labelWidth + 4, rememberY + 1, boxX, rememberY, labelWidth), "right padding hit");
        assertFalse(VanillaUiLayout.rememberHit(boxX + 14 + labelWidth + 4.5, rememberY + 1, boxX, rememberY, labelWidth), "just right of hit area");
        assertFalse(VanillaUiLayout.rememberHit(boxX - 0.5, rememberY, boxX, rememberY, labelWidth), "just left of hit area");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 2, rememberY - 1, boxX, rememberY, labelWidth), "top row hit");
        assertFalse(VanillaUiLayout.rememberHit(boxX + 2, rememberY - 1.5, boxX, rememberY, labelWidth), "above hit area");
        assertTrue(VanillaUiLayout.rememberHit(boxX + 2, rememberY + 12, boxX, rememberY, labelWidth), "bottom row hit");
        assertFalse(VanillaUiLayout.rememberHit(boxX + 2, rememberY + 12.5, boxX, rememberY, labelWidth), "below hit area");
        assertFalse(VanillaUiLayout.rememberHit(boxX + 2, rememberY + 20, boxX, rememberY, labelWidth), "info row is not checkbox");
        // Hit area never overlaps the password input (98..118) or the primary button (150..170).
        assertFalse(VanillaUiLayout.rememberHit(boxX + 2, 98, boxX, 124, labelWidth));
        assertFalse(VanillaUiLayout.rememberHit(boxX + 2, 118, boxX, 124, labelWidth));
        assertFalse(VanillaUiLayout.rememberHit(boxX + 2, 150, boxX, 124, labelWidth));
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
            }
        }
    }

    @Test
    void screenSourceIsVanillaNativeAndKeepsAllBehavior() throws Exception {
        String src = src("src/main/java/io/github/codfish789/unilogin/forge/client/LoginScreen.java");
        assertTrue(src.contains("textures/block/dirt.png") && src.contains("DIRT_BACKGROUND"), "real vanilla dirt block texture (not the 16x16 MENU_BACKGROUND darkener)");
        assertTrue(src.contains("extractMenuBackgroundTexture(context, DIRT_BACKGROUND"), "dirt texture is tiled via extractMenuBackgroundTexture");
        assertTrue(src.contains("context.fill(0, 0, this.width, this.height, 0xC0000000)"), "75% black overlay on top of dirt");
        assertTrue(src.contains("withPose("), "rules line scaled via pose around the anchor (no truncation)");
        assertFalse(src.contains("plainSubstrByWidth"), "no longer truncates the rules line");
        assertTrue(src.contains("public void extractBackground(GuiGraphicsExtractor context)"), "background override uses the menu dirt stratum");
        assertFalse(src.contains("fillGradient") || src.contains("0xD0101018") || src.contains("0x050A14")
                        || src.contains("0x0E7490") || src.contains("0x22D3EE") || src.contains("aurora") || src.contains("UiStyle"),
                "no dark scrim/card/aurora/custom teal-red buttons");
        String opaqueWhite = "setTextColor(0xFF000000 | VanillaUiLayout.WHITE)";
        assertTrue(src.contains("setBordered(true)") && src.contains(opaqueWhite),
                "vanilla bordered EditBox + opaque ARGB white text (26.4.1 EditBox text color is ARGB)");
        assertFalse(src.contains("setTextColor(VanillaUiLayout.WHITE)"),
                "RGB-only white is alpha 0 in 26.4.1 and makes typed/autofilled text invisible");
        assertEquals(2, src.split(java.util.regex.Pattern.quote(opaqueWhite), -1).length - 1,
                "both password and confirm fields use opaque ARGB white");
        assertFalse(src.contains("setHint(") || src.contains("setSuggestion("),
                "no native hint/suggestion (Mojmap suggestion appends a grey suffix after typed text)");
        assertTrue(src.contains("unilogin.gui.placeholder.password") && src.contains("unilogin.gui.placeholder.confirmPassword"),
                "placeholder text keys retained");
        assertTrue(src.contains("this.passwordField.getValue().isEmpty()") && src.contains("this.confirmField.getValue().isEmpty()"),
                "placeholder only while the field is empty (focused or not, never after text)");
        assertTrue(src.contains("this.contentX + 4, this.input1Y + 6") && src.contains("this.contentX + 4, this.input2Y + 6"),
                "manual placeholder at contentX+4, boxY+6");
        assertTrue(src.contains("colored(ClientLang.t(\"unilogin.gui.placeholder.password\"), VanillaUiLayout.HINT)"),
                "placeholder grey #808080 via ActiveTextCollector colored()");
        assertTrue(src.contains("Button.builder("), "all buttons use vanilla grey Button appearance");
        assertTrue(src.contains("this.font.width(switchLabel) + 16")
                        && src.contains("this.font.width(disconnectLabel) + 16")
                        && src.contains("VanillaUiLayout.secondaryWidths("),
                "secondary widths measured from font + 16 padding");
        assertTrue(src.contains("VanillaUiLayout.STATUS_Y") && src.contains("drawStatusLine("),
                "bottom status line at y~207");
        assertTrue(src.contains("unilogin.gui.label.countdown") && src.contains("unilogin.gui.label.remainingAttempts"));
        assertFalse(src.contains("Time left:") || src.contains("Attempts left:"), "no hard-coded English status");
        assertTrue(src.contains("drawEye(") && src.contains("0xFFFF5555"), "vanilla grey eye + red hidden slash");
        assertTrue(src.contains("isEscape()") && src.contains("isConfirmation()") && src.contains("isCycleFocus()"),
                "Esc modal / Enter submit / Tab cycle retained");
        assertTrue(src.contains("public boolean shouldCloseOnEsc()") && src.contains("return false;"));
        assertTrue(src.contains("onSubmit()") && src.contains("toggleVisibility(") && src.contains("rebuildWidgets()"));
        assertTrue(src.contains("this.passwordField.setValue(\"\")") && src.contains("this.confirmField.setValue(\"\")"));
        assertTrue(src.contains("setMaxLength(128)"), "existing password limit retained");
        assertTrue(src.contains("ClientAuthState.errorKey") && src.contains("ClientAuthState.noticeKey"),
                "inline error/notice rows present");
        assertTrue(src.contains("extractRenderState(GuiGraphicsExtractor"), "26.4.1 extractRenderState render path");
    }

    @Test
    void hudUsesGoldBoldTitleAndNonBoldLegacySubtitleActionbar() throws Exception {
        String srv = src("src/main/java/io/github/codfish789/unilogin/forge/UniLoginServer.java");
        int a = srv.indexOf("private Component reminderTitleComponent");
        assertTrue(a > 0, "reminderTitleComponent present");
        int b = srv.indexOf("private Component reminderSubtitleComponent", a);
        String titleMethod = srv.substring(a, b > 0 ? b : srv.length());
        assertTrue(titleMethod.contains("HUD_TITLE_GOLD"), "title gold #FFAA00");
        assertTrue(titleMethod.contains(".withBold(true)"), "title stays bold");
        assertTrue(titleMethod.contains("\"[\" + \" \" + word + \" \" + \"]\""),
                "full [ Register ] / [ Login ] including brackets is one gold run");
        assertFalse(titleMethod.contains("gradientRgb") || titleMethod.contains("TITLE_FROM_RGB")
                        || titleMethod.contains("TITLE_OPEN_BRACKET_RGB"),
                "no aurora gradient in HUD title anymore");
        I18n t = i18n();
        for (String loc : I18n.BUILTIN_LOCALES) {
            Map<String, String> m = t.builtinDictionary(loc);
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
                plain(t, "en_us", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("剩余时间：60 秒  ·  剩余次数：3",
                plain(t, "zh_cn", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("/register <password> <confirm>", plain(t, "en_us", "unilogin.reminder.subtitle.register"));
        assertEquals("/login <password>", plain(t, "en_us", "unilogin.reminder.subtitle.login"));
    }

    @Test
    void chatCopyAndPaletteMatchVanillaV2SamplesWithoutHexOrAurora() {
        I18n t = i18n();
        assertEquals(REF, t.builtinDictionary("en_us").get("unilogin.chat.prefix"));
        for (String loc : I18n.BUILTIN_LOCALES) {
            for (Map.Entry<String, String> e : t.builtinDictionary(loc).entrySet()) {
                assertFalse(e.getValue().contains("&#"), loc + " must not use hex tokens: " + e.getKey());
                assertFalse(e.getValue().contains("aurora"), loc + " must not use aurora: " + e.getKey());
            }
            String err = t.builtinDictionary(loc).get("unilogin.error.invalid_password");
            assertTrue(err.contains("{attempts}") && err.contains("&c") && err.contains("&6"),
                    loc + " invalid_password red + gold attempts: " + err);
        }
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.",
                plainChat(chatLine(t, "en_us", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] 尚未注册，请使用 /register <密码> <确认密码>。",
                plainChat(chatLine(t, "zh_cn", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]",
                plainChat(chatLine(t, "en_us", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] 请登录：/login <密码>。 [窗口登录]",
                plainChat(chatLine(t, "zh_cn", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                plainChat(chatLine(t, "en_us", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("[UniLogin] 仍未注册（剩余 42 秒），请使用 /register <密码> <确认密码>。",
                plainChat(chatLine(t, "zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("Incorrect password. 2 attempts left.",
                plain(t, "en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("密码错误，还可尝试 2 次。", plain(t, "zh_cn", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                plainChat(chatLine(t, "en_us", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] 登录成功，欢迎回来！",
                plainChat(chatLine(t, "zh_cn", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] Logged out.", plainChat(chatLine(t, "en_us", "unilogin.chat.logout.success")));
        assertEquals("[UniLogin] 已登出。", plainChat(chatLine(t, "zh_cn", "unilogin.chat.logout.success")));
        // Palette anchors: yellow guide, green command, gray args, gold number, red error, aqua clickable.
        String reg = chatLine(t, "en_us", "unilogin.chat.guide.register");
        assertTrue(reg.contains("&eNot registered. Use &a/register &7<password> <confirm>&e."), "guide palette: " + reg);
        String err = t.format("en_us", "unilogin.error.invalid_password", Map.of("attempts", 2));
        assertTrue(err.startsWith("&cIncorrect password. &6") && err.contains("&c attempts left."), "error palette: " + err);
        String btn = t.format("en_us", "unilogin.chat.button.gui", Map.of());
        assertTrue(btn.startsWith("&b[[[Window login]|/login gui]]"), "clickable [Window login] aqua: " + btn);
        String logout = chatLine(t, "en_us", "unilogin.chat.logout.success") + "  " + btn;
        assertTrue(logout.contains("&aLogged out.") && logout.contains("&b[[[Window login]|/login gui]]"),
                "logout palette/clickable: " + logout);
    }

    @Test
    void serverAppliesChatPrefixAttemptsAndTwoSpaceLogoutButton() throws Exception {
        String srv = src("src/main/java/io/github/codfish789/unilogin/forge/UniLoginServer.java");
        assertTrue(srv.contains("static String withChatPrefix(String text)"));
        assertTrue(srv.contains("startsWith(\"[UniLogin]\")"), "no duplicate prefix when template already has it");
        assertTrue(srv.contains("return \"&8[&bUniLogin&8]&r \" + text;"), "legacy vanilla prefix");
        assertTrue(srv.contains("ChatFx.render(withChatPrefix(raw), i18n, loc)"), "chat() applies the prefix");
        assertTrue(srv.contains("tmpl.contains(\"{attempts}\")") && srv.contains("!all.containsKey(\"attempts\")")
                        && srv.contains("ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts)"),
                "missing attempts args are filled from the session (no literal placeholder leaks)");
        assertTrue(srv.contains("line = line + \"  \" + button;"), "two spaces before [Window login]");
        String cs = src("src/main/java/io/github/codfish789/unilogin/forge/client/ClientAuthState.java");
        assertTrue(cs.contains("args.put(\"attempts\", Math.max(0, remainingAttempts));"),
                "GUI error args feed the real remaining attempts for invalid_password");
    }

    @Test
    void default60SecondsAnd3AttemptsRemainUnchanged() {
        UniLoginConfig c = UniLoginConfig.defaults();
        assertEquals(60, c.protocol.authTimeoutSeconds);
        assertEquals(3, c.auth.maxFailuresPerConnection);
        assertNotNull(i18n().builtinDictionary("en_us").get("unilogin.gui.label.countdown"));
    }

    @Test
    void registerAndLoginBothShowStatusAttempts() throws Exception {
        String src = src("src/main/java/io/github/codfish789/unilogin/forge/client/LoginScreen.java");
        assertTrue(src.contains("if (ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts())) {"),
                "status line must show Attempts left on both Login and Register when the count is real");
        int status = src.indexOf("private void drawStatusLine");
        int statusEnd = src.indexOf("private ", status + 10);
        String statusBody = status > 0 && statusEnd > status ? src.substring(status, statusEnd) : "";
        assertFalse(statusBody.contains("registerLayout"), "no Login-only gate inside drawStatusLine");
        assertTrue(status > 0 && src.indexOf("unilogin.gui.label.remainingAttempts") > status,
                "drawStatusLine renders remainingAttempts");
    }

}
