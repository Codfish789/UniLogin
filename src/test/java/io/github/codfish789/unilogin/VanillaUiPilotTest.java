package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.I18n;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;

import org.junit.jupiter.api.Test;

/**
 * Vanilla-style UI rollout wave 2 for 1.21.x NeoForge (2026-12-27; scratch/ui-style-example-v2-vanilla):
 * native dirt menu background (renderMenuBackgroundTexture + flat 0xC0000000), plain white 1x heading, vanilla
 * EditBox/Button/eye, bottom status line, gold-bold HUD title, non-bold aqua/gray subtitle,
 * non-bold grey/gold actionbar, legacy chat palette and en/zh six-sample copy. No aurora/hex/custom
 * dark card.
 */
class VanillaUiPilotTest {
    private static final I18n TEXT = newText();
    private static final String REF = "&8[&bUniLogin&8]&r ";
    private static final String AUTH = "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java";
    private static final String SCREEN = "src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java";
    private static final String BOOTSTRAP = "src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java";
    private static final String I18N = "src/main/java/io/github/codfish789/unilogin/core/I18n.java";

    private static I18n newText() {
        List<String> invalid = new ArrayList<>();
        Config c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject(), invalid,
                org.slf4j.LoggerFactory.getLogger("UniLoginVanillaUiTest"));
        assertTrue(invalid.isEmpty(), "default config invalid: " + invalid);
        return new I18n(Path.of("").toAbsolutePath(), c);
    }

    private static Map<String, String> args(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static String plain(String loc, String key, String... kv) {
        return I18n.stripFormatting(TEXT.colored(loc, key, args(kv)));
    }

    /** Colored chat line with prefix + clickable [Window login] guiButton applied. */
    private static String chatLine(String loc, String key, String... kv) {
        Map<String, String> m = args(kv);
        m.put("guiButton", TEXT.template(loc, "unilogin.chat.button.gui"));
        return TEXT.colored(loc, key, m);
    }

    /** Visible chat text: colors stripped and [[label|command]] markers reduced to the label. */
    private static String visible(String colored) {
        String s = I18n.stripFormatting(colored);
        s = s.replaceAll("\\[\\[(.*?)\\|[^\\[\\]]*?\\]\\]", "$1");
        return s;
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Path.of(path)), StandardCharsets.UTF_8);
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
    }

    @Test
    void screenSourceIsVanillaNativeAndKeepsAllBehavior() throws Exception {
        String src = read(SCREEN);
        assertTrue(src.contains("public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick)")
                        && src.contains("Screen.renderMenuBackgroundTexture(g, DIRT_TEXTURE, 0, 0, 0.0F, 0.0F, this.width, this.height)")
                        && src.contains("textures/block/dirt.png")
                        && src.contains("g.fill(0, 0, this.width, this.height, 0xC0000000);"),
                "real dirt block texture tiled + flat 0xC0000000 darkening (MENU_BACKGROUND is only a dim layer)");
        assertFalse(src.contains("this.renderMenuBackground(g)") || src.contains("renderDirtBackground") || src.contains("renderPanorama") || src.contains("renderBlurredBackground"), "no dim-layer menu background/panorama/blur in 1.21.x");
        assertFalse(src.contains("0x050A14") || src.contains("0x0E7490")
                        || src.contains("0x22D3EE") || src.contains("aurora") || src.contains("UiStyle")
                        || src.contains("0xD0101018") || src.contains("0xFF101018"),
                "no dark scrim/card/aurora/custom teal-red buttons");
        assertFalse(src.contains("fillGradient"), "no gradient overlay; flat 0xC0000000 darkening only");
        assertTrue(src.contains("setBordered(true)") && src.contains("setTextColor(0xFF000000 | VanillaUiLayout.WHITE)"),
                "vanilla bordered EditBox + opaque white text (1.21.11 drawString needs ARGB)");
        assertTrue(src.contains("0xFF000000 | VanillaUiLayout.WHITE") && src.contains("0xFF000000 | r.color")
                        && src.contains("0xFF000000 | color"), "text draw calls use opaque ARGB colours");
        assertFalse(src.contains("setHint("), "no native EditBox hint (version-dependent focus/append)");
        assertFalse(src.contains("setSuggestion("), "no native EditBox suggestion (never append after typed text)");
        assertTrue(src.contains("this.passwordBox.getValue().isEmpty()") && src.contains("this.confirmBox.getValue().isEmpty()"),
                "manual placeholders shown only when the field is empty");
        assertTrue(src.contains("this.contentX + 4, this.passBoxY + 6") && src.contains("this.contentX + 4, this.confirmBoxY + 6"),
                "placeholders at contentX + 4, boxY + 6");
        assertTrue(src.contains("unilogin.gui.placeholder.password") && src.contains("unilogin.gui.placeholder.confirmPassword"),
                "placeholder i18n keys used");
        int superRender = src.indexOf("super.render(g, mouseX, mouseY, partialTick);");
        int placeholderIdx = src.indexOf("this.passwordBox.getValue().isEmpty()");
        assertTrue(superRender > 0 && placeholderIdx > superRender,
                "manual placeholders are drawn after field widgets (after super.render)");
        assertTrue(src.contains("this.passBoxY + 6, 0xFF000000 | VanillaUiLayout.HINT, false);")
                && src.contains("this.confirmBoxY + 6, 0xFF000000 | VanillaUiLayout.HINT, false);"),
                "grey #808080 placeholder, no shadow, opaque ARGB");
        assertTrue(src.contains("drawCenteredFit") && src.contains("VanillaUiLayout.RULES_GRAY") && src.contains("VanillaUiLayout.RED"),
                "rules/error fit-to-240 rendering and colours retained");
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
        assertTrue(src.contains("keyCode == 256") && src.contains("keyCode == 257") && src.contains("keyCode == 335")
                        && src.contains("keyCode == 258"),
                "Esc modal / Enter submit / Tab cycle retained");
        assertTrue(src.contains("public boolean shouldCloseOnEsc()") && src.contains("public boolean isPauseScreen()"));
        assertTrue(src.contains("onSubmit()") && src.contains("toggleVisibility(") && src.contains("updateForm("));
        assertTrue(src.contains("passwordBox.setValue(\"\")") && src.contains("confirmBox.setValue(\"\")"));
        assertTrue(src.contains("setMaxLength(128)"), "existing password limit retained");
        assertTrue(src.contains("setFormatter(") || src.contains("addFormatter("), "password masking formatter present");
        assertTrue(src.contains("localErrorKey") && src.contains("infoKey"), "inline error/notice rows present");
        assertTrue(src.contains("updateForm(int newForm)") && src.contains("onRegisteredOnly()")
                && src.contains("onServerError(boolean formChanged)"), "ClientBootstrap screen hooks retained");
        assertTrue(src.contains("ClientBootstrap.canSubmit("), "submit gating preserved");
    }

    @Test
    void hudUsesGoldBoldTitleAndNonBoldLegacySubtitleActionbar() throws Exception {
        String auth = read(AUTH);
        assertTrue(auth.contains("0xFFAA00"), "title gold #FFAA00");
        assertTrue(auth.contains(".withBold(true)"), "title stays bold");
        assertTrue(auth.contains("String full = \"[\" + \" \" + word + \" \" + \"]\""),
                "full [ Register ] / [ Login ] including brackets is one gold run");
        int gt = auth.indexOf("private Component reminderTitleComponent(");
        int sub = auth.indexOf("private Component reminderSubtitleComponent(", gt);
        assertTrue(gt > 0 && sub > gt, "reminderTitleComponent anchor");
        String titleMethod = auth.substring(gt, sub);
        assertFalse(titleMethod.contains("gradientRgb") || titleMethod.contains("TITLE_OPEN_BRACKET_RGB"),
                "no aurora gradient in HUD title anymore");
        for (String loc : I18n.BUILTIN_LOCALES) {
            String sr = TEXT.template(loc, "unilogin.reminder.subtitle.register");
            String sl = TEXT.template(loc, "unilogin.reminder.subtitle.login");
            String ab = TEXT.template(loc, "unilogin.reminder.actionbar");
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
                plain("en_us", "unilogin.reminder.actionbar", "seconds", "60", "attempts", "3"));
        assertEquals("\u5269\u4f59\u65f6\u95f4\uff1a60 \u79d2  \u00b7  \u5269\u4f59\u6b21\u6570\uff1a3",
                plain("zh_cn", "unilogin.reminder.actionbar", "seconds", "60", "attempts", "3"));
        assertEquals("/register <password> <confirm>", plain("en_us", "unilogin.reminder.subtitle.register"));
        assertEquals("/login <password>", plain("en_us", "unilogin.reminder.subtitle.login"));
    }

    @Test
    void chatCopyAndPaletteMatchVanillaV2SamplesWithoutHexOrAurora() {
        assertEquals(REF, TEXT.template("en_us", "unilogin.chat.prefix"));
        for (String loc : I18n.BUILTIN_LOCALES) {
            for (Map.Entry<String, String> e : TEXT.dictionary(loc).entrySet()) {
                assertFalse(e.getValue().contains("&#"), loc + " must not use hex tokens: " + e.getKey());
                assertFalse(e.getValue().contains("aurora"), loc + " must not use aurora: " + e.getKey());
            }
            String err = TEXT.template(loc, "unilogin.error.invalid_password");
            assertTrue(err.contains("{attempts}") && err.contains("&c") && err.contains("&6"),
                    loc + " invalid_password red + gold attempts: " + err);
        }
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.",
                visible(chatLine("en_us", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] \u5c1a\u672a\u6ce8\u518c\uff0c\u8bf7\u4f7f\u7528 /register <\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>\u3002",
                visible(chatLine("zh_cn", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]",
                visible(chatLine("en_us", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] \u8bf7\u767b\u5f55\uff1a/login <\u5bc6\u7801>\u3002 [\u7a97\u53e3\u767b\u5f55]",
                visible(chatLine("zh_cn", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                visible(chatLine("en_us", "unilogin.chat.guide.reminderRegister", "seconds", "42")));
        assertEquals("[UniLogin] \u4ecd\u672a\u6ce8\u518c\uff08\u5269\u4f59 42 \u79d2\uff09\uff0c\u8bf7\u4f7f\u7528 /register <\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>\u3002",
                visible(chatLine("zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", "42")));
        assertEquals("Incorrect password. 2 attempts left.",
                plain("en_us", "unilogin.error.invalid_password", "attempts", "2"));
        assertEquals("\u5bc6\u7801\u9519\u8bef\uff0c\u8fd8\u53ef\u5c1d\u8bd5 2 \u6b21\u3002",
                plain("zh_cn", "unilogin.error.invalid_password", "attempts", "2"));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                visible(chatLine("en_us", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] \u767b\u5f55\u6210\u529f\uff0c\u6b22\u8fce\u56de\u6765\uff01",
                visible(chatLine("zh_cn", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] Logged out.", visible(chatLine("en_us", "unilogin.chat.logout.success")));
        assertEquals("[UniLogin] \u5df2\u767b\u51fa\u3002", visible(chatLine("zh_cn", "unilogin.chat.logout.success")));
        String reg = chatLine("en_us", "unilogin.chat.guide.register");
        assertTrue(reg.contains("&eNot registered. Use &a/register &7<password> <confirm>&e."), "guide palette: " + reg);
        String err = TEXT.colored("en_us", "unilogin.error.invalid_password", args("attempts", "2"));
        assertTrue(err.startsWith("&cIncorrect password. &6") && err.contains("&c attempts left."), "error palette: " + err);
        String btn = TEXT.template("en_us", "unilogin.chat.button.gui");
        assertTrue(btn.startsWith("&b[[[Window login]|/login gui]]"), "clickable [Window login] aqua: " + btn);
        String logout = chatLine("en_us", "unilogin.chat.logout.success") + "  " + btn;
        assertTrue(logout.contains("&aLogged out.") && logout.contains("&b[[[Window login]|/login gui]]"),
                "logout palette/clickable: " + logout);
    }

    @Test
    void authManagerAutoFillsAttemptsAndUsesTwoSpacesBeforeLogoutButton() throws Exception {
        String src = read(AUTH);
        assertTrue(src.contains("i18n.template(s.locale, key).contains(\"{attempts}\")")
                        && src.contains("!all.containsKey(\"attempts\")")
                        && src.contains("ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts)"),
                "missing attempts args are filled from the session (no literal placeholder leaks)");
        assertTrue(src.contains("I18n.withChatPrefix(i18n.colored(s.locale, key, all))"),
                "in-game chat path auto-prefixes messages without {prefix}");
        assertTrue(src.contains("line = line + \"  \" + i18n.template(s.locale, \"unilogin.chat.button.gui\");")
                        || src.contains("raw = raw + \"  \" + button;"),
                "two spaces before [Window login] in the logout line");
    }

    @Test
    void withChatPrefixIsLegacyVanillaAndDoesNotDuplicate() throws Exception {
        String err = "&cIncorrect password. &6{attempts}&c attempts left.";
        String out = I18n.withChatPrefix(err);
        assertEquals(PREFIX() + err, out);
        assertTrue(out.startsWith("&8[&bUniLogin&8]&r "), "missing prefix gets [UniLogin]: " + out);
        assertEquals(PREFIX() + "&eNot registered. Use &a/register &7<password> <confirm>&e.",
                I18n.withChatPrefix(PREFIX() + "&eNot registered. Use &a/register &7<password> <confirm>&e."),
                "existing prefix must not be duplicated");
        assertEquals("", I18n.withChatPrefix(""));
        assertEquals("", I18n.withChatPrefix(null));
        assertFalse(I18n.withChatPrefix(err).startsWith(PREFIX() + PREFIX()));
        String clickable = "&cIncorrect password. &b[[[Window login]|/login gui]]&r";
        String out2 = I18n.withChatPrefix(clickable);
        assertTrue(out2.startsWith(PREFIX()));
        assertTrue(out2.contains("[[[Window login]|/login gui]]"), "clickable marker preserved: " + out2);
        assertEquals("[UniLogin] x", I18n.withChatPrefix("[UniLogin] x"));
        String src = read(I18N);
        assertTrue(src.contains("public static String withChatPrefix(String text)"), "helper is a pure static on I18n (no MC types)");
    }

    private static String PREFIX() {
        return REF;
    }

    @Test
    void default60SecondsAnd3AttemptsRemainUnchanged() {
        Config c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject(), new ArrayList<>(),
                org.slf4j.LoggerFactory.getLogger("UniLoginVanillaUiTest"));
        assertEquals(60, c.authTimeoutSeconds);
        assertEquals(3, c.maxFailuresPerConnection);
        assertNotNull(TEXT.template("en_us", "unilogin.gui.label.countdown"));
    }

    @Test
    void guiInlineErrorsPersistAcrossRotatedChallengeAndLongTextScales() throws Exception {
        assertFalse(ClientViewPolicy.clearErrorOnChallenge(true), "failed AuthResult error survives the rotated Challenge");
        assertTrue(ClientViewPolicy.clearErrorOnChallenge(false), "normal/new-episode Challenge clears stale errors");
        String cb = read(BOOTSTRAP);
        assertTrue(cb.contains("private static boolean preserveErrorOnNextChallenge;"), "ClientBootstrap tracks the error hold");
        int hc = cb.indexOf("private static void handleChallenge(");
        int hr = cb.indexOf("private static void handleAuthResult(", hc);
        assertTrue(hc > 0 && hr > hc, "ClientBootstrap anchors");
        String challengeMethod = cb.substring(hc, hr);
        assertTrue(challengeMethod.contains("ClientViewPolicy.clearErrorOnChallenge(preserveErrorOnNextChallenge)"),
                "rotated Challenge must preserve the just-received server error");
        String authMethod = cb.substring(hr);
        int setErr = authMethod.indexOf("setError(AuthManager.errorKeyFor(r.code), params);");
        assertTrue(setErr > 0 && authMethod.indexOf("preserveErrorOnNextChallenge = true;", setErr) > setErr,
                "failed AuthResult holds its error for the next rotated Challenge");
        assertEquals("Incorrect password. 2 attempts left.",
                I18n.stripFormatting(TEXT.colored("en_us", "unilogin.error.invalid_password", Map.of("attempts", "2"))));
        assertEquals("Incorrect password. 1 attempts left.",
                I18n.stripFormatting(TEXT.colored("en_us", "unilogin.error.invalid_password", Map.of("attempts", "1"))));
        assertEquals(1.0f, VanillaUiLayout.fitScale(VanillaUiLayout.CONTENT_W), 0.0001f);
        assertEquals(0.5f, VanillaUiLayout.fitScale(VanillaUiLayout.CONTENT_W * 2), 0.0001f);
        assertTrue(VanillaUiLayout.fitScale(VanillaUiLayout.CONTENT_W * 3 / 2) < 1.0f, "long errors scale below 1x");
        String src = read(SCREEN);
        assertFalse(src.contains("plainSubstrByWidth"), "long inline errors must scale, never truncate");
        int fit = src.indexOf("private void drawCenteredFit(");
        assertTrue(fit > 0, "drawCenteredFit anchor");
        String fitMethod = src.substring(fit, Math.min(src.length(), fit + 1600));
        assertTrue(fitMethod.contains("VanillaUiLayout.fitScale("), "drawCenteredFit scales via fitScale");
        assertTrue(fitMethod.contains("pushPose") || fitMethod.contains("pushMatrix"), "drawCenteredFit uses pose scaling");
    }
}
