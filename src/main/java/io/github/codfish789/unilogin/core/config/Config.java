package io.github.codfish789.unilogin.core.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Immutable snapshot of {@code config/unilogin/config.json} (RUNTIME.md §1.4/§2).
 * All defaults are the safe contract defaults for the 1.20.1 branches.
 */
public final class Config {
    public final int configVersion;
    public final Language language;
    public final ProtocolCfg protocol;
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

    public Config(Language language, ProtocolCfg protocol, Threads threads, Logging logging, Security security,
                  Auth auth, Lan lan, Premium premium, Registration registration, Bans bans, Session session,
                  Proxy proxy, Protection protection, Ui ui, Commands commands, Audit audit, Storage storage) {
        this.configVersion = 1;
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
    }

    /** Returns a copy of this configuration with a different storage section. */
    public Config withStorage(Storage newStorage) {
        return new Config(language, protocol, threads, logging, security, auth, lan, premium, registration, bans,
                session, proxy, protection, ui, commands, audit, newStorage);
    }

    public static final class Language {
        public final String defaultLocale;
        public final boolean useClientLocale;
        public final String customLangDirectory;
        public final String serverAnnouncement;

        public Language(String defaultLocale, boolean useClientLocale, String customLangDirectory,
                        String serverAnnouncement) {
            this.defaultLocale = defaultLocale;
            this.useClientLocale = useClientLocale;
            this.customLangDirectory = customLangDirectory;
            this.serverAnnouncement = serverAnnouncement;
        }
    }

    public static final class ProtocolCfg {
        public final int challengeTtlMs;
        public final int noClientGraceTicks;
        public final int authTimeoutSeconds;
        public final int minSubmitIntervalMs;
        public final int maxInFlightPerPlayer;
        public final int maxInboundMessageBytes;
        public final int maxUsernameBytes;
        public final int guiReopenCooldownMs;
        public final int chatReminderIntervalSeconds;
        /** UX_STANDARD §1: persistent title (default) or chat-line periodic reminders: "title" | "chat". */
        public final String chatReminderDisplay;
        /**
         * Unauthenticated isolation: "lockdown" (default on 1.14.4) | "void".
         *
         * <p>1.14.4 has no data-pack dimensions, so the data-driven {@code unilogin:void}
         * dimension cannot be shipped on this branch: configuring "void" is accepted but the
         * runtime logs WARN and falls back to lockdown. See docs/VERIFICATION.md.</p>
         */
        public final String isolationMode;

        public ProtocolCfg(int challengeTtlMs, int noClientGraceTicks, int authTimeoutSeconds,
                           int minSubmitIntervalMs, int maxInFlightPerPlayer, int maxInboundMessageBytes,
                           int maxUsernameBytes, int guiReopenCooldownMs, int chatReminderIntervalSeconds,
                           String chatReminderDisplay, String isolationMode) {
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

        /** Effective reminder display after normalisation (anything else -> "title"). */
        public boolean reminderUsesTitle() {
            return chatReminderDisplay == null || !"chat".equalsIgnoreCase(chatReminderDisplay.trim());
        }

        /** Effective isolation mode ("void" only when explicitly configured, else "lockdown"). */
        public boolean isolationVoid() {
            return isolationMode != null && "void".equalsIgnoreCase(isolationMode.trim());
        }
    }

    public static final class Threads {
        public final int authPoolSize;
        public final int authQueueCapacity;
        public final int cryptoPoolSize;
        public final int cryptoQueueCapacity;

        public Threads(int authPoolSize, int authQueueCapacity, int cryptoPoolSize, int cryptoQueueCapacity) {
            this.authPoolSize = authPoolSize;
            this.authQueueCapacity = authQueueCapacity;
            this.cryptoPoolSize = cryptoPoolSize;
            this.cryptoQueueCapacity = cryptoQueueCapacity;
        }
    }

    public static final class Logging {
        public final boolean debug;

        public Logging(boolean debug) {
            this.debug = debug;
        }
    }

    public static final class Security {
        public final Password password;
        public final Hash hash;

        public Security(Password password, Hash hash) {
            this.password = password;
            this.hash = hash;
        }
    }

    public static final class Password {
        public final int minLength;
        public final int maxLength;
        public final String whitelistRegex;
        public final boolean forbidUsername;
        public final List<String> weakPasswordBlacklist;

        public Password(int minLength, int maxLength, String whitelistRegex, boolean forbidUsername,
                        List<String> weakPasswordBlacklist) {
            this.minLength = minLength;
            this.maxLength = maxLength;
            this.whitelistRegex = whitelistRegex;
            this.forbidUsername = forbidUsername;
            this.weakPasswordBlacklist = Collections.unmodifiableList(new ArrayList<>(weakPasswordBlacklist));
        }
    }

    public static final class Hash {
        public final String algorithm;
        public final String prehash;
        public final int bcryptCost;
        public final boolean autoUpgrade;

        public Hash(String algorithm, String prehash, int bcryptCost, boolean autoUpgrade) {
            this.algorithm = algorithm;
            this.prehash = prehash;
            this.bcryptCost = bcryptCost;
            this.autoUpgrade = autoUpgrade;
        }
    }

    public static final class Auth {
        public final boolean enableInOnlineMode;
        public final int maxFailuresPerConnection;

        public Auth(boolean enableInOnlineMode, int maxFailuresPerConnection) {
            this.enableInOnlineMode = enableInOnlineMode;
            this.maxFailuresPerConnection = maxFailuresPerConnection;
        }
    }

    public static final class Lan {
        public final boolean authEnabled;
        public final boolean hostBypass;

        public Lan(boolean authEnabled, boolean hostBypass) {
            this.authEnabled = authEnabled;
            this.hostBypass = hostBypass;
        }
    }

    public static final class Premium {
        public final String policy;
        public final String conflictPolicy;
        public final boolean trustNonOfflineUuidAsPremium;
        public final boolean requireSignedTextures;
        public final TrueUuid trueuuid;
        public final Migration migration;

        public Premium(String policy, String conflictPolicy, boolean trustNonOfflineUuidAsPremium,
                       boolean requireSignedTextures, TrueUuid trueuuid, Migration migration) {
            this.policy = policy;
            this.conflictPolicy = conflictPolicy;
            this.trustNonOfflineUuidAsPremium = trustNonOfflineUuidAsPremium;
            this.requireSignedTextures = requireSignedTextures;
            this.trueuuid = trueuuid;
            this.migration = migration;
        }
    }

    public static final class TrueUuid {
        public final boolean enabled;

        public TrueUuid(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static final class Migration {
        public final int pendingTtlMinutes;

        public Migration(int pendingTtlMinutes) {
            this.pendingTtlMinutes = pendingTtlMinutes;
        }
    }

    public static final class Registration {
        public final boolean allowRegistration;
        public final boolean autoLoginOnRegister;
        public final int maxAccountsPerIp;
        public final List<String> ipWhitelist;

        public Registration(boolean allowRegistration, boolean autoLoginOnRegister, int maxAccountsPerIp,
                            List<String> ipWhitelist) {
            this.allowRegistration = allowRegistration;
            this.autoLoginOnRegister = autoLoginOnRegister;
            this.maxAccountsPerIp = maxAccountsPerIp;
            this.ipWhitelist = Collections.unmodifiableList(new ArrayList<>(ipWhitelist));
        }
    }

    public static final class Bans {
        public final Ban account;
        public final Ban ip;

        public Bans(Ban account, Ban ip) {
            this.account = account;
            this.ip = ip;
        }
    }

    public static final class Ban {
        public final boolean enabled;
        public final int threshold;
        public final int windowSeconds;
        public final int banSeconds;

        public Ban(boolean enabled, int threshold, int windowSeconds, int banSeconds) {
            this.enabled = enabled;
            this.threshold = threshold;
            this.windowSeconds = windowSeconds;
            this.banSeconds = banSeconds;
        }
    }

    public static final class Session {
        public final IpSession ipSession;

        public Session(IpSession ipSession) {
            this.ipSession = ipSession;
        }
    }

    public static final class IpSession {
        public final boolean enabled;
        public final int ttlSeconds;

        public IpSession(boolean enabled, int ttlSeconds) {
            this.enabled = enabled;
            this.ttlSeconds = ttlSeconds;
        }
    }

    public static final class Proxy {
        public final String mode;
        public final List<String> trustedProxies;
        public final String velocitySecret;
        public final boolean allowIpSession;
        public final boolean allowIpBan;
        public final boolean allowIpRegistrationLimit;

        public Proxy(String mode, List<String> trustedProxies, String velocitySecret, boolean allowIpSession,
                     boolean allowIpBan, boolean allowIpRegistrationLimit) {
            this.mode = mode;
            this.trustedProxies = Collections.unmodifiableList(new ArrayList<>(trustedProxies));
            this.velocitySecret = velocitySecret;
            this.allowIpSession = allowIpSession;
            this.allowIpBan = allowIpBan;
            this.allowIpRegistrationLimit = allowIpRegistrationLimit;
        }
    }

    public static final class Protection {
        public final boolean damageImmunity;
        public final boolean hungerLock;
        public final boolean oxygenLock;
        public final boolean mobTargetImmunity;
        public final Blindness blindness;
        public final InventoryBackup inventoryBackup;
        public final SafeSpawn safeSpawn;

        public Protection(boolean damageImmunity, boolean hungerLock, boolean oxygenLock, boolean mobTargetImmunity,
                          Blindness blindness, InventoryBackup inventoryBackup, SafeSpawn safeSpawn) {
            this.damageImmunity = damageImmunity;
            this.hungerLock = hungerLock;
            this.oxygenLock = oxygenLock;
            this.mobTargetImmunity = mobTargetImmunity;
            this.blindness = blindness;
            this.inventoryBackup = inventoryBackup;
            this.safeSpawn = safeSpawn;
        }
    }

    public static final class Blindness {
        public final boolean enabled;

        public Blindness(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static final class InventoryBackup {
        public final boolean enabled;

        public InventoryBackup(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static final class SafeSpawn {
        public final boolean enabled;

        public SafeSpawn(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static final class Ui {
        public final String defaultUiMode;
        /** LOGIN_MODE: AUTO (default, GUI preferred, respect client pref), GUI or CHAT (server-forced). */
        public final String loginMode;
        /** LOGIN_MODE: forced-CHAT title/chat channel switches + custom texts. */
        public final ChatLogin chatLogin;

        public Ui(String defaultUiMode, String loginMode, ChatLogin chatLogin) {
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

        public ChatLogin(boolean showTitle, boolean showChat, String titleText, String chatText) {
            this.showTitle = showTitle;
            this.showChat = showChat;
            this.titleText = titleText;
            this.chatText = chatText;
        }
    }

    public static final class Commands {
        public final Aliases aliases;
        public final Toggle unregister;
        public final Toggle changepassword;
        public final Toggle logout;
        public final int adminOpLevel;
        public final List<String> preAuthWhitelist;
        public final int confirmTimeoutSeconds;
        public final Purge purge;

        public Commands(Aliases aliases, Toggle unregister, Toggle changepassword, Toggle logout, int adminOpLevel,
                        List<String> preAuthWhitelist, int confirmTimeoutSeconds, Purge purge) {
            this.aliases = aliases;
            this.unregister = unregister;
            this.changepassword = changepassword;
            this.logout = logout;
            this.adminOpLevel = adminOpLevel;
            this.preAuthWhitelist = Collections.unmodifiableList(new ArrayList<>(preAuthWhitelist));
            this.confirmTimeoutSeconds = confirmTimeoutSeconds;
            this.purge = purge;
        }
    }

    public static final class Toggle {
        public final boolean enabled;

        public Toggle(boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static final class Aliases {
        public final String login;
        public final String register;
        public final String changepassword;
        public final String logout;
        public final String unregister;
        public final String unilogin;

        public Aliases(String login, String register, String changepassword, String logout, String unregister,
                       String unilogin) {
            this.login = login;
            this.register = register;
            this.changepassword = changepassword;
            this.logout = logout;
            this.unregister = unregister;
            this.unilogin = unilogin;
        }
    }

    public static final class Purge {
        public final int minDays;

        public Purge(int minDays) {
            this.minDays = minDays;
        }
    }

    public static final class Audit {
        public final boolean enabled;
        public final String path;
        public final String rotation;
        public final int maxFileSizeMb;
        public final int maxBackupFiles;

        public Audit(boolean enabled, String path, String rotation, int maxFileSizeMb, int maxBackupFiles) {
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
        public final Sqlite sqlite;
        public final H2 h2;
        public final Jdbc jdbc;
        public final Pool pool;
        public final WriteQueue writeQueue;
        public final int shutdownDrainTimeoutMs;
        public final int maintenanceIntervalHours;
        public final Reconnect reconnect;

        public Storage(String type, String tablePrefix, Sqlite sqlite, H2 h2, Jdbc jdbc, Pool pool,
                       WriteQueue writeQueue, int shutdownDrainTimeoutMs, int maintenanceIntervalHours,
                       Reconnect reconnect) {
            this.type = type;
            this.tablePrefix = tablePrefix;
            this.sqlite = sqlite;
            this.h2 = h2;
            this.jdbc = jdbc;
            this.pool = pool;
            this.writeQueue = writeQueue;
            this.shutdownDrainTimeoutMs = shutdownDrainTimeoutMs;
            this.maintenanceIntervalHours = maintenanceIntervalHours;
            this.reconnect = reconnect;
        }
    }

    public static final class Sqlite {
        public final String file;
        public final int busyTimeoutMs;
        public final String synchronous;
        public final int walAutocheckpointPages;

        public Sqlite(String file, int busyTimeoutMs, String synchronous, int walAutocheckpointPages) {
            this.file = file;
            this.busyTimeoutMs = busyTimeoutMs;
            this.synchronous = synchronous;
            this.walAutocheckpointPages = walAutocheckpointPages;
        }
    }

    public static final class H2 {
        public final String file;

        public H2(String file) {
            this.file = file;
        }
    }

    public static final class Jdbc {
        public final String url;
        public final String username;
        public final String password;

        public Jdbc(String url, String username, String password) {
            this.url = url;
            this.username = username;
            this.password = password;
        }
    }

    public static final class Pool {
        public final int maximumPoolSize;
        public final int minimumIdle;
        public final int connectionTimeoutMs;
        public final int idleTimeoutMs;
        public final int maxLifetimeMs;
        public final int keepaliveMs;

        public Pool(int maximumPoolSize, int minimumIdle, int connectionTimeoutMs, int idleTimeoutMs,
                    int maxLifetimeMs, int keepaliveMs) {
            this.maximumPoolSize = maximumPoolSize;
            this.minimumIdle = minimumIdle;
            this.connectionTimeoutMs = connectionTimeoutMs;
            this.idleTimeoutMs = idleTimeoutMs;
            this.maxLifetimeMs = maxLifetimeMs;
            this.keepaliveMs = keepaliveMs;
        }
    }

    public static final class WriteQueue {
        public final int capacity;
        public final int offerTimeoutMs;

        public WriteQueue(int capacity, int offerTimeoutMs) {
            this.capacity = capacity;
            this.offerTimeoutMs = offerTimeoutMs;
        }
    }

    public static final class Reconnect {
        public final int initialDelayMs;
        public final int maxDelayMs;

        public Reconnect(int initialDelayMs, int maxDelayMs) {
            this.initialDelayMs = initialDelayMs;
            this.maxDelayMs = maxDelayMs;
        }
    }

    // ------------------------------------------------------------------ defaults

    public static final List<String> DEFAULT_WEAK_PASSWORDS = Collections.unmodifiableList(Arrays.asList(
            "123456", "1234567", "12345678", "123456789", "1234567890",
            "000000", "111111", "666666", "888888", "654321",
            "password", "password1", "password123", "passw0rd", "qwerty",
            "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
            "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r"));

    public static Config defaults() {
        return new Config(
                new Language("en_us", true, "config/unilogin/lang", ""),
                new ProtocolCfg(30000, 40, 60, 750, 1, 4096, 48, 1000, 10, "title", "lockdown"),
                new Threads(0, 256, 0, 128),
                new Logging(false),
                new Security(new Password(6, 64, "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$", true, DEFAULT_WEAK_PASSWORDS),
                        new Hash("bcrypt-sha256", "sha256", 12, true)),
                new Auth(false, 3),
                new Lan(false, true),
                new Premium("PREMIUM_AUTO_PASS", "DENY_CONFLICT", false, false, new TrueUuid(true),
                        new Migration(30)),
                new Registration(true, true, 3, Collections.<String>emptyList()),
                new Bans(new Ban(true, 5, 600, 900), new Ban(false, 10, 600, 900)),
                new Session(new IpSession(false, 1800)),
                new Proxy("NONE", Collections.<String>emptyList(), "", false, false, false),
                new Protection(true, true, true, true, new Blindness(false), new InventoryBackup(false),
                        new SafeSpawn(false)),
                new Ui("GUI", "AUTO", new ChatLogin(true, true, "", "")),
                new Commands(new Aliases("l", "reg", "cp", "", "", "ul"), new Toggle(false), new Toggle(true),
                        new Toggle(true), 4, Collections.<String>emptyList(), 60, new Purge(1)),
                new Audit(true, "logs/unilogin-audit.log", "DAILY", 20, 30),
                new Storage("SQLITE", "unilogin_",
                        new Sqlite("config/unilogin/unilogin.db", 5000, "NORMAL", 1000),
                        new H2("config/unilogin/unilogin-h2"),
                        new Jdbc("", "", ""),
                        new Pool(8, 2, 5000, 600000, 1800000, 300000),
                        new WriteQueue(1024, 2000),
                        10000, 24, new Reconnect(1000, 60000)));
    }

    /** Lower-cased weak password set. */
    public boolean isWeakPassword(String password) {
        if (password == null) {
            return false;
        }
        String lower = password.toLowerCase(Locale.ROOT);
        for (String s : security.password.weakPasswordBlacklist) {
            if (s.equals(lower)) {
                return true;
            }
        }
        return false;
    }

    /** Whether UI default mode is GUI. */
    public boolean defaultUiIsGui() {
        return "GUI".equals(ui.defaultUiMode);
    }

    /** Effective max inbound frame = min(4096, configured, at least 512). */
    public int effectiveMaxInbound() {
        int configured = protocol.maxInboundMessageBytes;
        if (configured < 512 || configured > 4096) {
            configured = 4096;
        }
        return Math.min(4096, configured);
    }
}
