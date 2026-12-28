package io.github.codfish789.unilogin.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Immutable-by-convention runtime configuration snapshot (all keys of RUNTIME.md §1.4).
 * A reload always builds a brand-new instance; in-flight auth tasks hold the snapshot they started with.
 * {@code storage.*} and {@code threads.*} are restart-only and are copied from the previous snapshot.
 */
public final class Config {
    /** Raw JSON text this snapshot was parsed from (used to keep old values on reload for invalid keys). */
    public transient String sourceJson;

    public static final int CONFIG_VERSION = 1;
    public static final String DEFAULT_WHITELIST_REGEX = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
    public static final List<String> DEFAULT_WEAK_PASSWORDS = Arrays.asList(
            "123456", "1234567", "12345678", "123456789", "1234567890",
            "000000", "111111", "666666", "888888", "654321",
            "password", "password1", "password123", "passw0rd", "qwerty",
            "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
            "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r");

    // language.*
    public String defaultLocale = "en_us";
    public boolean useClientLocale = true;
    public String customLangDirectory = "config/unilogin/lang";
    public String serverAnnouncement = "";

    // protocol.*
    public int challengeTtlMs = 30000;
    public int noClientGraceTicks = 40;
    public int authTimeoutSeconds = 60;
    public int minSubmitIntervalMs = 750;
    public int maxInFlightPerPlayer = 1;
    public int maxInboundMessageBytes = 4096;
    public int maxUsernameBytes = 48;
    public int guiReopenCooldownMs = 1000;
    public int chatReminderIntervalSeconds = 10;
    /** UX standard §1: title (default) = persistent coloured title/subtitle; chat = one short chat line. */
    public String chatReminderDisplay = "title";
/** UX standard §5 (2026-12-25): void (default) = datapack-only empty dimension isolation, hard-frozen; lockdown = explicit legacy in-place protection. */
public String isolationMode = "void";

    // threads.*
    public int authPoolSize = 0;
    public int authQueueCapacity = 256;
    public int cryptoPoolSize = 0;
    public int cryptoQueueCapacity = 128;

    // logging.*
    public boolean debug = false;

    // security.password.*
    public int minPasswordLength = 6;
    public int maxPasswordLength = 64;
    public String whitelistRegex = DEFAULT_WHITELIST_REGEX;
    public Pattern whitelistPattern = Pattern.compile(DEFAULT_WHITELIST_REGEX);
    public boolean forbidUsername = true;
    public List<String> weakPasswordBlacklist = new ArrayList<>(DEFAULT_WEAK_PASSWORDS);

    // security.hash.*
    public String hashAlgorithm = "bcrypt-sha256";
    public String hashPrehash = "sha256";
    public int bcryptCost = 12;
    public boolean autoUpgrade = true;

    // auth.* / lan.*
    public boolean enableInOnlineMode = false;
    public int maxFailuresPerConnection = 3;
    public boolean lanAuthEnabled = false;
    public boolean lanHostBypass = true;

    // premium.*
    public String premiumPolicy = "PREMIUM_AUTO_PASS";
    public String conflictPolicy = "DENY_CONFLICT";
    public boolean trustNonOfflineUuidAsPremium = false;
    public boolean requireSignedTextures = false;
    public boolean trueUuidEnabled = true;
    public int pendingTtlMinutes = 30;

    // registration.*
    public boolean allowRegistration = true;
    public boolean autoLoginOnRegister = true;
    public int maxAccountsPerIp = 3;
    public List<String> ipWhitelist = new ArrayList<>();

    // bans.*
    public boolean accountBansEnabled = true;
    public int accountBanThreshold = 5;
    public int accountBanWindowSeconds = 600;
    public int accountBanSeconds = 900;
    public boolean ipBansEnabled = false;
    public int ipBanThreshold = 10;
    public int ipBanWindowSeconds = 600;
    public int ipBanSeconds = 900;

    // session.*
    public boolean ipSessionEnabled = false;
    public int ipSessionTtlSeconds = 1800;

    // proxy.*
    public String proxyMode = "NONE";
    public List<String> trustedProxies = new ArrayList<>();
    public String velocitySecret = "";
    public boolean allowIpSession = false;
    public boolean allowIpBan = false;
    public boolean allowIpRegistrationLimit = false;

    // protection.*
    public boolean damageImmunity = true;
    public boolean hungerLock = true;
    public boolean oxygenLock = true;
    public boolean mobTargetImmunity = true;
    public boolean blindnessEnabled = false;
    public boolean inventoryBackupEnabled = false;
    public boolean safeSpawnEnabled = false;

    // ui.*
    public String defaultUiMode = "GUI";
    /** ui.loginMode: AUTO (legacy, GUI preferred) | GUI | CHAT (server-enforced). */
    public String loginMode = "AUTO";
    /** ui.chatLogin.*: only applied while loginMode=CHAT and the session is in CHAT mode. */
    public boolean chatLoginShowTitle = true;
    public boolean chatLoginShowChat = true;
    public String chatLoginTitleText = "";
    public String chatLoginChatText = "";

    // commands.*
    public String aliasLogin = "l";
    public String aliasRegister = "reg";
    public String aliasChangepassword = "cp";
    public String aliasLogout = "";
    public String aliasUnregister = "";
    public String aliasUnilogin = "ul";
    public boolean unregisterEnabled = false;
    public boolean changepasswordEnabled = true;
    public boolean logoutEnabled = true;
    public int adminOpLevel = 4;
    public List<String> preAuthWhitelist = new ArrayList<>();
    public int confirmTimeoutSeconds = 60;
    public int purgeMinDays = 1;

    // audit.*
    public boolean auditEnabled = true;
    public String auditPath = "logs/unilogin-audit.log";
    public String auditRotation = "DAILY";
    public int auditMaxFileSizeMb = 20;
    public int auditMaxBackupFiles = 30;

    // storage.*
    public String storageType = "SQLITE";
    public String tablePrefix = "unilogin_";
    public String sqliteFile = "config/unilogin/unilogin.db";
    public int sqliteBusyTimeoutMs = 5000;
    public String sqliteSynchronous = "NORMAL";
    public int sqliteWalAutocheckpointPages = 1000;
    public String h2File = "config/unilogin/unilogin-h2";
    public String jdbcUrl = "";
    public String jdbcUsername = "";
    public String jdbcPassword = "";
    public int poolMaximumPoolSize = 8;
    public int poolMinimumIdle = 2;
    public int poolConnectionTimeoutMs = 5000;
    public int poolIdleTimeoutMs = 600000;
    public int poolMaxLifetimeMs = 1800000;
    public int poolKeepaliveMs = 300000;
    public int writeQueueCapacity = 1024;
    public int writeQueueOfferTimeoutMs = 2000;
    public int shutdownDrainTimeoutMs = 10000;
    public int maintenanceIntervalHours = 24;
    public int reconnectInitialDelayMs = 1000;
    public int reconnectMaxDelayMs = 60000;

    /** Effective auth pool size: config 0 means auto = max(2, min(8, cpus/2)). */
    public int effectiveAuthPoolSize() {
        if (authPoolSize > 0) {
            return authPoolSize;
        }
        return Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() / 2));
    }

    /** Effective crypto pool size: config 0 means auto = max(2, min(4, cpus/4)). */
    public int effectiveCryptoPoolSize() {
        if (cryptoPoolSize > 0) {
            return cryptoPoolSize;
        }
        return Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 4));
    }

    public boolean isGuiDefault() {
        return "GUI".equalsIgnoreCase(defaultUiMode);
    }

    /** Exact default config.json content (RUNTIME §1.4). */
    public static final String DEFAULT_JSON = """
            {
              "configVersion": 1,
              "language": {
                "defaultLocale": "en_us",
                "useClientLocale": true,
                "customLangDirectory": "config/unilogin/lang",
                "serverAnnouncement": ""
              },
              "protocol": {
                "challengeTtlMs": 30000,
                "noClientGraceTicks": 40,
                "authTimeoutSeconds": 60,
                "minSubmitIntervalMs": 750,
                "maxInFlightPerPlayer": 1,
                "maxInboundMessageBytes": 4096,
                "maxUsernameBytes": 48,
                "guiReopenCooldownMs": 1000,
                "chatReminderIntervalSeconds": 10,
                "chatReminderDisplay": "title",
  "isolationMode": "void"
              },
              "threads": {
                "authPoolSize": 0,
                "authQueueCapacity": 256,
                "cryptoPoolSize": 0,
                "cryptoQueueCapacity": 128
              },
              "logging": {
                "debug": false
              },
              "security": {
                "password": {
                  "minLength": 6,
                  "maxLength": 64,
                  "whitelistRegex": "^[A-Za-z0-9_.\\\\-!@#%^&*+=?]+$",
                  "forbidUsername": true,
                  "weakPasswordBlacklist": [
                    "123456", "1234567", "12345678", "123456789", "1234567890",
                    "000000", "111111", "666666", "888888", "654321",
                    "password", "password1", "password123", "passw0rd", "qwerty",
                    "qwerty123", "abc123", "letmein", "welcome", "admin", "admin123",
                    "iloveyou", "changeme", "asdfgh", "zxcvbnm", "1q2w3e4r"
                  ]
                },
                "hash": {
                  "algorithm": "bcrypt-sha256",
                  "prehash": "sha256",
                  "bcryptCost": 12,
                  "autoUpgrade": true
                }
              },
              "auth": {
                "enableInOnlineMode": false,
                "maxFailuresPerConnection": 3
              },
              "lan": {
                "authEnabled": false,
                "hostBypass": true
              },
              "premium": {
                "policy": "PREMIUM_AUTO_PASS",
                "conflictPolicy": "DENY_CONFLICT",
                "trustNonOfflineUuidAsPremium": false,
                "requireSignedTextures": false,
                "trueuuid": {
                  "enabled": true
                },
                "migration": {
                  "pendingTtlMinutes": 30
                }
              },
              "registration": {
                "allowRegistration": true,
                "autoLoginOnRegister": true,
                "maxAccountsPerIp": 3,
                "ipWhitelist": []
              },
              "bans": {
                "account": {
                  "enabled": true,
                  "threshold": 5,
                  "windowSeconds": 600,
                  "banSeconds": 900
                },
                "ip": {
                  "enabled": false,
                  "threshold": 10,
                  "windowSeconds": 600,
                  "banSeconds": 900
                }
              },
              "session": {
                "ipSession": {
                  "enabled": false,
                  "ttlSeconds": 1800
                }
              },
              "proxy": {
                "mode": "NONE",
                "trustedProxies": [],
                "velocitySecret": "",
                "allowIpSession": false,
                "allowIpBan": false,
                "allowIpRegistrationLimit": false
              },
              "protection": {
                "damageImmunity": true,
                "hungerLock": true,
                "oxygenLock": true,
                "mobTargetImmunity": true,
                "blindness": {
                  "enabled": false
                },
                "inventoryBackup": {
                  "enabled": false
                },
                "safeSpawn": {
                  "enabled": false
                }
              },
              "ui": {
                "defaultUiMode": "GUI",
                "loginMode": "AUTO",
                "chatLogin": {
                  "showTitle": true,
                  "showChat": true,
                  "titleText": "",
                  "chatText": ""
                }
              },
              "commands": {
                "aliases": {
                  "login": "l",
                  "register": "reg",
                  "changepassword": "cp",
                  "logout": "",
                  "unregister": "",
                  "unilogin": "ul"
                },
                "unregister": {
                  "enabled": false
                },
                "changepassword": {
                  "enabled": true
                },
                "logout": {
                  "enabled": true
                },
                "adminOpLevel": 4,
                "preAuthWhitelist": [],
                "confirmTimeoutSeconds": 60,
                "purge": {
                  "minDays": 1
                }
              },
              "audit": {
                "enabled": true,
                "path": "logs/unilogin-audit.log",
                "rotation": "DAILY",
                "maxFileSizeMb": 20,
                "maxBackupFiles": 30
              },
              "storage": {
                "type": "SQLITE",
                "tablePrefix": "unilogin_",
                "sqlite": {
                  "file": "config/unilogin/unilogin.db",
                  "busyTimeoutMs": 5000,
                  "synchronous": "NORMAL",
                  "walAutocheckpointPages": 1000
                },
                "h2": {
                  "file": "config/unilogin/unilogin-h2"
                },
                "jdbc": {
                  "url": "",
                  "username": "",
                  "password": ""
                },
                "pool": {
                  "maximumPoolSize": 8,
                  "minimumIdle": 2,
                  "connectionTimeoutMs": 5000,
                  "idleTimeoutMs": 600000,
                  "maxLifetimeMs": 1800000,
                  "keepaliveMs": 300000
                },
                "writeQueue": {
                  "capacity": 1024,
                  "offerTimeoutMs": 2000
                },
                "shutdownDrainTimeoutMs": 10000,
                "maintenanceIntervalHours": 24,
                "reconnect": {
                  "initialDelayMs": 1000,
                  "maxDelayMs": 60000
                }
              }
            }
            """;
}
