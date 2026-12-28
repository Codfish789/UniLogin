package io.github.codfish789.unilogin.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import io.github.codfish789.unilogin.protocol.Protocol;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Loads, validates and writes {@code config/unilogin/config.json} (RUNTIME.md §1, §2).
 * Invalid values fall back to safe defaults (startup) or keep old values (reload); storage/threads
 * are restart-only and never changed by reload.
 */
public final class ConfigLoader {
    private static final Pattern TABLE_PREFIX = Pattern.compile("^[a-z][a-z0-9_]{0,15}$");
    private static final Pattern ALIAS = Pattern.compile("^[a-z0-9_]{1,16}$");
    private static final Pattern PREAUTH_CMD = Pattern.compile("^[a-z0-9_.:-]{1,32}$");
    private static final Pattern LOCALE = Pattern.compile("^[a-z]{2,8}(_[a-z0-9]{2,8})?$");
    private static final String[] ROOT_COMMANDS = {"login", "register", "logout", "changepassword", "unregister", "unilogin"};
    private static final String[] HARD_DISALLOWED_SAMPLES = {"\u00A0", "\u00A7", "\u200B", "\u3000", "\u4E2D", "\uD83D\uDE00"};

    private ConfigLoader() {
    }

    public static Path configFile(Path gameDir) {
        return gameDir.resolve("config").resolve("unilogin").resolve("config.json");
    }

    /** Result of a reload: new config + diagnostics (never contains values). */
    public static final class ReloadOutcome {
        public final boolean ok;
        public final Config config;
        public final List<String> invalidKeys;
        public final List<String> restartRequired;

        ReloadOutcome(boolean ok, Config config, List<String> invalidKeys, List<String> restartRequired) {
            this.ok = ok;
            this.config = config;
            this.invalidKeys = invalidKeys;
            this.restartRequired = restartRequired;
        }
    }

    /** Loads the config or creates the default file on first start. Never throws on bad content. */
    public static Config loadOrCreate(Path gameDir, Logger log) {
        Path file = configFile(gameDir);
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.write(file, Config.DEFAULT_JSON.getBytes(StandardCharsets.UTF_8));
                log.info("UniLogin: created default config at {}", gameDir.relativize(file).toString().replace('\\', '/'));
                Config d = defaults();
                d.sourceJson = Config.DEFAULT_JSON;
                return d;
            }
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            JsonObject root = parseRoot(text);
            if (root == null) {
                log.error("UniLogin: config.json is not valid JSON; using all built-in defaults (file left untouched)");
                return defaults();
            }
            int cv = configVersionState(root);
            if (cv < 0) {
                log.warn("UniLogin: config.json has no configVersion; treating as 1");
            } else if (cv == 0) {
                log.error("UniLogin: config.json configVersion is not 1; using all built-in defaults (file left untouched)");
                return defaults();
            }
            List<String> invalid = new ArrayList<>();
            Config cfg = parse(root, invalid, log);
            if (!invalid.isEmpty()) {
                log.warn("UniLogin: config keys fell back to defaults due to invalid values: {}", invalid);
            }
            cfg.sourceJson = text;
            return cfg;
        } catch (Exception e) {
            log.error("UniLogin: failed to read config.json ({}); using built-in defaults", e.getClass().getSimpleName());
            return defaults();
        }
    }

    /** Reloads the config atomically, keeping old values for invalid keys and all storage/threads keys. */
    public static ReloadOutcome reload(Path gameDir, Config old, Logger log) {
        Path file = configFile(gameDir);
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("UniLogin: reload failed, config.json unreadable; keeping previous configuration");
            return new ReloadOutcome(false, old, new ArrayList<>(), new ArrayList<>());
        }
        JsonObject root = parseRoot(text);
        if (root == null) {
            log.warn("UniLogin: reload failed, config.json is not valid JSON; keeping previous configuration");
            return new ReloadOutcome(false, old, new ArrayList<>(), new ArrayList<>());
        }
        if (configVersionState(root) == 0) {
            log.warn("UniLogin: reload failed, configVersion is not 1; keeping previous configuration");
            return new ReloadOutcome(false, old, new ArrayList<>(), new ArrayList<>());
        }
        List<String> invalid = new ArrayList<>();
        Config fresh = parse(root, invalid, log);
        // Invalid/out-of-range keys keep their previous effective values on reload (RUNTIME §1.1).
        if (!invalid.isEmpty() && old.sourceJson != null) {
            JsonObject oldRoot = parseRoot(old.sourceJson);
            if (oldRoot != null) {
                JsonObject merged = root.deepCopy();
                for (String key : invalid) {
                    JsonElement oldVal = getByPath(oldRoot, key);
                    if (oldVal != null) {
                        setByPath(merged, key, oldVal.deepCopy());
                    }
                }
                List<String> invalidAgain = new ArrayList<>();
                Config reparsed = parse(merged, invalidAgain, log);
                fresh = reparsed;
            }
        }
        fresh.sourceJson = text;
        List<String> restartRequired = new ArrayList<>();
        // Restart-only key groups: keep old values; report changed key names (never values).
        restartRequired.addAll(restartDiff(old, fresh, "threads"));
        restartRequired.addAll(restartDiff(old, fresh, "storage"));
        fresh.authPoolSize = old.authPoolSize;
        fresh.authQueueCapacity = old.authQueueCapacity;
        fresh.cryptoPoolSize = old.cryptoPoolSize;
        fresh.cryptoQueueCapacity = old.cryptoQueueCapacity;
        copyStorage(old, fresh);
        return new ReloadOutcome(true, fresh, invalid, restartRequired);
    }

    private static List<String> restartDiff(Config old, Config fresh, String group) {
        List<String> diffs = new ArrayList<>();
        String a = groupSnapshot(old, group);
        String b = groupSnapshot(fresh, group);
        if (!a.equals(b)) {
            diffs.add(group + ".*");
        }
        return diffs;
    }

    private static String groupSnapshot(Config c, String group) {
        if ("threads".equals(group)) {
            return c.authPoolSize + "/" + c.authQueueCapacity + "/" + c.cryptoPoolSize + "/" + c.cryptoQueueCapacity;
        }
        return String.join("|",
                c.storageType, c.tablePrefix, c.sqliteFile, String.valueOf(c.sqliteBusyTimeoutMs), c.sqliteSynchronous,
                String.valueOf(c.sqliteWalAutocheckpointPages), c.h2File, c.jdbcUrl, c.jdbcUsername, c.jdbcPassword,
                String.valueOf(c.poolMaximumPoolSize), String.valueOf(c.poolMinimumIdle),
                String.valueOf(c.poolConnectionTimeoutMs), String.valueOf(c.poolIdleTimeoutMs),
                String.valueOf(c.poolMaxLifetimeMs), String.valueOf(c.poolKeepaliveMs),
                String.valueOf(c.writeQueueCapacity), String.valueOf(c.writeQueueOfferTimeoutMs),
                String.valueOf(c.shutdownDrainTimeoutMs), String.valueOf(c.maintenanceIntervalHours),
                String.valueOf(c.reconnectInitialDelayMs), String.valueOf(c.reconnectMaxDelayMs));
    }

    private static void copyStorage(Config old, Config fresh) {
        fresh.storageType = old.storageType;
        fresh.tablePrefix = old.tablePrefix;
        fresh.sqliteFile = old.sqliteFile;
        fresh.sqliteBusyTimeoutMs = old.sqliteBusyTimeoutMs;
        fresh.sqliteSynchronous = old.sqliteSynchronous;
        fresh.sqliteWalAutocheckpointPages = old.sqliteWalAutocheckpointPages;
        fresh.h2File = old.h2File;
        fresh.jdbcUrl = old.jdbcUrl;
        fresh.jdbcUsername = old.jdbcUsername;
        fresh.jdbcPassword = old.jdbcPassword;
        fresh.poolMaximumPoolSize = old.poolMaximumPoolSize;
        fresh.poolMinimumIdle = old.poolMinimumIdle;
        fresh.poolConnectionTimeoutMs = old.poolConnectionTimeoutMs;
        fresh.poolIdleTimeoutMs = old.poolIdleTimeoutMs;
        fresh.poolMaxLifetimeMs = old.poolMaxLifetimeMs;
        fresh.poolKeepaliveMs = old.poolKeepaliveMs;
        fresh.writeQueueCapacity = old.writeQueueCapacity;
        fresh.writeQueueOfferTimeoutMs = old.writeQueueOfferTimeoutMs;
        fresh.shutdownDrainTimeoutMs = old.shutdownDrainTimeoutMs;
        fresh.maintenanceIntervalHours = old.maintenanceIntervalHours;
        fresh.reconnectInitialDelayMs = old.reconnectInitialDelayMs;
        fresh.reconnectMaxDelayMs = old.reconnectMaxDelayMs;
    }

    public static Config defaults() {
        try {
            return parse(JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject(), new ArrayList<>(), null);
        } catch (Exception e) {
            throw new IllegalStateException("built-in default config is invalid", e);
        }
    }

    private static JsonObject parseRoot(String text) {
        try {
            JsonElement el = JsonParser.parseString(text);
            if (el == null || !el.isJsonObject()) {
                return null;
            }
            return el.getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    /** -1 = missing, 0 = invalid (not numeric 1), 1 = valid. */
    private static int configVersionState(JsonObject root) {
        JsonElement v = root.get("configVersion");
        if (v == null) {
            return -1;
        }
        try {
            if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber() && v.getAsDouble() == 1.0) {
                return 1;
            }
        } catch (Exception ignored) {
            // fall through
        }
        return 0;
    }

    private static JsonElement getByPath(JsonObject root, String dotted) {
        String[] parts = dotted.split("\\.");
        JsonObject cur = root;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonElement e = cur.get(parts[i]);
            if (e == null || !e.isJsonObject()) {
                return null;
            }
            cur = e.getAsJsonObject();
        }
        return cur.get(parts[parts.length - 1]);
    }

    private static void setByPath(JsonObject root, String dotted, JsonElement value) {
        String[] parts = dotted.split("\\.");
        JsonObject cur = root;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonElement e = cur.get(parts[i]);
            if (e == null || !e.isJsonObject()) {
                JsonObject n = new JsonObject();
                cur.add(parts[i], n);
                cur = n;
            } else {
                cur = e.getAsJsonObject();
            }
        }
        cur.add(parts[parts.length - 1], value);
    }

    // ------------------------------------------------------------------ parsing

    private static final class P {
        final List<String> invalid;
        final Logger log;

        P(List<String> invalid, Logger log) {
            this.invalid = invalid;
            this.log = log;
        }

        void bad(String key) {
            invalid.add(key);
        }

        JsonObject obj(JsonObject parent, String key, String full) {
            if (parent == null) {
                return null;
            }
            JsonElement e = parent.get(key);
            if (e == null) {
                return null;
            }
            if (!e.isJsonObject()) {
                bad(full);
                return null;
            }
            return e.getAsJsonObject();
        }

        String str(JsonObject parent, String key, String full, String def) {
            if (parent == null) {
                return def;
            }
            JsonElement e = parent.get(key);
            if (e == null) {
                return def;
            }
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
                bad(full);
                return def;
            }
            return e.getAsString();
        }

        Boolean bool(JsonObject parent, String key, String full, boolean def) {
            if (parent == null) {
                return def;
            }
            JsonElement e = parent.get(key);
            if (e == null) {
                return def;
            }
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
                bad(full);
                return def;
            }
            return e.getAsBoolean();
        }

        Integer integer(JsonObject parent, String key, String full, int def, int min, int max) {
            if (parent == null) {
                return def;
            }
            JsonElement e = parent.get(key);
            if (e == null) {
                return def;
            }
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                bad(full);
                return def;
            }
            try {
                double d = e.getAsDouble();
                long l = e.getAsLong();
                if (d != (double) l || l < min || l > max) {
                    bad(full);
                    return def;
                }
                return (int) l;
            } catch (Exception ex) {
                bad(full);
                return def;
            }
        }

        String enumStr(JsonObject parent, String key, String full, String def, String... allowed) {
            String v = str(parent, key, full, def);
            for (String a : allowed) {
                if (a.equals(v)) {
                    return v;
                }
            }
            bad(full);
            return def;
        }

        /** ui.loginMode: trim + uppercase; anything outside AUTO/GUI/CHAT is a bad key -> AUTO. */
        String loginMode(JsonObject parent, String key, String full, String def) {
            if (parent == null) {
                return def;
            }
            JsonElement e = parent.get(key);
            if (e == null) {
                return def;
            }
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
                bad(full);
                return def;
            }
            String norm = LoginModePolicy.normalizeLoginMode(e.getAsString());
            if (!LoginModePolicy.isValidLoginMode(norm)) {
                bad(full);
                return def;
            }
            return norm;
        }

        /** Custom title/chat text: wrong type/length/control char -> "" + bad key. */
        String customText(JsonObject parent, String key, String full, int maxLength) {
            String v = str(parent, key, full, "");
            if (!LoginModePolicy.validCustomText(v, maxLength)) {
                bad(full);
                return "";
            }
            return v;
        }

        List<String> strArray(JsonObject parent, String key, String full) {
            List<String> out = new ArrayList<>();
            if (parent == null) {
                return out;
            }
            JsonElement e = parent.get(key);
            if (e == null) {
                return out;
            }
            if (!e.isJsonArray()) {
                bad(full);
                return out;
            }
            JsonArray arr = e.getAsJsonArray();
            for (int i = 0; i < arr.size(); i++) {
                JsonElement item = arr.get(i);
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                    bad(full);
                    return new ArrayList<>();
                }
                out.add(item.getAsString());
            }
            return out;
        }
    }

    /** Parses a JSON config object into a fresh Config with safe validation. */
    public static Config parse(JsonObject root, List<String> invalid, Logger log) {
        P p = new P(invalid, log);
        Config c = new Config();

        // ---- language
        JsonObject language = p.obj(root, "language", "language");
        String loc = p.str(language, "defaultLocale", "language.defaultLocale", "en_us");
        loc = normLocale(loc);
        if (!LOCALE.matcher(loc).matches()) {
            p.bad("language.defaultLocale");
            loc = "en_us";
        }
        c.defaultLocale = loc;
        c.useClientLocale = p.bool(language, "useClientLocale", "language.useClientLocale", true);
        String dir = p.str(language, "customLangDirectory", "language.customLangDirectory", "config/unilogin/lang");
        if (!isSafeRelative(dir)) {
            p.bad("language.customLangDirectory");
            dir = "config/unilogin/lang";
        }
        c.customLangDirectory = dir;
        String ann = p.str(language, "serverAnnouncement", "language.serverAnnouncement", "");
        if (!validAnnouncement(ann)) {
            p.bad("language.serverAnnouncement");
            ann = "";
        }
        c.serverAnnouncement = ann;

        // ---- protocol
        JsonObject protocol = p.obj(root, "protocol", "protocol");
        c.challengeTtlMs = p.integer(protocol, "challengeTtlMs", "protocol.challengeTtlMs", 30000, 5000, 120000);
        c.noClientGraceTicks = p.integer(protocol, "noClientGraceTicks", "protocol.noClientGraceTicks", 40, 10, 200);
        c.authTimeoutSeconds = p.integer(protocol, "authTimeoutSeconds", "protocol.authTimeoutSeconds", 60, 10, 600);
        c.minSubmitIntervalMs = p.integer(protocol, "minSubmitIntervalMs", "protocol.minSubmitIntervalMs", 750, 0, 10000);
        c.maxInFlightPerPlayer = p.integer(protocol, "maxInFlightPerPlayer", "protocol.maxInFlightPerPlayer", 1, 1, 1);
        c.maxInboundMessageBytes = p.integer(protocol, "maxInboundMessageBytes", "protocol.maxInboundMessageBytes", 4096, 512, 4096);
        c.maxUsernameBytes = p.integer(protocol, "maxUsernameBytes", "protocol.maxUsernameBytes", 48, 16, 48);
        c.guiReopenCooldownMs = p.integer(protocol, "guiReopenCooldownMs", "protocol.guiReopenCooldownMs", 1000, 0, 10000);
        c.chatReminderIntervalSeconds = p.integer(protocol, "chatReminderIntervalSeconds", "protocol.chatReminderIntervalSeconds", 10, 0, 300);
        // UX standard §1: case-insensitive + trimmed; invalid values fall back to the documented
        // default and are reported through the invalid-key list (WARN; kept old value on reload).
        String display = p.str(protocol, "chatReminderDisplay", "protocol.chatReminderDisplay", "title");
        String normDisplay = display == null ? "title" : display.trim().toLowerCase(Locale.ROOT);
        if (!"title".equals(normDisplay) && !"chat".equals(normDisplay)) {
            p.bad("protocol.chatReminderDisplay");
            normDisplay = "title";
        }
        c.chatReminderDisplay = normDisplay;
        // UX standard §5 (2026-12-25): default void; only an explicit "lockdown" selects legacy
        // lockdown, every invalid value falls back to void and is reported through p.bad (WARN).
        String isolation = p.str(protocol, "isolationMode", "protocol.isolationMode", "void");
        String normIsolation = isolation == null ? "void" : isolation.trim().toLowerCase(Locale.ROOT);
        if (!"lockdown".equals(normIsolation) && !"void".equals(normIsolation)) {
            p.bad("protocol.isolationMode");
            normIsolation = "void";
        }
        c.isolationMode = normIsolation;

        // ---- threads
        JsonObject threads = p.obj(root, "threads", "threads");
        c.authPoolSize = p.integer(threads, "authPoolSize", "threads.authPoolSize", 0, 0, 32);
        if (c.authPoolSize > 0 && c.authPoolSize < 1) {
            c.authPoolSize = 0;
        }
        c.authQueueCapacity = p.integer(threads, "authQueueCapacity", "threads.authQueueCapacity", 256, 16, 4096);
        c.cryptoPoolSize = p.integer(threads, "cryptoPoolSize", "threads.cryptoPoolSize", 0, 0, 16);
        c.cryptoQueueCapacity = p.integer(threads, "cryptoQueueCapacity", "threads.cryptoQueueCapacity", 128, 8, 2048);

        // ---- logging
        JsonObject logging = p.obj(root, "logging", "logging");
        c.debug = p.bool(logging, "debug", "logging.debug", false);

        // ---- security
        JsonObject security = p.obj(root, "security", "security");
        JsonObject password = p.obj(security, "password", "security.password");
        int min = p.integer(password, "minLength", "security.password.minLength", 6, 6, 64);
        int max = p.integer(password, "maxLength", "security.password.maxLength", 64, 6, 128);
        if (min > max) {
            p.bad("security.password.minLength");
            p.bad("security.password.maxLength");
            min = 6;
            max = 64;
        }
        c.minPasswordLength = min;
        c.maxPasswordLength = max;
        String regex = p.str(password, "whitelistRegex", "security.password.whitelistRegex", Config.DEFAULT_WHITELIST_REGEX);
        Pattern compiled = validateWhitelistRegex(regex);
        if (compiled == null) {
            p.bad("security.password.whitelistRegex");
            regex = Config.DEFAULT_WHITELIST_REGEX;
            compiled = Pattern.compile(regex);
        }
        c.whitelistRegex = regex;
        c.whitelistPattern = compiled;
        c.forbidUsername = p.bool(password, "forbidUsername", "security.password.forbidUsername", true);
        List<String> rawWeak = p.strArray(password, "weakPasswordBlacklist", "security.password.weakPasswordBlacklist");
        List<String> weak = new ArrayList<>();
        for (String w : rawWeak) {
            if (weak.size() >= 256) {
                break;
            }
            if (w == null || w.isEmpty() || w.length() > 128 || !allHardChars(w)) {
                continue;
            }
            weak.add(w.toLowerCase(Locale.ROOT));
        }
        c.weakPasswordBlacklist = weak;

        JsonObject hash = p.obj(security, "hash", "security.hash");
        String algo = p.str(hash, "algorithm", "security.hash.algorithm", "bcrypt-sha256");
        if (!"bcrypt-sha256".equals(algo)) {
            p.bad("security.hash.algorithm");
            algo = "bcrypt-sha256";
        }
        c.hashAlgorithm = algo;
        String prehash = p.str(hash, "prehash", "security.hash.prehash", "sha256");
        if (!"sha256".equals(prehash)) {
            p.bad("security.hash.prehash");
            prehash = "sha256";
        }
        c.hashPrehash = prehash;
        c.bcryptCost = p.integer(hash, "bcryptCost", "security.hash.bcryptCost", 12, 10, 14);
        c.autoUpgrade = p.bool(hash, "autoUpgrade", "security.hash.autoUpgrade", true);

        // ---- auth / lan
        JsonObject auth = p.obj(root, "auth", "auth");
        c.enableInOnlineMode = p.bool(auth, "enableInOnlineMode", "auth.enableInOnlineMode", false);
        c.maxFailuresPerConnection = p.integer(auth, "maxFailuresPerConnection", "auth.maxFailuresPerConnection", 3, 1, 20);
        JsonObject lan = p.obj(root, "lan", "lan");
        c.lanAuthEnabled = p.bool(lan, "authEnabled", "lan.authEnabled", false);
        c.lanHostBypass = p.bool(lan, "hostBypass", "lan.hostBypass", true);

        // ---- premium
        JsonObject premium = p.obj(root, "premium", "premium");
        c.premiumPolicy = p.enumStr(premium, "policy", "premium.policy", "PREMIUM_AUTO_PASS",
                "PREMIUM_AUTO_PASS", "PREMIUM_OPTIONAL", "REQUIRE_ALL");
        c.conflictPolicy = p.enumStr(premium, "conflictPolicy", "premium.conflictPolicy", "DENY_CONFLICT",
                "DENY_CONFLICT", "REQUIRE_MIGRATION");
        c.trustNonOfflineUuidAsPremium = p.bool(premium, "trustNonOfflineUuidAsPremium", "premium.trustNonOfflineUuidAsPremium", false);
        c.requireSignedTextures = p.bool(premium, "requireSignedTextures", "premium.requireSignedTextures", false);
        JsonObject trueuuid = p.obj(premium, "trueuuid", "premium.trueuuid");
        c.trueUuidEnabled = p.bool(trueuuid, "enabled", "premium.trueuuid.enabled", true);
        JsonObject migration = p.obj(premium, "migration", "premium.migration");
        c.pendingTtlMinutes = p.integer(migration, "pendingTtlMinutes", "premium.migration.pendingTtlMinutes", 30, 1, 1440);

        // ---- registration
        JsonObject registration = p.obj(root, "registration", "registration");
        c.allowRegistration = p.bool(registration, "allowRegistration", "registration.allowRegistration", true);
        c.autoLoginOnRegister = p.bool(registration, "autoLoginOnRegister", "registration.autoLoginOnRegister", true);
        c.maxAccountsPerIp = p.integer(registration, "maxAccountsPerIp", "registration.maxAccountsPerIp", 3, 0, 1000);
        c.ipWhitelist = p.strArray(registration, "ipWhitelist", "registration.ipWhitelist");
        if (c.ipWhitelist.size() > 1024) {
            c.ipWhitelist = new ArrayList<>(c.ipWhitelist.subList(0, 1024));
        }

        // ---- bans
        JsonObject bans = p.obj(root, "bans", "bans");
        JsonObject banAccount = p.obj(bans, "account", "bans.account");
        c.accountBansEnabled = p.bool(banAccount, "enabled", "bans.account.enabled", true);
        c.accountBanThreshold = p.integer(banAccount, "threshold", "bans.account.threshold", 5, 1, 100);
        c.accountBanWindowSeconds = p.integer(banAccount, "windowSeconds", "bans.account.windowSeconds", 600, 60, 86400);
        c.accountBanSeconds = p.integer(banAccount, "banSeconds", "bans.account.banSeconds", 900, 1, 604800);
        JsonObject banIp = p.obj(bans, "ip", "bans.ip");
        c.ipBansEnabled = p.bool(banIp, "enabled", "bans.ip.enabled", false);
        c.ipBanThreshold = p.integer(banIp, "threshold", "bans.ip.threshold", 10, 1, 1000);
        c.ipBanWindowSeconds = p.integer(banIp, "windowSeconds", "bans.ip.windowSeconds", 600, 60, 86400);
        c.ipBanSeconds = p.integer(banIp, "banSeconds", "bans.ip.banSeconds", 900, 1, 604800);

        // ---- session
        JsonObject session = p.obj(root, "session", "session");
        JsonObject ipSession = p.obj(session, "ipSession", "session.ipSession");
        c.ipSessionEnabled = p.bool(ipSession, "enabled", "session.ipSession.enabled", false);
        c.ipSessionTtlSeconds = p.integer(ipSession, "ttlSeconds", "session.ipSession.ttlSeconds", 1800, 60, 86400);

        // ---- proxy
        JsonObject proxy = p.obj(root, "proxy", "proxy");
        c.proxyMode = p.enumStr(proxy, "mode", "proxy.mode", "NONE", "NONE", "BUNGEE", "VELOCITY");
        c.trustedProxies = p.strArray(proxy, "trustedProxies", "proxy.trustedProxies");
        c.velocitySecret = p.str(proxy, "velocitySecret", "proxy.velocitySecret", "");
        c.allowIpSession = p.bool(proxy, "allowIpSession", "proxy.allowIpSession", false);
        c.allowIpBan = p.bool(proxy, "allowIpBan", "proxy.allowIpBan", false);
        c.allowIpRegistrationLimit = p.bool(proxy, "allowIpRegistrationLimit", "proxy.allowIpRegistrationLimit", false);

        // ---- protection
        JsonObject protection = p.obj(root, "protection", "protection");
        c.damageImmunity = p.bool(protection, "damageImmunity", "protection.damageImmunity", true);
        c.hungerLock = p.bool(protection, "hungerLock", "protection.hungerLock", true);
        c.oxygenLock = p.bool(protection, "oxygenLock", "protection.oxygenLock", true);
        c.mobTargetImmunity = p.bool(protection, "mobTargetImmunity", "protection.mobTargetImmunity", true);
        JsonObject blindness = p.obj(protection, "blindness", "protection.blindness");
        c.blindnessEnabled = p.bool(blindness, "enabled", "protection.blindness.enabled", false);
        JsonObject inv = p.obj(protection, "inventoryBackup", "protection.inventoryBackup");
        c.inventoryBackupEnabled = p.bool(inv, "enabled", "protection.inventoryBackup.enabled", false);
        JsonObject safeSpawn = p.obj(protection, "safeSpawn", "protection.safeSpawn");
        c.safeSpawnEnabled = p.bool(safeSpawn, "enabled", "protection.safeSpawn.enabled", false);

        // ---- ui
        JsonObject ui = p.obj(root, "ui", "ui");
        c.defaultUiMode = p.enumStr(ui, "defaultUiMode", "ui.defaultUiMode", "GUI", "GUI", "CHAT");
        c.loginMode = p.loginMode(ui, "loginMode", "ui.loginMode", "AUTO");
        JsonObject chatLogin = p.obj(ui, "chatLogin", "ui.chatLogin");
        c.chatLoginShowTitle = p.bool(chatLogin, "showTitle", "ui.chatLogin.showTitle", true);
        c.chatLoginShowChat = p.bool(chatLogin, "showChat", "ui.chatLogin.showChat", true);
        c.chatLoginTitleText = p.customText(chatLogin, "titleText", "ui.chatLogin.titleText", LoginModePolicy.TITLE_TEXT_MAX);
        c.chatLoginChatText = p.customText(chatLogin, "chatText", "ui.chatLogin.chatText", LoginModePolicy.CHAT_TEXT_MAX);

        // ---- commands
        JsonObject commands = p.obj(root, "commands", "commands");
        JsonObject aliases = p.obj(commands, "aliases", "commands.aliases");
        c.aliasLogin = p.str(aliases, "login", "commands.aliases.login", "l");
        c.aliasRegister = p.str(aliases, "register", "commands.aliases.register", "reg");
        c.aliasChangepassword = p.str(aliases, "changepassword", "commands.aliases.changepassword", "cp");
        c.aliasLogout = p.str(aliases, "logout", "commands.aliases.logout", "");
        c.aliasUnregister = p.str(aliases, "unregister", "commands.aliases.unregister", "");
        c.aliasUnilogin = p.str(aliases, "unilogin", "commands.aliases.unilogin", "ul");
        resolveAliases(c, invalid);
        c.unregisterEnabled = p.bool(p.obj(commands, "unregister", "commands.unregister"), "enabled", "commands.unregister.enabled", false);
        c.changepasswordEnabled = p.bool(p.obj(commands, "changepassword", "commands.changepassword"), "enabled", "commands.changepassword.enabled", true);
        c.logoutEnabled = p.bool(p.obj(commands, "logout", "commands.logout"), "enabled", "commands.logout.enabled", true);
        c.adminOpLevel = p.integer(commands, "adminOpLevel", "commands.adminOpLevel", 4, 0, 4);
        List<String> rawPre = p.strArray(commands, "preAuthWhitelist", "commands.preAuthWhitelist");
        List<String> pre = new ArrayList<>();
        for (String cmd : rawPre) {
            if (pre.size() < 128 && cmd != null && PREAUTH_CMD.matcher(cmd).matches()) {
                pre.add(cmd);
            }
        }
        c.preAuthWhitelist = pre;
        c.confirmTimeoutSeconds = p.integer(commands, "confirmTimeoutSeconds", "commands.confirmTimeoutSeconds", 60, 10, 600);
        c.purgeMinDays = p.integer(p.obj(commands, "purge", "commands.purge"), "minDays", "commands.purge.minDays", 1, 1, 36500);

        // ---- audit
        JsonObject audit = p.obj(root, "audit", "audit");
        c.auditEnabled = p.bool(audit, "enabled", "audit.enabled", true);
        String auditPath = p.str(audit, "path", "audit.path", "logs/unilogin-audit.log");
        if (!isSafeRelative(auditPath)) {
            p.bad("audit.path");
            auditPath = "logs/unilogin-audit.log";
        }
        c.auditPath = auditPath;
        c.auditRotation = p.enumStr(audit, "rotation", "audit.rotation", "DAILY", "DAILY", "SIZE", "NONE");
        c.auditMaxFileSizeMb = p.integer(audit, "maxFileSizeMb", "audit.maxFileSizeMb", 20, 1, 1024);
        c.auditMaxBackupFiles = p.integer(audit, "maxBackupFiles", "audit.maxBackupFiles", 30, 0, 1000);

        // ---- storage
        JsonObject storage = p.obj(root, "storage", "storage");
        c.storageType = p.enumStr(storage, "type", "storage.type", "SQLITE", "SQLITE", "MYSQL", "MARIADB", "POSTGRESQL", "H2");
        String prefix = p.str(storage, "tablePrefix", "storage.tablePrefix", "unilogin_");
        if (!TABLE_PREFIX.matcher(prefix).matches()) {
            p.bad("storage.tablePrefix");
            prefix = "unilogin_";
        }
        c.tablePrefix = prefix;
        JsonObject sqlite = p.obj(storage, "sqlite", "storage.sqlite");
        String sqliteFile = p.str(sqlite, "file", "storage.sqlite.file", "config/unilogin/unilogin.db");
        if (sqliteFile == null || sqliteFile.trim().isEmpty()) {
            p.bad("storage.sqlite.file");
            sqliteFile = "config/unilogin/unilogin.db";
        }
        c.sqliteFile = sqliteFile;
        c.sqliteBusyTimeoutMs = p.integer(sqlite, "busyTimeoutMs", "storage.sqlite.busyTimeoutMs", 5000, 1000, 30000);
        c.sqliteSynchronous = p.enumStr(sqlite, "synchronous", "storage.sqlite.synchronous", "NORMAL", "NORMAL", "FULL");
        c.sqliteWalAutocheckpointPages = p.integer(sqlite, "walAutocheckpointPages", "storage.sqlite.walAutocheckpointPages", 1000, 100, 100000);
        JsonObject h2 = p.obj(storage, "h2", "storage.h2");
        String h2File = p.str(h2, "file", "storage.h2.file", "config/unilogin/unilogin-h2");
        if (h2File == null || h2File.trim().isEmpty()) {
            p.bad("storage.h2.file");
            h2File = "config/unilogin/unilogin-h2";
        }
        c.h2File = h2File;
        JsonObject jdbc = p.obj(storage, "jdbc", "storage.jdbc");
        c.jdbcUrl = p.str(jdbc, "url", "storage.jdbc.url", "");
        c.jdbcUsername = p.str(jdbc, "username", "storage.jdbc.username", "");
        c.jdbcPassword = p.str(jdbc, "password", "storage.jdbc.password", "");
        JsonObject pool = p.obj(storage, "pool", "storage.pool");
        c.poolMaximumPoolSize = p.integer(pool, "maximumPoolSize", "storage.pool.maximumPoolSize", 8, 2, 32);
        c.poolMinimumIdle = p.integer(pool, "minimumIdle", "storage.pool.minimumIdle", 2, 0, c.poolMaximumPoolSize);
        c.poolConnectionTimeoutMs = p.integer(pool, "connectionTimeoutMs", "storage.pool.connectionTimeoutMs", 5000, 1000, 60000);
        c.poolIdleTimeoutMs = p.integer(pool, "idleTimeoutMs", "storage.pool.idleTimeoutMs", 600000, 0, 3600000);
        if (c.poolIdleTimeoutMs != 0 && c.poolIdleTimeoutMs < 10000) {
            p.bad("storage.pool.idleTimeoutMs");
            c.poolIdleTimeoutMs = 600000;
        }
        int maxLifetime = p.integer(pool, "maxLifetimeMs", "storage.pool.maxLifetimeMs", 1800000, 30000, 86400000);
        if (maxLifetime < c.poolIdleTimeoutMs) {
            p.bad("storage.pool.maxLifetimeMs");
            maxLifetime = 1800000;
        }
        c.poolMaxLifetimeMs = maxLifetime;
        c.poolKeepaliveMs = p.integer(pool, "keepaliveMs", "storage.pool.keepaliveMs", 300000, 0, 3600000);
        if (c.poolKeepaliveMs != 0 && c.poolKeepaliveMs < 30000) {
            p.bad("storage.pool.keepaliveMs");
            c.poolKeepaliveMs = 300000;
        }
        JsonObject wq = p.obj(storage, "writeQueue", "storage.writeQueue");
        c.writeQueueCapacity = p.integer(wq, "capacity", "storage.writeQueue.capacity", 1024, 64, 65536);
        c.writeQueueOfferTimeoutMs = p.integer(wq, "offerTimeoutMs", "storage.writeQueue.offerTimeoutMs", 2000, 100, 30000);
        c.shutdownDrainTimeoutMs = p.integer(storage, "shutdownDrainTimeoutMs", "storage.shutdownDrainTimeoutMs", 10000, 1000, 60000);
        c.maintenanceIntervalHours = p.integer(storage, "maintenanceIntervalHours", "storage.maintenanceIntervalHours", 24, 1, 168);
        JsonObject reconnect = p.obj(storage, "reconnect", "storage.reconnect");
        c.reconnectInitialDelayMs = p.integer(reconnect, "initialDelayMs", "storage.reconnect.initialDelayMs", 1000, 100, 60000);
        c.reconnectMaxDelayMs = p.integer(reconnect, "maxDelayMs", "storage.reconnect.maxDelayMs", 60000, 100, 3600000);
        if (c.reconnectMaxDelayMs < c.reconnectInitialDelayMs) {
            p.bad("storage.reconnect.maxDelayMs");
            c.reconnectMaxDelayMs = Math.max(60000, c.reconnectInitialDelayMs);
        }
        return c;
    }

    // ------------------------------------------------------------------ helpers

    private static String normLocale(String raw) {
        if (raw == null) {
            return "en_us";
        }
        return raw.toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private static boolean isSafeRelative(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        String norm = path.replace('\\', '/');
        if (norm.startsWith("/") || norm.matches("^[A-Za-z]:.*") || norm.contains("\u0000")) {
            return false;
        }
        for (String part : norm.split("/")) {
            if ("..".equals(part)) {
                return false;
            }
        }
        // reject control characters
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) < 0x20 || path.charAt(i) == 0x7F) {
                return false;
            }
        }
        return true;
    }

    private static boolean validAnnouncement(String s) {
        if (s == null || s.length() > 256) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    private static boolean allHardChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Protocol.HARD_CHARSET.indexOf(s.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Validates a password whitelist regex: compiles, length <= 256, and never matches any character
     * outside the hard safety charset (all ASCII plus sample non-ASCII). Returns null when invalid.
     */
    public static Pattern validateWhitelistRegex(String regex) {
        if (regex == null || regex.isEmpty() || regex.length() > 256) {
            return null;
        }
        Pattern compiled;
        try {
            compiled = Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            return null;
        }
        for (int c = 0; c < 128; c++) {
            char ch = (char) c;
            if (Protocol.HARD_CHARSET.indexOf(ch) >= 0) {
                continue;
            }
            try {
                if (compiled.matcher(String.valueOf(ch)).matches()) {
                    return null;
                }
            } catch (RuntimeException e) {
                return null;
            }
        }
        for (String sample : HARD_DISALLOWED_SAMPLES) {
            if (compiled.matcher(sample).matches()) {
                return null;
            }
        }
        // Empty password must never match; it is also rejected by min length, but keep the regex sane.
        if (compiled.matcher("").matches()) {
            return null;
        }
        return compiled;
    }

    /** Resolves legal aliases per RUNTIME §2.11: invalid/reserved/conflicting aliases are disabled. */
    private static void resolveAliases(Config c, List<String> invalid) {
        String[] names = {"login", "register", "changepassword", "logout", "unregister", "unilogin"};
        String[] values = {c.aliasLogin, c.aliasRegister, c.aliasChangepassword, c.aliasLogout, c.aliasUnregister, c.aliasUnilogin};
        Set<String> roots = new HashSet<>(Arrays.asList(ROOT_COMMANDS));
        boolean[] enabled = new boolean[names.length];
        for (int i = 0; i < values.length; i++) {
            String v = values[i] == null ? "" : values[i];
            if (v.isEmpty()) {
                enabled[i] = false;
                continue;
            }
            if (!ALIAS.matcher(v).matches() || roots.contains(v) || "gui".equals(v)) {
                invalid.add("commands.aliases." + names[i]);
                values[i] = "";
                enabled[i] = false;
            } else {
                enabled[i] = true;
            }
        }
        for (int i = 0; i < values.length; i++) {
            if (!enabled[i]) {
                continue;
            }
            int users = 0;
            for (int j = 0; j < values.length; j++) {
                if (enabled[j] && values[i].equals(values[j])) {
                    users++;
                }
            }
            if (users > 1) {
                // all users of a duplicated alias are disabled (deterministic, no first-come-wins)
                String dup = values[i];
                for (int j = 0; j < values.length; j++) {
                    if (enabled[j] && dup.equals(values[j])) {
                        enabled[j] = false;
                        invalid.add("commands.aliases." + names[j]);
                        values[j] = "";
                    }
                }
            }
        }
        c.aliasLogin = values[0];
        c.aliasRegister = values[1];
        c.aliasChangepassword = values[2];
        c.aliasLogout = values[3];
        c.aliasUnregister = values[4];
        c.aliasUnilogin = values[5];
    }

    /** Returns the set of root command names in precedence order (used by command registration). */
    public static List<String> rootCommands() {
        return Arrays.asList(ROOT_COMMANDS);
    }

    /** Unmodifiable set of aliases that are enabled (for command matching). */
    public static Set<String> enabledAliases(Config c) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : new String[]{c.aliasLogin, c.aliasRegister, c.aliasChangepassword, c.aliasLogout, c.aliasUnregister, c.aliasUnilogin}) {
            if (v != null && !v.isEmpty()) {
                out.add(v);
            }
        }
        return out;
    }
}
