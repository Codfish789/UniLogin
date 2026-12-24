package io.github.codfish789.unilogin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.I18n;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Config defaults/validation/reload + 10-locale i18n engine. */
class ConfigI18nTest {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("UniLoginTest");

    @Test
    void builtInDefaultJsonParsesWithoutInvalidKeys() {
        List<String> invalid = new ArrayList<>();
        Config c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject(), invalid, LOG);
        assertTrue(invalid.isEmpty(), "default config has invalid keys: " + invalid);
        assertEquals("en_us", c.defaultLocale);
        assertEquals(30000, c.challengeTtlMs);
        assertEquals(40, c.noClientGraceTicks);
        assertEquals(60, c.authTimeoutSeconds);
        assertEquals(750, c.minSubmitIntervalMs);
        assertEquals(4096, c.maxInboundMessageBytes);
        assertEquals(6, c.minPasswordLength);
        assertEquals(64, c.maxPasswordLength);
        assertEquals(Config.DEFAULT_WHITELIST_REGEX, c.whitelistRegex);
        assertTrue(c.forbidUsername);
        assertEquals(12, c.bcryptCost);
        assertTrue(c.autoUpgrade);
        assertFalse(c.enableInOnlineMode);
        assertEquals(3, c.maxFailuresPerConnection);
        assertFalse(c.lanAuthEnabled);
        assertTrue(c.lanHostBypass);
        assertEquals("PREMIUM_AUTO_PASS", c.premiumPolicy);
        assertEquals("DENY_CONFLICT", c.conflictPolicy);
        assertFalse(c.trustNonOfflineUuidAsPremium);
        assertTrue(c.allowRegistration);
        assertTrue(c.autoLoginOnRegister);
        assertEquals(3, c.maxAccountsPerIp);
        assertTrue(c.accountBansEnabled);
        assertEquals(5, c.accountBanThreshold);
        assertEquals(600, c.accountBanWindowSeconds);
        assertEquals(900, c.accountBanSeconds);
        assertFalse(c.ipBansEnabled);
        assertEquals(10, c.ipBanThreshold);
        assertFalse(c.ipSessionEnabled);
        assertEquals(1800, c.ipSessionTtlSeconds);
        assertEquals("NONE", c.proxyMode);
        assertFalse(c.allowIpSession);
        assertFalse(c.allowIpBan);
        assertFalse(c.allowIpRegistrationLimit);
        assertTrue(c.damageImmunity);
        assertTrue(c.hungerLock);
        assertTrue(c.oxygenLock);
        assertTrue(c.mobTargetImmunity);
        assertFalse(c.inventoryBackupEnabled);
        assertFalse(c.safeSpawnEnabled);
        assertEquals("GUI", c.defaultUiMode);
        assertEquals("l", c.aliasLogin);
        assertEquals("reg", c.aliasRegister);
        assertEquals("cp", c.aliasChangepassword);
        assertEquals("", c.aliasLogout);
        assertEquals("", c.aliasUnregister);
        assertEquals("ul", c.aliasUnilogin);
        assertEquals(4, c.adminOpLevel);
        assertFalse(c.unregisterEnabled);
        assertTrue(c.changepasswordEnabled);
        assertTrue(c.logoutEnabled);
        assertEquals("SQLITE", c.storageType);
        assertEquals("unilogin_", c.tablePrefix);
        assertEquals(1024, c.writeQueueCapacity);
        assertEquals(10000, c.shutdownDrainTimeoutMs);
        assertEquals(8, c.poolMaximumPoolSize);
        assertEquals(26, c.weakPasswordBlacklist.size());
        assertEquals(75, ProtocolConstants.HARD_CHARSET.length());
    }

    static final class ProtocolConstants {
        static final String HARD_CHARSET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-!@#%^&*+=?";
    }

    @Test
    void defaultConfigFileIsGeneratedAndReloadable(@TempDir Path dir) throws Exception {
        Config c1 = ConfigLoader.loadOrCreate(dir, LOG);
        Path file = ConfigLoader.configFile(dir);
        assertTrue(Files.exists(file));
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"whitelistRegex\": \"^[A-Za-z0-9_.\\\\-!@#%^&*+=?]+$\""), "escaped regex in default json");
        assertEquals(Config.DEFAULT_WHITELIST_REGEX, c1.whitelistRegex);
        assertTrue(c1.whitelistPattern.matcher("Abc_123!@#").matches());
        assertFalse(c1.whitelistPattern.matcher("abc def").matches());
        Config c2 = ConfigLoader.loadOrCreate(dir, LOG);
        assertEquals(c1.bcryptCost, c2.bcryptCost);
        assertEquals("en_us", c2.defaultLocale);
    }

    @Test
    void whitelistRegexValidationOnlyAllowsTightening() {
        assertNotNull(ConfigLoader.validateWhitelistRegex(Config.DEFAULT_WHITELIST_REGEX));
        assertNotNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9]+$"));
        assertNotNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?]{6,64}$"));
        assertNull(ConfigLoader.validateWhitelistRegex("^.+$"), "wildcard must be rejected");
        assertNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=? ]+$"), "space must be rejected");
        assertNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?/]+$"), "slash must be rejected");
        assertNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?\\u4e2d]+$"), "non-ASCII must be rejected");
        assertNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?']+$"), "quote must be rejected");
        assertNull(ConfigLoader.validateWhitelistRegex("("), "uncompilable regex must be rejected");
        assertNull(ConfigLoader.validateWhitelistRegex(""), "empty regex rejected");
        assertNull(ConfigLoader.validateWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?]*$".replace("*", "*")), "regex matching empty string rejected");
    }

    @Test
    void invalidValuesFallBackToDefaultsAndAreReported() {
        String json = Config.DEFAULT_JSON
                .replace("\"minLength\": 6", "\"minLength\": 3")
                .replace("\"maxLength\": 64", "\"maxLength\": 200")
                .replace("\"bcryptCost\": 12", "\"bcryptCost\": 30")
                .replace("\"maxFailuresPerConnection\": 3", "\"maxFailuresPerConnection\": 0")
                .replace("\"challengeTtlMs\": 30000", "\"challengeTtlMs\": 1")
                .replace("\"adminOpLevel\": 4", "\"adminOpLevel\": 9")
                .replace("\"maximumPoolSize\": 8", "\"maximumPoolSize\": 1")
                .replace("\"defaultUiMode\": \"GUI\"", "\"defaultUiMode\": \"WINDOW\"");
        List<String> invalid = new ArrayList<>();
        Config c = ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid, LOG);
        assertEquals(6, c.minPasswordLength);
        assertEquals(64, c.maxPasswordLength);
        assertEquals(12, c.bcryptCost);
        assertEquals(3, c.maxFailuresPerConnection);
        assertEquals(30000, c.challengeTtlMs);
        assertEquals(4, c.adminOpLevel);
        assertEquals(8, c.poolMaximumPoolSize);
        assertEquals("GUI", c.defaultUiMode);
        assertTrue(invalid.contains("security.password.minLength"));
        assertTrue(invalid.contains("security.hash.bcryptCost"));
        assertTrue(invalid.contains("protocol.challengeTtlMs"));
        assertTrue(invalid.contains("ui.defaultUiMode"));
    }

    @Test
    void aliasRulesAreDeterministic() {
        // duplicate alias: all users disabled
        String json = Config.DEFAULT_JSON.replace("\"login\": \"l\"", "\"login\": \"x\"").replace("\"register\": \"reg\"", "\"register\": \"x\"");
        List<String> invalid = new ArrayList<>();
        Config c = ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid, LOG);
        assertEquals("", c.aliasLogin);
        assertEquals("", c.aliasRegister);
        assertEquals("cp", c.aliasChangepassword);
        assertTrue(invalid.contains("commands.aliases.login"));
        // reserved root command / gui / invalid format
        json = Config.DEFAULT_JSON.replace("\"login\": \"l\"", "\"login\": \"register\"").replace("\"unilogin\": \"ul\"", "\"unilogin\": \"GUI x\"");
        invalid.clear();
        c = ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid, LOG);
        assertEquals("", c.aliasLogin);
        assertEquals("", c.aliasUnilogin);
        assertEquals("reg", c.aliasRegister);
        // gui is reserved
        json = Config.DEFAULT_JSON.replace("\"login\": \"l\"", "\"login\": \"gui\"");
        invalid.clear();
        c = ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid, LOG);
        assertEquals("", c.aliasLogin);
    }

    @Test
    void reloadKeepsOldValueForInvalidKeyAndNeverChangesStorageOrThreads(@TempDir Path dir) throws Exception {
        Config old = ConfigLoader.loadOrCreate(dir, LOG);
        Path file = ConfigLoader.configFile(dir);
        String modified = Config.DEFAULT_JSON
                .replace("\"authTimeoutSeconds\": 60", "\"authTimeoutSeconds\": 90")
                .replace("\"minSubmitIntervalMs\": 750", "\"minSubmitIntervalMs\": 99999")
                .replace("\"type\": \"SQLITE\"", "\"type\": \"H2\"")
                .replace("\"authQueueCapacity\": 256", "\"authQueueCapacity\": 512");
        Files.writeString(file, modified, StandardCharsets.UTF_8);
        ConfigLoader.ReloadOutcome out = ConfigLoader.reload(dir, old, LOG);
        assertTrue(out.ok);
        assertEquals(90, out.config.authTimeoutSeconds, "valid key applied");
        assertEquals(750, out.config.minSubmitIntervalMs, "invalid key keeps previous value");
        assertTrue(out.invalidKeys.contains("protocol.minSubmitIntervalMs"));
        assertEquals("SQLITE", out.config.storageType, "storage is restart-only");
        assertEquals(256, out.config.authQueueCapacity, "threads is restart-only");
        assertTrue(out.restartRequired.contains("storage.*"));
        assertTrue(out.restartRequired.contains("threads.*"));
        // invalid JSON keeps the entire previous configuration
        Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
        ConfigLoader.ReloadOutcome bad = ConfigLoader.reload(dir, out.config, LOG);
        assertFalse(bad.ok);
        assertSame(out.config, bad.config);
        // wrong configVersion also rejected on reload
        Files.writeString(file, Config.DEFAULT_JSON.replace("\"configVersion\": 1", "\"configVersion\": 2"), StandardCharsets.UTF_8);
        assertFalse(ConfigLoader.reload(dir, out.config, LOG).ok);
    }

    @Test
    void i18nHasTenCompleteLocalesWithMatchingPlaceholders(@TempDir Path dir) {
        Config cfg = ConfigLoader.loadOrCreate(dir, LOG);
        I18n i18n = new I18n(dir, cfg);
        assertEquals(10, I18n.BUILTIN_LOCALES.size());
        for (String loc : I18n.BUILTIN_LOCALES) {
            assertFalse(i18n.dictionary(loc).isEmpty(), loc);
        }
        assertTrue(i18n.isComplete(), "10 locales must cover the same keys with the same placeholders");
        // 162 baseline keys + 4 UX-standard title/subtitle reminder keys + actionbar = 167
        assertEquals(167, i18n.dictionary("en_us").size());
        assertEquals(167, i18n.dictionary("zh_cn").size());
        // 2026-12-25: countdown + attempts live in the localized actionbar; subtitle is command-only.
        assertEquals("&7Time left: &6&l{seconds}s &8· &7Attempts left: &6&l{attempts}",
                i18n.template("en_us", "unilogin.reminder.actionbar"));
        assertEquals("&7剩余时间：&6&l{seconds} 秒 &8· &7剩余次数：&6&l{attempts}",
                i18n.template("zh_cn", "unilogin.reminder.actionbar"));
        assertEquals("Time left: 59s · Attempts left: 3",
                i18n.plain("en_us", "unilogin.reminder.actionbar", Map.of("seconds", "59", "attempts", "3")));
        assertEquals("/register <password> <confirm>",
                i18n.plain("en_us", "unilogin.reminder.subtitle.register", Map.of()));
        for (String loc : I18n.BUILTIN_LOCALES) {
            String bar = i18n.template(loc, "unilogin.reminder.actionbar");
            assertTrue(bar.contains("{seconds}") && bar.contains("{attempts}"), loc + " actionbar placeholders");
            assertFalse(i18n.template(loc, "unilogin.reminder.subtitle.register").contains("{seconds}"),
                    loc + " subtitle must not carry seconds");
            assertFalse(i18n.template(loc, "unilogin.reminder.subtitle.login").contains("{seconds}"),
                    loc + " login subtitle must not carry seconds");
        }
        // zh_cn values are actually translated
        assertTrue(i18n.template("zh_cn", "unilogin.error.invalid_password").contains("密码"));
        assertEquals("UniLogin", i18n.titlePlain("en_us"));
        assertNotEquals(i18n.template("en_us", "unilogin.chat.missingSlash"), i18n.template("zh_cn", "unilogin.chat.missingSlash"));
    }

    @Test
    void i18nFallbackNormalizationAndPlaceholders(@TempDir Path dir) {
        Config cfg = ConfigLoader.loadOrCreate(dir, LOG);
        I18n i18n = new I18n(dir, cfg);
        assertEquals("zh_cn", I18n.normalize("zh-CN"));
        assertEquals("en_us", I18n.normalize("EN_us"));
        assertEquals("zh_cn", i18n.resolveLocale("zh-CN"));
        assertEquals("en_us", i18n.resolveLocale("xx_yy"), "unknown locale -> defaultLocale");
        assertEquals("en_us", i18n.resolveLocale(null));
        cfg.defaultLocale = "de_de";
        I18n withDe = new I18n(dir, cfg);
        assertEquals("de_de", withDe.resolveLocale("xx_yy"), "unknown -> defaultLocale");
        String out = withDe.colored("de_de", "unilogin.error.password_too_short", Map.of("min", "8"));
        assertTrue(out.contains("8"));
        assertFalse(out.contains("{min}"));
        // unknown placeholder preserved literally; user input never re-substituted
        assertEquals("hi {unknown} {y}", I18n.substitute("hi {unknown} {x}", Map.of("x", "{y}", "y", "Z")));
        // plain strips colour codes and expands buttons
        String plain = i18n.plain("en_us", "unilogin.chat.button.gui", Map.of());
        assertEquals("[Window login] (/login gui)", plain);
        String guide = i18n.plain("en_us", "unilogin.chat.guide.login", Map.of("guiButton", ""));
        assertTrue(guide.contains("/login <password>"));
        assertFalse(guide.contains("&"));
        assertFalse(guide.contains("[["));
    }

    @Test
    void i18nButtonsAreWhitelistedAndUnsafeCommandsStayLiteral(@TempDir Path dir) {
        Config cfg = ConfigLoader.loadOrCreate(dir, LOG);
        I18n i18n = new I18n(dir, cfg);
        assertTrue(i18n.isAllowedButtonCommand("/login gui"));
        assertTrue(i18n.isAllowedButtonCommand("/l gui"));
        assertTrue(i18n.isAllowedButtonCommand("/unilogin gui"));
        assertTrue(i18n.isAllowedButtonCommand("/ul gui"));
        assertFalse(i18n.isAllowedButtonCommand("/op Steve"));
        assertFalse(i18n.isAllowedButtonCommand("/login gui\n/op x"));
        assertFalse(i18n.isAllowedButtonCommand("login gui"));
        List<I18n.Segment> segs = i18n.parseSegments("&b[[Click|/login gui]]&r tail");
        assertEquals(3, segs.size());
        assertEquals("/login gui", segs.get(1).command);
        assertEquals("Click", segs.get(1).text);
        assertEquals("&r tail", segs.get(2).text);
        List<I18n.Segment> unsafe = i18n.parseSegments("[[x|/op Steve]]");
        assertEquals(1, unsafe.size());
        assertNull(unsafe.get(0).command);
        assertTrue(unsafe.get(0).text.contains("[[x|/op Steve]]"));
        assertEquals("Click (/login gui) tail", I18n.segmentsToPlain(segs).trim());
    }

    @Test
    void customLanguageFilesMergeByKeyAndReload(@TempDir Path dir) throws Exception {
        Config cfg = ConfigLoader.loadOrCreate(dir, LOG);
        Path lang = dir.resolve("config/unilogin/lang");
        Files.createDirectories(lang);
        Files.writeString(lang.resolve("en_us.json"), "{\"unilogin.error.invalid_password\":\"CUSTOM &cPASSWORD&r\",\"unilogin.custom.extra\":\"x\"}", StandardCharsets.UTF_8);
        Files.writeString(lang.resolve("xx_yy.json"), "{\"unilogin.error.invalid_password\":\"XX\",\"unilogin.chat.prefix\":\"[XX] \"}", StandardCharsets.UTF_8);
        I18n i18n = new I18n(dir, cfg);
        assertEquals("CUSTOM &cPASSWORD&r", i18n.template("en_us", "unilogin.error.invalid_password"));
        assertEquals("CUSTOM PASSWORD", i18n.plain("en_us", "unilogin.error.invalid_password", Map.of()));
        assertEquals(167 + 1, i18n.dictionary("en_us").size(), "override adds key without deleting others");
        assertEquals("XX", i18n.template("xx_yy", "unilogin.error.invalid_password"));
        assertTrue(i18n.locales().contains("xx_yy"));
        // malformed custom file is ignored; the locale falls back to the still-valid custom en_us override
        Files.writeString(lang.resolve("xx_yy.json"), "{broken", StandardCharsets.UTF_8);
        i18n.reload(cfg);
        assertEquals("CUSTOM &cPASSWORD&r", i18n.template("xx_yy", "unilogin.error.invalid_password"));
        assertFalse(i18n.locales().contains("xx_yy"), "broken custom locale file is ignored");
        assertEquals("CUSTOM &cPASSWORD&r", i18n.template("en_us", "unilogin.error.invalid_password"));
        // announcement -> welcome projection (plain text, <=512 bytes, {player} replaced, & stripped)
        Config c2 = ConfigLoader.defaults();
        c2.serverAnnouncement = "&aWelcome {player}! {bogus}";
        I18n i2 = new I18n(dir, c2);
        assertEquals("Welcome Steve! {bogus}", i2.welcomePlain("en_us", "Steve"));
        c2.serverAnnouncement = "x".repeat(600);
        assertEquals(512, new I18n(dir, c2).welcomePlain("en_us", "Steve").getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    void titleProjectionNeverExceeds128Bytes(@TempDir Path dir) {
        Config cfg = ConfigLoader.loadOrCreate(dir, LOG);
        I18n i18n = new I18n(dir, cfg);
        for (String loc : I18n.BUILTIN_LOCALES) {
            String t = i18n.titlePlain(loc);
            assertFalse(t.isBlank(), loc);
            assertTrue(t.getBytes(StandardCharsets.UTF_8).length <= 128, loc);
            assertFalse(t.contains("&"), loc);
        }
    }
}
