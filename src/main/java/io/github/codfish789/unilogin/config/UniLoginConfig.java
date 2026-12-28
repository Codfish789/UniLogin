package io.github.codfish789.unilogin.config;

import io.github.codfish789.unilogin.core.PasswordPolicy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Effective UniLogin server configuration (RUNTIME.md section 1.4).
 *
 * <p>Plain mutable value object populated by Gson; {@link ConfigManager} validates every
 * field after parsing and substitutes defaults/previous values for invalid input. The
 * defaults here (including {@code authTimeoutSeconds = 60} per RUNTIME.md)
 * are byte-for-byte the defaults written to {@code config/unilogin/config.json} on first
 * start. Never log this object: it contains database credentials.</p>
 */
public final class UniLoginConfig {

    public int configVersion = 1;

    public Language language = new Language();
    public Protocol protocol = new Protocol();
    public Threads threads = new Threads();
    public Logging logging = new Logging();
    public Security security = new Security();
    public Auth auth = new Auth();
    public Lan lan = new Lan();
    public Premium premium = new Premium();
    public Registration registration = new Registration();
    public Bans bans = new Bans();
    public Session session = new Session();
    public Proxy proxy = new Proxy();
    public Protection protection = new Protection();
    public Ui ui = new Ui();
    public Commands commands = new Commands();
    public Audit audit = new Audit();
    public Storage storage = new Storage();

    public static final class Language {
        public String defaultLocale = "en_us";
        public boolean useClientLocale = true;
        public String customLangDirectory = "config/unilogin/lang";
        public String serverAnnouncement = "";
    }

    public static final class Protocol {
        public int challengeTtlMs = 30000;
        public int noClientGraceTicks = 40;
        public int authTimeoutSeconds = 60; // RUNTIME.md general default (1.7.10-Forge uses 120)
        public int minSubmitIntervalMs = 750;
        public int maxInFlightPerPlayer = 1;
        // Canonical protocol key (512..4096, default 4096). Legacy maxSubmitPayloadBytes is
        // accepted on read (migrated by ConfigManager) but never written.
        public int maxInboundMessageBytes = 4096;
        public int maxUsernameBytes = 48;
        public int guiReopenCooldownMs = 1000;
        public int chatReminderIntervalSeconds = 10;
        /** UX standard: where periodic chat-mode reminders are shown: title (default) or chat. */
        public String chatReminderDisplay = "title";
        /** UX standard: unauthenticated isolation mode: lockdown (default) or void (best effort). */
        public String isolationMode = "lockdown";
    }

    public static final class Threads {
        public int authPoolSize = 0;
        public int authQueueCapacity = 256;
        public int cryptoPoolSize = 0;
        public int cryptoQueueCapacity = 128;
    }

    public static final class Logging {
        public boolean debug = false;
    }

    public static final class Security {
        public Password password = new Password();
        public Hash hash = new Hash();
    }

    public static final class Password {
        public int minLength = 6;
        public int maxLength = 64;
        public String whitelistRegex = PasswordPolicy.DEFAULT_REGEX;
        public boolean forbidUsername = true;
        public List<String> weakPasswordBlacklist = new ArrayList<String>(PasswordPolicy.DEFAULT_WEAK_PASSWORDS);
    }

    public static final class Hash {
        public String algorithm = "bcrypt-sha256";
        public String prehash = "sha256";
        public int bcryptCost = 12;
        public boolean autoUpgrade = true;
    }

    public static final class Auth {
        public boolean enableInOnlineMode = false;
        public int maxFailuresPerConnection = 3;
    }

    public static final class Lan {
        public boolean authEnabled = false;
        public boolean hostBypass = true;
    }

    public static final class Premium {
        public String policy = "PREMIUM_AUTO_PASS";
        public String conflictPolicy = "DENY_CONFLICT";
        public boolean trustNonOfflineUuidAsPremium = false;
        public boolean requireSignedTextures = false;
        public TrueUuid trueuuid = new TrueUuid();
        public Migration migration = new Migration();

        public static final class TrueUuid {
            public boolean enabled = true;
        }

        public static final class Migration {
            public int pendingTtlMinutes = 30;
        }
    }

    public static final class Registration {
        public boolean allowRegistration = true;
        public boolean autoLoginOnRegister = true;
        public int maxAccountsPerIp = 3;
        public List<String> ipWhitelist = new ArrayList<String>();
    }

    public static final class Bans {
        public Account account = new Account();
        public Ip ip = new Ip();

        public static final class Account {
            public boolean enabled = true;
            public int threshold = 5;
            public int windowSeconds = 600;
            public int banSeconds = 900;
        }

        public static final class Ip {
            public boolean enabled = false;
            public int threshold = 10;
            public int windowSeconds = 600;
            public int banSeconds = 900;
        }
    }

    public static final class Session {
        public IpSession ipSession = new IpSession();

        public static final class IpSession {
            public boolean enabled = false;
            public int ttlSeconds = 1800;
        }
    }

    public static final class Proxy {
        public String mode = "NONE";
        public List<String> trustedProxies = new ArrayList<String>();
        public String velocitySecret = "";
        public boolean allowIpSession = false;
        public boolean allowIpBan = false;
        public boolean allowIpRegistrationLimit = false;
    }

    public static final class Protection {
        public boolean damageImmunity = true;
        public boolean hungerLock = true;
        public boolean oxygenLock = true;
        public boolean mobTargetImmunity = true;
        public Blindness blindness = new Blindness();
        public InventoryBackup inventoryBackup = new InventoryBackup();
        public SafeSpawn safeSpawn = new SafeSpawn();

        public static final class Blindness {
            public boolean enabled = false;
        }

        public static final class InventoryBackup {
            public boolean enabled = false;
        }

        public static final class SafeSpawn {
            public boolean enabled = false;
        }
    }

    public static final class Ui {
        public String defaultUiMode = "GUI";
        public String loginMode = "AUTO";
        public ChatLogin chatLogin = new ChatLogin();

        public static final class ChatLogin {
            public boolean showTitle = true;
            public boolean showChat = true;
            public String titleText = "";
            public String chatText = "";
        }
    }

    public static final class Commands {
        public Aliases aliases = new Aliases();
        public Unregister unregister = new Unregister();
        public Changepassword changepassword = new Changepassword();
        public Logout logout = new Logout();
        public int adminOpLevel = 4;
        public List<String> preAuthWhitelist = new ArrayList<String>();
        public int confirmTimeoutSeconds = 60;
        public Purge purge = new Purge();

        public static final class Aliases {
            public String login = "l";
            public String register = "reg";
            public String changepassword = "cp";
            public String logout = "";
            public String unregister = "";
            public String unilogin = "ul";
        }

        public static final class Unregister {
            public boolean enabled = false;
        }

        public static final class Changepassword {
            public boolean enabled = true;
        }

        public static final class Logout {
            public boolean enabled = true;
        }

        public static final class Purge {
            public int minDays = 1;
        }
    }

    public static final class Audit {
        public boolean enabled = true;
        public String path = "logs/unilogin-audit.log";
        public String rotation = "DAILY";
        public int maxFileSizeMb = 20;
        public int maxBackupFiles = 30;
    }

    public static final class Storage {
        public String type = "SQLITE";
        public String tablePrefix = "unilogin_";
        public Sqlite sqlite = new Sqlite();
        public H2 h2 = new H2();
        public Jdbc jdbc = new Jdbc();
        public Pool pool = new Pool();
        public WriteQueue writeQueue = new WriteQueue();
        public int shutdownDrainTimeoutMs = 10000;
        public int maintenanceIntervalHours = 24;
        public Reconnect reconnect = new Reconnect();

        public static final class Sqlite {
            public String file = "config/unilogin/unilogin.db";
            public int busyTimeoutMs = 5000;
            public String synchronous = "NORMAL";
            public int walAutocheckpointPages = 1000;
        }

        public static final class H2 {
            public String file = "config/unilogin/unilogin-h2";
        }

        public static final class Jdbc {
            public String url = "";
            public String username = "";
            public String password = "";
        }

        public static final class Pool {
            public int maximumPoolSize = 8;
            public int minimumIdle = 2;
            public int connectionTimeoutMs = 5000;
            public int idleTimeoutMs = 600000;
            public int maxLifetimeMs = 1800000;
            public int keepaliveMs = 300000;
        }

        public static final class WriteQueue {
            public int capacity = 1024;
            public int offerTimeoutMs = 2000;
        }

        public static final class Reconnect {
            public int initialDelayMs = 1000;
            public int maxDelayMs = 60000;
        }
    }

    // ------------------------------------------------------------------
    // Convenience accessors used by runtime code
    // ------------------------------------------------------------------

    public PasswordPolicy passwordPolicy() {
        return new PasswordPolicy(security.password.minLength, security.password.maxLength,
                security.password.whitelistRegex, security.password.forbidUsername,
                security.password.weakPasswordBlacklist);
    }

    public boolean isLanHostBypass() {
        return lan.authEnabled && lan.hostBypass;
    }

    public List<String> weakListCopy() {
        return Collections.unmodifiableList(new ArrayList<String>(security.password.weakPasswordBlacklist));
    }

    public String weakListSummary() {
        return Arrays.toString(security.password.weakPasswordBlacklist.toArray());
    }
}
