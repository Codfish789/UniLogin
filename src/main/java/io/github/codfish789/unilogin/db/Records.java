package io.github.codfish789.unilogin.db;

/** Immutable-ish row snapshots and request/result value objects for {@link Storage}. */
public final class Records {

    private Records() {
    }

    /** accounts row. Never log or toString() this object: it contains the password hash. */
    public static final class Account {
        public long id;
        public String usernameLower;
        public String usernameCanonical;
        public String uuid;
        public String offlineUuid;
        public String authSource;
        public String passwordHash;
        public String registerIp;
        public String lastLoginIp;
        public long registerTime;
        public long lastLoginTime;
        public long passwordUpdatedAt;
        public int failedAttempts;
        public long firstFailTime;
        public long banUntil;
        public String sessionIp;
        public long sessionExpireTime;
        public long sessionEpoch;
        public long updatedAt;

        public boolean hasPassword() {
            return passwordHash != null && !passwordHash.isEmpty();
        }

        public boolean isBanned(long now) {
            return banUntil > now;
        }

        @Override
        public String toString() {
            return "Account{id=" + id + ", username=" + usernameCanonical + ", source=" + authSource + "}";
        }
    }

    /** ip_bans row. */
    public static final class IpBan {
        public String ipAddress;
        public int failedAttempts;
        public long firstFailTime;
        public long banUntil;
        public long updatedAt;
    }

    /** pending_restore row. */
    public static final class PendingRestore {
        public String playerKey;
        public Long accountId;
        public String dimension;
        public double posX;
        public double posY;
        public double posZ;
        public float yaw;
        public float pitch;
        public byte[] inventoryBackup;
        public String backupFormat;
        public String backupSha256;
        public long createdAt;
        public long updatedAt;
    }

    /** Input for creating a new account row. */
    public static final class Registration {
        public String usernameLower;
        public String usernameCanonical;
        public String uuid;
        public String offlineUuid;
        public String authSource;
        public String passwordHash;
        public String registerIp;
        /** Self registration (query/messaging) vs admin / premium auto-provision. */
        public boolean selfRegistration = true;
        /** Enforce registration.maxAccountsPerIp (only for confirmed non-loopback IPs). */
        public boolean enforceIpLimit;
        public int maxPerIp;
        public boolean ipWhitelisted;
        /** Set last_login fields / session at insert time (self registration auto-login). */
        public boolean autoLogin;
        public String sessionIp;
        public long sessionExpireTime;
        public long now;
    }

    /** Input for an authentication success transaction (SCHEMA section 5.3). */
    public static final class LoginUpdate {
        public long accountId;
        /** When non-null, the stored hash must still equal this value (guards against concurrent change). */
        public String expectedPasswordHash;
        /** Optional auto-upgrade hash (null = keep). */
        public String newPasswordHash;
        /** Optional rename / first-binding fields (all null = keep). */
        public String newUsernameLower;
        public String newUsernameCanonical;
        public String newOfflineUuid;
        /** Optional auth_source upgrade (null = keep). */
        public String newAuthSource;
        public String loginIp;
        public long now;
        public String sessionIp;
        public long sessionExpireTime;
    }

    /** Result of applying a password failure. */
    public static final class FailureOutcome {
        public int accountFailedAttempts;
        public long accountBanUntil;
        public boolean accountBanned;
        public boolean ipBanned;
        public long ipBanUntil;
        public int ipFailedAttempts;
    }

    /** Result of a purge run. */
    public static final class PurgeResult {
        public int accountsDeleted;
        public int restoresDeleted;
        public boolean partial;
    }
}
