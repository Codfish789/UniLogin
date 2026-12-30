package io.github.codfish789.unilogin.core.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import io.github.codfish789.unilogin.core.password.PasswordPolicy;

/**
 * Loads, validates, serialises and hot-reloads {@code config/unilogin/config.json} per
 * RUNTIME.md §1. Invalid keys fall back to the previous effective value on reload (or the built-in
 * default on startup) and are reported by dotted key name only. Invalid JSON or an unsupported
 * configVersion keeps the previous config on reload, and uses all built-in defaults on startup.
 */
public final class ConfigLoader {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Pattern ALIAS = Pattern.compile("^[a-z0-9_]{1,16}$");
    private static final Pattern PREAUTH = Pattern.compile("^[a-z0-9_.:-]{1,32}$");
    private static final Pattern PREFIX = Pattern.compile("^[a-z][a-z0-9_]{0,15}$");
    private static final Set<String> ROOT_COMMANDS = new HashSet<>(Arrays.asList(
            "login", "register", "logout", "changepassword", "unregister", "unilogin"));
    private static final String[] RESTART_KEYS = {
            "threads.authPoolSize", "threads.authQueueCapacity", "threads.cryptoPoolSize", "threads.cryptoQueueCapacity",
            "storage.type", "storage.tablePrefix", "storage.sqlite.file", "storage.sqlite.busyTimeoutMs",
            "storage.sqlite.synchronous", "storage.sqlite.walAutocheckpointPages", "storage.h2.file",
            "storage.jdbc.url", "storage.jdbc.username", "storage.jdbc.password",
            "storage.pool.maximumPoolSize", "storage.pool.minimumIdle", "storage.pool.connectionTimeoutMs",
            "storage.pool.idleTimeoutMs", "storage.pool.maxLifetimeMs", "storage.pool.keepaliveMs",
            "storage.writeQueue.capacity", "storage.writeQueue.offerTimeoutMs", "storage.shutdownDrainTimeoutMs",
            "storage.maintenanceIntervalHours", "storage.reconnect.initialDelayMs", "storage.reconnect.maxDelayMs"
    };

    private ConfigLoader() {
    }

    public static final class LoadResult {
        public final Config config;
        public final List<String> warnings;
        public final List<String> errors;
        public final List<String> ignored;
        public final boolean allDefaults;

        LoadResult(Config config, List<String> warnings, List<String> errors, List<String> ignored,
                   boolean allDefaults) {
            this.config = config;
            this.warnings = warnings;
            this.errors = errors;
            this.ignored = ignored;
            this.allDefaults = allDefaults;
        }
    }

    public static final class ReloadResult {
        public final Config config;
        public final boolean applied;
        public final List<String> ignored;
        public final List<String> restartRequired;
        public final List<String> warnings;
        public final List<String> errors;

        ReloadResult(Config config, boolean applied, List<String> ignored, List<String> restartRequired,
                     List<String> warnings, List<String> errors) {
            this.config = config;
            this.applied = applied;
            this.ignored = ignored;
            this.restartRequired = restartRequired;
            this.warnings = warnings;
            this.errors = errors;
        }
    }

    private static final class Ctx {
        final List<String> warnings = new ArrayList<>();
        final List<String> ignored = new ArrayList<>();
        final List<String> errors = new ArrayList<>();

        void ignore(String path, String why) {
            if (!ignored.contains(path)) {
                ignored.add(path);
            }
            warnings.add(path + ": " + why);
        }

        void warn(String message) {
            warnings.add(message);
        }
    }

    // ------------------------------------------------------------------ public API

    /**
     * Startup load. Creates the default file if missing.
     */
    public static LoadResult loadInitial(Path file) {
        Config defaults = Config.defaults();
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (!Files.exists(file)) {
                Files.write(file, toPrettyJson(defaults).getBytes(StandardCharsets.UTF_8));
                List<String> warnings = new ArrayList<>();
                warnings.add("config: created default configuration at " + file.getFileName());
                return new LoadResult(defaults, warnings, new ArrayList<String>(), new ArrayList<String>(), true);
            }
        } catch (IOException e) {
            List<String> errors = new ArrayList<>();
            errors.add("config: cannot write default config: " + e.getClass().getSimpleName());
            return new LoadResult(defaults, new ArrayList<String>(), errors, new ArrayList<String>(), true);
        }
        Ctx ctx = new Ctx();
        JsonObject root = readRoot(file, ctx);
        if (root == null) {
            return new LoadResult(defaults, ctx.warnings, ctx.errors, ctx.ignored, true);
        }
        JsonElement version = root.get("configVersion");
        if (version == null) {
            ctx.warn("configVersion missing; assuming 1");
        } else if (!isOne(version)) {
            ctx.errors.add("configVersion must be 1; using built-in defaults");
            return new LoadResult(defaults, ctx.warnings, ctx.errors, ctx.ignored, true);
        }
        Config parsed = parse(root, defaults, ctx);
        return new LoadResult(parsed, ctx.warnings, ctx.errors, ctx.ignored, false);
    }

    /**
     * Atomic reload: either returns a fully validated new snapshot, or the untouched old one.
     */
    public static ReloadResult reload(Path file, Config current) {
        Ctx ctx = new Ctx();
        JsonObject root = readRoot(file, ctx);
        if (root == null) {
            ctx.errors.add("config: reload rejected; keeping previous configuration");
            return new ReloadResult(current, false, ctx.ignored, new ArrayList<String>(), ctx.warnings, ctx.errors);
        }
        JsonElement version = root.get("configVersion");
        if (version == null) {
            ctx.warn("configVersion missing; assuming 1");
        } else if (!isOne(version)) {
            ctx.errors.add("configVersion must be 1; reload rejected; keeping previous configuration");
            return new ReloadResult(current, false, ctx.ignored, new ArrayList<String>(), ctx.warnings, ctx.errors);
        }
        Config parsed = parse(root, current, ctx);

        JsonObject oldJson = toJson(current);
        JsonObject newJson = toJson(parsed);
        List<String> restart = new ArrayList<>();
        for (String key : RESTART_KEYS) {
            JsonElement a = getPath(oldJson, key);
            JsonElement b = getPath(newJson, key);
            if (a != null && !a.equals(b) && !restart.contains(key)) {
                restart.add(key);
            }
        }
        Config effective = parsed;
        if (!restart.isEmpty()) {
            // threads.* and storage.* take effect only after restart; keep the old effective values.
            effective = parsed.withStorage(current.storage);
            Config.Threads oldT = current.threads;
            Config.Threads newT = parsed.threads;
            Config.Threads effectiveThreads = new Config.Threads(
                    restart.contains("threads.authPoolSize") ? oldT.authPoolSize : newT.authPoolSize,
                    restart.contains("threads.authQueueCapacity") ? oldT.authQueueCapacity : newT.authQueueCapacity,
                    restart.contains("threads.cryptoPoolSize") ? oldT.cryptoPoolSize : newT.cryptoPoolSize,
                    restart.contains("threads.cryptoQueueCapacity") ? oldT.cryptoQueueCapacity : newT.cryptoQueueCapacity);
            effective = new Config(effective.language, effective.protocol, effectiveThreads, effective.logging,
                    effective.security, effective.auth, effective.lan, effective.premium, effective.registration,
                    effective.bans, effective.session, effective.proxy, effective.protection, effective.ui,
                    effective.commands, effective.audit, effective.storage);
            // Recompute changed list for clarity: only keys whose *requested* value differs from old.
        }
        return new ReloadResult(effective, true, ctx.ignored, restart, ctx.warnings, ctx.errors);
    }

    private static JsonElement getPath(JsonObject root, String dotted) {
        JsonElement cur = root;
        for (String part : dotted.split("\\.")) {
            if (cur == null || !cur.isJsonObject()) {
                return null;
            }
            cur = cur.getAsJsonObject().get(part);
        }
        return cur;
    }

    private static boolean isOne(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) {
            return false;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (!p.isNumber()) {
            return false;
        }
        try {
            return p.getAsBigDecimal().compareTo(java.math.BigDecimal.ONE) == 0
                    && p.getAsBigDecimal().scale() <= 0;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static JsonObject readRoot(Path file, Ctx ctx) {
        try {
            if (!Files.exists(file)) {
                ctx.errors.add("config: file not found: " + file.getFileName());
                return null;
            }
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            JsonElement parsed = JsonParser.parseString(text);
            if (parsed == null || !parsed.isJsonObject()) {
                ctx.errors.add("config: root must be a JSON object");
                return null;
            }
            return parsed.getAsJsonObject();
        } catch (IOException e) {
            ctx.errors.add("config: cannot read file: " + e.getClass().getSimpleName());
            return null;
        } catch (RuntimeException e) {
            ctx.errors.add("config: invalid JSON syntax");
            return null;
        }
    }

    // ------------------------------------------------------------------ per-type readers

    private static JsonObject object(JsonObject parent, String key, Ctx ctx, String path) {
        if (parent == null) {
            return null;
        }
        JsonElement e = parent.get(key);
        if (e == null) {
            return null;
        }
        if (!e.isJsonObject()) {
            ctx.ignore(path, "expected object");
            return null;
        }
        return e.getAsJsonObject();
    }

    private static int integer(JsonObject o, String key, String path, int min, int max, int base, Ctx ctx) {
        if (o == null) {
            return base;
        }
        JsonElement e = o.get(key);
        if (e == null) {
            return base;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
            ctx.ignore(path, "expected integer");
            return base;
        }
        try {
            java.math.BigDecimal bd = e.getAsJsonPrimitive().getAsBigDecimal();
            if (bd.stripTrailingZeros().scale() > 0) {
                ctx.ignore(path, "expected integer");
                return base;
            }
            long v = bd.longValueExact();
            if (v < min || v > max) {
                ctx.ignore(path, "out of range " + min + ".." + max);
                return base;
            }
            return (int) v;
        } catch (RuntimeException ex) {
            ctx.ignore(path, "expected integer in range");
            return base;
        }
    }

    private static boolean bool(JsonObject o, String key, String path, boolean base, Ctx ctx) {
        if (o == null) {
            return base;
        }
        JsonElement e = o.get(key);
        if (e == null) {
            return base;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
            ctx.ignore(path, "expected boolean");
            return base;
        }
        return e.getAsBoolean();
    }

    private interface StrCheck {
        boolean ok(String value);
    }

    private static String string(JsonObject o, String key, String path, String base, StrCheck check, Ctx ctx) {
        if (o == null) {
            return base;
        }
        JsonElement e = o.get(key);
        if (e == null) {
            return base;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            ctx.ignore(path, "expected string");
            return base;
        }
        String v = e.getAsString();
        if (check != null && !check.ok(v)) {
            ctx.ignore(path, "invalid value");
            return base;
        }
        return v;
    }

    private static String enumString(JsonObject o, String key, String path, String base, Ctx ctx, String... allowed) {
        final Set<String> set = new HashSet<>(Arrays.asList(allowed));
        return string(o, key, path, base, set::contains, ctx);
    }

    private static List<String> stringList(JsonObject o, String key, String path, List<String> base, int maxItems,
                                          StrCheck check, Ctx ctx) {
        if (o == null) {
            return base;
        }
        JsonElement e = o.get(key);
        if (e == null) {
            return base;
        }
        if (!e.isJsonArray()) {
            ctx.ignore(path, "expected array of strings");
            return base;
        }
        JsonArray arr = e.getAsJsonArray();
        if (arr.size() > maxItems) {
            ctx.ignore(path, "too many entries (max " + maxItems + ")");
            return base;
        }
        List<String> out = new ArrayList<>();
        for (JsonElement el : arr) {
            if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
                ctx.warn(path + ": non-string entry ignored");
                continue;
            }
            String s = el.getAsString();
            if (check != null && !check.ok(s)) {
                ctx.warn(path + ": invalid entry ignored");
                continue;
            }
            out.add(s);
        }
        return out;
    }

    // ------------------------------------------------------------------ full parse

    private static Config parse(JsonObject root, Config base, Ctx ctx) {
        // language
        JsonObject lo = object(root, "language", ctx, "language");
        String defaultLocale = string(lo, "defaultLocale", "language.defaultLocale", base.language.defaultLocale,
                v -> v != null && v.matches("[A-Za-z0-9_-]{2,32}"), ctx);
        if (!defaultLocale.equals(base.language.defaultLocale)) {
            defaultLocale = defaultLocale.toLowerCase(Locale.ROOT).replace('-', '_');
        }
        boolean useClientLocale = bool(lo, "useClientLocale", "language.useClientLocale",
                base.language.useClientLocale, ctx);
        String customLangDirectory = string(lo, "customLangDirectory", "language.customLangDirectory",
                base.language.customLangDirectory, v -> !v.isEmpty() && !v.contains(".."), ctx);
        String serverAnnouncement = string(lo, "serverAnnouncement", "language.serverAnnouncement",
                base.language.serverAnnouncement,
                v -> v.length() <= 256 && v.indexOf('\n') < 0 && !hasControl(v), ctx);
        Config.Language language = new Config.Language(defaultLocale, useClientLocale, customLangDirectory,
                serverAnnouncement);

        // protocol
        JsonObject po = object(root, "protocol", ctx, "protocol");
        // UX_STANDARD 2026-12-25: chatReminderDisplay (title|chat, default title) and isolationMode
        // (void|lockdown, default VOID since 2026-12-25). Invalid explicit values (including
        // non-strings) fall back to the default and emit a WARN without echoing the raw value;
        // missing keys keep the previous/default value.
        String chatReminderDisplay = base.protocol.chatReminderDisplay;
        String isolationMode = base.protocol.isolationMode;
        if (po != null && po.has("chatReminderDisplay")) {
            JsonElement de = po.get("chatReminderDisplay");
            String raw = de != null && de.isJsonPrimitive() && de.getAsJsonPrimitive().isString()
                    ? de.getAsString() : null;
            String norm = raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
            if ("title".equals(norm) || "chat".equals(norm)) {
                chatReminderDisplay = norm;
            } else {
                ctx.warn("protocol.chatReminderDisplay: invalid value; using title");
                chatReminderDisplay = "title";
            }
        }
        if (po != null && po.has("isolationMode")) {
            JsonElement ie = po.get("isolationMode");
            String raw = ie != null && ie.isJsonPrimitive() && ie.getAsJsonPrimitive().isString()
                    ? ie.getAsString() : null;
            String norm = raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
            if ("lockdown".equals(norm) || "void".equals(norm)) {
                isolationMode = norm;
            } else {
                ctx.warn("protocol.isolationMode: invalid value; using void");
                isolationMode = "void";
            }
        }
        Config.ProtocolCfg proto = new Config.ProtocolCfg(
                integer(po, "challengeTtlMs", "protocol.challengeTtlMs", 5000, 120000, base.protocol.challengeTtlMs, ctx),
                integer(po, "noClientGraceTicks", "protocol.noClientGraceTicks", 10, 200, base.protocol.noClientGraceTicks, ctx),
                integer(po, "authTimeoutSeconds", "protocol.authTimeoutSeconds", 10, 600, base.protocol.authTimeoutSeconds, ctx),
                integer(po, "minSubmitIntervalMs", "protocol.minSubmitIntervalMs", 0, 10000, base.protocol.minSubmitIntervalMs, ctx),
                1,
                integer(po, "maxInboundMessageBytes", "protocol.maxInboundMessageBytes", 512, 4096,
                        base.protocol.maxInboundMessageBytes, ctx),
                integer(po, "maxUsernameBytes", "protocol.maxUsernameBytes", 16, 48, base.protocol.maxUsernameBytes, ctx),
                integer(po, "guiReopenCooldownMs", "protocol.guiReopenCooldownMs", 0, 10000, base.protocol.guiReopenCooldownMs, ctx),
                integer(po, "chatReminderIntervalSeconds", "protocol.chatReminderIntervalSeconds", 0, 300,
                        base.protocol.chatReminderIntervalSeconds, ctx),
                chatReminderDisplay, isolationMode);
        if (po != null && po.has("maxInFlightPerPlayer")) {
            int v = integer(po, "maxInFlightPerPlayer", "protocol.maxInFlightPerPlayer", 1, 1,
                    base.protocol.maxInFlightPerPlayer, ctx);
            if (v != 1) {
                proto = new Config.ProtocolCfg(proto.challengeTtlMs, proto.noClientGraceTicks, proto.authTimeoutSeconds,
                        proto.minSubmitIntervalMs, 1, proto.maxInboundMessageBytes, proto.maxUsernameBytes,
                        proto.guiReopenCooldownMs, proto.chatReminderIntervalSeconds, proto.chatReminderDisplay,
                        proto.isolationMode);
            }
        }

        // threads
        JsonObject to = object(root, "threads", ctx, "threads");
        Config.Threads threads = new Config.Threads(
                integer(to, "authPoolSize", "threads.authPoolSize", 0, 32, base.threads.authPoolSize, ctx),
                integer(to, "authQueueCapacity", "threads.authQueueCapacity", 16, 4096, base.threads.authQueueCapacity, ctx),
                integer(to, "cryptoPoolSize", "threads.cryptoPoolSize", 0, 16, base.threads.cryptoPoolSize, ctx),
                integer(to, "cryptoQueueCapacity", "threads.cryptoQueueCapacity", 8, 2048,
                        base.threads.cryptoQueueCapacity, ctx));

        // logging
        JsonObject go = object(root, "logging", ctx, "logging");
        Config.Logging logging = new Config.Logging(bool(go, "debug", "logging.debug", base.logging.debug, ctx));

        // security
        JsonObject so = object(root, "security", ctx, "security");
        JsonObject spo = object(so, "password", ctx, "security.password");
        JsonObject sho = object(so, "hash", ctx, "security.hash");
        int minLen = integer(spo, "minLength", "security.password.minLength", 6, 64,
                base.security.password.minLength, ctx);
        int maxLen = integer(spo, "maxLength", "security.password.maxLength", 6, 128,
                base.security.password.maxLength, ctx);
        if (minLen > maxLen) {
            ctx.ignore("security.password.minLength", "minLength must not exceed maxLength");
            ctx.ignore("security.password.maxLength", "maxLength must not be below minLength");
            minLen = base.security.password.minLength;
            maxLen = base.security.password.maxLength;
            if (minLen > maxLen) {
                minLen = 6;
                maxLen = 64;
            }
        }
        String regex = string(spo, "whitelistRegex", "security.password.whitelistRegex",
                base.security.password.whitelistRegex, v -> PasswordPolicy.validateRegex(v) == null, ctx);
        boolean forbidUsername = bool(spo, "forbidUsername", "security.password.forbidUsername",
                base.security.password.forbidUsername, ctx);
        List<String> weak = stringList(spo, "weakPasswordBlacklist", "security.password.weakPasswordBlacklist",
                base.security.password.weakPasswordBlacklist, 256, v -> !v.isEmpty() && v.length() <= 128, ctx);
        // blacklist entries must consist of whitelist-allowed chars; filter invalid ones
        List<String> weakFiltered = new ArrayList<>();
        for (String w : weak) {
            String lower = w.toLowerCase(Locale.ROOT);
            if (PasswordPolicy.accepts(lower, regex)) {
                weakFiltered.add(lower);
            } else {
                ctx.warn("security.password.weakPasswordBlacklist: entry with characters outside the whitelist ignored");
            }
        }
        Config.Password password = new Config.Password(minLen, maxLen, regex, forbidUsername, weakFiltered);
        String algorithm = string(sho, "algorithm", "security.hash.algorithm", base.security.hash.algorithm,
                "bcrypt-sha256"::equals, ctx);
        String prehash = string(sho, "prehash", "security.hash.prehash", base.security.hash.prehash,
                "sha256"::equals, ctx);
        int cost = integer(sho, "bcryptCost", "security.hash.bcryptCost", 10, 14,
                base.security.hash.bcryptCost, ctx);
        boolean autoUpgrade = bool(sho, "autoUpgrade", "security.hash.autoUpgrade",
                base.security.hash.autoUpgrade, ctx);
        Config.Security security = new Config.Security(password, new Config.Hash(algorithm, prehash, cost, autoUpgrade));

        // auth / lan
        JsonObject ao = object(root, "auth", ctx, "auth");
        Config.Auth auth = new Config.Auth(
                bool(ao, "enableInOnlineMode", "auth.enableInOnlineMode", base.auth.enableInOnlineMode, ctx),
                integer(ao, "maxFailuresPerConnection", "auth.maxFailuresPerConnection", 1, 20,
                        base.auth.maxFailuresPerConnection, ctx));
        JsonObject lno = object(root, "lan", ctx, "lan");
        Config.Lan lan = new Config.Lan(
                bool(lno, "authEnabled", "lan.authEnabled", base.lan.authEnabled, ctx),
                bool(lno, "hostBypass", "lan.hostBypass", base.lan.hostBypass, ctx));

        // premium
        JsonObject pro = object(root, "premium", ctx, "premium");
        JsonObject tuo = object(pro, "trueuuid", ctx, "premium.trueuuid");
        JsonObject mio = object(pro, "migration", ctx, "premium.migration");
        Config.Premium premium = new Config.Premium(
                enumString(pro, "policy", "premium.policy", base.premium.policy, ctx,
                        "PREMIUM_AUTO_PASS", "PREMIUM_OPTIONAL", "REQUIRE_ALL"),
                enumString(pro, "conflictPolicy", "premium.conflictPolicy", base.premium.conflictPolicy, ctx,
                        "DENY_CONFLICT", "REQUIRE_MIGRATION"),
                bool(pro, "trustNonOfflineUuidAsPremium", "premium.trustNonOfflineUuidAsPremium",
                        base.premium.trustNonOfflineUuidAsPremium, ctx),
                bool(pro, "requireSignedTextures", "premium.requireSignedTextures",
                        base.premium.requireSignedTextures, ctx),
                new Config.TrueUuid(bool(tuo, "enabled", "premium.trueuuid.enabled", base.premium.trueuuid.enabled, ctx)),
                new Config.Migration(integer(mio, "pendingTtlMinutes", "premium.migration.pendingTtlMinutes", 1, 1440,
                        base.premium.migration.pendingTtlMinutes, ctx)));

        // registration
        JsonObject rego = object(root, "registration", ctx, "registration");
        Config.Registration registration = new Config.Registration(
                bool(rego, "allowRegistration", "registration.allowRegistration",
                        base.registration.allowRegistration, ctx),
                bool(rego, "autoLoginOnRegister", "registration.autoLoginOnRegister",
                        base.registration.autoLoginOnRegister, ctx),
                integer(rego, "maxAccountsPerIp", "registration.maxAccountsPerIp", 0, 1000,
                        base.registration.maxAccountsPerIp, ctx),
                stringList(rego, "ipWhitelist", "registration.ipWhitelist", base.registration.ipWhitelist, 1024,
                        v -> !v.isEmpty() && v.length() <= 64, ctx));

        // bans
        JsonObject bo = object(root, "bans", ctx, "bans");
        JsonObject bao = object(bo, "account", ctx, "bans.account");
        JsonObject bio = object(bo, "ip", ctx, "bans.ip");
        Config.Bans bans = new Config.Bans(
                new Config.Ban(
                        bool(bao, "enabled", "bans.account.enabled", base.bans.account.enabled, ctx),
                        integer(bao, "threshold", "bans.account.threshold", 1, 100, base.bans.account.threshold, ctx),
                        integer(bao, "windowSeconds", "bans.account.windowSeconds", 60, 86400,
                                base.bans.account.windowSeconds, ctx),
                        integer(bao, "banSeconds", "bans.account.banSeconds", 1, 604800,
                                base.bans.account.banSeconds, ctx)),
                new Config.Ban(
                        bool(bio, "enabled", "bans.ip.enabled", base.bans.ip.enabled, ctx),
                        integer(bio, "threshold", "bans.ip.threshold", 1, 1000, base.bans.ip.threshold, ctx),
                        integer(bio, "windowSeconds", "bans.ip.windowSeconds", 60, 86400,
                                base.bans.ip.windowSeconds, ctx),
                        integer(bio, "banSeconds", "bans.ip.banSeconds", 1, 604800, base.bans.ip.banSeconds, ctx)));

        // session
        JsonObject seo = object(root, "session", ctx, "session");
        JsonObject iso = object(seo, "ipSession", ctx, "session.ipSession");
        Config.Session session = new Config.Session(new Config.IpSession(
                bool(iso, "enabled", "session.ipSession.enabled", base.session.ipSession.enabled, ctx),
                integer(iso, "ttlSeconds", "session.ipSession.ttlSeconds", 60, 86400,
                        base.session.ipSession.ttlSeconds, ctx)));

        // proxy
        JsonObject pxo = object(root, "proxy", ctx, "proxy");
        Config.Proxy proxy = new Config.Proxy(
                enumString(pxo, "mode", "proxy.mode", base.proxy.mode, ctx, "NONE", "BUNGEE", "VELOCITY"),
                stringList(pxo, "trustedProxies", "proxy.trustedProxies", base.proxy.trustedProxies, 1024,
                        v -> !v.isEmpty() && v.length() <= 64, ctx),
                string(pxo, "velocitySecret", "proxy.velocitySecret", base.proxy.velocitySecret,
                        v -> v.length() <= 512, ctx),
                bool(pxo, "allowIpSession", "proxy.allowIpSession", base.proxy.allowIpSession, ctx),
                bool(pxo, "allowIpBan", "proxy.allowIpBan", base.proxy.allowIpBan, ctx),
                bool(pxo, "allowIpRegistrationLimit", "proxy.allowIpRegistrationLimit",
                        base.proxy.allowIpRegistrationLimit, ctx));

        // protection
        JsonObject prto = object(root, "protection", ctx, "protection");
        JsonObject bno = object(prto, "blindness", ctx, "protection.blindness");
        JsonObject ibo = object(prto, "inventoryBackup", ctx, "protection.inventoryBackup");
        JsonObject sso = object(prto, "safeSpawn", ctx, "protection.safeSpawn");
        Config.Protection protection = new Config.Protection(
                bool(prto, "damageImmunity", "protection.damageImmunity", base.protection.damageImmunity, ctx),
                bool(prto, "hungerLock", "protection.hungerLock", base.protection.hungerLock, ctx),
                bool(prto, "oxygenLock", "protection.oxygenLock", base.protection.oxygenLock, ctx),
                bool(prto, "mobTargetImmunity", "protection.mobTargetImmunity", base.protection.mobTargetImmunity, ctx),
                new Config.Blindness(bool(bno, "enabled", "protection.blindness.enabled",
                        base.protection.blindness.enabled, ctx)),
                new Config.InventoryBackup(bool(ibo, "enabled", "protection.inventoryBackup.enabled",
                        base.protection.inventoryBackup.enabled, ctx)),
                new Config.SafeSpawn(bool(sso, "enabled", "protection.safeSpawn.enabled",
                        base.protection.safeSpawn.enabled, ctx)));

        // ui
        JsonObject uo = object(root, "ui", ctx, "ui");
        String defaultUiMode = enumString(uo, "defaultUiMode", "ui.defaultUiMode", base.ui.defaultUiMode,
                ctx, "GUI", "CHAT");
        // 2026-12-28 login-mode round: explicit server login presentation + forced-CHAT channels.
        // Invalid explicit values fall back to the built-in default (AUTO / true / "") and are
        // reported by dotted key name; missing keys keep the previous/default value.
        String loginMode = base.ui.loginMode;
        if (uo != null && uo.has("loginMode")) {
            JsonElement le = uo.get("loginMode");
            String raw = le != null && le.isJsonPrimitive() && le.getAsJsonPrimitive().isString()
                    ? le.getAsString() : null;
            String norm = raw == null ? null : raw.trim().toUpperCase(Locale.ROOT);
            if ("AUTO".equals(norm) || "GUI".equals(norm) || "CHAT".equals(norm)) {
                loginMode = norm;
            } else {
                ctx.ignore("ui.loginMode", "invalid value; using AUTO");
                loginMode = "AUTO";
            }
        }
        JsonObject clo = object(uo, "chatLogin", ctx, "ui.chatLogin");
        boolean showTitle = base.ui.chatLogin.showTitle;
        boolean showChat = base.ui.chatLogin.showChat;
        String titleText = base.ui.chatLogin.titleText;
        String chatText = base.ui.chatLogin.chatText;
        if (clo != null && clo.has("showTitle")) {
            JsonElement e = clo.get("showTitle");
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
                showTitle = e.getAsBoolean();
            } else {
                ctx.ignore("ui.chatLogin.showTitle", "expected boolean; using true");
                showTitle = true;
            }
        }
        if (clo != null && clo.has("showChat")) {
            JsonElement e = clo.get("showChat");
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
                showChat = e.getAsBoolean();
            } else {
                ctx.ignore("ui.chatLogin.showChat", "expected boolean; using true");
                showChat = true;
            }
        }
        if (clo != null && clo.has("titleText")) {
            JsonElement e = clo.get("titleText");
            String raw = e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                    ? e.getAsString() : null;
            if (raw != null && raw.length() <= 128 && !hasControl(raw)) {
                titleText = raw;
            } else {
                ctx.ignore("ui.chatLogin.titleText", "invalid value; using empty");
                titleText = "";
            }
        }
        if (clo != null && clo.has("chatText")) {
            JsonElement e = clo.get("chatText");
            String raw = e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                    ? e.getAsString() : null;
            if (raw != null && raw.length() <= 256 && !hasControl(raw)) {
                chatText = raw;
            } else {
                ctx.ignore("ui.chatLogin.chatText", "invalid value; using empty");
                chatText = "";
            }
        }
        Config.Ui ui = new Config.Ui(defaultUiMode, loginMode,
                new Config.ChatLogin(showTitle, showChat, titleText, chatText));

        // commands
        JsonObject co = object(root, "commands", ctx, "commands");
        JsonObject alo = object(co, "aliases", ctx, "commands.aliases");
        JsonObject uro = object(co, "unregister", ctx, "commands.unregister");
        JsonObject cpo = object(co, "changepassword", ctx, "commands.changepassword");
        JsonObject lgo = object(co, "logout", ctx, "commands.logout");
        JsonObject pgo = object(co, "purge", ctx, "commands.purge");
        Config.Aliases rawAliases = new Config.Aliases(
                alias(alo, "login", "commands.aliases.login", base.commands.aliases.login, ctx),
                alias(alo, "register", "commands.aliases.register", base.commands.aliases.register, ctx),
                alias(alo, "changepassword", "commands.aliases.changepassword", base.commands.aliases.changepassword, ctx),
                alias(alo, "logout", "commands.aliases.logout", base.commands.aliases.logout, ctx),
                alias(alo, "unregister", "commands.aliases.unregister", base.commands.aliases.unregister, ctx),
                alias(alo, "unilogin", "commands.aliases.unilogin", base.commands.aliases.unilogin, ctx));
        Config.Aliases aliases = sanitizeAliases(rawAliases, ctx);
        Config.Commands commands = new Config.Commands(
                aliases,
                new Config.Toggle(bool(uro, "enabled", "commands.unregister.enabled", base.commands.unregister.enabled, ctx)),
                new Config.Toggle(bool(cpo, "enabled", "commands.changepassword.enabled",
                        base.commands.changepassword.enabled, ctx)),
                new Config.Toggle(bool(lgo, "enabled", "commands.logout.enabled", base.commands.logout.enabled, ctx)),
                integer(co, "adminOpLevel", "commands.adminOpLevel", 0, 4, base.commands.adminOpLevel, ctx),
                stringList(co, "preAuthWhitelist", "commands.preAuthWhitelist", base.commands.preAuthWhitelist, 128,
                        v -> PREAUTH.matcher(v).matches(), ctx),
                integer(co, "confirmTimeoutSeconds", "commands.confirmTimeoutSeconds", 10, 600,
                        base.commands.confirmTimeoutSeconds, ctx),
                new Config.Purge(integer(pgo, "minDays", "commands.purge.minDays", 1, 36500,
                        base.commands.purge.minDays, ctx)));

        // audit
        JsonObject auo = object(root, "audit", ctx, "audit");
        Config.Audit audit = new Config.Audit(
                bool(auo, "enabled", "audit.enabled", base.audit.enabled, ctx),
                string(auo, "path", "audit.path", base.audit.path,
                        v -> isSafeRelativePath(v), ctx),
                enumString(auo, "rotation", "audit.rotation", base.audit.rotation, ctx, "DAILY", "SIZE", "NONE"),
                integer(auo, "maxFileSizeMb", "audit.maxFileSizeMb", 1, 1024, base.audit.maxFileSizeMb, ctx),
                integer(auo, "maxBackupFiles", "audit.maxBackupFiles", 0, 1000, base.audit.maxBackupFiles, ctx));

        // storage
        JsonObject sto = object(root, "storage", ctx, "storage");
        JsonObject sqo = object(sto, "sqlite", ctx, "storage.sqlite");
        JsonObject h2o = object(sto, "h2", ctx, "storage.h2");
        JsonObject jdo = object(sto, "jdbc", ctx, "storage.jdbc");
        JsonObject plo = object(sto, "pool", ctx, "storage.pool");
        JsonObject wqo = object(sto, "writeQueue", ctx, "storage.writeQueue");
        JsonObject rco = object(sto, "reconnect", ctx, "storage.reconnect");
        Config.Storage stBase = base.storage;
        int maxPool = integer(plo, "maximumPoolSize", "storage.pool.maximumPoolSize", 2, 32,
                stBase.pool.maximumPoolSize, ctx);
        int minIdle = integer(plo, "minimumIdle", "storage.pool.minimumIdle", 0, maxPool,
                stBase.pool.minimumIdle, ctx);
        int idleTimeout = integer(plo, "idleTimeoutMs", "storage.pool.idleTimeoutMs", 0, 3600000,
                stBase.pool.idleTimeoutMs, ctx);
        if (idleTimeout != 0 && idleTimeout < 10000) {
            ctx.ignore("storage.pool.idleTimeoutMs", "must be 0 or 10000..3600000");
            idleTimeout = stBase.pool.idleTimeoutMs;
        }
        int maxLifetime = integer(plo, "maxLifetimeMs", "storage.pool.maxLifetimeMs", 30000, 86400000,
                stBase.pool.maxLifetimeMs, ctx);
        if (maxLifetime < idleTimeout) {
            ctx.ignore("storage.pool.maxLifetimeMs", "must be >= idleTimeoutMs");
            maxLifetime = stBase.pool.maxLifetimeMs;
        }
        int keepalive = integer(plo, "keepaliveMs", "storage.pool.keepaliveMs", 0, 3600000,
                stBase.pool.keepaliveMs, ctx);
        if (keepalive != 0 && keepalive < 30000) {
            ctx.ignore("storage.pool.keepaliveMs", "must be 0 or 30000..3600000");
            keepalive = stBase.pool.keepaliveMs;
        }
        int initialDelay = integer(rco, "initialDelayMs", "storage.reconnect.initialDelayMs", 100, 60000,
                stBase.reconnect.initialDelayMs, ctx);
        int maxDelay = integer(rco, "maxDelayMs", "storage.reconnect.maxDelayMs", initialDelay, 3600000,
                stBase.reconnect.maxDelayMs, ctx);
        if (maxDelay < initialDelay) {
            ctx.ignore("storage.reconnect.maxDelayMs", "must be >= initialDelayMs");
            maxDelay = Math.max(initialDelay, stBase.reconnect.maxDelayMs);
        }
        Config.Storage storage = new Config.Storage(
                enumString(sto, "type", "storage.type", stBase.type, ctx,
                        "SQLITE", "MYSQL", "MARIADB", "POSTGRESQL", "H2"),
                string(sto, "tablePrefix", "storage.tablePrefix", stBase.tablePrefix,
                        v -> PREFIX.matcher(v).matches(), ctx),
                new Config.Sqlite(
                        string(sqo, "file", "storage.sqlite.file", stBase.sqlite.file,
                                v -> !v.isEmpty() && v.length() <= 512, ctx),
                        integer(sqo, "busyTimeoutMs", "storage.sqlite.busyTimeoutMs", 1000, 30000,
                                stBase.sqlite.busyTimeoutMs, ctx),
                        enumString(sqo, "synchronous", "storage.sqlite.synchronous", stBase.sqlite.synchronous, ctx,
                                "NORMAL", "FULL"),
                        integer(sqo, "walAutocheckpointPages", "storage.sqlite.walAutocheckpointPages", 100, 100000,
                                stBase.sqlite.walAutocheckpointPages, ctx)),
                new Config.H2(string(h2o, "file", "storage.h2.file", stBase.h2.file,
                        v -> !v.isEmpty() && v.length() <= 512, ctx)),
                new Config.Jdbc(
                        string(jdo, "url", "storage.jdbc.url", stBase.jdbc.url, v -> v.length() <= 1024, ctx),
                        string(jdo, "username", "storage.jdbc.username", stBase.jdbc.username,
                                v -> v.length() <= 256, ctx),
                        string(jdo, "password", "storage.jdbc.password", stBase.jdbc.password,
                                v -> v.length() <= 1024, ctx)),
                new Config.Pool(maxPool, minIdle,
                        integer(plo, "connectionTimeoutMs", "storage.pool.connectionTimeoutMs", 1000, 60000,
                                stBase.pool.connectionTimeoutMs, ctx),
                        idleTimeout, maxLifetime, keepalive),
                new Config.WriteQueue(
                        integer(wqo, "capacity", "storage.writeQueue.capacity", 64, 65536,
                                stBase.writeQueue.capacity, ctx),
                        integer(wqo, "offerTimeoutMs", "storage.writeQueue.offerTimeoutMs", 100, 30000,
                                stBase.writeQueue.offerTimeoutMs, ctx)),
                integer(sto, "shutdownDrainTimeoutMs", "storage.shutdownDrainTimeoutMs", 1000, 60000,
                        stBase.shutdownDrainTimeoutMs, ctx),
                integer(sto, "maintenanceIntervalHours", "storage.maintenanceIntervalHours", 1, 168,
                        stBase.maintenanceIntervalHours, ctx),
                new Config.Reconnect(initialDelay, maxDelay));

        return new Config(language, proto, threads, logging, security, auth, lan, premium, registration, bans,
                session, proxy, protection, ui, commands, audit, storage);
    }

    private static String alias(JsonObject o, String key, String path, String base, Ctx ctx) {
        if (o == null) {
            return base;
        }
        JsonElement e = o.get(key);
        if (e == null) {
            return base;
        }
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            ctx.ignore(path, "expected string");
            return base;
        }
        String v = e.getAsString();
        if (v.isEmpty()) {
            return "";
        }
        if (!ALIAS.matcher(v).matches()) {
            ctx.ignore(path, "invalid alias; disabled");
            return "";
        }
        return v;
    }

    /** Root-command, reserved-word and duplicate alias resolution (all conflicting users disabled). */
    private static Config.Aliases sanitizeAliases(Config.Aliases raw, Ctx ctx) {
        String[] names = {"login", "register", "changepassword", "logout", "unregister", "unilogin"};
        String[] values = {raw.login, raw.register, raw.changepassword, raw.logout, raw.unregister, raw.unilogin};
        Map<String, Integer> counts = new HashMap<>();
        for (String v : values) {
            if (!v.isEmpty()) {
                counts.merge(v, 1, Integer::sum);
            }
        }
        String[] out = values.clone();
        for (int i = 0; i < out.length; i++) {
            String v = out[i];
            if (v.isEmpty()) {
                continue;
            }
            boolean bad = ROOT_COMMANDS.contains(v)
                    || ("gui".equals(v) && (names[i].equals("login") || names[i].equals("unilogin")))
                    || counts.getOrDefault(v, 0) > 1;
            if (bad) {
                ctx.warn("commands.aliases." + names[i] + ": conflicting/reserved alias disabled");
                out[i] = "";
            }
        }
        return new Config.Aliases(out[0], out[1], out[2], out[3], out[4], out[5]);
    }

    private static boolean hasControl(String v) {
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ JSON serialisation

    private static JsonObject put(JsonObject o, String key, Object value) {
        if (value instanceof Boolean) {
            o.addProperty(key, (Boolean) value);
        } else if (value instanceof Number) {
            o.addProperty(key, (Number) value);
        } else {
            o.addProperty(key, String.valueOf(value));
        }
        return o;
    }

    private static JsonArray arr(List<String> values) {
        JsonArray a = new JsonArray();
        for (String v : values) {
            a.add(v);
        }
        return a;
    }

    /** Serialises a config snapshot to the contract JSON shape (exact key names/defaults). */
    public static JsonObject toJson(Config c) {
        JsonObject root = new JsonObject();
        root.addProperty("configVersion", 1);

        JsonObject language = new JsonObject();
        put(language, "defaultLocale", c.language.defaultLocale);
        put(language, "useClientLocale", c.language.useClientLocale);
        put(language, "customLangDirectory", c.language.customLangDirectory);
        put(language, "serverAnnouncement", c.language.serverAnnouncement);
        root.add("language", language);

        JsonObject protocol = new JsonObject();
        put(protocol, "challengeTtlMs", c.protocol.challengeTtlMs);
        put(protocol, "noClientGraceTicks", c.protocol.noClientGraceTicks);
        put(protocol, "authTimeoutSeconds", c.protocol.authTimeoutSeconds);
        put(protocol, "minSubmitIntervalMs", c.protocol.minSubmitIntervalMs);
        put(protocol, "maxInFlightPerPlayer", 1);
        put(protocol, "maxInboundMessageBytes", c.protocol.maxInboundMessageBytes);
        put(protocol, "maxUsernameBytes", c.protocol.maxUsernameBytes);
        put(protocol, "guiReopenCooldownMs", c.protocol.guiReopenCooldownMs);
        put(protocol, "chatReminderIntervalSeconds", c.protocol.chatReminderIntervalSeconds);
        put(protocol, "chatReminderDisplay", c.protocol.chatReminderDisplay);
        put(protocol, "isolationMode", c.protocol.isolationMode);
        root.add("protocol", protocol);

        JsonObject threads = new JsonObject();
        put(threads, "authPoolSize", c.threads.authPoolSize);
        put(threads, "authQueueCapacity", c.threads.authQueueCapacity);
        put(threads, "cryptoPoolSize", c.threads.cryptoPoolSize);
        put(threads, "cryptoQueueCapacity", c.threads.cryptoQueueCapacity);
        root.add("threads", threads);

        root.add("logging", put(new JsonObject(), "debug", c.logging.debug));

        JsonObject security = new JsonObject();
        JsonObject password = new JsonObject();
        put(password, "minLength", c.security.password.minLength);
        put(password, "maxLength", c.security.password.maxLength);
        put(password, "whitelistRegex", c.security.password.whitelistRegex);
        put(password, "forbidUsername", c.security.password.forbidUsername);
        JsonArray weak = new JsonArray();
        for (String s : c.security.password.weakPasswordBlacklist) {
            weak.add(s);
        }
        password.add("weakPasswordBlacklist", weak);
        security.add("password", password);
        JsonObject hash = new JsonObject();
        put(hash, "algorithm", c.security.hash.algorithm);
        put(hash, "prehash", c.security.hash.prehash);
        put(hash, "bcryptCost", c.security.hash.bcryptCost);
        put(hash, "autoUpgrade", c.security.hash.autoUpgrade);
        security.add("hash", hash);
        root.add("security", security);

        JsonObject auth = new JsonObject();
        put(auth, "enableInOnlineMode", c.auth.enableInOnlineMode);
        put(auth, "maxFailuresPerConnection", c.auth.maxFailuresPerConnection);
        root.add("auth", auth);

        JsonObject lan = new JsonObject();
        put(lan, "authEnabled", c.lan.authEnabled);
        put(lan, "hostBypass", c.lan.hostBypass);
        root.add("lan", lan);

        JsonObject premium = new JsonObject();
        put(premium, "policy", c.premium.policy);
        put(premium, "conflictPolicy", c.premium.conflictPolicy);
        put(premium, "trustNonOfflineUuidAsPremium", c.premium.trustNonOfflineUuidAsPremium);
        put(premium, "requireSignedTextures", c.premium.requireSignedTextures);
        JsonObject trueuuid = new JsonObject();
        put(trueuuid, "enabled", c.premium.trueuuid.enabled);
        premium.add("trueuuid", trueuuid);
        JsonObject migration = new JsonObject();
        put(migration, "pendingTtlMinutes", c.premium.migration.pendingTtlMinutes);
        premium.add("migration", migration);
        root.add("premium", premium);

        JsonObject registration = new JsonObject();
        put(registration, "allowRegistration", c.registration.allowRegistration);
        put(registration, "autoLoginOnRegister", c.registration.autoLoginOnRegister);
        put(registration, "maxAccountsPerIp", c.registration.maxAccountsPerIp);
        registration.add("ipWhitelist", arr(c.registration.ipWhitelist));
        root.add("registration", registration);

        JsonObject bans = new JsonObject();
        JsonObject account = new JsonObject();
        put(account, "enabled", c.bans.account.enabled);
        put(account, "threshold", c.bans.account.threshold);
        put(account, "windowSeconds", c.bans.account.windowSeconds);
        put(account, "banSeconds", c.bans.account.banSeconds);
        bans.add("account", account);
        JsonObject ip = new JsonObject();
        put(ip, "enabled", c.bans.ip.enabled);
        put(ip, "threshold", c.bans.ip.threshold);
        put(ip, "windowSeconds", c.bans.ip.windowSeconds);
        put(ip, "banSeconds", c.bans.ip.banSeconds);
        bans.add("ip", ip);
        root.add("bans", bans);

        JsonObject session = new JsonObject();
        JsonObject ipSession = new JsonObject();
        put(ipSession, "enabled", c.session.ipSession.enabled);
        put(ipSession, "ttlSeconds", c.session.ipSession.ttlSeconds);
        session.add("ipSession", ipSession);
        root.add("session", session);

        JsonObject proxy = new JsonObject();
        put(proxy, "mode", c.proxy.mode);
        proxy.add("trustedProxies", arr(c.proxy.trustedProxies));
        put(proxy, "velocitySecret", c.proxy.velocitySecret);
        put(proxy, "allowIpSession", c.proxy.allowIpSession);
        put(proxy, "allowIpBan", c.proxy.allowIpBan);
        put(proxy, "allowIpRegistrationLimit", c.proxy.allowIpRegistrationLimit);
        root.add("proxy", proxy);

        JsonObject protection = new JsonObject();
        put(protection, "damageImmunity", c.protection.damageImmunity);
        put(protection, "hungerLock", c.protection.hungerLock);
        put(protection, "oxygenLock", c.protection.oxygenLock);
        put(protection, "mobTargetImmunity", c.protection.mobTargetImmunity);
        protection.add("blindness", put(new JsonObject(), "enabled", c.protection.blindness.enabled));
        protection.add("inventoryBackup", put(new JsonObject(), "enabled", c.protection.inventoryBackup.enabled));
        protection.add("safeSpawn", put(new JsonObject(), "enabled", c.protection.safeSpawn.enabled));
        root.add("protection", protection);

        JsonObject ui = new JsonObject();
        put(ui, "defaultUiMode", c.ui.defaultUiMode);
        put(ui, "loginMode", c.ui.loginMode);
        JsonObject chatLogin = new JsonObject();
        put(chatLogin, "showTitle", c.ui.chatLogin.showTitle);
        put(chatLogin, "showChat", c.ui.chatLogin.showChat);
        put(chatLogin, "titleText", c.ui.chatLogin.titleText);
        put(chatLogin, "chatText", c.ui.chatLogin.chatText);
        ui.add("chatLogin", chatLogin);
        root.add("ui", ui);

        JsonObject commands = new JsonObject();
        JsonObject aliases = new JsonObject();
        put(aliases, "login", c.commands.aliases.login);
        put(aliases, "register", c.commands.aliases.register);
        put(aliases, "changepassword", c.commands.aliases.changepassword);
        put(aliases, "logout", c.commands.aliases.logout);
        put(aliases, "unregister", c.commands.aliases.unregister);
        put(aliases, "unilogin", c.commands.aliases.unilogin);
        commands.add("aliases", aliases);
        commands.add("unregister", put(new JsonObject(), "enabled", c.commands.unregister.enabled));
        commands.add("changepassword", put(new JsonObject(), "enabled", c.commands.changepassword.enabled));
        commands.add("logout", put(new JsonObject(), "enabled", c.commands.logout.enabled));
        put(commands, "adminOpLevel", c.commands.adminOpLevel);
        commands.add("preAuthWhitelist", arr(c.commands.preAuthWhitelist));
        put(commands, "confirmTimeoutSeconds", c.commands.confirmTimeoutSeconds);
        commands.add("purge", put(new JsonObject(), "minDays", c.commands.purge.minDays));
        root.add("commands", commands);

        JsonObject audit = new JsonObject();
        put(audit, "enabled", c.audit.enabled);
        put(audit, "path", c.audit.path);
        put(audit, "rotation", c.audit.rotation);
        put(audit, "maxFileSizeMb", c.audit.maxFileSizeMb);
        put(audit, "maxBackupFiles", c.audit.maxBackupFiles);
        root.add("audit", audit);

        JsonObject storage = new JsonObject();
        put(storage, "type", c.storage.type);
        put(storage, "tablePrefix", c.storage.tablePrefix);
        JsonObject sqlite = new JsonObject();
        put(sqlite, "file", c.storage.sqlite.file);
        put(sqlite, "busyTimeoutMs", c.storage.sqlite.busyTimeoutMs);
        put(sqlite, "synchronous", c.storage.sqlite.synchronous);
        put(sqlite, "walAutocheckpointPages", c.storage.sqlite.walAutocheckpointPages);
        storage.add("sqlite", sqlite);
        storage.add("h2", put(new JsonObject(), "file", c.storage.h2.file));
        JsonObject jdbc = new JsonObject();
        put(jdbc, "url", c.storage.jdbc.url);
        put(jdbc, "username", c.storage.jdbc.username);
        put(jdbc, "password", c.storage.jdbc.password);
        storage.add("jdbc", jdbc);
        JsonObject pool = new JsonObject();
        put(pool, "maximumPoolSize", c.storage.pool.maximumPoolSize);
        put(pool, "minimumIdle", c.storage.pool.minimumIdle);
        put(pool, "connectionTimeoutMs", c.storage.pool.connectionTimeoutMs);
        put(pool, "idleTimeoutMs", c.storage.pool.idleTimeoutMs);
        put(pool, "maxLifetimeMs", c.storage.pool.maxLifetimeMs);
        put(pool, "keepaliveMs", c.storage.pool.keepaliveMs);
        storage.add("pool", pool);
        JsonObject writeQueue = new JsonObject();
        put(writeQueue, "capacity", c.storage.writeQueue.capacity);
        put(writeQueue, "offerTimeoutMs", c.storage.writeQueue.offerTimeoutMs);
        storage.add("writeQueue", writeQueue);
        put(storage, "shutdownDrainTimeoutMs", c.storage.shutdownDrainTimeoutMs);
        put(storage, "maintenanceIntervalHours", c.storage.maintenanceIntervalHours);
        JsonObject reconnect = new JsonObject();
        put(reconnect, "initialDelayMs", c.storage.reconnect.initialDelayMs);
        put(reconnect, "maxDelayMs", c.storage.reconnect.maxDelayMs);
        storage.add("reconnect", reconnect);
        root.add("storage", storage);

        return root;
    }

    public static String toPrettyJson(Config c) {
        return GSON.toJson(toJson(c));
    }

    /** Default config path relative to the server working directory. */
    public static Path defaultPath() {
        return Paths.get("config", "unilogin", "config.json");
    }

    private static boolean isSafeRelativePath(String v) {
        if (v == null || v.isEmpty() || v.contains("..") || v.indexOf('\0') >= 0) {
            return false;
        }
        try {
            return !java.nio.file.Paths.get(v).isAbsolute();
        } catch (java.nio.file.InvalidPathException e) {
            return false;
        }
    }
}
