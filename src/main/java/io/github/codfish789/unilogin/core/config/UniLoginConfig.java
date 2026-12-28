package io.github.codfish789.unilogin.core.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.security.PasswordPolicy;
import io.github.codfish789.unilogin.core.util.Cidr;
import io.github.codfish789.unilogin.core.util.IpUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Server configuration (RUNTIME.md section 1.4/2). Immutable snapshot; built by {@link ConfigLoader}.
 * All defaults match the frozen contract exactly.
 */
public final class UniLoginConfig {
    public final int configVersion;
    public final Language language;
    public final Protocol protocol;
    public final Threads threads;
    public final Logging logging;
    public final Security security;
    public final Auth auth;
    public final Lan lan;
    public final Premium premium;
    public final Registration registration;
    public final Bans bans;
    public final Session session;
    public final Proxy proxy;
    public final Protection protection;
    public final Ui ui;
    public final Commands commands;
    public final Audit audit;
    public final Storage storage;
    private final JsonObject normalized;

    UniLoginConfig(int configVersion, Language language, Protocol protocol, Threads threads, Logging logging,
                   Security security, Auth auth, Lan lan, Premium premium, Registration registration, Bans bans,
                   Session session, Proxy proxy, Protection protection, Ui ui, Commands commands, Audit audit,
                   Storage storage, JsonObject normalized) {
        this.configVersion = configVersion;
        this.language = language;
        this.protocol = protocol;
        this.threads = threads;
        this.logging = logging;
        this.security = security;
        this.auth = auth;
        this.lan = lan;
        this.premium = premium;
        this.registration = registration;
        this.bans = bans;
        this.session = session;
        this.proxy = proxy;
        this.protection = protection;
        this.ui = ui;
        this.commands = commands;
        this.audit = audit;
        this.storage = storage;
        this.normalized = normalized;
    }

    public JsonObject json() {
        return io.github.codfish789.unilogin.core.util.J8.deepCopy(normalized);
    }

    public String toPrettyJson() {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(normalized);
    }

    // ------------------------------------------------------------------ nested value types

    public static final class Language {
        public final String defaultLocale;
        public final boolean useClientLocale;
        public final String customLangDirectory;
        public final String serverAnnouncement;

        Language(String defaultLocale, boolean useClientLocale, String customLangDirectory, String serverAnnouncement) {
            this.defaultLocale = defaultLocale;
            this.useClientLocale = useClientLocale;
            this.customLangDirectory = customLangDirectory;
            this.serverAnnouncement = serverAnnouncement;
        }
    }

    public static final class Protocol {
        public final int challengeTtlMs;
        public final int noClientGraceTicks;
        public final int authTimeoutSeconds;
        public final int minSubmitIntervalMs;
        public final int maxInFlightPerPlayer;
        public final int maxInboundMessageBytes;
        public final int maxUsernameBytes;
        public final int guiReopenCooldownMs;
        public final int chatReminderIntervalSeconds;
        /** task-38: where periodic chat reminders are shown: "title" (default) or "chat". */
        public final String chatReminderDisplay;
        /** task-43/73: unauthenticated isolation mode: "void" (default since task-73) or explicit "lockdown". */
        public final String isolationMode;

        Protocol(int challengeTtlMs, int noClientGraceTicks, int authTimeoutSeconds, int minSubmitIntervalMs,
                 int maxInFlightPerPlayer, int maxInboundMessageBytes, int maxUsernameBytes, int guiReopenCooldownMs,
                 int chatReminderIntervalSeconds, String chatReminderDisplay, String isolationMode) {
            this.challengeTtlMs = challengeTtlMs;
            this.noClientGraceTicks = noClientGraceTicks;
            this.authTimeoutSeconds = authTimeoutSeconds;
            this.minSubmitIntervalMs = minSubmitIntervalMs;
            this.maxInFlightPerPlayer = maxInFlightPerPlayer;
            this.maxInboundMessageBytes = maxInboundMessageBytes;
            this.maxUsernameBytes = maxUsernameBytes;
            this.guiReopenCooldownMs = guiReopenCooldownMs;
            this.chatReminderIntervalSeconds = chatReminderIntervalSeconds;
            this.chatReminderDisplay = chatReminderDisplay;
            this.isolationMode = isolationMode;
        }
    }

    public static final class Threads {
        public final int authPoolSize;
        public final int authQueueCapacity;
        public final int cryptoPoolSize;
        public final int cryptoQueueCapacity;

        Threads(int authPoolSize, int authQueueCapacity, int cryptoPoolSize, int cryptoQueueCapacity) {
            this.authPoolSize = authPoolSize;
            this.authQueueCapacity = authQueueCapacity;
            this.cryptoPoolSize = cryptoPoolSize;
            this.cryptoQueueCapacity = cryptoQueueCapacity;
        }
    }

    public static final class Logging {
        public final boolean debug;

        Logging(boolean debug) {
            this.debug = debug;
        }
    }

    public static final class Security {
        public final Password password;
        public final Hash hash;

        Security(Password password, Hash hash) {
            this.password = password;
            this.hash = hash;
        }

        public PasswordPolicy.Rules rules() {
            return new PasswordPolicy.Rules(password.minLength, password.maxLength, password.whitelistRegex,
                    password.forbidUsername, password.weakPasswordBlacklist);
        }

        public static final class Password {
            public final int minLength;
            public final int maxLength;
            public final String whitelistRegex;
            public final boolean forbidUsername;
            public final List<String> weakPasswordBlacklist;

            Password(int minLength, int maxLength, String whitelistRegex, boolean forbidUsername,
                     List<String> weakPasswordBlacklist) {
                this.minLength = minLength;
                this.maxLength = maxLength;
                this.whitelistRegex = whitelistRegex;
                this.forbidUsername = forbidUsername;
                this.weakPasswordBlacklist = io.github.codfish789.unilogin.core.util.J8.copyList(weakPasswordBlacklist);
            }
        }

        public static final class Hash {
            public final String algorithm;
            public final String prehash;
            public final int bcryptCost;
            public final boolean autoUpgrade;

            Hash(String algorithm, String prehash, int bcryptCost, boolean autoUpgrade) {
                this.algorithm = algorithm;
                this.prehash = prehash;
                this.bcryptCost = bcryptCost;
                this.autoUpgrade = autoUpgrade;
            }
        }
    }

    public static final class Auth {
        public final boolean enableInOnlineMode;
        public final int maxFailuresPerConnection;

        Auth(boolean enableInOnlineMode, int maxFailuresPerConnection) {
            this.enableInOnlineMode = enableInOnlineMode;
            this.maxFailuresPerConnection = maxFailuresPerConnection;
        }
    }

    public static final class Lan {
        public final boolean authEnabled;
        public final boolean hostBypass;

        Lan(boolean authEnabled, boolean hostBypass) {
            this.authEnabled = authEnabled;
            this.hostBypass = hostBypass;
        }
    }

    public static final class Premium {
        public final String policy;
        public final String conflictPolicy;
        public final boolean trustNonOfflineUuidAsPremium;
        public final boolean requireSignedTextures;
        public final boolean trueuuidEnabled;
        public final int pendingTtlMinutes;

        Premium(String policy, String conflictPolicy, boolean trustNonOfflineUuidAsPremium, boolean requireSignedTextures,
                boolean trueuuidEnabled, int pendingTtlMinutes) {
            this.policy = policy;
            this.conflictPolicy = conflictPolicy;
            this.trustNonOfflineUuidAsPremium = trustNonOfflineUuidAsPremium;
            this.requireSignedTextures = requireSignedTextures;
            this.trueuuidEnabled = trueuuidEnabled;
            this.pendingTtlMinutes = pendingTtlMinutes;
        }
    }

    public static final class Registration {
        public final boolean allowRegistration;
        public final boolean autoLoginOnRegister;
        public final int maxAccountsPerIp;
        public final List<String> ipWhitelist;
        private final List<Cidr> ipWhitelistCidrs;

        Registration(boolean allowRegistration, boolean autoLoginOnRegister, int maxAccountsPerIp, List<String> ipWhitelist) {
            this.allowRegistration = allowRegistration;
            this.autoLoginOnRegister = autoLoginOnRegister;
            this.maxAccountsPerIp = maxAccountsPerIp;
            this.ipWhitelist = io.github.codfish789.unilogin.core.util.J8.copyList(ipWhitelist);
            List<Cidr> cidrs = new ArrayList<>();
            for (String s : ipWhitelist) {
                Cidr c = Cidr.parse(s);
                if (c != null) {
                    cidrs.add(c);
                }
            }
            this.ipWhitelistCidrs = cidrs;
        }

        public boolean isIpWhitelisted(String ip) {
            for (Cidr c : ipWhitelistCidrs) {
                if (c.matches(ip)) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Bans {
        public final Account account;
        public final Ip ip;

        Bans(Account account, Ip ip) {
            this.account = account;
            this.ip = ip;
        }

        public static final class Account {
            public final boolean enabled;
            public final int threshold;
            public final int windowSeconds;
            public final int banSeconds;

            Account(boolean enabled, int threshold, int windowSeconds, int banSeconds) {
                this.enabled = enabled;
                this.threshold = threshold;
                this.windowSeconds = windowSeconds;
                this.banSeconds = banSeconds;
            }
        }

        public static final class Ip {
            public final boolean enabled;
            public final int threshold;
            public final int windowSeconds;
            public final int banSeconds;

            Ip(boolean enabled, int threshold, int windowSeconds, int banSeconds) {
                this.enabled = enabled;
                this.threshold = threshold;
                this.windowSeconds = windowSeconds;
                this.banSeconds = banSeconds;
            }
        }
    }

    public static final class Session {
        public final IpSession ipSession;

        Session(IpSession ipSession) {
            this.ipSession = ipSession;
        }

        public static final class IpSession {
            public final boolean enabled;
            public final int ttlSeconds;

            IpSession(boolean enabled, int ttlSeconds) {
                this.enabled = enabled;
                this.ttlSeconds = ttlSeconds;
            }
        }
    }

    public static final class Proxy {
        public final String mode;
        public final List<String> trustedProxies;
        private final List<Cidr> trustedCidrs;
        public final String velocitySecret;
        public final boolean allowIpSession;
        public final boolean allowIpBan;
        public final boolean allowIpRegistrationLimit;

        Proxy(String mode, List<String> trustedProxies, String velocitySecret, boolean allowIpSession,
              boolean allowIpBan, boolean allowIpRegistrationLimit) {
            this.mode = mode;
            this.trustedProxies = io.github.codfish789.unilogin.core.util.J8.copyList(trustedProxies);
            List<Cidr> cidrs = new ArrayList<>();
            for (String s : trustedProxies) {
                Cidr c = Cidr.parse(s);
                if (c != null) {
                    cidrs.add(c);
                }
            }
            this.trustedCidrs = cidrs;
            this.velocitySecret = velocitySecret;
            this.allowIpSession = allowIpSession;
            this.allowIpBan = allowIpBan;
            this.allowIpRegistrationLimit = allowIpRegistrationLimit;
        }

        public boolean isTrustedProxy(String ip) {
            for (Cidr c : trustedCidrs) {
                if (c.matches(ip)) {
                    return true;
                }
            }
            return false;
        }
    }

    public static final class Protection {
        public final boolean damageImmunity;
        public final boolean hungerLock;
        public final boolean oxygenLock;
        public final boolean mobTargetImmunity;
        public final boolean blindnessEnabled;
        public final boolean inventoryBackupEnabled;
        public final boolean safeSpawnEnabled;

        Protection(boolean damageImmunity, boolean hungerLock, boolean oxygenLock, boolean mobTargetImmunity,
                   boolean blindnessEnabled, boolean inventoryBackupEnabled, boolean safeSpawnEnabled) {
            this.damageImmunity = damageImmunity;
            this.hungerLock = hungerLock;
            this.oxygenLock = oxygenLock;
            this.mobTargetImmunity = mobTargetImmunity;
            this.blindnessEnabled = blindnessEnabled;
            this.inventoryBackupEnabled = inventoryBackupEnabled;
            this.safeSpawnEnabled = safeSpawnEnabled;
        }
    }

    public static final class Ui {
        public final String defaultUiMode;
        /** LOGIN_MODE: AUTO (default, GUI preferred, respect client pref), GUI or CHAT (server-forced). */
        public final String loginMode;
        /** LOGIN_MODE: forced-CHAT title/chat channel switches + custom texts. */
        public final ChatLogin chatLogin;

        Ui(String defaultUiMode, String loginMode, ChatLogin chatLogin) {
            this.defaultUiMode = defaultUiMode;
            this.loginMode = loginMode;
            this.chatLogin = chatLogin;
        }
    }

    /** LOGIN_MODE §1: ui.chatLogin.{showTitle,showChat,titleText,chatText} (only used when ui.loginMode=CHAT). */
    public static final class ChatLogin {
        public final boolean showTitle;
        public final boolean showChat;
        public final String titleText;
        public final String chatText;

        ChatLogin(boolean showTitle, boolean showChat, String titleText, String chatText) {
            this.showTitle = showTitle;
            this.showChat = showChat;
            this.titleText = titleText;
            this.chatText = chatText;
        }
    }

    public static final class Commands {
        public final Map<String, String> aliases;
        public final boolean unregisterEnabled;
        public final boolean changepasswordEnabled;
        public final boolean logoutEnabled;
        public final int adminOpLevel;
        public final List<String> preAuthWhitelist;
        public final int confirmTimeoutSeconds;
        public final int purgeMinDays;

        Commands(Map<String, String> aliases, boolean unregisterEnabled, boolean changepasswordEnabled,
                 boolean logoutEnabled, int adminOpLevel, List<String> preAuthWhitelist, int confirmTimeoutSeconds,
                 int purgeMinDays) {
            this.aliases = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(aliases));
            this.unregisterEnabled = unregisterEnabled;
            this.changepasswordEnabled = changepasswordEnabled;
            this.logoutEnabled = logoutEnabled;
            this.adminOpLevel = adminOpLevel;
            this.preAuthWhitelist = io.github.codfish789.unilogin.core.util.J8.copyList(preAuthWhitelist);
            this.confirmTimeoutSeconds = confirmTimeoutSeconds;
            this.purgeMinDays = purgeMinDays;
        }
    }

    public static final class Audit {
        public final boolean enabled;
        public final String path;
        public final String rotation;
        public final int maxFileSizeMb;
        public final int maxBackupFiles;

        Audit(boolean enabled, String path, String rotation, int maxFileSizeMb, int maxBackupFiles) {
            this.enabled = enabled;
            this.path = path;
            this.rotation = rotation;
            this.maxFileSizeMb = maxFileSizeMb;
            this.maxBackupFiles = maxBackupFiles;
        }
    }

    public static final class Storage {
        public final String type;
        public final String tablePrefix;
        public final String sqliteFile;
        public final int sqliteBusyTimeoutMs;
        public final String sqliteSynchronous;
        public final int sqliteWalAutocheckpointPages;
        public final String h2File;
        public final String jdbcUrl;
        public final String jdbcUsername;
        public final String jdbcPassword;
        public final int poolMaximumPoolSize;
        public final int poolMinimumIdle;
        public final int poolConnectionTimeoutMs;
        public final int poolIdleTimeoutMs;
        public final int poolMaxLifetimeMs;
        public final int poolKeepaliveMs;
        public final int writeQueueCapacity;
        public final int writeQueueOfferTimeoutMs;
        public final int shutdownDrainTimeoutMs;
        public final int maintenanceIntervalHours;
        public final int reconnectInitialDelayMs;
        public final int reconnectMaxDelayMs;

        Storage(String type, String tablePrefix, String sqliteFile, int sqliteBusyTimeoutMs, String sqliteSynchronous,
                int sqliteWalAutocheckpointPages, String h2File, String jdbcUrl, String jdbcUsername, String jdbcPassword,
                int poolMaximumPoolSize, int poolMinimumIdle, int poolConnectionTimeoutMs, int poolIdleTimeoutMs,
                int poolMaxLifetimeMs, int poolKeepaliveMs, int writeQueueCapacity, int writeQueueOfferTimeoutMs,
                int shutdownDrainTimeoutMs, int maintenanceIntervalHours, int reconnectInitialDelayMs, int reconnectMaxDelayMs) {
            this.type = type;
            this.tablePrefix = tablePrefix;
            this.sqliteFile = sqliteFile;
            this.sqliteBusyTimeoutMs = sqliteBusyTimeoutMs;
            this.sqliteSynchronous = sqliteSynchronous;
            this.sqliteWalAutocheckpointPages = sqliteWalAutocheckpointPages;
            this.h2File = h2File;
            this.jdbcUrl = jdbcUrl;
            this.jdbcUsername = jdbcUsername;
            this.jdbcPassword = jdbcPassword;
            this.poolMaximumPoolSize = poolMaximumPoolSize;
            this.poolMinimumIdle = poolMinimumIdle;
            this.poolConnectionTimeoutMs = poolConnectionTimeoutMs;
            this.poolIdleTimeoutMs = poolIdleTimeoutMs;
            this.poolMaxLifetimeMs = poolMaxLifetimeMs;
            this.poolKeepaliveMs = poolKeepaliveMs;
            this.writeQueueCapacity = writeQueueCapacity;
            this.writeQueueOfferTimeoutMs = writeQueueOfferTimeoutMs;
            this.shutdownDrainTimeoutMs = shutdownDrainTimeoutMs;
            this.maintenanceIntervalHours = maintenanceIntervalHours;
            this.reconnectInitialDelayMs = reconnectInitialDelayMs;
            this.reconnectMaxDelayMs = reconnectMaxDelayMs;
        }
    }

    // ------------------------------------------------------------------ ConfigLoader

    /** Result of a load/reload attempt. */
    public static final class LoadResult {
        public final UniLoginConfig config;
        public final List<String> ignoredKeys;
        public final List<String> restartRequiredKeys;
        public final List<String> warnings;
        public final boolean fatal;
        public final String error;
        public final boolean wroteDefaultFile;

        LoadResult(UniLoginConfig config, List<String> ignoredKeys, List<String> restartRequiredKeys,
                   List<String> warnings, boolean fatal, String error, boolean wroteDefaultFile) {
            this.config = config;
            this.ignoredKeys = io.github.codfish789.unilogin.core.util.J8.copyList(ignoredKeys);
            this.restartRequiredKeys = io.github.codfish789.unilogin.core.util.J8.copyList(restartRequiredKeys);
            this.warnings = io.github.codfish789.unilogin.core.util.J8.copyList(warnings);
            this.fatal = fatal;
            this.error = error;
            this.wroteDefaultFile = wroteDefaultFile;
        }
    }

    private static final String[] ROOT_KEYS = {"configVersion", "language", "protocol", "threads", "logging", "security",
            "auth", "lan", "premium", "registration", "bans", "session", "proxy", "protection", "ui", "commands",
            "audit", "storage"};

    public static LoadResult load(Path file, UniLoginConfig previous, boolean reload) {
        List<String> ignored = new ArrayList<>();
        List<String> restart = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean exists = Files.exists(file);
        JsonObject root = null;
        boolean fatal = false;
        String error = null;
        boolean wroteDefault = false;
        if (!exists) {
            // Generate the default file (create parent directories).
            try {
                if (file.getParent() != null) {
                    Files.createDirectories(file.getParent());
                }
                io.github.codfish789.unilogin.core.util.J8.writeString(file, defaults().toPrettyJson() + System.lineSeparator(), StandardCharsets.UTF_8);
                wroteDefault = true;
            } catch (IOException | RuntimeException e) {
                warnings.add("could not write default config file: " + e.getClass().getSimpleName());
            }
            return new LoadResult(defaults(), ignored, restart, warnings, false, null, wroteDefault);
        }
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            JsonElement parsed = new JsonParser().parse(text);
            if (parsed == null || !parsed.isJsonObject()) {
                throw new IllegalArgumentException("root is not an object");
            }
            root = parsed.getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            // Never echo file content (may contain database passwords).
            fatal = true;
            error = "config file is unreadable or invalid JSON";
            if (reload && previous != null) {
                return new LoadResult(previous, ignored, restart, warnings, true, error, false);
            }
            return new LoadResult(defaults(), ignored, restart, warnings, true, error, false);
        }
        // configVersion
        JsonElement cv = root.get("configVersion");
        if (cv != null) {
            boolean ok = cv.isJsonPrimitive() && cv.getAsJsonPrimitive().isNumber() && "1".equals(cv.getAsString());
            if (!ok) {
                fatal = true;
                error = "unsupported configVersion";
                if (reload && previous != null) {
                    return new LoadResult(previous, ignored, restart, warnings, true, error, false);
                }
                return new LoadResult(defaults(), ignored, restart, warnings, true, error, false);
            }
        } else {
            warnings.add("configVersion missing; assuming 1");
        }
        // Unknown keys -> warnings (ignored).
        for (String k : io.github.codfish789.unilogin.core.util.J8.keys(root)) {
            if (!(k.startsWith("_")) && !java.util.Arrays.asList(ROOT_KEYS).contains(k)) {
                warnings.add("unknown config key ignored: " + k);
            }
        }
        JsonObject old = reload && previous != null ? previous.json() : null;
        Builder b = new Builder(root, old, reload, ignored, restart, warnings);
        UniLoginConfig cfg = b.build();
        return new LoadResult(cfg, ignored, restart, warnings, fatal, error, false);
    }

    public static UniLoginConfig defaults() {
        Builder b = new Builder(null, null, false, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        return b.build();
    }

    private static final class Builder {
        private final JsonObject root;
        private final JsonObject old;
        private final boolean reload;
        private final List<String> ignored;
        private final List<String> restart;
        private final List<String> warnings;
        private final JsonObject out = new JsonObject();

        Builder(JsonObject root, JsonObject old, boolean reload, List<String> ignored, List<String> restart, List<String> warnings) {
            this.root = root == null ? new JsonObject() : root;
            this.old = old;
            this.reload = reload;
            this.ignored = ignored;
            this.restart = restart;
            this.warnings = warnings;
        }

        private JsonObject section(String name, boolean useOld) {
            JsonObject cur = useOld ? old : root;
            if (cur == null) {
                return new JsonObject();
            }
            for (String part : name.split("\\.")) {
                if (cur == null || !cur.has(part) || !cur.get(part).isJsonObject()) {
                    return new JsonObject();
                }
                cur = cur.getAsJsonObject(part);
            }
            return cur;
        }

        private boolean has(JsonObject sec, String key) {
            return sec != null && sec.has(key) && !sec.get(key).isJsonNull();
        }

        private String rawString(JsonObject src, String secName, String key, String def) {
            if (src == null || !src.has(key)) {
                return null;
            }
            JsonElement e = src.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
                ignored.add(secName + "." + key);
                return null;
            }
            return e.getAsString();
        }

        /** LOGIN_MODE: bool with default on invalid type (adds bad key + warning). */
        private boolean boolDefault(JsonObject src, String secName, String key, boolean def) {
            if (src == null || !src.has(key) || src.get(key).isJsonNull()) {
                return def;
            }
            JsonElement e = src.get(key);
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
                return e.getAsBoolean();
            }
            ignored.add(secName + "." + key);
            warnings.add(secName + "." + key + ": invalid value, using default " + def);
            return def;
        }

        /** LOGIN_MODE: text with default "" on invalid type/too long/control chars (adds bad key + warning). */
        private String textDefault(JsonObject src, String secName, String key, int maxLen) {
            if (src == null || !src.has(key) || src.get(key).isJsonNull()) {
                return "";
            }
            JsonElement e = src.get(key);
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
                String t = e.getAsString();
                if (t.length() <= maxLen && t.indexOf('\n') < 0 && t.indexOf('\r') < 0 && noControl(t)) {
                    return t;
                }
            }
            ignored.add(secName + "." + key);
            warnings.add(secName + "." + key + ": invalid value, using empty default");
            return "";
        }

        private Boolean rawBool(JsonObject src, String secName, String key) {
            if (src == null || !src.has(key)) {
                return null;
            }
            JsonElement e = src.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
                ignored.add(secName + "." + key);
                return null;
            }
            return e.getAsBoolean();
        }

        private Long rawLong(JsonObject src, String secName, String key, long min, long max) {
            if (src == null || !src.has(key)) {
                return null;
            }
            JsonElement e = src.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                ignored.add(secName + "." + key);
                return null;
            }
            String raw = e.getAsString();
            long v;
            try {
                if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
                    throw new NumberFormatException();
                }
                v = Long.parseLong(raw);
            } catch (NumberFormatException ex) {
                ignored.add(secName + "." + key);
                return null;
            }
            if (v < min || v > max) {
                ignored.add(secName + "." + key);
                return null;
            }
            return v;
        }

        // --- value helpers returning defaults on missing/invalid; on reload invalid keeps old value
        private String str(String secName, String path, String def, java.util.function.Predicate<String> valid) {
            // path may be nested with dots relative to secName; only one level supported here
            String full = secName.isEmpty() ? path : secName + "." + path;
            JsonObject sec = section(secName, reload && old != null);
            String raw = null;
            if (secName.isEmpty()) {
                raw = rawString(root, "", path, null);
                if (ignored.stream().anyMatch(s -> s.equals(path))) {
                    return reload && old != null && old.has(path) ? old.get(path).getAsString() : def;
                }
            } else {
                raw = rawString(sec, secName, path, null);
                if (ignored.stream().anyMatch(s -> s.equals(full))) {
                    return oldValueString(full, def);
                }
            }
            if (raw == null) {
                return def;
            }
            if (!valid.test(raw)) {
                ignored.add(full);
                return oldValueString(full, def);
            }
            return raw;
        }

        private String oldValueString(String full, String def) {
            if (reload && old != null) {
                JsonElement e = lookup(old, full);
                if (e != null && e.isJsonPrimitive()) {
                    return e.getAsString();
                }
            }
            return def;
        }

        private long oldValueLong(String full, long def) {
            if (reload && old != null) {
                JsonElement e = lookup(old, full);
                if (e != null && e.isJsonPrimitive()) {
                    try {
                        return Long.parseLong(e.getAsString());
                    } catch (NumberFormatException ignoredEx) {
                        return def;
                    }
                }
            }
            return def;
        }

        private boolean oldValueBool(String full, boolean def) {
            if (reload && old != null) {
                JsonElement e = lookup(old, full);
                if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) {
                    return e.getAsBoolean();
                }
            }
            return def;
        }

        private static JsonElement lookup(JsonObject root, String dotted) {
            String[] parts = dotted.split("\\.");
            JsonObject cur = root;
            for (int i = 0; i < parts.length - 1; i++) {
                if (cur == null || !cur.has(parts[i]) || !cur.get(parts[i]).isJsonObject()) {
                    return null;
                }
                cur = cur.getAsJsonObject(parts[i]);
            }
            return cur == null ? null : cur.get(parts[parts.length - 1]);
        }

        private int intVal(String secName, String key, int min, int max, int def) {
            return (int) longVal(secName, key, min, max, def);
        }

        private long longVal(String secName, String key, long min, long max, long def) {
            String full = secName.isEmpty() ? key : secName + "." + key;
            JsonObject src = section(secName, false);
            Long raw = rawLong(src, secName, key, min, max);
            boolean wasIgnored = ignored.contains(full);
            if (!wasIgnored && raw != null) {
                return raw;
            }
            if (wasIgnored) {
                if (reload && old != null) {
                    return oldValueLong(full, def);
                }
                return def;
            }
            return def;
        }

        private boolean boolVal(String secName, String key, boolean def) {
            String full = secName.isEmpty() ? key : secName + "." + key;
            JsonObject src = section(secName, false);
            Boolean raw = rawBool(src, secName, key);
            if (raw != null) {
                return raw;
            }
            if (ignored.contains(full) && reload && old != null) {
                return oldValueBool(full, def);
            }
            return def;
        }

        private String enumVal(String secName, String key, String def, String... allowed) {
            String full = secName.isEmpty() ? key : secName + "." + key;
            JsonObject src = section(secName, false);
            String raw = rawString(src, secName, key, null);
            if (ignored.contains(full)) {
                return reload && old != null ? oldValueString(full, def) : def;
            }
            if (raw == null) {
                return def;
            }
            if (!java.util.Arrays.asList(allowed).contains(raw)) {
                ignored.add(full);
                return reload && old != null ? oldValueString(full, def) : def;
            }
            return raw;
        }

        private JsonArray stringArray(String secName, String key, int maxItems, java.util.function.Function<String, String> sanitizer) {
            String full = secName + "." + key;
            JsonObject src = section(secName, false);
            List<String> result = new ArrayList<>();
            if (src.has(key)) {
                JsonElement e = src.get(key);
                if (!e.isJsonArray()) {
                    ignored.add(full);
                    if (reload && old != null) {
                        return oldArray(old, full);
                    }
                } else {
                    JsonArray arr = e.getAsJsonArray();
                    if (arr.size() > maxItems * 4) {
                        ignored.add(full);
                        if (reload && old != null) {
                            return oldArray(old, full);
                        }
                    } else {
                        for (JsonElement item : arr) {
                            if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                                warnings.add("ignored non-string entry in " + full);
                                continue;
                            }
                            String s = sanitizer.apply(item.getAsString());
                            if (s != null) {
                                if (result.size() < maxItems) {
                                    result.add(s);
                                }
                            }
                        }
                    }
                }
            }
            JsonArray a = new JsonArray();
            for (String s : result) {
                a.add(s);
            }
            return a;
        }

        private static JsonArray oldArray(JsonObject old, String full) {
            JsonElement e = lookup(old, full);
            return e != null && e.isJsonArray() ? io.github.codfish789.unilogin.core.util.J8.deepCopy(e.getAsJsonArray()) : new JsonArray();
        }

        private static JsonObject put(JsonObject parent, String key, JsonObject child) {
            parent.add(key, child);
            return child;
        }

        private static void copyStorage(JsonObject out, JsonObject old) {
            // On reload, all storage.* values stay at their previous values.
            String[] secs = {"sqlite", "h2", "jdbc", "pool", "writeQueue", "reconnect"};
            for (String k : io.github.codfish789.unilogin.core.util.J8.keys(old)) {
                if (k.equals("sqlite") || k.equals("h2") || k.equals("jdbc") || k.equals("pool")
                        || k.equals("writeQueue") || k.equals("reconnect")) {
                    if (old.get(k).isJsonObject()) {
                        out.add(k, io.github.codfish789.unilogin.core.util.J8.deepCopy(old.getAsJsonObject(k)));
                    }
                } else if (old.has(k)) {
                    out.add(k, io.github.codfish789.unilogin.core.util.J8.deepCopy(old.get(k)));
                }
            }
        }

        private void diffStorage(JsonObject newStorage) {
            if (old == null) {
                return;
            }
            JsonObject oldStorage = old.getAsJsonObject("storage");
            if (oldStorage == null) {
                return;
            }
            Set<String> keys = new LinkedHashSet<>();
            collectLeaves(newStorage, "storage", keys, new java.util.HashMap<>());
            Map<String, String> oldLeaves = new LinkedHashMap<>();
            Map<String, String> newLeaves = new LinkedHashMap<>();
            collectLeafValues(newStorage, "storage", newLeaves);
            collectLeafValues(oldStorage, "storage", oldLeaves);
            for (Map.Entry<String, String> e : newLeaves.entrySet()) {
                String ov = oldLeaves.get(e.getKey());
                if (ov == null || !ov.equals(e.getValue())) {
                    restart.add(e.getKey());
                }
            }
            for (String k : oldLeaves.keySet()) {
                if (!newLeaves.containsKey(k)) {
                    restart.add(k);
                }
            }
        }

        private static void collectLeaves(JsonObject obj, String prefix, Set<String> keys, Map<String, String> dummy) {
            for (String k : io.github.codfish789.unilogin.core.util.J8.keys(obj)) {
                String path = prefix + "." + k;
                JsonElement v = obj.get(k);
                if (v.isJsonObject()) {
                    collectLeaves(v.getAsJsonObject(), path, keys, dummy);
                } else {
                    keys.add(path);
                }
            }
        }

        private static void collectLeafValues(JsonObject obj, String prefix, Map<String, String> leaves) {
            for (String k : io.github.codfish789.unilogin.core.util.J8.keys(obj)) {
                String path = prefix + "." + k;
                JsonElement v = obj.get(k);
                if (v.isJsonObject()) {
                    collectLeafValues(v.getAsJsonObject(), path, leaves);
                } else {
                    leaves.put(path, v.toString());
                }
            }
        }

        UniLoginConfig build() {
            // ---------- language
            String defLocale = str("language", "defaultLocale", "en_us", s -> s != null && s.matches("[A-Za-z]{2,3}([_-][A-Za-z0-9]{2,8})?"));
            defLocale = defLocale.toLowerCase(Locale.ROOT).replace('-', '_');
            boolean useClientLocale = boolVal("language", "useClientLocale", true);
            String customLangDir = str("language", "customLangDirectory", "config/unilogin/lang",
                    s -> !s.isEmpty() && s.length() <= 256 && !s.contains("..") && !s.contains("\u0000"));
            String announcement = str("language", "serverAnnouncement", "",
                    s -> s.length() <= 256 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0 && noControl(s));
            Language language = new Language(defLocale, useClientLocale, customLangDir, announcement);
            JsonObject jLang = new JsonObject();
            jLang.addProperty("defaultLocale", defLocale);
            jLang.addProperty("useClientLocale", useClientLocale);
            jLang.addProperty("customLangDirectory", customLangDir);
            jLang.addProperty("serverAnnouncement", announcement);
            out.add("language", jLang);

            // ---------- protocol
            int challengeTtlMs = intVal("protocol", "challengeTtlMs", 5000, 120000, 30000);
            int noClientGraceTicks = intVal("protocol", "noClientGraceTicks", 10, 200, 40);
            int authTimeoutSeconds = intVal("protocol", "authTimeoutSeconds", 10, 600, 60);
            int minSubmitIntervalMs = intVal("protocol", "minSubmitIntervalMs", 0, 10000, 750);
            int maxInFlight = 1;
            { // fixed v1 values: accept only the fixed value, otherwise WARN + fallback
                JsonObject sec = section("protocol", false);
                Long raw = rawLong(sec, "protocol", "maxInFlightPerPlayer", 0, 1000);
                if (raw != null && raw != 1) {
                    warnings.add("protocol.maxInFlightPerPlayer is fixed to 1 in v1; using 1");
                }
                ignored.remove("protocol.maxInFlightPerPlayer");
            }
            int maxInbound = 4096;
            {
                JsonObject sec = section("protocol", false);
                Long raw = rawLong(sec, "protocol", "maxInboundMessageBytes", 0, 1 << 20);
                if (raw != null && raw != 4096) {
                    warnings.add("protocol.maxInboundMessageBytes is fixed to 4096 in v1; using 4096");
                }
                ignored.remove("protocol.maxInboundMessageBytes");
            }
            int maxUsernameBytes = 48;
            {
                JsonObject sec = section("protocol", false);
                Long raw = rawLong(sec, "protocol", "maxUsernameBytes", 0, 1000);
                if (raw != null && raw != 48) {
                    warnings.add("protocol.maxUsernameBytes is fixed to 48 in v1; using 48");
                }
                ignored.remove("protocol.maxUsernameBytes");
            }
            int guiReopenCooldownMs = intVal("protocol", "guiReopenCooldownMs", 0, 10000, 1000);
            // task-38: reminders are ON by default again (every 10s); 0 still disables repeats manually.
            int chatReminderIntervalSeconds = intVal("protocol", "chatReminderIntervalSeconds", 0, 300, 10);
            // task-38: reminder display location: "title" (default) or "chat"; case-insensitive,
            // invalid values fall back to "title" with a WARN.
            String chatReminderDisplay = "title";
            {
                JsonObject psec = section("protocol", false);
                JsonElement dEl = psec == null ? null : psec.get("chatReminderDisplay");
                if (dEl != null && !dEl.isJsonNull()) {
                    String rawDisplay = dEl.isJsonPrimitive() && dEl.getAsJsonPrimitive().isString()
                            ? dEl.getAsString() : null;
                    String norm = rawDisplay == null ? "" : rawDisplay.trim().toLowerCase(Locale.ROOT);
                    if ("chat".equals(norm)) {
                        chatReminderDisplay = "chat";
                    } else if ("title".equals(norm)) {
                        chatReminderDisplay = "title";
                    } else {
                        warnings.add("protocol.chatReminderDisplay invalid (expected 'title' or 'chat'); using 'title'");
                        chatReminderDisplay = "title";
                    }
                }
            }
            // task-43/73: unauthenticated isolation mode: "void" (default since task-73; also the
            // fallback for invalid/non-string values) or explicit "lockdown" (legacy in-place mode).
            // case-insensitive/trim; invalid or non-string -> void + WARN.
            String isolationMode = "void";
            {
                JsonObject isec = section("protocol", false);
                JsonElement iEl = isec == null ? null : isec.get("isolationMode");
                if (iEl != null && !iEl.isJsonNull()) {
                    String rawMode = iEl.isJsonPrimitive() && iEl.getAsJsonPrimitive().isString()
                            ? iEl.getAsString() : null;
                    if (rawMode != null && io.github.codfish789.unilogin.core.isolation.IsolationPolicy.isValidMode(rawMode)) {
                        isolationMode = io.github.codfish789.unilogin.core.isolation.IsolationPolicy.normalizeMode(rawMode);
                    } else {
                        warnings.add("protocol.isolationMode invalid (expected 'void' or 'lockdown'); using 'void'");
                        isolationMode = "void";
                    }
                }
            }
            Protocol protocol = new Protocol(challengeTtlMs, noClientGraceTicks, authTimeoutSeconds, minSubmitIntervalMs,
                    maxInFlight, maxInbound, maxUsernameBytes, guiReopenCooldownMs, chatReminderIntervalSeconds,
                    chatReminderDisplay, isolationMode);
            JsonObject jProto = new JsonObject();
            jProto.addProperty("challengeTtlMs", challengeTtlMs);
            jProto.addProperty("noClientGraceTicks", noClientGraceTicks);
            jProto.addProperty("authTimeoutSeconds", authTimeoutSeconds);
            jProto.addProperty("minSubmitIntervalMs", minSubmitIntervalMs);
            jProto.addProperty("maxInFlightPerPlayer", maxInFlight);
            jProto.addProperty("maxInboundMessageBytes", maxInbound);
            jProto.addProperty("maxUsernameBytes", maxUsernameBytes);
            jProto.addProperty("guiReopenCooldownMs", guiReopenCooldownMs);
            jProto.addProperty("chatReminderIntervalSeconds", chatReminderIntervalSeconds);
            jProto.addProperty("chatReminderDisplay", chatReminderDisplay);
            jProto.addProperty("isolationMode", isolationMode);
            out.add("protocol", jProto);

            // ---------- threads
            int authPoolSize = intVal("threads", "authPoolSize", 0, 32, 0);
            if (authPoolSize == 0) {
                // allowed: auto
            }
            int authQueueCapacity = intVal("threads", "authQueueCapacity", 16, 4096, 256);
            int cryptoPoolSize = intVal("threads", "cryptoPoolSize", 0, 16, 0);
            int cryptoQueueCapacity = intVal("threads", "cryptoQueueCapacity", 8, 2048, 128);
            Threads threads = new Threads(authPoolSize, authQueueCapacity, cryptoPoolSize, cryptoQueueCapacity);
            JsonObject jThreads = new JsonObject();
            jThreads.addProperty("authPoolSize", authPoolSize);
            jThreads.addProperty("authQueueCapacity", authQueueCapacity);
            jThreads.addProperty("cryptoPoolSize", cryptoPoolSize);
            jThreads.addProperty("cryptoQueueCapacity", cryptoQueueCapacity);
            out.add("threads", jThreads);

            // ---------- logging
            boolean debug = boolVal("logging", "debug", false);
            Logging logging = new Logging(debug);
            JsonObject jLog = new JsonObject();
            jLog.addProperty("debug", debug);
            out.add("logging", jLog);

            // ---------- security
            int minLen = intVal("security.password", "minLength", 6, 64, 6);
            int maxLen = intVal("security.password", "maxLength", 6, 128, 64);
            if (minLen > maxLen) {
                warnings.add("security.password minLength > maxLength; using defaults 6/64");
                minLen = 6;
                maxLen = 64;
            }
            String regex = str("security.password", "whitelistRegex", PasswordPolicy.DEFAULT_REGEX,
                    PasswordPolicy::isValidWhitelistRegex);
            boolean forbidUsername = boolVal("security.password", "forbidUsername", true);
            JsonArray weakArr = stringArray("security.password", "weakPasswordBlacklist", 256,
                    s -> s.length() <= 128 && !s.isEmpty() ? s : null);
            List<String> weakList = new ArrayList<>();
            for (JsonElement e : weakArr) {
                weakList.add(e.getAsString());
            }
            // Default blacklist applies only when the key is absent (an explicit empty array disables it).
            if (weakList.isEmpty() && !ignored.contains("security.password.weakPasswordBlacklist")
                    && !section("security.password", false).has("weakPasswordBlacklist")) {
                weakList.addAll(PasswordPolicy.DEFAULT_WEAK_PASSWORDS);
            }
            // validate weak entries against the effective whitelist; keep invalid only as warnings
            PasswordPolicy.Rules tmpRules = new PasswordPolicy.Rules(minLen, maxLen, regex, forbidUsername, io.github.codfish789.unilogin.core.util.J8.list());
            List<String> weakClean = new ArrayList<>();
            for (String w : weakList) {
                if (PasswordPolicy.isValidWeakEntry(w, tmpRules)) {
                    weakClean.add(w);
                } else if (ignored.stream().noneMatch(x -> x.equals("security.password.weakPasswordBlacklist"))) {
                    warnings.add("weakPasswordBlacklist entry ignored (not in whitelist)");
                }
            }
            String alg = enumVal("security.hash", "algorithm", "bcrypt-sha256", "bcrypt-sha256");
            String prehash = enumVal("security.hash", "prehash", "sha256", "sha256");
            int bcryptCost = intVal("security.hash", "bcryptCost", 10, 14, 12);
            boolean autoUpgrade = boolVal("security.hash", "autoUpgrade", true);
            Security.Password pw = new Security.Password(minLen, maxLen, regex, forbidUsername, weakClean);
            Security.Hash hash = new Security.Hash(alg, prehash, bcryptCost, autoUpgrade);
            Security security = new Security(pw, hash);
            JsonObject jSec = new JsonObject();
            JsonObject jPw = new JsonObject();
            jPw.addProperty("minLength", minLen);
            jPw.addProperty("maxLength", maxLen);
            jPw.addProperty("whitelistRegex", regex);
            jPw.addProperty("forbidUsername", forbidUsername);
            JsonArray jWeak = new JsonArray();
            for (String w : weakClean) {
                jWeak.add(w);
            }
            jPw.add("weakPasswordBlacklist", jWeak);
            jSec.add("password", jPw);
            JsonObject jHash = new JsonObject();
            jHash.addProperty("algorithm", alg);
            jHash.addProperty("prehash", prehash);
            jHash.addProperty("bcryptCost", bcryptCost);
            jHash.addProperty("autoUpgrade", autoUpgrade);
            jSec.add("hash", jHash);
            out.add("security", jSec);

            // ---------- auth / lan
            boolean enableOnline = boolVal("auth", "enableInOnlineMode", false);
            int maxFailures = intVal("auth", "maxFailuresPerConnection", 1, 20, 3);
            Auth auth = new Auth(enableOnline, maxFailures);
            JsonObject jAuth = new JsonObject();
            jAuth.addProperty("enableInOnlineMode", enableOnline);
            jAuth.addProperty("maxFailuresPerConnection", maxFailures);
            out.add("auth", jAuth);
            boolean lanAuth = boolVal("lan", "authEnabled", false);
            boolean hostBypass = boolVal("lan", "hostBypass", true);
            Lan lan = new Lan(lanAuth, hostBypass);
            JsonObject jLan = new JsonObject();
            jLan.addProperty("authEnabled", lanAuth);
            jLan.addProperty("hostBypass", hostBypass);
            out.add("lan", jLan);

            // ---------- premium
            String policy = enumVal("premium", "policy", "PREMIUM_AUTO_PASS", "PREMIUM_AUTO_PASS", "PREMIUM_OPTIONAL", "REQUIRE_ALL");
            String conflictPolicy = enumVal("premium", "conflictPolicy", "DENY_CONFLICT", "DENY_CONFLICT", "REQUIRE_MIGRATION");
            boolean trustNonOffline = boolVal("premium", "trustNonOfflineUuidAsPremium", false);
            boolean requireSignedTextures = boolVal("premium", "requireSignedTextures", false);
            boolean trueuuidEnabled = boolVal("premium.trueuuid", "enabled", true);
            int pendingTtlMinutes = intVal("premium.migration", "pendingTtlMinutes", 1, 1440, 30);
            Premium premium = new Premium(policy, conflictPolicy, trustNonOffline, requireSignedTextures, trueuuidEnabled, pendingTtlMinutes);
            JsonObject jPrem = new JsonObject();
            jPrem.addProperty("policy", policy);
            jPrem.addProperty("conflictPolicy", conflictPolicy);
            jPrem.addProperty("trustNonOfflineUuidAsPremium", trustNonOffline);
            jPrem.addProperty("requireSignedTextures", requireSignedTextures);
            JsonObject jTu = new JsonObject();
            jTu.addProperty("enabled", trueuuidEnabled);
            jPrem.add("trueuuid", jTu);
            JsonObject jMig = new JsonObject();
            jMig.addProperty("pendingTtlMinutes", pendingTtlMinutes);
            jPrem.add("migration", jMig);
            out.add("premium", jPrem);

            // ---------- registration
            boolean allowReg = boolVal("registration", "allowRegistration", true);
            boolean autoLogin = boolVal("registration", "autoLoginOnRegister", true);
            int maxPerIp = intVal("registration", "maxAccountsPerIp", 0, 1000, 3);
            JsonArray jWhitelist = stringArray("registration", "ipWhitelist", 1024,
                    s -> Cidr.parse(s) != null ? s : null);
            List<String> ipWhitelist = new ArrayList<>();
            for (JsonElement e : jWhitelist) {
                ipWhitelist.add(e.getAsString());
            }
            Registration registration = new Registration(allowReg, autoLogin, maxPerIp, ipWhitelist);
            JsonObject jReg = new JsonObject();
            jReg.addProperty("allowRegistration", allowReg);
            jReg.addProperty("autoLoginOnRegister", autoLogin);
            jReg.addProperty("maxAccountsPerIp", maxPerIp);
            jReg.add("ipWhitelist", jWhitelist);
            out.add("registration", jReg);

            // ---------- bans / session / proxy / protection / ui
            Bans.Account accBan = new Bans.Account(boolVal("bans.account", "enabled", true),
                    intVal("bans.account", "threshold", 1, 100, 5),
                    intVal("bans.account", "windowSeconds", 60, 86400, 600),
                    intVal("bans.account", "banSeconds", 1, 604800, 900));
            Bans.Ip ipBan = new Bans.Ip(boolVal("bans.ip", "enabled", false),
                    intVal("bans.ip", "threshold", 1, 1000, 10),
                    intVal("bans.ip", "windowSeconds", 60, 86400, 600),
                    intVal("bans.ip", "banSeconds", 1, 604800, 900));
            Bans bans = new Bans(accBan, ipBan);
            JsonObject jBans = new JsonObject();
            JsonObject jAcc = new JsonObject();
            jAcc.addProperty("enabled", accBan.enabled);
            jAcc.addProperty("threshold", accBan.threshold);
            jAcc.addProperty("windowSeconds", accBan.windowSeconds);
            jAcc.addProperty("banSeconds", accBan.banSeconds);
            jBans.add("account", jAcc);
            JsonObject jIp = new JsonObject();
            jIp.addProperty("enabled", ipBan.enabled);
            jIp.addProperty("threshold", ipBan.threshold);
            jIp.addProperty("windowSeconds", ipBan.windowSeconds);
            jIp.addProperty("banSeconds", ipBan.banSeconds);
            jBans.add("ip", jIp);
            out.add("bans", jBans);

            boolean ipSessionEnabled = boolVal("session.ipSession", "enabled", false);
            int ipSessionTtl = intVal("session.ipSession", "ttlSeconds", 60, 86400, 1800);
            Session session = new Session(new Session.IpSession(ipSessionEnabled, ipSessionTtl));
            JsonObject jSess = new JsonObject();
            JsonObject jIps = new JsonObject();
            jIps.addProperty("enabled", ipSessionEnabled);
            jIps.addProperty("ttlSeconds", ipSessionTtl);
            jSess.add("ipSession", jIps);
            out.add("session", jSess);

            String proxyMode = enumVal("proxy", "mode", "NONE", "NONE", "BUNGEE", "VELOCITY");
            JsonArray jTrusted = stringArray("proxy", "trustedProxies", 1024, s -> Cidr.parse(s) != null ? s : null);
            List<String> trusted = new ArrayList<>();
            for (JsonElement e : jTrusted) {
                trusted.add(e.getAsString());
            }
            String velocitySecret = str("proxy", "velocitySecret", "", s -> s.length() <= 256);
            boolean allowIpSession = boolVal("proxy", "allowIpSession", false);
            boolean allowIpBan = boolVal("proxy", "allowIpBan", false);
            boolean allowIpReg = boolVal("proxy", "allowIpRegistrationLimit", false);
            Proxy proxy = new Proxy(proxyMode, trusted, velocitySecret, allowIpSession, allowIpBan, allowIpReg);
            JsonObject jProxy = new JsonObject();
            jProxy.addProperty("mode", proxyMode);
            jProxy.add("trustedProxies", jTrusted);
            jProxy.addProperty("velocitySecret", velocitySecret);
            jProxy.addProperty("allowIpSession", allowIpSession);
            jProxy.addProperty("allowIpBan", allowIpBan);
            jProxy.addProperty("allowIpRegistrationLimit", allowIpReg);
            out.add("proxy", jProxy);

            boolean damageImmunity = boolVal("protection", "damageImmunity", true);
            boolean hungerLock = boolVal("protection", "hungerLock", true);
            boolean oxygenLock = boolVal("protection", "oxygenLock", true);
            boolean mobTargetImmunity = boolVal("protection", "mobTargetImmunity", true);
            boolean blindness = boolVal("protection.blindness", "enabled", false);
            boolean invBackup = boolVal("protection.inventoryBackup", "enabled", false);
            boolean safeSpawn = boolVal("protection.safeSpawn", "enabled", false);
            Protection protection = new Protection(damageImmunity, hungerLock, oxygenLock, mobTargetImmunity,
                    blindness, invBackup, safeSpawn);
            JsonObject jProt = new JsonObject();
            jProt.addProperty("damageImmunity", damageImmunity);
            jProt.addProperty("hungerLock", hungerLock);
            jProt.addProperty("oxygenLock", oxygenLock);
            jProt.addProperty("mobTargetImmunity", mobTargetImmunity);
            JsonObject jBlind = new JsonObject();
            jBlind.addProperty("enabled", blindness);
            jProt.add("blindness", jBlind);
            JsonObject jInv = new JsonObject();
            jInv.addProperty("enabled", invBackup);
            jProt.add("inventoryBackup", jInv);
            JsonObject jSpawn = new JsonObject();
            jSpawn.addProperty("enabled", safeSpawn);
            jProt.add("safeSpawn", jSpawn);
            out.add("protection", jProt);

            String defaultUi = enumVal("ui", "defaultUiMode", "GUI", "GUI", "CHAT");
            // LOGIN_MODE §1: ui.loginMode (AUTO/GUI/CHAT, trimmed + upper-cased, invalid -> AUTO + bad key + WARN)
            JsonObject uiSrc = section("ui", false);
            JsonObject chatSrc = section("ui.chatLogin", false);
            String loginMode = "AUTO";
            String rawLoginMode = rawString(uiSrc, "ui", "loginMode", null);
            if (rawLoginMode == null && ignored.contains("ui.loginMode")) {
                warnings.add("ui.loginMode: invalid value, using AUTO");
            }
            if (rawLoginMode != null) {
                String normMode = rawLoginMode.trim().toUpperCase(java.util.Locale.ROOT);
                if ("AUTO".equals(normMode) || "GUI".equals(normMode) || "CHAT".equals(normMode)) {
                    loginMode = normMode;
                } else {
                    ignored.add("ui.loginMode");
                    warnings.add("ui.loginMode: invalid value, using AUTO");
                }
            }
            boolean showTitle = boolDefault(chatSrc, "ui.chatLogin", "showTitle", true);
            boolean showChat = boolDefault(chatSrc, "ui.chatLogin", "showChat", true);
            String titleText = textDefault(chatSrc, "ui.chatLogin", "titleText", 128);
            String chatText = textDefault(chatSrc, "ui.chatLogin", "chatText", 256);
            ChatLogin chatLogin = new ChatLogin(showTitle, showChat, titleText, chatText);
            Ui ui = new Ui(defaultUi, loginMode, chatLogin);
            JsonObject jUi = new JsonObject();
            jUi.addProperty("defaultUiMode", defaultUi);
            jUi.addProperty("loginMode", loginMode);
            JsonObject jChatLogin = new JsonObject();
            jChatLogin.addProperty("showTitle", showTitle);
            jChatLogin.addProperty("showChat", showChat);
            jChatLogin.addProperty("titleText", titleText);
            jChatLogin.addProperty("chatText", chatText);
            jUi.add("chatLogin", jChatLogin);
            out.add("ui", jUi);

            // ---------- commands (aliases resolved)
            Map<String, String> aliasDefaults = new LinkedHashMap<>();
            aliasDefaults.put("login", "l");
            aliasDefaults.put("register", "reg");
            aliasDefaults.put("changepassword", "cp");
            aliasDefaults.put("logout", "");
            aliasDefaults.put("unregister", "");
            aliasDefaults.put("unilogin", "ul");
            Map<String, String> aliasesRaw = new LinkedHashMap<>();
            JsonObject jAliases = new JsonObject();
            for (Map.Entry<String, String> e : aliasDefaults.entrySet()) {
                String a = str("commands.aliases", e.getKey(), e.getValue(),
                        s -> s.isEmpty() || s.matches("[a-z0-9_]{1,16}"));
                aliasesRaw.put(e.getKey(), a);
                jAliases.addProperty(e.getKey(), a);
            }
            Map<String, String> resolved = resolveAliases(aliasesRaw, warnings);
            JsonObject jAliasesResolved = new JsonObject();
            for (Map.Entry<String, String> e : aliasDefaults.entrySet()) {
                jAliasesResolved.addProperty(e.getKey(), resolved.get(e.getKey()));
            }
            boolean unregEnabled = boolVal("commands.unregister", "enabled", false);
            boolean cpEnabled = boolVal("commands.changepassword", "enabled", true);
            boolean logoutEnabled = boolVal("commands.logout", "enabled", true);
            int adminOp = intVal("commands", "adminOpLevel", 0, 4, 4);
            JsonArray jPre = stringArray("commands", "preAuthWhitelist", 128,
                    s -> s.matches("[a-z0-9_.:-]{1,32}") ? s : null);
            List<String> pre = new ArrayList<>();
            for (JsonElement e : jPre) {
                pre.add(e.getAsString());
            }
            int confirmTimeout = intVal("commands", "confirmTimeoutSeconds", 10, 600, 60);
            int purgeMin = intVal("commands.purge", "minDays", 1, 36500, 1);
            Commands commands = new Commands(resolved, unregEnabled, cpEnabled, logoutEnabled, adminOp, pre, confirmTimeout, purgeMin);
            JsonObject jCmd = new JsonObject();
            jCmd.add("aliases", jAliasesResolved);
            JsonObject jUnreg = new JsonObject();
            jUnreg.addProperty("enabled", unregEnabled);
            jCmd.add("unregister", jUnreg);
            JsonObject jCp = new JsonObject();
            jCp.addProperty("enabled", cpEnabled);
            jCmd.add("changepassword", jCp);
            JsonObject jLogout = new JsonObject();
            jLogout.addProperty("enabled", logoutEnabled);
            jCmd.add("logout", jLogout);
            jCmd.addProperty("adminOpLevel", adminOp);
            jCmd.add("preAuthWhitelist", jPre);
            jCmd.addProperty("confirmTimeoutSeconds", confirmTimeout);
            JsonObject jPurge = new JsonObject();
            jPurge.addProperty("minDays", purgeMin);
            jCmd.add("purge", jPurge);
            out.add("commands", jCmd);

            // ---------- audit
            boolean auditEnabled = boolVal("audit", "enabled", true);
            String auditPath = str("audit", "path", "logs/unilogin-audit.log",
                    s -> !s.isEmpty() && s.length() <= 256 && !s.contains("..") && !s.contains("\u0000"));
            String rotation = enumVal("audit", "rotation", "DAILY", "DAILY", "SIZE", "NONE");
            int maxMb = intVal("audit", "maxFileSizeMb", 1, 1024, 20);
            int maxBackup = intVal("audit", "maxBackupFiles", 0, 1000, 30);
            Audit audit = new Audit(auditEnabled, auditPath, rotation, maxMb, maxBackup);
            JsonObject jAudit = new JsonObject();
            jAudit.addProperty("enabled", auditEnabled);
            jAudit.addProperty("path", auditPath);
            jAudit.addProperty("rotation", rotation);
            jAudit.addProperty("maxFileSizeMb", maxMb);
            jAudit.addProperty("maxBackupFiles", maxBackup);
            out.add("audit", jAudit);

            // ---------- storage (all restart-required; on reload keep old values)
            if (reload && old != null && old.has("storage")) {
                JsonObject jStorage = io.github.codfish789.unilogin.core.util.J8.deepCopy(old.getAsJsonObject("storage"));
                // Compute what the new file would have been to report restartRequired key names.
                out.add("storage", jStorage);
                JsonObject fresh = new JsonObject();
                // Build a fresh storage snapshot from the new file without mutating state.
                Builder freshB = new Builder(root, null, false, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
                freshB.warnings.addAll(warnings);
                UniLoginConfig freshCfg = freshB.build();
                diffStorage(freshCfg.json().getAsJsonObject("storage"));
                // restore output: build() above overwrote `out`; keep our old storage snapshot.
                out.add("storage", jStorage);
                // Parse storage from old snapshot to construct typed object.
                Storage oldStorage = parseStorage(jStorage);
                return new UniLoginConfig(1, language, protocol, threads, logging, security, auth, lan, premium,
                        registration, bans, session, proxy, protection, ui, commands, audit, oldStorage, out);
            }
            Storage storage = buildStorage();
            JsonObject jStorage = new JsonObject();
            jStorage.addProperty("type", storage.type);
            jStorage.addProperty("tablePrefix", storage.tablePrefix);
            JsonObject jSqlite = new JsonObject();
            jSqlite.addProperty("file", storage.sqliteFile);
            jSqlite.addProperty("busyTimeoutMs", storage.sqliteBusyTimeoutMs);
            jSqlite.addProperty("synchronous", storage.sqliteSynchronous);
            jSqlite.addProperty("walAutocheckpointPages", storage.sqliteWalAutocheckpointPages);
            jStorage.add("sqlite", jSqlite);
            JsonObject jH2 = new JsonObject();
            jH2.addProperty("file", storage.h2File);
            jStorage.add("h2", jH2);
            JsonObject jJdbc = new JsonObject();
            jJdbc.addProperty("url", storage.jdbcUrl);
            jJdbc.addProperty("username", storage.jdbcUsername);
            jJdbc.addProperty("password", storage.jdbcPassword);
            jStorage.add("jdbc", jJdbc);
            JsonObject jPool = new JsonObject();
            jPool.addProperty("maximumPoolSize", storage.poolMaximumPoolSize);
            jPool.addProperty("minimumIdle", storage.poolMinimumIdle);
            jPool.addProperty("connectionTimeoutMs", storage.poolConnectionTimeoutMs);
            jPool.addProperty("idleTimeoutMs", storage.poolIdleTimeoutMs);
            jPool.addProperty("maxLifetimeMs", storage.poolMaxLifetimeMs);
            jPool.addProperty("keepaliveMs", storage.poolKeepaliveMs);
            jStorage.add("pool", jPool);
            JsonObject jWq = new JsonObject();
            jWq.addProperty("capacity", storage.writeQueueCapacity);
            jWq.addProperty("offerTimeoutMs", storage.writeQueueOfferTimeoutMs);
            jStorage.add("writeQueue", jWq);
            jStorage.addProperty("shutdownDrainTimeoutMs", storage.shutdownDrainTimeoutMs);
            jStorage.addProperty("maintenanceIntervalHours", storage.maintenanceIntervalHours);
            JsonObject jReconnect = new JsonObject();
            jReconnect.addProperty("initialDelayMs", storage.reconnectInitialDelayMs);
            jReconnect.addProperty("maxDelayMs", storage.reconnectMaxDelayMs);
            jStorage.add("reconnect", jReconnect);
            out.add("storage", jStorage);

            // Assemble in canonical order with configVersion first.
            JsonObject ordered = new JsonObject();
            ordered.addProperty("configVersion", 1);
            for (String k : ROOT_KEYS) {
                if (!k.equals("configVersion") && out.has(k)) {
                    ordered.add(k, out.get(k));
                }
            }
            return new UniLoginConfig(1, language, protocol, threads, logging, security, auth, lan, premium,
                    registration, bans, session, proxy, protection, ui, commands, audit, storage, ordered);
        }

        private Storage buildStorage() {
            JsonObject sec = section("storage", false);
            String type = "SQLITE";
            {
                JsonElement e = sec.get("type");
                if (e != null) {
                    if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                            && java.util.Arrays.asList("SQLITE", "MYSQL", "MARIADB", "POSTGRESQL", "H2").contains(e.getAsString())) {
                        type = e.getAsString();
                    } else {
                        ignored.add("storage.type");
                        if (reload && old != null) {
                            type = old.getAsJsonObject("storage").get("type").getAsString();
                        }
                    }
                }
            }
            String prefix = "unilogin_";
            {
                JsonElement e = sec.get("tablePrefix");
                if (e != null) {
                    if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                            && e.getAsString().matches("^[a-z][a-z0-9_]{0,15}$")) {
                        prefix = e.getAsString();
                    } else {
                        ignored.add("storage.tablePrefix");
                        if (reload && old != null) {
                            prefix = old.getAsJsonObject("storage").get("tablePrefix").getAsString();
                        }
                    }
                }
            }
            JsonObject sq = sec.has("sqlite") && sec.get("sqlite").isJsonObject() ? sec.getAsJsonObject("sqlite") : new JsonObject();
            String sqliteFile = safeStr(sq, "storage.sqlite.file", "config/unilogin/unilogin.db",
                    s -> !s.isEmpty() && s.length() <= 512 && s.indexOf('\u0000') < 0);
            int busy = safeInt(sq, "storage.sqlite.busyTimeoutMs", 1000, 30000, 5000);
            String sync = safeEnum(sq, "storage.sqlite.synchronous", "NORMAL", "NORMAL", "FULL");
            int walPages = safeInt(sq, "storage.sqlite.walAutocheckpointPages", 100, 100000, 1000);
            JsonObject h2 = sec.has("h2") && sec.get("h2").isJsonObject() ? sec.getAsJsonObject("h2") : new JsonObject();
            String h2File = safeStr(h2, "storage.h2.file", "config/unilogin/unilogin-h2",
                    s -> !s.isEmpty() && s.length() <= 512 && s.indexOf('\u0000') < 0);
            JsonObject jdbc = sec.has("jdbc") && sec.get("jdbc").isJsonObject() ? sec.getAsJsonObject("jdbc") : new JsonObject();
            String url = safeStr(jdbc, "storage.jdbc.url", "", s -> s.length() <= 1024);
            String user = safeStr(jdbc, "storage.jdbc.username", "", s -> s.length() <= 256);
            String pass = safeStr(jdbc, "storage.jdbc.password", "", s -> s.length() <= 512);
            JsonObject pool = sec.has("pool") && sec.get("pool").isJsonObject() ? sec.getAsJsonObject("pool") : new JsonObject();
            int maxPool = safeInt(pool, "storage.pool.maximumPoolSize", 2, 32, 8);
            int minIdle = safeInt(pool, "storage.pool.minimumIdle", 0, maxPool, Math.min(2, maxPool));
            int connTimeout = safeInt(pool, "storage.pool.connectionTimeoutMs", 1000, 60000, 5000);
            int idle = safeInt(pool, "storage.pool.idleTimeoutMs", 0, 3600000, 600000);
            if (idle != 0 && idle < 10000) {
                ignored.add("storage.pool.idleTimeoutMs");
                idle = 600000;
            }
            int maxLife = safeInt(pool, "storage.pool.maxLifetimeMs", 30000, 86400000, 1800000);
            if (maxLife < idle) {
                ignored.add("storage.pool.maxLifetimeMs");
                maxLife = 1800000;
            }
            int keepalive = safeInt(pool, "storage.pool.keepaliveMs", 0, 3600000, 300000);
            if (keepalive != 0 && keepalive < 30000) {
                ignored.add("storage.pool.keepaliveMs");
                keepalive = 300000;
            }
            JsonObject wq = sec.has("writeQueue") && sec.get("writeQueue").isJsonObject() ? sec.getAsJsonObject("writeQueue") : new JsonObject();
            int wqCap = safeInt(wq, "storage.writeQueue.capacity", 64, 65536, 1024);
            int wqOffer = safeInt(wq, "storage.writeQueue.offerTimeoutMs", 100, 30000, 2000);
            int drain = safeInt(sec, "storage.shutdownDrainTimeoutMs", 1000, 60000, 10000);
            int maint = safeInt(sec, "storage.maintenanceIntervalHours", 1, 168, 24);
            JsonObject rc = sec.has("reconnect") && sec.get("reconnect").isJsonObject() ? sec.getAsJsonObject("reconnect") : new JsonObject();
            int rcInit = safeInt(rc, "storage.reconnect.initialDelayMs", 100, 60000, 1000);
            int rcMax = safeInt(rc, "storage.reconnect.maxDelayMs", rcInit, 3600000, 60000);
            return new Storage(type, prefix, sqliteFile, busy, sync, walPages, h2File, url, user, pass, maxPool, minIdle,
                    connTimeout, idle, maxLife, keepalive, wqCap, wqOffer, drain, maint, rcInit, rcMax);
        }

        private String safeStr(JsonObject sec, String full, String def, java.util.function.Predicate<String> valid) {
            String key = full.substring(full.lastIndexOf('.') + 1);
            if (!sec.has(key)) {
                return def;
            }
            JsonElement e = sec.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString() || !valid.test(e.getAsString())) {
                ignored.add(full);
                if (reload && old != null) {
                    JsonElement ov = lookup(old, full);
                    if (ov != null && ov.isJsonPrimitive() && ov.getAsJsonPrimitive().isString()) {
                        return ov.getAsString();
                    }
                }
                return def;
            }
            return e.getAsString();
        }

        private int safeInt(JsonObject sec, String full, int min, int max, int def) {
            String key = full.substring(full.lastIndexOf('.') + 1);
            if (!sec.has(key)) {
                return def;
            }
            JsonElement e = sec.get(key);
            Long v = null;
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) {
                String raw = e.getAsString();
                try {
                    if (raw.indexOf('.') < 0 && raw.indexOf('e') < 0 && raw.indexOf('E') < 0) {
                        long parsed = Long.parseLong(raw);
                        if (parsed >= min && parsed <= max) {
                            v = parsed;
                        }
                    }
                } catch (NumberFormatException ignoredEx) {
                    // fall through
                }
            }
            if (v == null) {
                ignored.add(full);
                if (reload && old != null) {
                    JsonElement ov = lookup(old, full);
                    if (ov != null && ov.isJsonPrimitive()) {
                        try {
                            return Integer.parseInt(ov.getAsString());
                        } catch (NumberFormatException ignoredEx) {
                            return def;
                        }
                    }
                }
                return def;
            }
            return (int) (long) v;
        }

        private String safeEnum(JsonObject sec, String full, String def, String... allowed) {
            String key = full.substring(full.lastIndexOf('.') + 1);
            if (!sec.has(key)) {
                return def;
            }
            JsonElement e = sec.get(key);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()
                    || !java.util.Arrays.asList(allowed).contains(e.getAsString())) {
                ignored.add(full);
                if (reload && old != null) {
                    JsonElement ov = lookup(old, full);
                    if (ov != null && ov.isJsonPrimitive()) {
                        return ov.getAsString();
                    }
                }
                return def;
            }
            return e.getAsString();
        }

        private Storage parseStorage(JsonObject s) {
            JsonObject sq = s.getAsJsonObject("sqlite");
            JsonObject h2 = s.getAsJsonObject("h2");
            JsonObject jdbc = s.getAsJsonObject("jdbc");
            JsonObject pool = s.getAsJsonObject("pool");
            JsonObject wq = s.getAsJsonObject("writeQueue");
            JsonObject rc = s.getAsJsonObject("reconnect");
            return new Storage(s.get("type").getAsString(), s.get("tablePrefix").getAsString(),
                    sq.get("file").getAsString(), sq.get("busyTimeoutMs").getAsInt(), sq.get("synchronous").getAsString(),
                    sq.get("walAutocheckpointPages").getAsInt(), h2.get("file").getAsString(), jdbc.get("url").getAsString(),
                    jdbc.get("username").getAsString(), jdbc.get("password").getAsString(),
                    pool.get("maximumPoolSize").getAsInt(), pool.get("minimumIdle").getAsInt(),
                    pool.get("connectionTimeoutMs").getAsInt(), pool.get("idleTimeoutMs").getAsInt(),
                    pool.get("maxLifetimeMs").getAsInt(), pool.get("keepaliveMs").getAsInt(),
                    wq.get("capacity").getAsInt(), wq.get("offerTimeoutMs").getAsInt(),
                    s.get("shutdownDrainTimeoutMs").getAsInt(), s.get("maintenanceIntervalHours").getAsInt(),
                    rc.get("initialDelayMs").getAsInt(), rc.get("maxDelayMs").getAsInt());
        }

        private static boolean noControl(String s) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c < 0x20 || c == 0x7F) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Resolves alias conflicts deterministically per RUNTIME 2.11: invalid/duplicate/reserved aliases are disabled. */
    static Map<String, String> resolveAliases(Map<String, String> raw, List<String> warnings) {
        Set<String> roots = new LinkedHashSet<>(java.util.Arrays.asList("login", "register", "logout", "changepassword",
                "unregister", "unilogin", "gui"));
        Map<String, List<String>> usage = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            String a = e.getValue();
            if (a == null || a.isEmpty()) {
                continue;
            }
            usage.computeIfAbsent(a, k -> new ArrayList<>()).add(e.getKey());
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            String cmd = e.getKey();
            String a = e.getValue() == null ? "" : e.getValue();
            if (a.isEmpty()) {
                out.put(cmd, "");
                continue;
            }
            if (!a.matches("[a-z0-9_]{1,16}") || roots.contains(a)
                    || (a.equals("gui") && (cmd.equals("login") || cmd.equals("unilogin")))
                    || usage.getOrDefault(a, io.github.codfish789.unilogin.core.util.J8.list()).size() > 1) {
                warnings.add("command alias disabled for /" + cmd);
                out.put(cmd, "");
                continue;
            }
            out.put(cmd, a);
        }
        return out;
    }
}
