package io.github.codfish789.unilogin.core.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.i18n.I18n;

import org.junit.Test;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Vanilla UI style v2 rollout: native dirt background, plain white 1x heading, vanilla grey
 * buttons / black fields / 20x20 eye, bottom status line, gold-bold HUD title, non-bold
 * subtitle/actionbar, legacy chat prefix/palette and en/zh six-sample copy.
 */
public class VanillaUiPilotTest {
    private static final String REF = "&8[&bUniLogin&8]&r ";
    private static final String[] LOCALES = {
            "de_de", "en_us", "es_es", "fr_fr", "ja_jp", "ko_kr", "pt_br", "ru_ru", "zh_cn", "zh_tw"
    };
    private static final Set<String> ALLOWED_GUI = new HashSet<String>(Arrays.asList("/login gui", "/unilogin gui"));

    private static String readText(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static JsonObject loadLocaleJson(String loc) throws Exception {
        InputStream in = VanillaUiPilotTest.class.getResourceAsStream("/assets/unilogin/i18n/" + loc + ".json");
        assertNotNull("missing locale resource " + loc, in);
        try {
            InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8);
            try {
                return new JsonParser().parse(r).getAsJsonObject();
            } finally {
                r.close();
            }
        } finally {
            in.close();
        }
    }

    private static I18n loadI18n() throws Exception {
        File dir = new File("build/test-db/vanilla-" + System.nanoTime());
        dir.mkdirs();
        return I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
    }

    private static String plainChat(I18n i18n, String loc, String key, Map<String, String> ph) {
        return I18n.stripFormatting(i18n.renderChat(loc, key, ph).plain());
    }

    private static Map<String, String> guiPh(I18n i18n, String loc) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("guiButton", i18n.rawButton(loc));
        return ph;
    }

    private static String actionbarPlain(String loc, int seconds, int attempts) {
        JsonObject o;
        try {
            o = loadLocaleJson(loc);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return I18n.stripFormatting(o.get("unilogin.reminder.actionbar").getAsString()
                .replace("{seconds}", Integer.toString(seconds))
                .replace("{attempts}", Integer.toString(attempts)));
    }

    @Test
    public void paletteAndLayoutAreNativeVanillaTokens() {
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
        assertEquals(207, VanillaUiLayout.STATUS_Y);
        assertEquals(0, VanillaUiLayout.verticalOffset(240));
        assertEquals(60, VanillaUiLayout.verticalOffset(360));
        assertTrue("v2 reference rows fit 427x240 without overlap", VanillaUiLayout.referenceRowsFit());
    }

    @Test
    public void secondaryWidthsHonourMeasuredTextPlus16And158By78Sample() {
        int[] sample = VanillaUiLayout.secondaryWidths(240, 4, 150, 70);
        assertTrue("approved 158 / 78 sample: " + Arrays.toString(sample), Arrays.equals(new int[]{158, 78}, sample));
        assertEquals(240, sample[0] + sample[1] + 4);
        assertTrue(sample[0] >= 150 && sample[1] >= 70);
        int[] crowded = VanillaUiLayout.secondaryWidths(240, 4, 200, 120);
        assertTrue("never truncate labels: " + Arrays.toString(crowded), crowded[0] >= 200 && crowded[1] >= 120);
        assertEquals(200 + 120 + 4, crowded[0] + crowded[1] + 4);
        for (int swMin : new int[]{80, 120, 150, 158, 170}) {
            for (int dMin : new int[]{50, 70, 78, 90, 100}) {
                int[] w = VanillaUiLayout.secondaryWidths(240, 4, swMin, dMin);
                assertTrue("Switch label width >= font.width+16: " + Arrays.toString(w), w[0] >= swMin);
                assertTrue("Disconnect width >= font.width+16: " + Arrays.toString(w), w[1] >= dMin);
                assertTrue(w[0] + w[1] + 4 >= Math.min(240, swMin + dMin + 4));
            }
        }
    }

    @Test
    public void screenSourceIsVanillaNativeAndKeepsAllBehavior() throws Exception {
        String src = readText("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        assertTrue("vanilla dirt menu background (no dark scrim)", src.contains("drawDefaultBackground();") && src.contains("drawBackground(0);"));
        assertFalse("no old dark scrim/card/aurora/custom button colours", src.contains("drawGradientRect") || src.contains("0xD0101018") || src.contains("0xC8101010")
                        || src.contains("0xFF3B4658") || src.contains("0xFF5A6A82") || src.contains("0xFF8FA3BF")
                        || src.contains("0xFF2E2E38") || src.contains("0xFF6E6E82")
                        || src.contains("050A14") || src.contains("0F172A") || src.contains("22D3EE"));
        assertTrue("native vanilla grey buttons", src.contains("new GuiButton("));
        assertTrue("legacy FontRenderer text APIs retained", src.contains("this.fontRendererObj") || src.contains("this.fontRenderer"));
        assertTrue("v2 layout metrics", src.contains("VanillaUiLayout.CONTENT_W") && src.contains("VanillaUiLayout.INPUT_W")
                        && src.contains("VanillaUiLayout.EYE_SIZE") && src.contains("VanillaUiLayout.EYE_GAP"));
        assertTrue("vanilla black fill / light-grey field border", src.contains("0xFFA0A0A0") && src.contains("0xFF000000"));
        assertTrue("white input text + #808080 placeholder", src.contains("0xFFFFFFFF") && src.contains("0xFF808080"));
        assertTrue("localized placeholders present", src.contains("unilogin.gui.placeholder.password")
                        && src.contains("unilogin.gui.placeholder.confirmPassword"));
        assertTrue("20x20 vanilla grey eye button + code-drawn light eye/red hidden slash", src.contains("drawEye(") && src.contains("0xFFFF5555") && src.contains("super.drawButton("));
        assertTrue("secondary widths measured from font + 16 padding", src.contains("getStringWidth(switchLabel) + 16")
                        && src.contains("getStringWidth(disconnectLabel) + 16")
                        && src.contains("VanillaUiLayout.secondaryWidths("));
        assertTrue("bottom status line at y=207 reference", src.contains("VanillaUiLayout.STATUS_Y") && src.contains("drawStatusLine("));
        assertTrue(src.contains("unilogin.gui.label.countdown") && src.contains("unilogin.gui.label.remainingAttempts"));
        assertFalse("no hard-coded English status", src.contains("Time left:") || src.contains("Attempts left:"));
        assertTrue("Esc modal / Tab cycle / Enter+numpad submit retained", src.contains("keyCode == 1") && src.contains("keyCode == 15")
                        && src.contains("keyCode == 28 || keyCode == 156"));
        assertTrue(src.contains("boolean doesGuiPauseGame()") && src.contains("return false;"));
        assertTrue("typing, 128-char limit, submit, clear, result refresh and close clearing retained", src.contains("textboxKeyTyped(") && src.contains("setMaxStringLength(128)")
                        && src.contains("doSubmit()") && src.contains("clearFields()")
                        && src.contains("onResult()") && src.contains("onGuiClosed()"));
        assertTrue("vanilla fields + fitted non-overlapping error/notice lines", src.contains("drawField(") && src.contains("drawFittedCentered("));
    }

    @Test
    public void hudUsesGoldBoldTitleAndNonBoldLegacySubtitleActionbar() throws Exception {
        String runtime = readText("src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java");
        int t = runtime.indexOf("reminderTitleComponent(AuthSession s)");
        assertTrue("HUD title builder present", t > 0);
        int sub = runtime.indexOf("reminderSubtitleComponent(AuthSession s", t);
        String titleMethod = runtime.substring(t, sub < 0 ? runtime.length() : sub);
        assertTrue("full [ Register ] / [ Login ] title", titleMethod.contains("[ \" + word + \" ]") || titleMethod.contains("\"[ \" + word + \" ]\""));
        assertTrue("single gold title colour", titleMethod.contains("TextFormatting.GOLD") || titleMethod.contains("TITLE_COLOR_NAME"));
        assertTrue("title stays bold", titleMethod.contains("setBold(Boolean.TRUE)") || titleMethod.contains("TITLE_COLOR_NAME, true"));
        assertFalse("no gradient/aurora in HUD title anymore", titleMethod.contains("AQUA") || titleMethod.contains("LIGHT_PURPLE")
                        || titleMethod.contains("DARK_AQUA") || titleMethod.contains("titleColorName")
                        || titleMethod.contains("palette"));

        // 1.9.4-1.11.2 carry the pure ReminderStyle policy; 1.12.2 uses TextFormatting directly.
        String style = null;
        try {
            style = readText("src/main/java/io/github/codfish789/unilogin/core/ReminderStyle.java");
        } catch (Exception ignored) {
            // 1.12.2 has no ReminderStyle class (uses UxPolicy)
        }
        if (style != null) {
            assertTrue("ReminderStyle gold constant", style.contains("TITLE_COLOR_NAME = \"gold\""));
            assertFalse("legacy gradient palette removed", style.contains("dark_aqua") || style.contains("light_purple"));
        }

        for (String loc : LOCALES) {
            JsonObject o = loadLocaleJson(loc);
            String sr = o.get("unilogin.reminder.subtitle.register").getAsString();
            String sl = o.get("unilogin.reminder.subtitle.login").getAsString();
            String ab = o.get("unilogin.reminder.actionbar").getAsString();
            assertFalse(loc + " subtitle register must not be bold: " + sr, sr.contains("&l"));
            assertFalse(loc + " subtitle login must not be bold: " + sl, sl.contains("&l"));
            assertFalse(loc + " actionbar must not be bold: " + ab, ab.contains("&l"));
            assertTrue(loc + " subtitle register aqua command + gray args: " + sr, sr.startsWith("&b/register&r &7"));
            assertTrue(loc + " subtitle login aqua command + gray args: " + sl, sl.startsWith("&b/login&r &7"));
            assertTrue(loc + " actionbar gray labels/gold numbers/dark-gray dot: " + ab,
                    ab.contains("&7") && ab.contains("&6") && ab.contains("&8"));
        }
        assertEquals("Time left: 60s \u00b7 Attempts left: 3", actionbarPlain("en_us", 60, 3));
        assertEquals("\u5269\u4f59\u65f6\u95f4\uff1a60 \u79d2 \u00b7 \u5269\u4f59\u6b21\u6570\uff1a3", actionbarPlain("zh_cn", 60, 3));
    }

    @Test
    public void chatCopyAndPaletteMatchVanillaV2SamplesWithoutHexOrAurora() throws Exception {
        JsonObject en = loadLocaleJson("en_us");
        JsonObject zh = loadLocaleJson("zh_cn");
        assertEquals(169, en.entrySet().size());
        for (String loc : LOCALES) {
            JsonObject o = loadLocaleJson(loc);
            assertEquals("key parity " + loc, 169, o.entrySet().size());
            assertEquals(loc + " original legacy prefix", REF, o.get("unilogin.chat.prefix").getAsString());
            for (Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
                String v = e.getValue().getAsString();
                assertFalse(loc + " must not use hex tokens: " + e.getKey(), v.contains("&#"));
                assertFalse(loc + " must not use aurora: " + e.getKey(), v.contains("aurora"));
                assertFalse(loc + " must not contain &l: " + e.getKey(), v.contains("&l"));
            }
            String err = o.get("unilogin.error.invalid_password").getAsString();
            assertTrue(loc + " invalid_password red + gold attempts: " + err,
                    err.contains("{attempts}") && err.contains("&c") && err.contains("&6"));
            assertFalse(loc + " invalid_password must rely on auto-prefix: " + err, err.contains("{prefix}"));
        }
        assertEquals("{prefix}&eNot registered. Use &a/register &7<password> <confirm>&e.",
                en.get("unilogin.chat.guide.register").getAsString());
        assertEquals("{prefix}&ePlease log in: &a/login &7<password>&e. {guiButton}",
                en.get("unilogin.chat.guide.login").getAsString());
        assertEquals("&cIncorrect password. &6{attempts}&c attempts left.",
                en.get("unilogin.error.invalid_password").getAsString());
        assertEquals("{prefix}&aLogin successful. Welcome back!",
                en.get("unilogin.chat.login.success").getAsString());
        String logoutRaw = en.get("unilogin.chat.logout.success").getAsString();
        assertTrue("logout keeps the vanilla legacy palette", logoutRaw.startsWith("{prefix}&aLogged out."));
        assertTrue("clickable [Window login] aqua", en.get("unilogin.chat.button.gui").getAsString().startsWith("&b[[[Window login]|/login gui]]"));

        I18n i18n = loadI18n();
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.",
                plainChat(i18n, "en_us", "unilogin.chat.guide.register", Collections.<String, String>emptyMap()));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]",
                plainChat(i18n, "en_us", "unilogin.chat.guide.login", guiPh(i18n, "en_us")));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                plainChat(i18n, "en_us", "unilogin.chat.guide.reminderRegister",
                        Collections.singletonMap("seconds", "42")));
        assertEquals("Incorrect password. 2 attempts left.",
                i18n.plain("en_us", "unilogin.error.invalid_password",
                        Collections.singletonMap("attempts", "2")));
        assertEquals("\u5bc6\u7801\u9519\u8bef\uff0c\u8fd8\u53ef\u5c1d\u8bd5 2 \u6b21\u3002",
                i18n.plain("zh_cn", "unilogin.error.invalid_password",
                        Collections.singletonMap("attempts", "2")));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                plainChat(i18n, "en_us", "unilogin.chat.login.success", Collections.<String, String>emptyMap()));
        String logoutPlain = plainChat(i18n, "en_us", "unilogin.chat.logout.success",
                guiPh(i18n, "en_us"));
        assertTrue("logout plain: " + logoutPlain, logoutPlain.startsWith("[UniLogin] Logged out."));
        if (logoutRaw.contains("{guiButton}")) {
            assertTrue("clickable logout button preserved: " + logoutPlain, logoutPlain.contains("[Window login]"));
        }
        // zh_cn guide copy is aligned to the same six samples / legacy palette.
        assertEquals("{prefix}&e\u8bf7\u767b\u5f55\uff1a&a/login &7<\u5bc6\u7801>&e\u3002 {guiButton}",
                zh.get("unilogin.chat.guide.login").getAsString());
        assertEquals("&c\u5bc6\u7801\u9519\u8bef\uff0c\u8fd8\u53ef\u5c1d\u8bd5 &6{attempts}&c \u6b21\u3002",
                zh.get("unilogin.error.invalid_password").getAsString());
    }

    @Test
    public void chatPrefixIsGuaranteedForMissingPrefixWithoutDoublingOrBreakingButtons() throws Exception {
        I18n i18n = loadI18n();
        Map<String, String> attempts = Collections.singletonMap("attempts", "2");
        I18n.Message err = i18n.renderChat("en_us", "unilogin.error.invalid_password", attempts);
        String errPlain = I18n.stripFormatting(err.plain());
        assertTrue("missing prefix gets [UniLogin]: " + errPlain, errPlain.startsWith("[UniLogin] "));
        assertEquals("no double prefix", 1, occurrences(errPlain, "[UniLogin]"));
        assertTrue(errPlain.contains("Incorrect password. 2 attempts left."));
        assertFalse("no leaked placeholder", errPlain.contains("{attempts}") || errPlain.contains("{prefix}"));
        boolean red = false, gold = false, grayPrefix = false, aqua = false;
        for (I18n.Span sp : err.spans) {
            if ("red".equals(sp.color)) {
                red = true;
            }
            if (!sp.bold && "gold".equals(sp.color) && sp.text.contains("2")) {
                gold = true;
            }
            if ("dark_gray".equals(sp.color) && sp.text.contains("[")) {
                grayPrefix = true;
            }
            if ("aqua".equals(sp.color) && sp.text.contains("UniLogin")) {
                aqua = true;
            }
        }
        assertTrue("error red spans", red);
        assertTrue("attempts gold non-bold", gold);
        assertTrue("prefix gray brackets", grayPrefix);
        assertTrue("prefix aqua UniLogin", aqua);
        // Console / non-player render path does not get the in-game prefix.
        String rawErr = I18n.stripFormatting(i18n.render("en_us", "unilogin.error.invalid_password", attempts).plain());
        assertFalse("console/non-player path stays unprefixed", rawErr.startsWith("[UniLogin]"));

        I18n.Message guide = i18n.renderChat("en_us", "unilogin.chat.guide.login", guiPh(i18n, "en_us"));
        String guidePlain = I18n.stripFormatting(guide.plain());
        assertEquals("existing {prefix} must not be duplicated", 1, occurrences(guidePlain, "[UniLogin]"));
        assertTrue(guidePlain.contains("Please log in: /login <password>. [Window login]"));
        assertFalse(guidePlain.contains("[["));
        boolean clickable = false;
        for (I18n.Span sp : guide.spans) {
            if ("/login gui".equals(sp.clickCommand) && sp.text.contains("[Window login]")) {
                clickable = true;
                assertNotNull(sp.hoverText);
            }
        }
        assertTrue("clickable [Window login] preserved after prefixing", clickable);

        String logoutRaw = i18n.raw("en_us", "unilogin.chat.logout.success");
        I18n.Message logout = i18n.renderRawChat("en_us", "&cCustom error", Collections.<String, String>emptyMap());
        String out = I18n.stripFormatting(logout.plain());
        assertTrue("raw chat template gets prefix: " + out, out.startsWith("[UniLogin] "));
        assertEquals(1, occurrences(out, "[UniLogin]"));
        assertNotNull(logoutRaw);

        // Source: player send paths use renderChat/renderRawChat; console reply path stays un-prefixed.
        String runtime = readText("src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java");
        assertTrue(runtime.contains("cs.player != null ? i18n.renderChat(locale, key, ph)"));
        assertTrue(runtime.contains(": i18n.render(locale, key, ph);"));
        assertTrue(runtime.contains("I18n.Message m = i18n.renderChat(locale, key, ph);"));
        if (new File("src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java").isFile()
                && runtime.contains("sendRawChat(")) {
            assertTrue(runtime.contains("i18n.renderRawChat(effectiveLocale(s), template,"));
        }
        String i18nSrc = readText("src/main/java/io/github/codfish789/unilogin/i18n/I18n.java");
        assertTrue("auto-prefix helper preserves spans/clicks without duplicating", i18nSrc.contains("ensureChatPrefix(")
                        && i18nSrc.contains("plain.startsWith(\"[UniLogin]\")")
                        && i18nSrc.contains(".append(message)"));
    }

    @Test
    public void legacyLangAndBothErrorCallersPassAttempts() throws Exception {
        File enLang = new File("src/main/resources/assets/unilogin/lang/en_US.lang");
        if (!enLang.isFile()) {
            enLang = new File("src/main/resources/assets/unilogin/lang/en_us.lang");
        }
        assertTrue("legacy en .lang exists", enLang.isFile());
        String lang = new String(Files.readAllBytes(enLang.toPath()), StandardCharsets.UTF_8);
        assertTrue("legacy GUI error shows attempts", lang.contains(
                "unilogin.error.invalid_password=Incorrect password. {attempts} attempts left."));
        File langDir = enLang.getParentFile();
        File[] files = langDir.listFiles();
        assertNotNull(files);
        for (File f : files) {
            if (!f.getName().endsWith(".lang")) {
                continue;
            }
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            assertFalse(f.getName() + " must not carry bold HUD templates", text.contains("&l"));
            assertTrue(f.getName() + " GUI invalid_password must have {attempts}",
                    text.contains("unilogin.error.invalid_password=") && text.contains("{attempts}"));
        }
        String client = readText("src/main/java/io/github/codfish789/unilogin/client/ClientRuntime.java");
        assertTrue("GUI AuthResult passes real attempts to errorPh",
                client.contains("ph.put(\"attempts\"") && client.contains("r.remainingAttempts"));
        String runtime = readText("src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java");
        assertTrue("chat command invalid_password passes real remaining attempts",
                runtime.contains("ph.put(\"attempts\", Integer.toString(remaining));"));
        assertTrue("chat error uses the player-prefixing render path",
                runtime.contains("i18n.renderChat(locale, key, ph)"));
    }

    @Test
    public void placeholderAndRulesMatchGuiTextSpec() throws Exception {
        String gui = readText("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        assertTrue("placeholder is manual #808080, no shadow, x+4/y+6",
                gui.contains("color = 0xFF808080")
                        && (gui.contains("this.fontRendererObj.drawString(display, x + 4, ty, color)")
                        || gui.contains("this.fontRenderer.drawString(display, x + 4, ty, color)"))
                        && gui.contains("int ty = y + (h - 8) / 2;"));
        assertFalse("no native suggestion/hint placeholder suffix",
                gui.contains("setSuggestion") || gui.contains("setHint") || gui.contains("setPlaceholder"));
        assertTrue("password + confirm placeholders drawn manually (empty field, focused or not)",
                gui.contains("drawField(pwField, revealPw, \"unilogin.gui.placeholder.password\"")
                        && gui.contains("drawField(confirmField, revealConfirm, \"unilogin.gui.placeholder.confirmPassword\""));
        assertTrue("rules line uses shadow=true and #AAAAAA",
                gui.contains("drawFittedCentered(rules, cx, this.rulesY, 0xFFAAAAAA, true);"));
        assertTrue("rules fit capped at 240 logical px",
                gui.contains("if (w <= VanillaUiLayout.CONTENT_W)")
                        && gui.contains("(float) VanillaUiLayout.CONTENT_W / (float) w"));
        assertTrue("error/notice remains shadowed at infoY",
                gui.contains("drawFittedCentered(info, cx, this.infoY, infoColor(), true);"));
        String en = readText("src/main/resources/assets/unilogin/i18n/en_us.json");
        assertTrue("en_us rules uses en dash {min}\u2013{max}",
                en.contains("Length {min}\u2013{max}; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?"));
        String lang = readText("src/main/resources/assets/unilogin/lang/en_US.lang");
        assertTrue("legacy lang rules uses en dash",
                lang.contains("unilogin.gui.label.passwordRules=Length {min}\u2013{max}; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?"));
    }
    private static int occurrences(String s, String needle) {
        int n = 0;
        int idx = 0;
        while ((idx = s.indexOf(needle, idx)) >= 0) {
            n++;
            idx += needle.length();
        }
        return n;
    }

    @Test
    public void registerStatusLineShowsRealRemainingAttempts() throws Exception {
        assertTrue("register shows real attempts 3", VanillaUiLayout.showAttempts(true, 3));
        assertTrue("register shows 0 attempts", VanillaUiLayout.showAttempts(true, 0));
        assertTrue("register shows 254 attempts", VanillaUiLayout.showAttempts(true, 254));
        assertFalse("register hides unknown 0xFF", VanillaUiLayout.showAttempts(true, 0xFF));
        assertFalse("register hides negative", VanillaUiLayout.showAttempts(true, -1));
        assertTrue("login still shows real attempts", VanillaUiLayout.showAttempts(false, 3));
        String gui = readText("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        assertTrue("status line shows attempts on Register too", gui.contains("if (showAttempts(registerForm())) {"));
        assertFalse("old login-only gate removed", gui.contains("!registerForm() && showAttempts(false)"));
        assertTrue("status line still uses the localized attempts label", gui.contains("\"unilogin.gui.label.remainingAttempts\""));
    }

    @Test
    public void longPasswordIsClippedToFittingTailAndGuiErrorsUseNumberlessLimit() throws Exception {
        int[] widths = new int[64];
        Arrays.fill(widths, 6);
        int tail = VanillaUiLayout.visibleTailStart(widths, VanillaUiLayout.INPUT_W - 8);
        assertEquals("34 six-px stars fit the 208px inner width; older chars scroll out", 64 - 34, tail);
        assertEquals("short passwords keep the exact old rendering (start 0)",
                0, VanillaUiLayout.visibleTailStart(new int[]{6, 6, 6}, VanillaUiLayout.INPUT_W - 8));
        assertEquals(0, VanillaUiLayout.visibleTailStart(null, 208));
        assertEquals(widths.length, VanillaUiLayout.visibleTailStart(widths, 0));
        assertEquals("caret before the tail window keeps a visible window from the caret",
                5, VanillaUiLayout.visiblePrefixEnd(widths, 0, 30));
        assertEquals(0, VanillaUiLayout.visiblePrefixEnd(widths, 0, 0));
        assertEquals(widths.length, VanillaUiLayout.visiblePrefixEnd(widths, 60, 30));

        String gui = readText("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        assertTrue("field text is drawn from the fitted window, not the untrimmed string",
                gui.contains("int maxTextWidth = Math.max(0, w - 8);")
                        && gui.contains("VanillaUiLayout.visibleTailStart(charWidths, maxTextWidth)")
                        && gui.contains("VanillaUiLayout.visiblePrefixEnd(charWidths, start, maxTextWidth)")
                        && gui.contains("String visible = display.substring(start, end);")
                        && gui.contains("this.fontRendererObj.drawString(visible, x + 4, ty, 0xFFFFFFFF);"));
        assertTrue("stars mask is unchanged and widths are measured for the display window",
                gui.contains("String display = reveal ? text : stars(text.length());")
                        && gui.contains("this.fontRendererObj.getStringWidth(display.substring(i, i + 1))"));
        assertTrue("caret uses the visible window and stays inside the field, clear of the eye button",
                gui.contains("getStringWidth(display.substring(start, Math.min(cursor, end)))")
                        && gui.contains("if (tx > x + w - 2) {")
                        && gui.contains("tx = x + w - 2;"));
        assertTrue("empty field still draws the grey placeholder and caret at x+4",
                gui.contains("display = ClientRuntime.tr(placeholderKey);")
                        && gui.contains("color = 0xFF808080;")
                        && gui.contains("Gui.drawRect(x + 4, y + 3, x + 5, y + h - 3, 0xFFFFFFFF);"));
        assertTrue("GUI maps the numbered chat limit key to the GUI-only template",
                gui.contains("\"unilogin.error.register_ip_limit\".equals(key)")
                        && gui.contains("key = \"unilogin.gui.error.register_ip_limit\";"));
        String client = readText("src/main/java/io/github/codfish789/unilogin/client/ClientRuntime.java");
        assertFalse("no fabricated limit=0 placeholder in GUI error state", client.contains("ph.put(\"limit\""));
        assertTrue("GUI error placeholders still fill millis/min/max/attempts/minutes",
                client.contains("ph.put(\"millis\", Integer.toString(r.retryAfterMs))")
                        && client.contains("ph.put(\"min\", Integer.toString(challenge == null ? 6 : challenge.minPasswordLength))")
                        && client.contains("ph.put(\"max\", Integer.toString(challenge == null ? 64 : challenge.maxPasswordLength))")
                        && client.contains("ph.put(\"attempts\"")
                        && client.contains("ph.put(\"minutes\""));
        assertTrue("local retry error fills {millis} before rendering",
                gui.contains("\"millis\", Long.toString(Math.max(1, ClientRuntime.retryUntil - now))"));
        for (String loc : LOCALES) {
            String lang = readText("src/main/resources/assets/unilogin/lang/" + (loc.substring(0, 2) + "_" + loc.substring(3).toUpperCase()) + ".lang");
            int key = lang.indexOf("unilogin.gui.error.register_ip_limit=");
            assertTrue(loc + " has the numberless GUI limit template", key >= 0);
            int lineEnd = lang.indexOf('\n', key);
            String line = lang.substring(key, lineEnd < 0 ? lang.length() : lineEnd);
            assertFalse(loc + " GUI limit template must not leak {limit}", line.contains("{limit}"));
            assertTrue(loc + " keeps the numbered chat template intact",
                    lang.contains("unilogin.error.register_ip_limit="));
        }
        assertTrue("success notice still fills chat {prefix}/{guiButton} with empty GUI values",
                client.contains("noticePh.put(\"prefix\", \"\")") && client.contains("noticePh.put(\"guiButton\", \"\")"));
    }
}
