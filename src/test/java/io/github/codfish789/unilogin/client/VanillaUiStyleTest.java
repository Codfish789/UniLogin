package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.i18n.I18n;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Vanilla UI style v2 (approved 2026-12-27): layout metrics, measured button widths,
 * dirt/vanilla screen source audit, and the approved en/zh chat/reminder palette.
 */
public class VanillaUiStyleTest {

    private static final Set<String> ALLOWED_GUI = new HashSet<String>(Arrays.asList("/login gui", "/unilogin gui"));

    private static I18n loadI18n() {
        File dir = new File("build/test-db/ui-v2-" + System.nanoTime());
        dir.mkdirs();
        return I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
    }

    private static String source(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get("src/main/java/io/github/codfish789/unilogin/" + rel)),
                StandardCharsets.UTF_8);
    }

    @Test
    public void approvedVanillaLayoutMetricsArePinned() {
        // 427x240 logical mock (854x480 at guiScale 2): title 22; register/login positions; status 207.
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
        assertEquals(0xFFAA00, UiTheme.HUD_TITLE_GOLD);
        assertEquals(0xAAAAAA, UiTheme.MUTED);
        assertEquals(0x555555, UiTheme.SEPARATOR);
        assertEquals(0x808080, UiTheme.PLACEHOLDER);
        assertEquals(0xFF5555, UiTheme.ERROR);
        assertEquals(0x55FF55, UiTheme.SUCCESS);
        assertEquals(0xFFFF55, UiTheme.NOTICE);
    }

    @Test
    public void secondaryButtonsUseMeasuredWidthPlusPaddingWithoutClipping() {
        int[] target = UiTheme.secondaryWidths(240, 4, 100, 45);
        assertEquals("switch sample target", 158, target[0]);
        assertEquals("disconnect sample target", 78, target[1]);
        assertEquals(240, target[0] + 4 + target[1]);

        int[] measured = UiTheme.secondaryWidths(240, 4, 130, 70);
        assertTrue("switch >= text width + 16", measured[0] >= 130 + 16);
        assertTrue("disconnect >= text width + 16", measured[1] >= 70 + 16);
        assertEquals(240, measured[0] + 4 + measured[1]);

        int[] overflow = UiTheme.secondaryWidths(240, 4, 150, 100);
        assertEquals(166, overflow[0]);
        assertEquals(116, overflow[1]);
        assertTrue("overflow explicitly reported, not clipped", overflow[0] + 4 + overflow[1] > 240);
    }

    @Test
    public void hudRestoresMatrixAndForgeDefaultsEvenIfDrawingThrows() throws Exception {
        String hud = source("client/ClientHudOverlay.java").replaceAll("(?m)//.*$", "").replaceAll("\\s+", " ");
        assertTrue("the title transform must be scoped", hud.contains("GL11.glPushMatrix(); try {"));
        assertTrue("the title must pop even on failure", hud.contains("finally { GL11.glPopMatrix(); }"));
        assertTrue("the background draw also changes GL state", hud.contains("try { Gui.drawRect(bandX1"));
        assertTrue("restore the Forge HUD state after any draw", hud.contains(
                "finally { GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F); GL11.glEnable(GL11.GL_BLEND); "
                        + "GL11.glEnable(GL11.GL_TEXTURE_2D); }"));
    }

    @Test
    public void guiAndHudSourceAreVanillaV2WithNoDarkThemeOrGradient() throws Exception {
        String gui = source("client/GuiUniLogin.java");
        assertTrue("1.7.10 real dirt menu surface (options_background.png via drawBackground(0))",
                gui.contains("this.drawBackground(0)"));
        assertTrue("native GuiTextField look", gui.contains("setEnableBackgroundDrawing(true)"));
        assertTrue("native white text with shadow", gui.contains("drawStringWithShadow"));
        assertTrue("bottom status line pinned", gui.contains("UiTheme.STATUS_Y"));
        assertTrue("measured secondary widths", gui.contains("UiTheme.secondaryWidths"));
        assertTrue("white native input text", gui.contains("setTextColor(UiTheme.WHITE)"));
        assertTrue("20x20 native grey eye button via native GuiButton draw", gui.contains("super.drawButton(mc, mouseX, mouseY)"));
        assertTrue("red slash hidden-state eye colour", gui.contains("UiTheme.EYE_RED"));
        for (String banned : new String[]{"drawGradientRect", "0xC8101010", "0xFF5A6A82", "0x3B4658", "0x4FC3F7",
                "22D3EE", "0xFFD166", "0xFF6B6B", "0xFFFF80"}) {
            assertFalse("vanilla v2 GUI must not use old dark-theme token: " + banned, gui.contains(banned));
        }

        String hud = source("client/ClientHudOverlay.java");
        assertTrue("vanilla v2 single gold bold HUD title", hud.contains("UiTheme.HUD_TITLE_GOLD"));
        assertTrue("vanilla v2 bracketed title helper", hud.contains("ReminderText.titleText"));
        for (String banned : new String[]{"GRADIENT", "0x2DD4BF", "0x38BDF8", "0x60A5FA", "0x818CF8", "0xA78BFA",
                "0xC084FC", "BRACKET_COLOR"}) {
            assertFalse("HUD title must not use aurora gradient token: " + banned, hud.contains(banned));
        }
    }

    @Test
    public void placeholderAndRulesMatchGuiTextSpec() throws Exception {
        String gui = source("client/GuiUniLogin.java");
        assertTrue("manual grey #808080 placeholder at x+4/y+6, no shadow",
                gui.contains("if (f.getText().isEmpty())")
                        && gui.contains("this.fontRendererObj.drawString(ClientRuntime.tr(placeholderKey),")
                        && gui.contains("f.xPosition + 4, f.yPosition + (UiTheme.INPUT_H - 8) / 2, UiTheme.PLACEHOLDER"));
        assertFalse("no native suggestion/hint placeholder suffix",
                gui.contains("setSuggestion") || gui.contains("setHint") || gui.contains("setPlaceholder"));
        assertTrue("password + confirm placeholder keys",
                gui.contains("unilogin.gui.placeholder.password") && gui.contains("unilogin.gui.placeholder.confirmPassword"));
        assertTrue("rules line uses shadow=true and muted colour",
                gui.contains("drawFittedCentered(rules, cx, rulesY, UiTheme.CONTENT_W, UiTheme.MUTED, true);"));
        assertTrue("rules fit capped at 240 logical px",
                gui.contains("float scale = maxWidth / (float) w;") && gui.contains("if (w <= maxWidth)") && UiTheme.CONTENT_W == 240);
        assertTrue("error/notice remains shadowed", gui.contains("drawFittedCentered(info, cx, infoY, UiTheme.CONTENT_W, infoColor(), true);"));
        String en = new String(Files.readAllBytes(Paths.get("src/main/resources/assets/unilogin/i18n/en_us.json")), StandardCharsets.UTF_8);
        assertTrue("en_us rules uses en dash", en.contains("Length {min}\u2013{max}; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?"));
        String lang = new String(Files.readAllBytes(Paths.get("src/main/resources/assets/unilogin/lang/en_US.lang")), StandardCharsets.UTF_8);
        assertTrue("legacy lang rules uses en dash", lang.contains("unilogin.gui.label.passwordRules=Length {min}\u2013{max}; allowed: letters, digits and _ . - ! @ # % ^ & * + = ?"));
    }
    @Test
    public void enAndZhVanillaCopyPaletteAndLegacyPrefixArePinned() {
        I18n i18n = loadI18n();
        for (String loc : I18n.BUILTIN_LOCALES) {
            assertEquals(loc + " keeps the original vanilla prefix", "&8[&bUniLogin&8]&r ",
                    i18n.raw(loc, "unilogin.chat.prefix"));
            assertFalse(loc + " subtitle register must not be bold",
                    i18n.raw(loc, "unilogin.reminder.subtitle.register").contains("&l"));
            assertFalse(loc + " subtitle login must not be bold",
                    i18n.raw(loc, "unilogin.reminder.subtitle.login").contains("&l"));
            String ab = i18n.raw(loc, "unilogin.reminder.actionbar");
            assertFalse(loc + " actionbar must not be bold", ab.contains("&l"));
            assertEquals("[ " + i18n.raw(loc, "unilogin.reminder.title.register") + " ]",
                    ReminderText.titleText(i18n.raw(loc, "unilogin.reminder.title.register")));
            assertEquals("[ " + i18n.raw(loc, "unilogin.reminder.title.login") + " ]",
                    ReminderText.titleText(i18n.raw(loc, "unilogin.reminder.title.login")));
            String inv = i18n.plain(loc, "unilogin.error.invalid_password",
                    Collections.singletonMap("attempts", "2"));
            assertTrue(loc + " invalid_password gets attempts: " + inv, inv.contains("2"));
            assertFalse(loc + " invalid_password leaked placeholder: " + inv, inv.contains("{attempts}"));
        }
        assertEquals("{prefix}&eNot registered. Use &a/register &7<password> <confirm>&e.",
                i18n.raw("en_us", "unilogin.chat.guide.register"));
        assertEquals("{prefix}&ePlease log in: &a/login &7<password>&e. {guiButton}",
                i18n.raw("en_us", "unilogin.chat.guide.login"));
        assertEquals("{prefix}&eNot registered yet (&659s&7 left)&e. Use &a/register &7<password> <confirm>&e.",
                i18n.raw("en_us", "unilogin.chat.guide.reminderRegister").replace("{seconds}", "59"));
        assertEquals("&cIncorrect password. &62&c attempts left.",
                i18n.raw("en_us", "unilogin.error.invalid_password").replace("{attempts}", "2"));
        assertEquals("Incorrect password.", i18n.raw("en_us", "unilogin.error.invalid_password_generic"));
        assertEquals("{prefix}&aLogin successful. Welcome back!", i18n.raw("en_us", "unilogin.chat.login.success"));
        assertEquals("{prefix}&aLogged out.&r {guiButton}", i18n.raw("en_us", "unilogin.chat.logout.success"));

        assertEquals("{prefix}&e\u8bf7\u767b\u5f55\uff1a&a/login &7<\u5bc6\u7801>&e\u3002 {guiButton}",
                i18n.raw("zh_cn", "unilogin.chat.guide.login"));
        assertEquals("{prefix}&e\u5c1a\u672a\u6ce8\u518c\uff0c\u8bf7\u4f7f\u7528 &a/register &7<\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>&e\u3002",
                i18n.raw("zh_cn", "unilogin.chat.guide.register"));
        assertEquals("&c\u5bc6\u7801\u9519\u8bef\uff0c\u8fd8\u53ef\u5c1d\u8bd5 &62&c \u6b21\u3002",
                i18n.raw("zh_cn", "unilogin.error.invalid_password").replace("{attempts}", "2"));
        assertEquals("{prefix}&a\u767b\u5f55\u6210\u529f\uff0c\u6b22\u8fce\u56de\u6765\uff01",
                i18n.raw("zh_cn", "unilogin.chat.login.success"));
        assertEquals("{prefix}&a\u5df2\u767b\u51fa\u3002&r {guiButton}", i18n.raw("zh_cn", "unilogin.chat.logout.success"));
    }

    @Test
    public void registerStatusLineShowsRemainingAttempts() throws Exception {
        String gui = source("client/GuiUniLogin.java");
        assertTrue("status line reads real server attempts", gui.contains("int attempts = ch == null ? 0xFF : ch.remainingAttempts;"));
        assertTrue("status line appends attempts for a real count", gui.contains("if (attempts != 0xFF && attempts >= 0) {"));
        assertTrue("status line localizes attempts label", gui.contains("\"unilogin.gui.label.remainingAttempts\""));
        assertFalse("old Register-only countdown gate removed", gui.contains("if (!registerForm()) {"));
    }

    @Test
    public void guiLimitErrorUsesNumberlessTemplateAndVanillaFieldHandlesLongPasswords() throws Exception {
        String gui = source("client/GuiUniLogin.java");
        assertTrue("GUI maps the numbered chat limit key to the GUI-only template",
                gui.contains("\"unilogin.error.register_ip_limit\".equals(key)")
                        && gui.contains("key = \"unilogin.gui.error.register_ip_limit\";"));
        assertTrue("1.7.10 keeps vanilla GuiTextField.drawTextBox() scrolling/clipping for long passwords",
                gui.contains("f.drawTextBox();") && gui.contains("f.setText(stars(real.length()));")
                        && !gui.contains("VanillaUiLayout.visibleTailStart"));
        String client = source("client/ClientRuntime.java");
        assertFalse("no fabricated limit=0 placeholder in GUI error state", client.contains("ph.put(\"limit\""));
        assertTrue("GUI error placeholders still fill millis/min/max/attempts/minutes",
                client.contains("ph.put(\"millis\", Integer.toString(r.retryAfterMs))")
                        && client.contains("ph.put(\"min\", Integer.toString(challenge == null ? 6 : challenge.minPasswordLength))")
                        && client.contains("ph.put(\"max\", Integer.toString(challenge == null ? 64 : challenge.maxPasswordLength))")
                        && client.contains("ph.put(\"attempts\"")
                        && client.contains("ph.put(\"minutes\""));
        assertTrue("local retry error fills {millis} before rendering",
                gui.contains("\"millis\", Long.toString(Math.max(1, ClientRuntime.retryUntil - now))"));
        assertTrue("success notice still fills chat {prefix}/{guiButton} with empty GUI values",
                client.contains("noticePh.put(\"prefix\", \"\")") && client.contains("noticePh.put(\"guiButton\", \"\")"));

        File langDir = new File("src/main/resources/assets/unilogin/lang");
        File[] files = langDir.listFiles();
        assertNotNull(files);
        int count = 0;
        for (File f : files) {
            if (!f.getName().endsWith(".lang")) {
                continue;
            }
            count++;
            String lang = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            int key = lang.indexOf("unilogin.gui.error.register_ip_limit=");
            assertTrue(f.getName() + " has the numberless GUI limit template", key >= 0);
            int lineEnd = lang.indexOf('\n', key);
            String line = lang.substring(key, lineEnd < 0 ? lang.length() : lineEnd);
            assertFalse(f.getName() + " GUI limit template must not leak {limit}", line.contains("{limit}"));
            assertTrue(f.getName() + " keeps the numbered chat template intact",
                    lang.contains("unilogin.error.register_ip_limit="));
        }
        assertEquals("all ten client locales carry the GUI limit template", 10, count);
    }
}
