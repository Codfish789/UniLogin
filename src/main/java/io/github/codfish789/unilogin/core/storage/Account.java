package io.github.codfish789.unilogin.core.storage;

/** Persisted account row (SCHEMA.md §2.2). Immutable snapshot. */
public final class Account {
    public final long id;
    public final String usernameLower;
    public final String usernameCanonical;
    public final String uuid;
    public final String offlineUuid;
    public final String authSource;
    public final String passwordHash;
    public final String registerIp;
    public final String lastLoginIp;
    public final long registerTime;
    public final long lastLoginTime;
    public final long passwordUpdatedAt;
    public final int failedAttempts;
    public final long firstFailTime;
    public final long banUntil;
    public final String sessionIp;
    public final long sessionExpireTime;
    public final long sessionEpoch;
    public final long updatedAt;

    public Account(long id, String usernameLower, String usernameCanonical, String uuid, String offlineUuid,
                   String authSource, String passwordHash, String registerIp, String lastLoginIp,
                   long registerTime, long lastLoginTime, long passwordUpdatedAt, int failedAttempts,
                   long firstFailTime, long banUntil, String sessionIp, long sessionExpireTime,
                   long sessionEpoch, long updatedAt) {
        this.id = id;
        this.usernameLower = usernameLower;
        this.usernameCanonical = usernameCanonical;
        this.uuid = uuid;
        this.offlineUuid = offlineUuid;
        this.authSource = authSource;
        this.passwordHash = passwordHash;
        this.registerIp = registerIp;
        this.lastLoginIp = lastLoginIp;
        this.registerTime = registerTime;
        this.lastLoginTime = lastLoginTime;
        this.passwordUpdatedAt = passwordUpdatedAt;
        this.failedAttempts = failedAttempts;
        this.firstFailTime = firstFailTime;
        this.banUntil = banUntil;
        this.sessionIp = sessionIp;
        this.sessionExpireTime = sessionExpireTime;
        this.sessionEpoch = sessionEpoch;
        this.updatedAt = updatedAt;
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }
}
