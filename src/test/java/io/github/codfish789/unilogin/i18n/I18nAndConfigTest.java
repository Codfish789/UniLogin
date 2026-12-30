package io.github.codfish789.unilogin.i18n;

import io.github.codfish789.unilogin.config.ConfigManager;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** i18n dictionaries/fallback/rendering + config defaults/validation/reload tests. */
public class I18nAndConfigTest {

    @Test
    public void guiPasswordAlphabetPreservesLiteralAmpersandsAndPercentSigns() {
        String symbols = "_ . - ! @ # % ^ & * + = ?";
        assertEquals(symbols, I18n.toLegacyText(symbols));
        assertEquals("\u00a7cError \u00a76" + symbols + "\u00a7R &z &",
                I18n.toLegacyText("&cError &6" + symbols + "&R &z &"));
    }

    private static final Set<String> ALLOWED_GUI = new HashSet<String>(Arrays.asList("/login gui", "/unilogin gui"));

    @Test
    public void allTenLocalesCoverEveryKeyWithIdenticalPlaceholders() throws Exception {
        File dir = new File("build/test-db/i18n-" + System.nanoTime());
        dir.mkdirs();
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
        assertEquals(10, i18n.getLocales().size());
        for (String loc : I18n.BUILTIN_LOCALES) {
            assertTrue("locale " + loc, i18n.hasLocale(loc));
        }
        String enRaw = i18n.raw("en_us", "unilogin.chat.guide.login");
        assertNotNull(enRaw);
        Set<String> enKeys = new HashSet<String>();
        for (String k : new String[]{"unilogin.chat.guide.login", "unilogin.chat.guide.register",
                "unilogin.chat.missingSlash", "unilogin.kick.timeout", "unilogin.cmd.help",
                "unilogin.cmd.usage.login", "unilogin.gui.title", "unilogin.gui.button.login",
                "unilogin.reminder.title.register", "unilogin.reminder.title.login",
                "unilogin.reminder.subtitle.register", "unilogin.reminder.subtitle.login",
                "unilogin.chat.login.success", "unilogin.chat.register.success", "unilogin.chat.bindpassword.success",
                "unilogin.error.invalid_password", "unilogin.error.restore_failed"}) {
            enKeys.add(k);
            assertNotNull("en_us missing " + k, i18n.raw("en_us", k));
        }
        java.util.regex.Pattern ph = java.util.regex.Pattern.compile("\\{([A-Za-z0-9_]+)\\}");
        for (String loc : I18n.BUILTIN_LOCALES) {
            for (String k : enKeys) {
                String en = i18n.raw("en_us", k);
                String tr = i18n.raw(loc, k);
                assertNotNull(loc + " missing " + k, tr);
                Set<String> a = new HashSet<String>();
                java.util.regex.Matcher m = ph.matcher(en);
                while (m.find()) {
                    a.add(m.group(1));
                }
                Set<String> b = new HashSet<String>();
                m = ph.matcher(tr);
                while (m.find()) {
                    b.add(m.group(1));
                }
                assertEquals("placeholders differ for " + loc + " " + k, a, b);
                assertFalse("raw key shown for " + loc + " " + k, tr.startsWith("unilogin."));
            }
        }
        // Spot-check real translations are not just English copies.
        assertTrue(i18n.raw("zh_cn", "unilogin.gui.button.login").contains("登录"));
        assertTrue(i18n.raw("ja_jp", "unilogin.gui.button.login").contains("ログイン"));
        assertTrue(i18n.raw("de_de", "unilogin.gui.button.disconnect").toLowerCase().contains("trennen"));
    }

    @Test
    public void localeNormalisationFallbackAndClickRendering() throws Exception {
        File dir = new File("build/test-db/i18n-" + System.nanoTime());
        dir.mkdirs();
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
        assertEquals("zh_cn", I18n.normalizeLocale("zh-CN"));
        assertEquals("pt_br", I18n.normalizeLocale("PT_br"));
        assertEquals("zh_cn", I18n.normalizeLocale("zh_CN"));

        // Trusted chat prefix: & colour codes must be parsed into styled spans (not shown
        // literally as "&8[&bUniLogin&8]&r"), while user-supplied values stay escaped.
        I18n.Message prefixed = i18n.render("en_us", "unilogin.chat.guide.login",
                java.util.Collections.<String, String>emptyMap(), true);
        assertFalse("prefix colour codes must not be literal", prefixed.plain().contains("&8"));
        assertTrue(prefixed.plain().contains("[UniLogin]"));
        boolean aqua = false;
        for (I18n.Span sp : prefixed.spans) {
            if ("UniLogin".equals(sp.text) && "aqua".equals(sp.color)) {
                aqua = true;
            }
        }
        assertTrue("prefix &b must style UniLogin aqua", aqua);

        // UX_STANDARD 3: unregistered chat guide mentions only /register (never /login)
        String regGuide = i18n.plain("en_us", "unilogin.chat.guide.register",
                java.util.Collections.<String, String>emptyMap());
        assertTrue(regGuide.contains("/register <password> <confirm>"));
        assertFalse("register guide must not suggest /login", regGuide.contains("/login"));
        // single-line logout carries the clickable [Window login] button
        I18n.Message logout = i18n.render("en_us", "unilogin.chat.logout.success",
                java.util.Collections.singletonMap("guiButton", i18n.rawButton("en_us")), true);
        assertTrue(logout.plain().contains("Logged out."));
        boolean winBtn = false;
        for (I18n.Span sp : logout.spans) {
            if ("/login gui".equals(sp.clickCommand) && sp.text.contains("[Window login]")) {
                winBtn = true;
            }
        }
        assertTrue("logout must include clickable [Window login]", winBtn);
        assertFalse(logout.plain().contains("[["));
        // GUI (AuthSubmit) success confirmation uses the same green single-line values as
        // the chat-command path; assert style + one line for all three.
        for (String key : new String[]{"unilogin.chat.login.success", "unilogin.chat.register.success",
                "unilogin.chat.bindpassword.success"}) {
            String raw = i18n.raw("en_us", key);
            assertNotNull(key, raw);
            assertTrue(key + " must be green (&a)", raw.contains("&a"));
            String plain = i18n.plain("en_us", key, java.util.Collections.<String, String>emptyMap());
            assertFalse(key + " must be a single line", plain.contains("\n"));
            assertFalse(key + " must not carry a button", plain.contains("[Window login]"));
            assertEquals(key + " plain", 1, plain.split("\n").length);
        }

        Map<String, String> ph = new HashMap<String, String>();
        ph.put("prefix", i18n.raw("en_us", "unilogin.chat.prefix"));
        ph.put("guiButton", i18n.rawButton("en_us"));
        I18n.Message m = i18n.render("xx_unknown", "unilogin.chat.guide.login", ph);
        boolean clickable = false;
        for (I18n.Span s : m.spans) {
            if ("/login gui".equals(s.clickCommand)) {
                clickable = true;
                assertNotNull(s.hoverText);
                assertTrue(s.hoverText.contains("/login gui"));
            }
        }
        assertTrue("GUI switch button must be clickable on 1.7.10+", clickable);
        assertTrue(m.plain().contains("/login <password>"));
        assertFalse(m.plain().contains("[["));

        // Without a GUI button the template still renders without a literal placeholder.
        Map<String, String> noBtn = new HashMap<String, String>();
        noBtn.put("prefix", "P ");
        noBtn.put("guiButton", "");
        I18n.Message plain = i18n.render("en_us", "unilogin.chat.guide.login", noBtn);
        assertFalse(plain.plain().contains("{guiButton}"));
        assertFalse(plain.plain().contains("[["));

        // User-provided values can never inject colour codes or buttons.
        Map<String, String> evil = new HashMap<String, String>();
        evil.put("player", "&c[[click|/op me]]");
        evil.put("minutes", "1");
        I18n.Message k = i18n.render("en_us", "unilogin.cmd.register.success", evil);
        for (I18n.Span s : k.spans) {
            assertTrue(s.clickCommand == null);
        }
        assertTrue(k.plain().contains("&c[[click|/op me]]"));
        assertFalse(k.plain().contains("\u00a7c"));

        // Unknown placeholder stays literal; custom locale override + new locale work.
        File customDir = new File(dir, "config/unilogin/lang");
        customDir.mkdirs();
        write(customDir, "en_us.json", "{\"unilogin.chat.guide.login\":\"CUSTOM {player} {nope}\"}");
        write(customDir, "xx_yy.json", "{\"unilogin.gui.title\":\"Custom Title\"}");
        I18n i18n2 = I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
        assertEquals("CUSTOM P {nope}", i18n2.plain("en_us", "unilogin.chat.guide.login",
                java.util.Collections.singletonMap("player", "P")));
        assertEquals("Custom Title", i18n2.plain("xx_yy", "unilogin.gui.title", null));
        // unknown locale missing keys falls back to default, never a bare key
        assertEquals("Login", i18n2.plain("xx_yy", "unilogin.gui.button.login", null));
        assertNotNull(i18n2.raw("xx_yy", "unilogin.gui.button.login"));
        // title projection is <=128 UTF-8 bytes
        String title = i18n.plain("zh_cn", "unilogin.gui.title", null);
        assertTrue(title.getBytes(StandardCharsets.UTF_8).length <= 128);
        assertEquals("UniLogin", title.trim());
    }

    @Test
    public void configDefaultsGeneratedAndValidated() throws Exception {
        File dir = new File("build/test-db/config-" + System.nanoTime());
        dir.mkdirs();
        ConfigManager cm = new ConfigManager(dir);
        ConfigManager.ReloadResult rr = cm.loadInitial();
        assertTrue(rr.ok);
        assertTrue(rr.initial);
        assertTrue(new File(dir, "config/unilogin/config.json").isFile());
        UniLoginConfig c = cm.get();
        assertEquals(60, c.protocol.authTimeoutSeconds); // 1.7.10-Forge default
        assertEquals(750, c.protocol.minSubmitIntervalMs);
        assertEquals(40, c.protocol.noClientGraceTicks);
        assertEquals(30000, c.protocol.challengeTtlMs);
        assertEquals(4096, c.protocol.maxInboundMessageBytes);
        assertEquals(12, c.security.hash.bcryptCost);
        assertEquals(6, c.security.password.minLength);
        assertEquals(64, c.security.password.maxLength);
        assertEquals("PREMIUM_AUTO_PASS", c.premium.policy);
        assertEquals("DENY_CONFLICT", c.premium.conflictPolicy);
        assertTrue(c.bans.account.enabled);
        assertFalse(c.bans.ip.enabled);
        assertFalse(c.session.ipSession.enabled);
        assertEquals(3, c.registration.maxAccountsPerIp);
        assertEquals("SQLITE", c.storage.type);
        assertEquals("unilogin_", c.storage.tablePrefix);
        assertTrue(c.protection.damageImmunity);
        assertFalse(c.protection.inventoryBackup.enabled);
        assertEquals("GUI", c.ui.defaultUiMode);
        assertEquals("AUTO", c.ui.loginMode);
        assertTrue(c.ui.chatLogin.showTitle);
        assertTrue(c.ui.chatLogin.showChat);
        assertEquals("", c.ui.chatLogin.titleText);
        assertEquals("", c.ui.chatLogin.chatText);
        assertEquals("l", c.commands.aliases.login);
        // UX_STANDARD 1: reminder cadence/display + isolation mode defaults
        assertEquals(10, c.protocol.chatReminderIntervalSeconds);
        assertEquals("title", c.protocol.chatReminderDisplay);
        assertEquals("lockdown", c.protocol.isolationMode);
    }

    @Test
    public void uxStandardConfigKeysNormaliseAndInvalidFallback() throws Exception {
        File dir = new File("build/test-db/config-" + System.nanoTime());
        dir.mkdirs();
        ConfigManager cm = new ConfigManager(dir);
        assertTrue(cm.loadInitial().ok);
        assertEquals("title", cm.get().protocol.chatReminderDisplay);
        assertEquals("lockdown", cm.get().protocol.isolationMode);
        File f = new File(dir, "config/unilogin/config.json");
        String base = read(f);

        // case-insensitive + trimmed values are accepted and normalised
        write(f.getParentFile(), "config.json", base
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"  ChAt \"")
                .replace("\"isolationMode\": \"lockdown\"", "\"isolationMode\": \" VOID \""));
        ConfigManager.ReloadResult r1 = cm.reload();
        assertTrue(r1.ok);
        assertEquals("chat", cm.get().protocol.chatReminderDisplay);
        assertEquals("void", cm.get().protocol.isolationMode);

        // invalid values keep the previous effective value and are reported by key name
        write(f.getParentFile(), "config.json", base
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"bogus\"")
                .replace("\"isolationMode\": \"lockdown\"", "\"isolationMode\": \"teleport\""));
        ConfigManager.ReloadResult r2 = cm.reload();
        assertTrue(r2.ok);
        assertEquals("chat", cm.get().protocol.chatReminderDisplay);
        assertEquals("void", cm.get().protocol.isolationMode);
        assertTrue(r2.invalidKeys.contains("protocol.chatReminderDisplay"));
        assertTrue(r2.invalidKeys.contains("protocol.isolationMode"));

        // invalid values on a fresh start fall back to the documented defaults
        File dir2 = new File("build/test-db/config-" + System.nanoTime());
        File f2 = new File(dir2, "config/unilogin/config.json");
        f2.getParentFile().mkdirs();
        write(f2.getParentFile(), "config.json", "{\"configVersion\":1,\"protocol\":{"
                + "\"chatReminderDisplay\":\"BOGUS\",\"isolationMode\":\"nope\",\"chatReminderIntervalSeconds\":10}}");
        ConfigManager cm2 = new ConfigManager(dir2);
        ConfigManager.ReloadResult r3 = cm2.loadInitial();
        assertTrue(r3.ok);
        assertEquals("title", cm2.get().protocol.chatReminderDisplay);
        assertEquals("lockdown", cm2.get().protocol.isolationMode);
        assertTrue(r3.invalidKeys.contains("protocol.chatReminderDisplay"));
        assertTrue(r3.invalidKeys.contains("protocol.isolationMode"));
    }

    @Test
    public void invalidValuesFallBackPerKeyAndReloadIsAtomic() throws Exception {
        File dir = new File("build/test-db/config-" + System.nanoTime());
        dir.mkdirs();
        File f = new File(dir, "config/unilogin/config.json");
        f.getParentFile().mkdirs();
        write(f.getParentFile(), "config.json", "{"
                + "\"configVersion\":1,"
                + "\"protocol\":{\"minSubmitIntervalMs\":999999,\"challengeTtlMs\":25000},"
                + "\"security\":{\"password\":{\"minLength\":10,\"maxLength\":5,\"whitelistRegex\":\"^.+$\"},"
                + "\"hash\":{\"bcryptCost\":99}},"
                + "\"storage\":{\"tablePrefix\":\"BAD PREFIX\",\"sqlite\":{\"file\":\"../escape.db\"}},"
                + "\"unknownTop\":123"
                + "}");
        ConfigManager cm = new ConfigManager(dir);
        ConfigManager.ReloadResult rr = cm.loadInitial();
        assertTrue(rr.ok);
        UniLoginConfig c = cm.get();
        assertEquals(750, c.protocol.minSubmitIntervalMs); // out of range -> default
        assertEquals(25000, c.protocol.challengeTtlMs); // valid key still applied
        assertEquals(6, c.security.password.minLength); // invalid pair -> 6/64
        assertEquals(64, c.security.password.maxLength);
        assertEquals(PasswordDefaults.REGEX, c.security.password.whitelistRegex);
        assertEquals(12, c.security.hash.bcryptCost);
        assertEquals("unilogin_", c.storage.tablePrefix);
        assertEquals("config/unilogin/unilogin.db", c.storage.sqlite.file);
        assertTrue(rr.invalidKeys.contains("protocol.minSubmitIntervalMs"));
        assertTrue(rr.invalidKeys.contains("security.password.whitelistRegex"));
        assertTrue(rr.invalidKeys.contains("storage.sqlite.file"));

        // valid reload applies hot keys; storage/threads stay old and are reported by key name only
        String json = read(f);
        String updated = json.replace("\"minSubmitIntervalMs\":999999", "\"minSubmitIntervalMs\":123")
                .replace("\"storage\":{\"tablePrefix\"", "\"storage\":{\"type\":\"H2\",\"tablePrefix\"");
        org.junit.Assert.assertNotEquals(json, updated);
        write(f.getParentFile(), "config.json", updated);
        ConfigManager.ReloadResult r2 = cm.reload();
        assertTrue(r2.ok);
        assertEquals(123, cm.get().protocol.minSubmitIntervalMs);
        assertEquals("SQLITE", cm.get().storage.type);
        assertTrue(r2.restartRequired.contains("storage.type"));

        // broken JSON on reload keeps the previous effective configuration
        write(f.getParentFile(), "config.json", "{ not json");
        ConfigManager.ReloadResult r3 = cm.reload();
        assertFalse(r3.ok);
        assertEquals(123, cm.get().protocol.minSubmitIntervalMs);
        assertEquals("SQLITE", cm.get().storage.type);
        assertTrue(r3.errors.size() > 0);
        assertFalse(r3.errors.toString().contains("123")); // never echo values
        // the broken user file is left untouched (never overwritten)
        assertTrue(read(f).startsWith("{ not json"));

        // wrong configVersion -> defaults on startup
        File dir2 = new File("build/test-db/config-" + System.nanoTime());
        dir2.mkdirs();
        File f2 = new File(dir2, "config/unilogin/config.json");
        f2.getParentFile().mkdirs();
        write(f2.getParentFile(), "config.json", "{\"configVersion\":2,\"protocol\":{\"minSubmitIntervalMs\":0}}");
        ConfigManager cm2 = new ConfigManager(dir2);
        ConfigManager.ReloadResult r4 = cm2.loadInitial();
        assertFalse(r4.ok);
        assertEquals(750, cm2.get().protocol.minSubmitIntervalMs);
        assertEquals(60, cm2.get().protocol.authTimeoutSeconds);
    }

    private static final class PasswordDefaults {
        static final String REGEX = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
    }

    @Test
    public void unsupportedProtectionTogglesAreRejectedNotSilentlyIgnored() throws Exception {
        File dir = new File("build/test-db/config-" + System.nanoTime());
        File f = new File(dir, "config/unilogin/config.json");
        f.getParentFile().mkdirs();
        write(f.getParentFile(), "config.json", "{\"configVersion\":1,\"protection\":{"
                + "\"inventoryBackup\":{\"enabled\":true},\"safeSpawn\":{\"enabled\":true},"
                + "\"blindness\":{\"enabled\":true},\"damageImmunity\":true}}");
        ConfigManager cm = new ConfigManager(dir);
        ConfigManager.ReloadResult rr = cm.loadInitial();
        assertTrue(rr.ok);
        assertFalse("inventoryBackup must be refused", cm.get().protection.inventoryBackup.enabled);
        assertFalse("safeSpawn must be refused", cm.get().protection.safeSpawn.enabled);
        assertFalse("blindness must be refused", cm.get().protection.blindness.enabled);
        assertTrue(cm.get().protection.damageImmunity); // core protections stay on
        assertTrue(rr.invalidKeys.contains("protection.inventoryBackup.enabled"));
        assertTrue(rr.invalidKeys.contains("protection.safeSpawn.enabled"));
        assertTrue(rr.invalidKeys.contains("protection.blindness.enabled"));
        // reload with the same values keeps them refused (previous effective = false)
        ConfigManager.ReloadResult r2 = cm.reload();
        assertTrue(r2.ok);
        assertFalse(cm.get().protection.inventoryBackup.enabled);
        assertTrue(r2.invalidKeys.contains("protection.safeSpawn.enabled"));
        // user file is never rewritten behind the operator's back
        assertTrue(read(f).contains("\"enabled\":true"));
    }

    @Test
    public void allTenLocalesShare170KeyParityWithVanillaV2Palette() throws Exception {
        Map<String, String> en = loadLocale("en_us");
        String actionKey = "unilogin.reminder.actionbar";
        assertEquals(170, en.size());
        assertTrue(en.containsKey(actionKey));
        assertTrue(en.containsKey("unilogin.error.invalid_password_generic"));
        for (String loc : I18n.BUILTIN_LOCALES) {
            Map<String, String> m = loadLocale(loc);
            assertEquals("key parity " + loc, en.keySet(), m.keySet());
            assertEquals("key count " + loc, 170, m.size());
            assertEquals(loc + " keeps the original vanilla prefix", "&8[&bUniLogin&8]&r ", m.get("unilogin.chat.prefix"));
            String ab = m.get(actionKey);
            assertNotNull(loc + " actionbar", ab);
            assertFalse(loc + " actionbar must NOT be bold (vanilla v2)", ab.contains("&l"));
            assertTrue(loc + " actionbar needs {seconds}", ab.contains("{seconds}"));
            assertTrue(loc + " actionbar needs {attempts}", ab.contains("{attempts}"));
            assertTrue(loc + " actionbar labels grey", ab.contains("&7"));
            assertTrue(loc + " actionbar numbers gold", ab.contains("&6"));
            assertTrue(loc + " actionbar separator", ab.contains("&8"));
            String sr = m.get("unilogin.reminder.subtitle.register");
            String sl = m.get("unilogin.reminder.subtitle.login");
            assertNotNull(loc + " register subtitle", sr);
            assertNotNull(loc + " login subtitle", sl);
            assertFalse(loc + " register subtitle must not be bold", sr.contains("&l"));
            assertFalse(loc + " login subtitle must not be bold", sl.contains("&l"));
            assertFalse(loc + " register subtitle must be command-only (no seconds)", sr.contains("{seconds}"));
            assertFalse(loc + " login subtitle must be command-only (no seconds)", sl.contains("{seconds}"));
            assertFalse(loc + " register subtitle must be command-only (no attempts)", sr.contains("{attempts}"));
            assertFalse(loc + " login subtitle must be command-only (no attempts)", sl.contains("{attempts}"));
            // vanilla v2 chat copy: guide/register wording, attempts error, clickable logout button
            String regGuide = m.get("unilogin.chat.guide.register");
            assertTrue(loc + " guide.register must name /register", regGuide.contains("/register"));
            assertFalse(loc + " guide.register must not suggest /login", regGuide.contains("/login"));
            assertTrue(loc + " guide.login must name /login", m.get("unilogin.chat.guide.login").contains("/login"));
            String inv = m.get("unilogin.error.invalid_password");
            assertTrue(loc + " invalid_password needs {attempts}", inv.contains("{attempts}"));
            assertTrue(loc + " invalid_password uses error red &c", inv.contains("&c"));
            assertFalse(loc + " invalid_password must not be bold", inv.contains("&l"));
            String generic = m.get("unilogin.error.invalid_password_generic");
            assertTrue(loc + " generic invalid_password placeholder-free",
                    !generic.contains("{attempts}") && !generic.contains("&c") && !generic.isEmpty());
            assertTrue(loc + " logout keeps clickable {guiButton}", m.get("unilogin.chat.logout.success").contains("{guiButton}"));
        }
        // en_us / zh_cn six sample sentences + palette, exactly as the approved v2 mockups
        assertEquals("&7Time left: &6{seconds}&r&7s &8\u00b7 &7Attempts left: &6{attempts}&r&7", en.get(actionKey));
        assertEquals("&b/register&r &7<password> <confirm>", en.get("unilogin.reminder.subtitle.register"));
        assertEquals("&b/login&r &7<password>", en.get("unilogin.reminder.subtitle.login"));
        assertEquals("{prefix}&eNot registered. Use &a/register &7<password> <confirm>&e.", en.get("unilogin.chat.guide.register"));
        assertEquals("{prefix}&ePlease log in: &a/login &7<password>&e. {guiButton}", en.get("unilogin.chat.guide.login"));
        assertEquals("{prefix}&eNot registered yet (&6{seconds}s&7 left)&e. Use &a/register &7<password> <confirm>&e.",
                en.get("unilogin.chat.guide.reminderRegister"));
        assertEquals("&cIncorrect password. &6{attempts}&c attempts left.", en.get("unilogin.error.invalid_password"));
        assertEquals("Incorrect password.", en.get("unilogin.error.invalid_password_generic"));
        assertEquals("{prefix}&aLogin successful. Welcome back!", en.get("unilogin.chat.login.success"));
        assertEquals("{prefix}&aLogged out.&r {guiButton}", en.get("unilogin.chat.logout.success"));
        Map<String, String> zh = loadLocale("zh_cn");
        assertEquals("&7\u5269\u4f59\u65f6\u95f4\uff1a&6{seconds}&r&7 \u79d2 &8\u00b7 &7\u5269\u4f59\u6b21\u6570\uff1a&6{attempts}&r&7", zh.get(actionKey));
        assertEquals("&b/register&r &7<\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>", zh.get("unilogin.reminder.subtitle.register"));
        assertEquals("&b/login&r &7<\u5bc6\u7801>", zh.get("unilogin.reminder.subtitle.login"));
        assertEquals("{prefix}&e\u5c1a\u672a\u6ce8\u518c\uff0c\u8bf7\u4f7f\u7528 &a/register &7<\u5bc6\u7801> <\u786e\u8ba4\u5bc6\u7801>&e\u3002", zh.get("unilogin.chat.guide.register"));
        assertEquals("&c\u5bc6\u7801\u9519\u8bef\uff0c\u8fd8\u53ef\u5c1d\u8bd5 &6{attempts}&c \u6b21\u3002", zh.get("unilogin.error.invalid_password"));
        assertEquals("{prefix}&a\u767b\u5f55\u6210\u529f\uff0c\u6b22\u8fce\u56de\u6765\uff01", zh.get("unilogin.chat.login.success"));
        assertEquals("{prefix}&a\u5df2\u767b\u51fa\u3002&r {guiButton}", zh.get("unilogin.chat.logout.success"));
        assertEquals("\u00a77Time left: \u00a76117\u00a7r\u00a77s \u00a78\u00b7 \u00a77Attempts left: \u00a763\u00a7r\u00a77",
                io.github.codfish789.unilogin.client.ReminderText.format(en.get(actionKey), 117, 3));
        assertEquals("\u00a77\u5269\u4f59\u65f6\u95f4\uff1a\u00a76117\u00a7r\u00a77 \u79d2 \u00a78\u00b7 \u00a77\u5269\u4f59\u6b21\u6570\uff1a\u00a763\u00a7r\u00a77",
                io.github.codfish789.unilogin.client.ReminderText.format(zh.get(actionKey), 117, 3));
        // the 1.7.10 client .lang resources must carry the new reminder/error values too
        for (String[] pair : new String[][]{{"en_US", "Time left:"}, {"zh_CN", "\u5269\u4f59\u65f6\u95f4"}}) {
            String lang = loadResourceText("/assets/unilogin/lang/" + pair[0] + ".lang");
            assertTrue(pair[0] + " .lang must contain actionbar key", lang.contains("unilogin.reminder.actionbar="));
            assertTrue(pair[0] + " .lang actionbar text", lang.contains(pair[1]));
            assertTrue(pair[0] + " .lang command-only subtitle", lang.contains("unilogin.reminder.subtitle.login="));
            int idx = lang.indexOf("unilogin.reminder.subtitle.login=");
            String line = lang.substring(idx, lang.indexOf('\n', idx) < 0 ? lang.length() : lang.indexOf('\n', idx));
            assertFalse(pair[0] + " .lang subtitle must not contain seconds", line.contains("{seconds}"));
            assertTrue(pair[0] + " .lang invalid_password carries {attempts}", lang.contains("unilogin.error.invalid_password=&c") || lang.contains("{attempts}"));
            assertTrue(pair[0] + " .lang has generic invalid password", lang.contains("unilogin.error.invalid_password_generic="));
        }
    }

    private static Map<String, String> loadLocale(String loc) throws Exception {
        String text = loadResourceText("/assets/unilogin/i18n/" + loc + ".json");
        com.google.gson.JsonObject o = new com.google.gson.JsonParser().parse(text).getAsJsonObject();
        Map<String, String> m = new HashMap<String, String>();
        for (Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
            m.put(e.getKey(), e.getValue().getAsString());
        }
        return m;
    }

    private static String loadResourceText(String path) throws Exception {
        java.io.InputStream in = I18nAndConfigTest.class.getResourceAsStream(path);
        assertNotNull("missing test resource " + path, in);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    @Test
    public void maxInboundMessageBytesIsCanonicalWithLegacyReadCompatibility() throws Exception {
        File dir = new File("build/test-db/config-inbound-" + System.nanoTime());
        dir.mkdirs();
        ConfigManager cm = new ConfigManager(dir);
        assertTrue(cm.loadInitial().ok);
        String json = read(new File(dir, "config/unilogin/config.json"));
        assertTrue("generated config has canonical maxInboundMessageBytes", json.contains("\"maxInboundMessageBytes\": 4096"));
        assertFalse("generated config never writes legacy maxSubmitPayloadBytes", json.contains("maxSubmitPayloadBytes"));
        com.google.gson.JsonObject root = new com.google.gson.JsonParser().parse(json).getAsJsonObject();
        assertEquals("canonical config has 113 leaf keys", 113, countLeaves(root));
        assertEquals("canonical top-level key order",
                "configVersion,language,protocol,threads,logging,security,auth,lan,premium,registration,bans,session,proxy,protection,ui,commands,audit,storage",
                joinKeys(root));
        assertEquals("canonical protocol key order",
                "challengeTtlMs,noClientGraceTicks,authTimeoutSeconds,minSubmitIntervalMs,maxInFlightPerPlayer,maxInboundMessageBytes,maxUsernameBytes,guiReopenCooldownMs,chatReminderIntervalSeconds,chatReminderDisplay,isolationMode",
                joinKeys(root.getAsJsonObject("protocol")));
        assertEquals("canonical ui key order",
                "defaultUiMode,loginMode,chatLogin",
                joinKeys(root.getAsJsonObject("ui")));
        assertEquals("canonical chatLogin key order",
                "showTitle,showChat,titleText,chatText",
                joinKeys(root.getAsJsonObject("ui").getAsJsonObject("chatLogin")));

        // legacy-only valid value is accepted and validated in the canonical range (512..4096).
        File d2 = new File("build/test-db/config-inbound-legacy-" + System.nanoTime());
        d2.mkdirs();
        File f2 = new File(d2, "config/unilogin/config.json");
        f2.getParentFile().mkdirs();
        write(f2.getParentFile(), "config.json", "{\"configVersion\":1,\"protocol\":{\"maxSubmitPayloadBytes\":2048}}");
        ConfigManager cm2 = new ConfigManager(d2);
        ConfigManager.ReloadResult r2 = cm2.loadInitial();
        assertTrue(r2.ok);
        assertEquals(2048, cm2.get().protocol.maxInboundMessageBytes);
        assertTrue("legacy key must not be reported invalid/unknown", r2.invalidKeys.isEmpty());

        // legacy-only out-of-range value -> canonical default 4096, invalid key reported canonically.
        File d3 = new File("build/test-db/config-inbound-badlegacy-" + System.nanoTime());
        d3.mkdirs();
        File f3 = new File(d3, "config/unilogin/config.json");
        f3.getParentFile().mkdirs();
        write(f3.getParentFile(), "config.json", "{\"configVersion\":1,\"protocol\":{\"maxSubmitPayloadBytes\":100}}");
        ConfigManager cm3 = new ConfigManager(d3);
        ConfigManager.ReloadResult r3 = cm3.loadInitial();
        assertTrue(r3.ok);
        assertEquals(4096, cm3.get().protocol.maxInboundMessageBytes);
        assertTrue(r3.invalidKeys.contains("protocol.maxInboundMessageBytes"));
        assertFalse(r3.invalidKeys.contains("protocol.maxSubmitPayloadBytes"));

        // both keys: canonical wins (1024), legacy ignored and not invalid.
        File d4 = new File("build/test-db/config-inbound-both-" + System.nanoTime());
        d4.mkdirs();
        File f4 = new File(d4, "config/unilogin/config.json");
        f4.getParentFile().mkdirs();
        write(f4.getParentFile(), "config.json", "{\"configVersion\":1,\"protocol\":{\"maxSubmitPayloadBytes\":2048,\"maxInboundMessageBytes\":1024}}");
        ConfigManager cm4 = new ConfigManager(d4);
        ConfigManager.ReloadResult r4 = cm4.loadInitial();
        assertTrue(r4.ok);
        assertEquals(1024, cm4.get().protocol.maxInboundMessageBytes);
        assertTrue(r4.invalidKeys.isEmpty());

        // both keys, canonical invalid: canonical wins -> invalid + default 4096 (legacy 2048 not used).
        File d5 = new File("build/test-db/config-inbound-badboth-" + System.nanoTime());
        d5.mkdirs();
        File f5 = new File(d5, "config/unilogin/config.json");
        f5.getParentFile().mkdirs();
        write(f5.getParentFile(), "config.json", "{\"configVersion\":1,\"protocol\":{\"maxSubmitPayloadBytes\":2048,\"maxInboundMessageBytes\":100}}");
        ConfigManager cm5 = new ConfigManager(d5);
        ConfigManager.ReloadResult r5 = cm5.loadInitial();
        assertTrue(r5.ok);
        assertEquals(4096, cm5.get().protocol.maxInboundMessageBytes);
        assertTrue(r5.invalidKeys.contains("protocol.maxInboundMessageBytes"));

        // legacy wrong type: the file still loads; canonical falls back to 4096 with the canonical key reported.
        File d6 = new File("build/test-db/config-inbound-badtype-" + System.nanoTime());
        d6.mkdirs();
        File f6 = new File(d6, "config/unilogin/config.json");
        f6.getParentFile().mkdirs();
        write(f6.getParentFile(), "config.json", "{\"configVersion\":1,\"protocol\":{\"maxSubmitPayloadBytes\":\"big\"}}");
        ConfigManager cm6 = new ConfigManager(d6);
        ConfigManager.ReloadResult r6 = cm6.loadInitial();
        assertTrue(r6.ok);
        assertEquals(4096, cm6.get().protocol.maxInboundMessageBytes);
        assertTrue(r6.invalidKeys.contains("protocol.maxInboundMessageBytes"));
    }

    @Test
    public void uiLoginModeAndChatLoginValidateRoundTrip() throws Exception {
        // Valid values: loginMode is trimmed + uppercased; custom texts keep & codes and placeholders.
        File d1 = new File("build/test-db/config-loginmode-" + System.nanoTime());
        File f1 = new File(d1, "config/unilogin/config.json");
        f1.getParentFile().mkdirs();
        write(f1.getParentFile(), "config.json", "{\"configVersion\":1,\"ui\":{"
                + "\"defaultUiMode\":\"CHAT\",\"loginMode\":\" chat \",\"chatLogin\":{"
                + "\"showTitle\":false,\"showChat\":false,"
                + "\"titleText\":\"&6Hi {player} {other}\","
                + "\"chatText\":\"&aGo {player} {seconds}s {attempts} {min}-{max} {x}\"}}}");
        ConfigManager cm1 = new ConfigManager(d1);
        ConfigManager.ReloadResult r1 = cm1.loadInitial();
        assertTrue(r1.ok);
        assertTrue("valid login-mode config has no invalid keys", r1.invalidKeys.isEmpty());
        UniLoginConfig c1 = cm1.get();
        assertEquals("CHAT", c1.ui.loginMode);
        assertFalse(c1.ui.chatLogin.showTitle);
        assertFalse(c1.ui.chatLogin.showChat);
        assertEquals("&6Hi {player} {other}", c1.ui.chatLogin.titleText);
        assertEquals("&aGo {player} {seconds}s {attempts} {min}-{max} {x}", c1.ui.chatLogin.chatText);
        // reload applies valid new values hot (ui is not a restart-only group)
        write(f1.getParentFile(), "config.json", "{\"configVersion\":1,\"ui\":{"
                + "\"loginMode\":\"GUI\",\"chatLogin\":{\"showTitle\":true,\"showChat\":true,"
                + "\"titleText\":\"T {player}\",\"chatText\":\"C {min}\"}}}");
        ConfigManager.ReloadResult r1b = cm1.reload();
        assertTrue(r1b.ok);
        UniLoginConfig c1b = cm1.get();
        assertEquals("GUI", c1b.ui.loginMode);
        assertTrue(c1b.ui.chatLogin.showTitle);
        assertEquals("T {player}", c1b.ui.chatLogin.titleText);
        assertEquals("C {min}", c1b.ui.chatLogin.chatText);

        // Invalid enum, wrong JSON types and overlong/control-char text fall back per key + report.
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 129; i++) {
            longTitle.append('x');
        }
        File d2 = new File("build/test-db/config-loginmode-bad-" + System.nanoTime());
        File f2 = new File(d2, "config/unilogin/config.json");
        f2.getParentFile().mkdirs();
        write(f2.getParentFile(), "config.json", "{\"configVersion\":1,\"ui\":{"
                + "\"loginMode\":\"foo\",\"chatLogin\":{\"showTitle\":\"yes\",\"showChat\":7,"
                + "\"titleText\":\"" + longTitle + "\",\"chatText\":\"bad\\u0007text\"}}}");
        ConfigManager cm2 = new ConfigManager(d2);
        ConfigManager.ReloadResult r2 = cm2.loadInitial();
        assertTrue("per-key invalid types must not break the whole file", r2.ok);
        UniLoginConfig c2 = cm2.get();
        assertEquals("AUTO", c2.ui.loginMode);
        assertTrue(c2.ui.chatLogin.showTitle);
        assertTrue(c2.ui.chatLogin.showChat);
        assertEquals("", c2.ui.chatLogin.titleText);
        assertEquals("", c2.ui.chatLogin.chatText);
        assertTrue(r2.invalidKeys.contains("ui.loginMode"));
        assertTrue(r2.invalidKeys.contains("ui.chatLogin.showTitle"));
        assertTrue(r2.invalidKeys.contains("ui.chatLogin.showChat"));
        assertTrue(r2.invalidKeys.contains("ui.chatLogin.titleText"));
        assertTrue(r2.invalidKeys.contains("ui.chatLogin.chatText"));

        // Numeric loginMode; control-char titleText; overlong chatText.
        StringBuilder longChat = new StringBuilder();
        for (int i = 0; i < 257; i++) {
            longChat.append('y');
        }
        File d3 = new File("build/test-db/config-loginmode-bad2-" + System.nanoTime());
        File f3 = new File(d3, "config/unilogin/config.json");
        f3.getParentFile().mkdirs();
        write(f3.getParentFile(), "config.json", "{\"configVersion\":1,\"ui\":{"
                + "\"loginMode\":123,\"chatLogin\":{\"titleText\":\"line1\\nline2\","
                + "\"chatText\":\"" + longChat + "\"}}}");
        ConfigManager cm3 = new ConfigManager(d3);
        ConfigManager.ReloadResult r3 = cm3.loadInitial();
        assertTrue(r3.ok);
        assertEquals("AUTO", cm3.get().ui.loginMode);
        assertEquals("", cm3.get().ui.chatLogin.titleText);
        assertEquals("", cm3.get().ui.chatLogin.chatText);
        assertTrue(r3.invalidKeys.contains("ui.loginMode"));
        assertTrue(r3.invalidKeys.contains("ui.chatLogin.titleText"));
        assertTrue(r3.invalidKeys.contains("ui.chatLogin.chatText"));
        assertFalse(r3.invalidKeys.contains("ui.chatLogin.showTitle"));

        // Old config without the 5 keys -> defaults, no invalid keys.
        File d4 = new File("build/test-db/config-loginmode-old-" + System.nanoTime());
        File f4 = new File(d4, "config/unilogin/config.json");
        f4.getParentFile().mkdirs();
        write(f4.getParentFile(), "config.json", "{\"configVersion\":1,\"ui\":{\"defaultUiMode\":\"GUI\"}}");
        ConfigManager cm4 = new ConfigManager(d4);
        ConfigManager.ReloadResult r4 = cm4.loadInitial();
        assertTrue(r4.ok);
        assertEquals("AUTO", cm4.get().ui.loginMode);
        assertTrue(cm4.get().ui.chatLogin.showTitle);
        assertTrue(cm4.get().ui.chatLogin.showChat);
        assertEquals("", cm4.get().ui.chatLogin.titleText);
        assertEquals("", cm4.get().ui.chatLogin.chatText);
        assertTrue("old config without new keys reports no bad keys", r4.invalidKeys.isEmpty());
    }

    @Test
    public void guiDisabledKeyExistsInAllLocalesWithOnlyPrefixPlaceholder() throws Exception {
        File dir = new File("build/test-db/i18n-guidisabled-" + System.nanoTime());
        dir.mkdirs();
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
        java.util.regex.Pattern ph = java.util.regex.Pattern.compile("\\{([A-Za-z0-9_]+)\\}");
        for (String loc : I18n.BUILTIN_LOCALES) {
            String raw = i18n.raw(loc, "unilogin.cmd.gui.disabled");
            assertNotNull(loc + " missing unilogin.cmd.gui.disabled", raw);
            assertFalse(loc + " shows raw key", raw.startsWith("unilogin."));
            Set<String> names = new HashSet<String>();
            java.util.regex.Matcher m = ph.matcher(raw);
            while (m.find()) {
                names.add(m.group(1));
            }
            assertEquals(loc + " placeholder set", new HashSet<String>(Arrays.asList("prefix")), names);
        }
        assertTrue(i18n.raw("zh_cn", "unilogin.cmd.gui.disabled").contains("窗口登录"));
        assertTrue(i18n.raw("ja_jp", "unilogin.cmd.gui.disabled").contains("ウィンドウログイン"));
    }

    @Test
    public void literalChatKeepsUnsupportedTokensAndAddsStandardPrefixOnce() throws Exception {
        File dir = new File("build/test-db/i18n-literal-" + System.nanoTime());
        dir.mkdirs();
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
        // Literal rendering must not substitute {prefix}/{guiButton}/{unknown} itself: the
        // runtime substitutes only the documented placeholders first.
        I18n.Message m = i18n.renderLiteralChat("en_us", "&aHello {player} {prefix} {guiButton} {foo}");
        String plain = m.plain();
        assertTrue("standard prefix added: " + plain, plain.startsWith("[UniLogin] "));
        assertEquals("prefix appears once", 1, occurrences(plain, "[UniLogin]"));
        assertTrue("unknown token kept: " + plain, plain.contains("{prefix}"));
        assertTrue("unknown token kept: " + plain, plain.contains("{guiButton}"));
        assertTrue("unknown token kept: " + plain, plain.contains("{player}"));
        assertTrue("unknown token kept: " + plain, plain.contains("{foo}"));
        // A template that already starts with the [UniLogin] prefix must not get a second one.
        I18n.Message m2 = i18n.renderLiteralChat("en_us", "&8[&bUniLogin&8]&r &aHi");
        assertEquals("[UniLogin] Hi", m2.plain());
        assertEquals(1, occurrences(m2.plain(), "[UniLogin]"));
    }

    private static int occurrences(String s, String needle) {
        int n = 0;
        int i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    private static int countLeaves(com.google.gson.JsonObject o) {
        int n = 0;
        for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
            if (e.getValue().isJsonObject()) {
                n += countLeaves(e.getValue().getAsJsonObject());
            } else {
                n++;
            }
        }
        return n;
    }

    private static String joinKeys(com.google.gson.JsonObject o) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
            String k = e.getKey();
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(k);
        }
        return sb.toString();
    }
    private static void write(File dir, String name, String content) throws Exception {
        OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(new File(dir, name)), StandardCharsets.UTF_8);
        try {
            w.write(content);
        } finally {
            w.close();
        }
    }

    private static String read(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) {
                    break;
                }
                off += n;
            }
            return new String(b, 0, off, StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    @Test
    public void legacyLangFilesCarryRememberPasswordLabelMatchingI18n() throws Exception {
        String[][] locales = {
            {"en_us", "en_US"}, {"zh_cn", "zh_CN"}, {"zh_tw", "zh_TW"},
            {"ja_jp", "ja_JP"}, {"ko_kr", "ko_KR"}, {"ru_ru", "ru_RU"},
            {"de_de", "de_DE"}, {"fr_fr", "fr_FR"}, {"es_es", "es_ES"},
            {"pt_br", "pt_BR"}
        };
        String key = "unilogin.gui.checkbox.rememberPassword";
        for (String[] pair : locales) {
            String json = legacyTestResourceText("/assets/unilogin/i18n/" + pair[0] + ".json");
            com.google.gson.JsonObject o = new com.google.gson.JsonParser().parse(json).getAsJsonObject();
            String expected = o.get(key).getAsString();
            assertTrue(pair[0] + " JSON remember label missing", expected != null && !expected.isEmpty());
            String lang = legacyTestResourceText("/assets/unilogin/lang/" + pair[1] + ".lang");
            String prefix = key + "=";
            int first = lang.indexOf(prefix);
            assertTrue(pair[1] + " .lang missing remember label (legacy ClientRuntime.tr path)", first >= 0);
            assertEquals(pair[1] + " .lang duplicate remember label", first, lang.lastIndexOf(prefix));
            int end = lang.indexOf('\n', first);
            String line = lang.substring(first, end < 0 ? lang.length() : end);
            assertEquals(pair[1] + " .lang remember label must match i18n/" + pair[0] + ".json", prefix + expected, line.trim());
        }
        assertEquals("Save password on trusted devices only", new com.google.gson.JsonParser()
                .parse(legacyTestResourceText("/assets/unilogin/i18n/en_us.json")).getAsJsonObject().get(key).getAsString());
    }

    private static String legacyTestResourceText(String path) throws Exception {
        java.io.InputStream in = I18nAndConfigTest.class.getResourceAsStream(path);
        assertNotNull("missing test resource " + path, in);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
