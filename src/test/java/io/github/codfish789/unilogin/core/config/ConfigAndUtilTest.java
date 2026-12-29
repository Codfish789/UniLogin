package io.github.codfish789.unilogin.core.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.util.Cidr;
import io.github.codfish789.unilogin.core.util.IpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConfigAndUtilTest {

    @Test
    void defaultsMatchContract() {
        UniLoginConfig c = UniLoginConfig.defaults();
        assertEquals(1, c.configVersion);
        assertEquals("en_us", c.language.defaultLocale);
        assertTrue(c.language.useClientLocale);
        assertEquals("config/unilogin/lang", c.language.customLangDirectory);
        assertEquals("", c.language.serverAnnouncement);
        assertEquals(30000, c.protocol.challengeTtlMs);
        assertEquals(40, c.protocol.noClientGraceTicks);
        assertEquals(60, c.protocol.authTimeoutSeconds);
        assertEquals(750, c.protocol.minSubmitIntervalMs);
        assertEquals(1, c.protocol.maxInFlightPerPlayer);
        assertEquals(4096, c.protocol.maxInboundMessageBytes);
        assertEquals(48, c.protocol.maxUsernameBytes);
        assertEquals(1000, c.protocol.guiReopenCooldownMs);
        // task-38: reminders restored (default 10s; 0 still disables repeats manually); display defaults to title.
        assertEquals(10, c.protocol.chatReminderIntervalSeconds);
        assertEquals("title", c.protocol.chatReminderDisplay);
        // task-43/73: unauthenticated isolation defaults to void (2b2t-style waiting room) since task-73.
        assertEquals("void", c.protocol.isolationMode);
        assertEquals(0, c.threads.authPoolSize);
        assertEquals(256, c.threads.authQueueCapacity);
        assertEquals(0, c.threads.cryptoPoolSize);
        assertEquals(128, c.threads.cryptoQueueCapacity);
        assertFalse(c.logging.debug);
        assertEquals(6, c.security.password.minLength);
        assertEquals(64, c.security.password.maxLength);
        assertEquals("^[A-Za-z0-9_.\\-!@#%^&*+=?]+$", c.security.password.whitelistRegex);
        assertTrue(c.security.password.forbidUsername);
        assertEquals(26, c.security.password.weakPasswordBlacklist.size());
        assertEquals("bcrypt-sha256", c.security.hash.algorithm);
        assertEquals("sha256", c.security.hash.prehash);
        assertEquals(12, c.security.hash.bcryptCost);
        assertTrue(c.security.hash.autoUpgrade);
        assertFalse(c.auth.enableInOnlineMode);
        assertEquals(3, c.auth.maxFailuresPerConnection);
        assertFalse(c.lan.authEnabled);
        assertTrue(c.lan.hostBypass);
        assertEquals("PREMIUM_AUTO_PASS", c.premium.policy);
        assertEquals("DENY_CONFLICT", c.premium.conflictPolicy);
        assertFalse(c.premium.trustNonOfflineUuidAsPremium);
        assertFalse(c.premium.requireSignedTextures);
        assertTrue(c.premium.trueuuidEnabled);
        assertEquals(30, c.premium.pendingTtlMinutes);
        assertTrue(c.registration.allowRegistration);
        assertTrue(c.registration.autoLoginOnRegister);
        assertEquals(3, c.registration.maxAccountsPerIp);
        assertTrue(c.registration.ipWhitelist.isEmpty());
        assertTrue(c.bans.account.enabled);
        assertEquals(5, c.bans.account.threshold);
        assertEquals(600, c.bans.account.windowSeconds);
        assertEquals(900, c.bans.account.banSeconds);
        assertFalse(c.bans.ip.enabled);
        assertEquals(10, c.bans.ip.threshold);
        assertEquals(600, c.bans.ip.windowSeconds);
        assertEquals(900, c.bans.ip.banSeconds);
        assertFalse(c.session.ipSession.enabled);
        assertEquals(1800, c.session.ipSession.ttlSeconds);
        assertEquals("NONE", c.proxy.mode);
        assertTrue(c.proxy.trustedProxies.isEmpty());
        assertEquals("", c.proxy.velocitySecret);
        assertFalse(c.proxy.allowIpSession);
        assertFalse(c.proxy.allowIpBan);
        assertFalse(c.proxy.allowIpRegistrationLimit);
        assertTrue(c.protection.damageImmunity);
        assertTrue(c.protection.hungerLock);
        assertTrue(c.protection.oxygenLock);
        assertTrue(c.protection.mobTargetImmunity);
        assertFalse(c.protection.blindnessEnabled);
        assertFalse(c.protection.inventoryBackupEnabled);
        assertFalse(c.protection.safeSpawnEnabled);
        assertEquals("GUI", c.ui.defaultUiMode);
        assertEquals("l", c.commands.aliases.get("login"));
        assertEquals("reg", c.commands.aliases.get("register"));
        assertEquals("cp", c.commands.aliases.get("changepassword"));
        assertEquals("", c.commands.aliases.get("logout"));
        assertEquals("", c.commands.aliases.get("unregister"));
        assertEquals("ul", c.commands.aliases.get("unilogin"));
        assertFalse(c.commands.unregisterEnabled);
        assertTrue(c.commands.changepasswordEnabled);
        assertTrue(c.commands.logoutEnabled);
        assertEquals(4, c.commands.adminOpLevel);
        assertTrue(c.commands.preAuthWhitelist.isEmpty());
        assertEquals(60, c.commands.confirmTimeoutSeconds);
        assertEquals(1, c.commands.purgeMinDays);
        assertTrue(c.audit.enabled);
        assertEquals("logs/unilogin-audit.log", c.audit.path);
        assertEquals("DAILY", c.audit.rotation);
        assertEquals(20, c.audit.maxFileSizeMb);
        assertEquals(30, c.audit.maxBackupFiles);
        assertEquals("SQLITE", c.storage.type);
        assertEquals("unilogin_", c.storage.tablePrefix);
        assertEquals("config/unilogin/unilogin.db", c.storage.sqliteFile);
        assertEquals(5000, c.storage.sqliteBusyTimeoutMs);
        assertEquals("NORMAL", c.storage.sqliteSynchronous);
        assertEquals(1000, c.storage.sqliteWalAutocheckpointPages);
        assertEquals("config/unilogin/unilogin-h2", c.storage.h2File);
        assertEquals("", c.storage.jdbcUrl);
        assertEquals("", c.storage.jdbcUsername);
        assertEquals("", c.storage.jdbcPassword);
        assertEquals(8, c.storage.poolMaximumPoolSize);
        assertEquals(2, c.storage.poolMinimumIdle);
        assertEquals(5000, c.storage.poolConnectionTimeoutMs);
        assertEquals(600000, c.storage.poolIdleTimeoutMs);
        assertEquals(1800000, c.storage.poolMaxLifetimeMs);
        assertEquals(300000, c.storage.poolKeepaliveMs);
        assertEquals(1024, c.storage.writeQueueCapacity);
        assertEquals(2000, c.storage.writeQueueOfferTimeoutMs);
        assertEquals(10000, c.storage.shutdownDrainTimeoutMs);
        assertEquals(24, c.storage.maintenanceIntervalHours);
        assertEquals(1000, c.storage.reconnectInitialDelayMs);
        assertEquals(60000, c.storage.reconnectMaxDelayMs);

        // Default object serializes to a document that reloads to the same normalized defaults.
        UniLoginConfig.LoadResult r = UniLoginConfig.load(writeTemp("{\"configVersion\":1}"), null, false);
        assertFalse(r.fatal);
        assertEquals(c.toPrettyJson(), r.config.toPrettyJson());
    }

    @TempDir
    Path tmp;

    private Path writeTemp(String content) {
        try {
            Path p = Files.createTempFile(tmp, "cfg", ".json");
            Files.writeString(p, content, StandardCharsets.UTF_8);
            return p;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void chatReminderDefaultsAndDisplayAreRestoredAndConfigurable() throws Exception {
        UniLoginConfig defaults = UniLoginConfig.defaults();
        assertEquals(10, defaults.protocol.chatReminderIntervalSeconds, "task-38 restores the 10s default");
        assertEquals("title", defaults.protocol.chatReminderDisplay, "task-38 default reminder display is title");
        JsonObject defJson = defaults.json();
        assertEquals(10, defJson.getAsJsonObject("protocol").get("chatReminderIntervalSeconds").getAsInt());
        assertEquals("title", defJson.getAsJsonObject("protocol").get("chatReminderDisplay").getAsString());

        UniLoginConfig.LoadResult chat = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":\"chat\"}}"), null, false);
        assertEquals("chat", chat.config.protocol.chatReminderDisplay);
        assertEquals(10, chat.config.protocol.chatReminderIntervalSeconds);

        UniLoginConfig.LoadResult upper = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":\"  ChAt  \",\"chatReminderIntervalSeconds\":0}}"), null, false);
        assertEquals("chat", upper.config.protocol.chatReminderDisplay, "case-insensitive chat");
        assertEquals(0, upper.config.protocol.chatReminderIntervalSeconds, "0 remains a manual opt-out");

        UniLoginConfig.LoadResult mixed = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":\"TiTlE\"}}"), null, false);
        assertEquals("title", mixed.config.protocol.chatReminderDisplay);

        UniLoginConfig.LoadResult invalid = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":\"banner\"}}"), null, false);
        assertEquals("title", invalid.config.protocol.chatReminderDisplay, "invalid display falls back to title");
        assertTrue(invalid.warnings.stream().anyMatch(w -> w.contains("protocol.chatReminderDisplay")),
                "invalid display is warned: " + invalid.warnings);
        assertFalse(invalid.warnings.toString().contains("banner"), "warnings never echo config values");

        UniLoginConfig.LoadResult nonString = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":123}}"), null, false);
        assertEquals("title", nonString.config.protocol.chatReminderDisplay);
        assertTrue(nonString.warnings.stream().anyMatch(w -> w.contains("protocol.chatReminderDisplay")));

        // reload: new display/interval take effect for the next cycle
        Path f = writeTemp("{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":\"chat\",\"chatReminderIntervalSeconds\":10}}");
        UniLoginConfig base = UniLoginConfig.load(f, null, false).config;
        Files.writeString(f, "{\"configVersion\":1,\"protocol\":{\"chatReminderDisplay\":\"TITLE\",\"chatReminderIntervalSeconds\":0}}",
                StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult reload = UniLoginConfig.load(f, base, true);
        assertFalse(reload.fatal);
        assertEquals("title", reload.config.protocol.chatReminderDisplay);
        assertEquals(0, reload.config.protocol.chatReminderIntervalSeconds);
        assertTrue(reload.config.toPrettyJson().contains("\"chatReminderDisplay\": \"title\""));
    }

    @Test
    void isolationModeDefaultsToVoidAndParsesExplicitLockdown() throws Exception {
        // task-73: default is void; explicit lockdown remains a supported legacy mode.
        UniLoginConfig defaults = UniLoginConfig.defaults();
        assertEquals("void", defaults.protocol.isolationMode);
        assertEquals("void", defaults.json().getAsJsonObject("protocol").get("isolationMode").getAsString());

        // missing key / empty protocol section -> default void (no warning)
        UniLoginConfig.LoadResult missing = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1}"), null, false);
        assertEquals("void", missing.config.protocol.isolationMode, "missing key defaults to void");
        assertFalse(missing.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")), "missing key is not invalid: " + missing.warnings);

        UniLoginConfig.LoadResult v = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"void\"}}"), null, false);
        assertEquals("void", v.config.protocol.isolationMode);
        assertTrue(v.config.toPrettyJson().contains("\"isolationMode\": \"void\""));

        UniLoginConfig.LoadResult upper = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"  VoId  \"}}"), null, false);
        assertEquals("void", upper.config.protocol.isolationMode, "case-insensitive/trim");

        UniLoginConfig.LoadResult lockdown = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"LOCKDOWN\"}}"), null, false);
        assertEquals("lockdown", lockdown.config.protocol.isolationMode, "explicit lockdown still supported");
        assertTrue(lockdown.config.toPrettyJson().contains("\"isolationMode\": \"lockdown\""));
        assertFalse(lockdown.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")), "explicit lockdown is valid: " + lockdown.warnings);

        UniLoginConfig.LoadResult lockdownTrim = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"  lockdown  \"}}"), null, false);
        assertEquals("lockdown", lockdownTrim.config.protocol.isolationMode);

        UniLoginConfig.LoadResult invalid = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"banner\"}}"), null, false);
        assertEquals("void", invalid.config.protocol.isolationMode, "invalid -> void fallback (task-73)");
        assertTrue(invalid.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")), "invalid mode warned: " + invalid.warnings);
        assertFalse(invalid.warnings.toString().contains("banner"), "warnings never echo config values");
        assertTrue(invalid.warnings.stream().anyMatch(w -> w.contains("void")), "warning names the void fallback: " + invalid.warnings);

        UniLoginConfig.LoadResult nonString = UniLoginConfig.load(
                writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":1}}"), null, false);
        assertEquals("void", nonString.config.protocol.isolationMode, "non-string -> void fallback");
        assertTrue(nonString.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")));

        // reload: an explicit mode switch applies for new / relocked episodes (void -> lockdown),
        // and an invalid value falls back to void with a warning.
        Path f = writeTemp("{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"void\"}}");
        UniLoginConfig base = UniLoginConfig.load(f, null, false).config;
        assertEquals("void", base.protocol.isolationMode);
        Files.writeString(f, "{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"lockdown\"}}", StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult reload = UniLoginConfig.load(f, base, true);
        assertFalse(reload.fatal);
        assertEquals("lockdown", reload.config.protocol.isolationMode);
        Files.writeString(f, "{\"configVersion\":1,\"protocol\":{\"isolationMode\":\"nonsense\"}}", StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult reload2 = UniLoginConfig.load(f, reload.config, true);
        assertFalse(reload2.fatal);
        assertEquals("void", reload2.config.protocol.isolationMode, "reload invalid -> void");
        assertTrue(reload2.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")));
    }

    @Test
    void generatesDefaultFileWhenMissing() throws Exception {
        Path f = tmp.resolve("nested/config.json");
        UniLoginConfig.LoadResult r = UniLoginConfig.load(f, null, false);
        assertTrue(r.wroteDefaultFile);
        assertTrue(Files.exists(f));
        JsonObject written = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
        assertEquals(UniLoginConfig.defaults().json(), written);
        assertFalse(written.has("_comment"));
        // reloading the generated file yields identical normalized JSON
        UniLoginConfig.LoadResult r2 = UniLoginConfig.load(f, null, false);
        assertEquals(written, r2.config.json());
        assertTrue(r2.ignoredKeys.isEmpty());
    }

    @Test
    void invalidSyntaxFallsBackToDefaultsAtStartupAndKeepsPreviousOnReload() throws Exception {
        UniLoginConfig prev = UniLoginConfig.defaults();
        Path bad = writeTemp("{ this is not json ");
        UniLoginConfig.LoadResult startup = UniLoginConfig.load(bad, null, false);
        assertTrue(startup.fatal);
        assertNotNull(startup.error);
        assertEquals(prev.toPrettyJson(), startup.config.toPrettyJson());

        Path badVersion = writeTemp("{\"configVersion\":2}");
        assertTrue(UniLoginConfig.load(badVersion, null, false).fatal);
        UniLoginConfig.LoadResult reload = UniLoginConfig.load(bad, prev, true);
        assertTrue(reload.fatal);
        assertEquals(prev.toPrettyJson(), reload.config.toPrettyJson());
    }

    @Test
    void invalidValuesFallBackAndAreReportedByNameOnly() throws Exception {
        Path f = writeTemp("{\"configVersion\":1,\"protocol\":{\"authTimeoutSeconds\":9999,\"challengeTtlMs\":\"x\",\"minSubmitIntervalMs\":5000},"
                + "\"security\":{\"password\":{\"minLength\":64,\"maxLength\":6,\"whitelistRegex\":\".*\",\"weakPasswordBlacklist\":[\"password\",\"bad word\",123]},\"hash\":{\"bcryptCost\":20,\"algorithm\":\"md5\"}},"
                + "\"ui\":{\"defaultUiMode\":\"NOPE\"},\"unknownTop\":1}");
        UniLoginConfig.LoadResult r = UniLoginConfig.load(f, null, false);
        assertFalse(r.fatal);
        // invalid -> defaults, listed by key name only
        assertEquals(60, r.config.protocol.authTimeoutSeconds);
        assertEquals(30000, r.config.protocol.challengeTtlMs);
        assertEquals(5000, r.config.protocol.minSubmitIntervalMs);
        assertTrue(r.ignoredKeys.contains("protocol.authTimeoutSeconds"));
        assertTrue(r.ignoredKeys.contains("protocol.challengeTtlMs"));
        // pair constraint failed -> both fall back to 6/64
        assertEquals(6, r.config.security.password.minLength);
        assertEquals(64, r.config.security.password.maxLength);
        // loosened regex rejected -> default
        assertEquals("^[A-Za-z0-9_.\\-!@#%^&*+=?]+$", r.config.security.password.whitelistRegex);
        assertTrue(r.ignoredKeys.contains("security.password.whitelistRegex"));
        // weak entries: invalid ones dropped, valid ones kept
        assertEquals(List.of("password"), r.config.security.password.weakPasswordBlacklist);
        assertEquals(12, r.config.security.hash.bcryptCost);
        assertEquals("bcrypt-sha256", r.config.security.hash.algorithm);
        assertTrue(r.ignoredKeys.contains("security.hash.bcryptCost"));
        assertTrue(r.ignoredKeys.contains("security.hash.algorithm"));
        assertEquals("GUI", r.config.ui.defaultUiMode);
        assertTrue(r.ignoredKeys.contains("ui.defaultUiMode"));
        assertFalse(r.config.toPrettyJson().contains("unknownTop"));
        // never echo values into warnings/errors
        assertFalse(r.warnings.toString().contains("bad word"));
    }

    @Test
    void reloadAppliesValidKeysKeepsOldForInvalidAndListsStorageNamesOnly() throws Exception {
        Path f = writeTemp("{\"configVersion\":1,\"protocol\":{\"authTimeoutSeconds\":90},\"ui\":{\"defaultUiMode\":\"CHAT\"},"
                + "\"storage\":{\"type\":\"SQLITE\",\"sqlite\":{\"file\":\"a.db\"},\"jdbc\":{\"password\":\"old-secret-value\"}}}");
        UniLoginConfig first = UniLoginConfig.load(f, null, false).config;
        assertEquals(90, first.protocol.authTimeoutSeconds);
        assertEquals("CHAT", first.ui.defaultUiMode);
        assertEquals("old-secret-value", first.storage.jdbcPassword);

        Path g = writeTemp("{\"configVersion\":1,\"protocol\":{\"authTimeoutSeconds\":120,\"minSubmitIntervalMs\":99999},\"ui\":{\"defaultUiMode\":\"BOGUS\"},"
                + "\"storage\":{\"type\":\"H2\",\"sqlite\":{\"file\":\"b.db\"},\"jdbc\":{\"password\":\"new-secret-value\"}}}");
        UniLoginConfig.LoadResult r = UniLoginConfig.load(g, first, true);
        assertFalse(r.fatal);
        assertEquals(120, r.config.protocol.authTimeoutSeconds, "valid change applied");
        assertEquals(750, r.config.protocol.minSubmitIntervalMs, "invalid reload keeps old value");
        assertEquals("CHAT", r.config.ui.defaultUiMode, "invalid reload keeps old value");
        // storage untouched on reload; only key names are reported
        assertEquals("SQLITE", r.config.storage.type);
        assertEquals("a.db", r.config.storage.sqliteFile);
        assertEquals("old-secret-value", r.config.storage.jdbcPassword);
        assertTrue(r.restartRequiredKeys.contains("storage.type"));
        assertTrue(r.restartRequiredKeys.contains("storage.sqlite.file"));
        assertTrue(r.restartRequiredKeys.contains("storage.jdbc.password"));
        for (String k : r.restartRequiredKeys) {
            assertFalse(k.contains("secret"), "only key names, never values: " + k);
        }
        assertFalse(r.restartRequiredKeys.toString().contains("secret"));
    }

    @Test
    void aliasConflictResolution() {
        assertEquals("", UniLoginConfig.resolveAliases(java.util.Map.of("login", "gui", "unilogin", "ul"), new java.util.ArrayList<>()).get("login"));
        var dup = UniLoginConfig.resolveAliases(java.util.Map.of("login", "x", "register", "x", "unilogin", "ul"), new java.util.ArrayList<>());
        assertEquals("", dup.get("login"));
        assertEquals("", dup.get("register"));
        assertEquals("ul", dup.get("unilogin"));
        var root = UniLoginConfig.resolveAliases(java.util.Map.of("login", "register", "register", "reg"), new java.util.ArrayList<>());
        assertEquals("", root.get("login"));
        assertEquals("reg", root.get("register"));
        var ok = UniLoginConfig.resolveAliases(java.util.Map.of("login", "l2", "register", ""), new java.util.ArrayList<>());
        assertEquals("l2", ok.get("login"));
        assertEquals("", ok.get("register"));
    }

    @Test
    void ipNormalizationAndCidr() {
        assertEquals("203.0.113.10", IpUtil.normalize("203.0.113.10"));
        assertEquals("::1", IpUtil.normalize("0:0:0:0:0:0:0:1"));
        assertEquals("::1", IpUtil.normalize("::1"));
        assertEquals("2001:db8::1", IpUtil.normalize("2001:0db8:0000:0000:0000:0000:0000:0001"));
        assertEquals("fe80::1", IpUtil.normalize("fe80::1"));
        assertEquals("1.2.3.4", IpUtil.normalize("::ffff:1.2.3.4"));
        assertEquals("1.2.3.4", IpUtil.normalize("1.2.3.4"));
        assertNull(IpUtil.normalize("example.com"));
        assertNull(IpUtil.normalize("256.1.1.1"));
        assertNull(IpUtil.normalize("1.2.3"));
        assertNull(IpUtil.normalize("1.2.3.4:25565"));
        assertNull(IpUtil.normalize("fe80::1%eth0"));
        assertNull(IpUtil.normalize(" 1.2.3.4"));
        assertNull(IpUtil.normalize("1.2.3.4 "));
        assertNull(IpUtil.normalize(""));
        assertNull(IpUtil.normalize("1::2::3"));
        assertNull(IpUtil.normalize("::ffff:999.1.1.1"));
        assertTrue(IpUtil.isLoopback("127.0.0.1"));
        assertTrue(IpUtil.isLoopback("127.255.0.9"));
        assertTrue(IpUtil.isLoopback("::1"));
        assertFalse(IpUtil.isLoopback("10.0.0.1"));
        assertFalse(IpUtil.isLoopback("::2"));

        assertTrue(Cidr.parse("10.0.0.0/8").matches("10.5.6.7"));
        assertFalse(Cidr.parse("10.0.0.0/8").matches("11.5.6.7"));
        assertTrue(Cidr.parse("203.0.113.7").matches("203.0.113.7"));
        assertFalse(Cidr.parse("203.0.113.7").matches("203.0.113.8"));
        assertTrue(Cidr.parse("2001:db8::/32").matches("2001:db8:ffff::1"));
        assertFalse(Cidr.parse("2001:db8::/32").matches("2001:db9::1"));
        assertTrue(Cidr.parse("192.168.1.0/24").matches("192.168.1.255"));
        assertFalse(Cidr.parse("192.168.1.0/24").matches("192.168.2.1"));
        assertNull(Cidr.parse("10.0.0.0/33"));
        assertNull(Cidr.parse("10.0.0.0/-1"));
        assertNull(Cidr.parse("10.0.0.0/"));
        assertNull(Cidr.parse("host/8"));
        assertNull(Cidr.parse(" 10.0.0.0/8"));
        assertTrue(Cidr.parse("10.0.0.0/8").matches("::ffff:10.1.2.3"), "IPv4-mapped IPv6 normalizes to IPv4 and matches IPv4 networks");
    }

    @Test
    void preAuthWhitelistAndIpnWhitelistAreSanitized() throws Exception {
        Path f = writeTemp("{\"configVersion\":1,\"registration\":{\"ipWhitelist\":[\"10.0.0.0/8\",\"nonsense\",\"2001:db8::/32\"]},"
                + "\"commands\":{\"preAuthWhitelist\":[\"helpop\",\"BAD!\",\"foo:bar\",\"x\"]}}");
        UniLoginConfig.LoadResult r = UniLoginConfig.load(f, null, false);
        assertEquals(List.of("10.0.0.0/8", "2001:db8::/32"), r.config.registration.ipWhitelist);
        assertEquals(List.of("helpop", "foo:bar", "x"), r.config.commands.preAuthWhitelist);
        assertTrue(r.config.registration.isIpWhitelisted("10.4.5.6"));
        assertFalse(r.config.registration.isIpWhitelisted("192.168.1.1"));
        assertTrue(r.config.registration.isIpWhitelisted("2001:db8::99"));
    }

    @Test
    void hotReloadStringKeysApplyNewValuesAndKeepOldOnInvalid() throws Exception {
        // H-08: UniLoginConfig.Builder.str() must read from the NEW root on reload, not old!
        Path f1 = writeTemp("{\"configVersion\":1,\"language\":{\"defaultLocale\":\"en_us\",\"serverAnnouncement\":\"Hello v1\"},"
                + "\"ui\":{\"loginMode\":\"CHAT\",\"chatLogin\":{\"titleText\":\"OldTitle\",\"chatText\":\"OldChat\"}}}");
        UniLoginConfig base = UniLoginConfig.load(f1, null, false).config;
        assertEquals("en_us", base.language.defaultLocale);
        assertEquals("Hello v1", base.language.serverAnnouncement);
        assertEquals("OldTitle", base.ui.chatLogin.titleText);
        assertEquals("OldChat", base.ui.chatLogin.chatText);

        Path f2 = writeTemp("{\"configVersion\":1,\"language\":{\"defaultLocale\":\"zh_cn\",\"serverAnnouncement\":\"Hello v2\"},"
                + "\"ui\":{\"loginMode\":\"CHAT\",\"chatLogin\":{\"titleText\":\"NewTitle\",\"chatText\":\"NewChat\"}}}");
        UniLoginConfig.LoadResult r = UniLoginConfig.load(f2, base, true);
        assertFalse(r.fatal);
        assertEquals("zh_cn", r.config.language.defaultLocale, "H-08: reloaded string key must apply new value");
        assertEquals("Hello v2", r.config.language.serverAnnouncement, "H-08: reloaded announcement must apply new value");
        assertEquals("NewTitle", r.config.ui.chatLogin.titleText, "H-08: reloaded titleText must apply new value");
        assertEquals("NewChat", r.config.ui.chatLogin.chatText, "H-08: reloaded chatText must apply new value");

        // Invalid string value during reload falls back to previous valid value
        Path f3 = writeTemp("{\"configVersion\":1,\"language\":{\"defaultLocale\":\"!!!INVALID!!!\"}}");
        UniLoginConfig.LoadResult rBad = UniLoginConfig.load(f3, r.config, true);
        assertFalse(rBad.fatal);
        assertEquals("zh_cn", rBad.config.language.defaultLocale, "invalid string reload must keep previous value");
    }

    @Test
    void nonIpStringsFailClosedForConfirmedClientIp() {
        // H-05: "local", "<unknown>", null, loopback, and trusted proxies must never be confirmed client IPs.
        assertFalse(IpUtil.isConfirmedClientIp("local", ip -> false));
        assertFalse(IpUtil.isConfirmedClientIp("<unknown>", ip -> false));
        assertFalse(IpUtil.isConfirmedClientIp(null, ip -> false));
        assertFalse(IpUtil.isConfirmedClientIp("", ip -> false));
        assertFalse(IpUtil.isConfirmedClientIp("127.0.0.1", ip -> false));
        assertFalse(IpUtil.isConfirmedClientIp("::1", ip -> false));
        assertFalse(IpUtil.isConfirmedClientIp("10.0.0.1", ip -> "10.0.0.1".equals(ip)));
        assertTrue(IpUtil.isConfirmedClientIp("203.0.113.10", ip -> false));
        assertTrue(IpUtil.isConfirmedClientIp("::ffff:203.0.113.10", ip -> false));
    }
}
