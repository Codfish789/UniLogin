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

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.fabric.ChatFx;

import org.junit.jupiter.api.Test;

/**
 * Vanilla-style UI v2 rollout (2026-12-27; scratch/ui-style-example-v2-vanilla): native dirt
 * menu background, plain white 1x heading, vanilla TextFieldWidget/ButtonWidget/eye, bottom
 * status line, gold-bold HUD title, non-bold aqua/gray subtitle, non-bold grey/gold actionbar,
 * legacy chat palette, auto prefix on un-prefixed chat lines and en/zh six-sample copy. No
 * aurora/hex/custom dark card.
 */
class VanillaUiPilotTest {
    private static final I18n TEXT = new I18n(UniLoginConfig.defaults(), Path.of("build/tmp-vanilla-ui-test"), s -> { }, s -> { });
    private static final String REF = "&8[&bUniLogin&8]&r ";

    private static java.util.Map<String, Object> argsMap(Object... kv) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static String plain(String loc, String key, Object... args) {
        return I18n.stripColors(TEXT.format(loc, key, argsMap(args)));
    }

    /** Chat line with [[label|/cmd]] markers reduced to the visible label (for copy assertions). */
    private static String plainChat(String loc, String key, Object... args) {
        return I18n.stripColors(chatLine(loc, key, args)).replaceAll("\\[\\[(.*?)\\|[^\\[\\]]*?\\]\\]", "$1");
    }

    private static String chatLine(String loc, String key, Object... args) {
        java.util.Map<String, Object> m = argsMap(args);
        m.put("prefix", TEXT.raw(loc, "unilogin.chat.prefix"));
        m.put("guiButton", TEXT.raw(loc, "unilogin.chat.button.gui"));
        return TEXT.format(loc, key, m);
    }

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Path.of(rel)), StandardCharsets.UTF_8);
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
        String src = src("src/main/java/io/github/codfish789/unilogin/fabric/client/LoginScreen.java");
        // 1.18.2: Screen.renderBackgroundTexture(0) tiles options_background.png (vanilla dirt,
        // darkened) in EVERY state; calling it directly avoids the in-world blur/darken gradient.
        assertTrue(src.contains("renderBackgroundTexture(0)"), "vanilla dirt menu background texture (1.18.2)");
        assertFalse(src.contains("fillGradient(") || src.contains("super.renderBackground("),
                "must not use the in-world darkening/blur gradient");
        assertFalse(src.contains("0xD0101018") || src.contains("0xFF2E2E38") || src.contains("0xFF9AE6A0")
                        || src.contains("0xFFFF6060") || src.contains("0xFF4A4A5A") || src.contains("0xFF24242C")
                        || src.contains("aurora") || src.contains("UiStyle"),
                "no dark scrim/panel/old teal-pink palette/aurora");
        assertTrue(src.contains("TextFieldWidget") && src.contains("setDrawsBackground(true)")
                        && src.contains("setEditableColor(VanillaUiLayout.WHITE)"), "vanilla bordered TextFieldWidget + white text");
        assertTrue(src.contains("unilogin.gui.placeholder.password") && src.contains("unilogin.gui.placeholder.confirmPassword")
                        && src.contains("VanillaUiLayout.HINT") && src.contains("getText().isEmpty()"),
                "1.18.2 manual #808080 placeholders (TextFieldWidget has no setPlaceholder API)");
        assertFalse(src.contains("setPlaceholder(") || src.contains("setHint(") || src.contains("setSuggestion("),
                "no native placeholder/hint/suggestion API");
        assertTrue(src.contains("0xFF000000 | VanillaUiLayout.HINT"), "opaque #808080 placeholder colour");
        assertFalse(src.contains("drawWithShadow(matrices, ClientLang.t(\"unilogin.gui.placeholder"),
                "placeholders must be drawn without shadow");
        assertTrue(src.contains("(this.passBoxY + 6)") && src.contains("(this.confirmBoxY + 6)") && src.contains("this.contentX + 4"),
                "placeholders at contentX+4, boxY+6");
        assertTrue(src.contains("new ButtonWidget("), "all buttons use vanilla grey ButtonWidget appearance");
        assertTrue(src.contains("this.textRenderer.getWidth(switchLabel) + 16")
                        && src.contains("this.textRenderer.getWidth(disconnectLabel) + 16")
                        && src.contains("VanillaUiLayout.secondaryWidths("),
                "secondary widths measured from font + 16 padding");
        assertTrue(src.contains("VanillaUiLayout.STATUS_Y") && src.contains("drawStatusLine("),
                "bottom status line at y~207");
        assertTrue(src.contains("unilogin.gui.label.countdown") && src.contains("unilogin.gui.label.remainingAttempts"));
        assertFalse(src.contains("Time left:") || src.contains("Attempts left:"), "no hard-coded English status");
        assertTrue(src.contains("drawEye(") && src.contains("0xFFFF5555"), "vanilla grey eye + red hidden slash");
        assertTrue(src.contains("ClickableWidget.WIDGETS_TEXTURE") && src.contains("getYImage(")
                        && src.contains("46 + yImage * 20"),
                "eye button uses the vanilla grey widgets.png button texture (same state rows)");
        assertTrue(src.contains("GLFW_KEY_ESCAPE") && src.contains("GLFW_KEY_ENTER")
                        && src.contains("GLFW_KEY_KP_ENTER") && src.contains("GLFW_KEY_TAB"),
                "Esc modal / Enter submit / Tab cycle retained");
        assertTrue(src.contains("public boolean shouldCloseOnEsc()") && src.contains("return false;"));
        assertTrue(src.contains("onSubmit()") && src.contains("forceClose()")
                && src.contains("this.init(this.client, this.width, this.height)"),
                "form switch rebuilds the widgets via Screen.init(client,width,height)");
        assertTrue(src.contains("this.passwordField.setText(\"\")") && src.contains("this.confirmField.setText(\"\")"));
        assertTrue(src.contains("setMaxLength(128)"), "existing password limit retained");
        assertTrue(src.contains("errorArgsWithAttempts()") || src.contains("errorArgs"), "inline error row present");
        assertTrue(src.contains("ClientAuthState.noticeKey != null"), "notice row present");
        assertFalse(src.contains("old text"), "sanity");
    }

    @Test
    void hudUsesGoldBoldTitleAndNonBoldLegacySubtitleActionbar() throws Exception {
        String server = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        int t = server.indexOf("private Text reminderTitleComponent");
        int end = server.indexOf("private Text reminderSubtitleComponent", t);
        String titleMethod = server.substring(t, end < 0 ? server.length() : end);
        assertTrue(titleMethod.contains("0xFFAA00"), "title gold #FFAA00");
        assertTrue(titleMethod.contains(".withBold(true)"), "title stays bold");
        assertTrue(titleMethod.contains("String full = \"[\" + \" \" + word + \" \" + \"]\""),
                "full [ Register ] / [ Login ] including brackets is one gold run");
        assertFalse(titleMethod.contains("gradientRgb") || titleMethod.contains("TITLE_OPEN_BRACKET_RGB"),
                "no aurora gradient in HUD title anymore");
        for (String loc : I18n.BUILTIN_LOCALES) {
            Map<String, String> m = TEXT.builtinDictionary(loc);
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
        assertEquals(REF, TEXT.builtinDictionary("en_us").get("unilogin.chat.prefix"));
        for (String loc : I18n.BUILTIN_LOCALES) {
            for (Map.Entry<String, String> e : TEXT.builtinDictionary(loc).entrySet()) {
                assertFalse(e.getValue().contains("&#"), loc + " must not use hex tokens: " + e.getKey());
                assertFalse(e.getValue().contains("aurora"), loc + " must not use aurora: " + e.getKey());
            }
            String err = TEXT.builtinDictionary(loc).get("unilogin.error.invalid_password");
            assertTrue(err.contains("{attempts}") && err.contains("&c") && err.contains("&6"),
                    loc + " invalid_password red + gold attempts: " + err);
        }
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.",
                plainChat("en_us", "unilogin.chat.guide.register"));
        assertEquals("[UniLogin] 尚未注册，请使用 /register <密码> <确认密码>。",
                plainChat("zh_cn", "unilogin.chat.guide.register"));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]",
                plainChat("en_us", "unilogin.chat.guide.login"));
        assertEquals("[UniLogin] 请登录：/login <密码>。 [窗口登录]",
                plainChat("zh_cn", "unilogin.chat.guide.login"));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                plainChat("en_us", "unilogin.chat.guide.reminderRegister", "seconds", 42));
        assertEquals("[UniLogin] 仍未注册（剩余 42 秒），请使用 /register <密码> <确认密码>。",
                plainChat("zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", 42));
        assertEquals("Incorrect password. 2 attempts left.",
                plain("en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("密码错误，还可尝试 2 次。", plain("zh_cn", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                plainChat("en_us", "unilogin.chat.login.success"));
        assertEquals("[UniLogin] 登录成功，欢迎回来！",
                plainChat("zh_cn", "unilogin.chat.login.success"));
        assertEquals("[UniLogin] Logged out.", plainChat("en_us", "unilogin.chat.logout.success"));
        assertEquals("[UniLogin] 已登出。", plainChat("zh_cn", "unilogin.chat.logout.success"));
        String reg = chatLine("en_us", "unilogin.chat.guide.register");
        assertTrue(reg.contains("&eNot registered. Use &a/register &7<password> <confirm>&e."), "guide palette: " + reg);
        String err = TEXT.format("en_us", "unilogin.error.invalid_password", java.util.Map.of("attempts", 2));
        assertTrue(err.startsWith("&cIncorrect password. &6") && err.contains("&c attempts left."), "error palette: " + err);
        String btn = TEXT.raw("en_us", "unilogin.chat.button.gui");
        assertTrue(btn.startsWith("&b[[[Window login]|/login gui]]"), "clickable [Window login] aqua: " + btn);
        String logout = chatLine("en_us", "unilogin.chat.logout.success") + "  " + btn;
        assertTrue(logout.contains("&aLogged out.") && logout.contains("&b[[[Window login]|/login gui]]"),
                "logout palette/clickable: " + logout);
    }

    @Test
    void chatPrefixAutoFillAndAttemptsArgsNeverLeak() throws Exception {
        assertEquals(REF + "&cIncorrect password. &6{attempts}&c attempts left.",
                ChatFx.withChatPrefix("&cIncorrect password. &6{attempts}&c attempts left."));
        String guide = REF + "&eNot registered. Use &a/register &7<password> <confirm>&e.";
        assertEquals(guide, ChatFx.withChatPrefix(guide), "existing prefix must not be duplicated");
        assertEquals(REF + "&aLogin successful.", ChatFx.withChatPrefix("&aLogin successful."));
        assertEquals("", ChatFx.withChatPrefix(""));
        assertEquals("", ChatFx.withChatPrefix(null));
        assertEquals("[UniLogin] x", ChatFx.withChatPrefix("[UniLogin] x"));
        String clickable = "&cIncorrect password. &b[[[Window login]|/login gui]]&r";
        String out = ChatFx.withChatPrefix(clickable);
        assertTrue(out.startsWith(REF) && out.contains("[[[Window login]|/login gui]]"), "clickable preserved: " + out);

        String server = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(server.contains("ChatFx.withChatPrefix(raw)"), "chat() applies auto prefix");
        assertTrue(server.contains("ChatFx.withChatPrefix(line)"), "logout line applies auto prefix");
        assertTrue(server.contains("ChatFx.withChatPrefix(rendered)"), "announcement applies auto prefix");
        assertTrue(server.contains("ChatFx.withChatPrefix(i18n.format(loc, key, reminderSecondsArgs(s)))"),
                "chat reminder applies auto prefix");
        assertTrue(server.contains("template.contains(\"{attempts}\")") && server.contains("base.containsKey(\"attempts\")")
                        && server.contains("filled.put(\"attempts\", attempts)"),
                "missing attempts args are filled from the session (no literal placeholder leaks)");
        assertTrue(server.contains("line = line + \"  \" + button"),
                "two spaces before [Window login] in the logout line");
        String state = src("src/main/java/io/github/codfish789/unilogin/fabric/client/ClientAuthState.java");
        assertTrue(state.contains("args.put(\"attempts\", Math.max(0, remainingAttempts))"),
                "GUI errorArgs carry the real remaining attempts for invalid_password");
        String commands = src("src/main/java/io/github/codfish789/unilogin/fabric/FabricCommands.java");
        assertTrue(commands.contains("ChatFx.withChatPrefix(raw)") && commands.contains("attemptsArgs("),
                "command feedback also gets the vanilla prefix + attempts fill (console stays unprefixed)");
    }

    @Test
    void default60SecondsAnd3AttemptsRemainUnchanged() {
        UniLoginConfig c = UniLoginConfig.defaults();
        assertEquals(60, c.protocol.authTimeoutSeconds);
        assertEquals(3, c.auth.maxFailuresPerConnection);
        assertNotNull(TEXT.builtinDictionary("en_us").get("unilogin.gui.label.countdown"));
    }
}
