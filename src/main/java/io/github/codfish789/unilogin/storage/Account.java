package io.github.codfish789.unilogin.storage;

/** Account row (SCHEMA.md §2.2). Never expose {@link #passwordHash} to API/events/logs; toString is redacted. */
public final class Account {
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

    public boolean isOfflineSource() {
        return "OFFLINE".equals(authSource);
    }

    public boolean isPremiumVerified() {
        return "PREMIUM_VERIFIED".equals(authSource);
    }

    public boolean isUnknownSource() {
        return "UNKNOWN".equals(authSource);
    }

    public Account copy() {
        Account a = new Account();
        a.id = id;
        a.usernameLower = usernameLower;
        a.usernameCanonical = usernameCanonical;
        a.uuid = uuid;
        a.offlineUuid = offlineUuid;
        a.authSource = authSource;
        a.passwordHash = passwordHash;
        a.registerIp = registerIp;
        a.lastLoginIp = lastLoginIp;
        a.registerTime = registerTime;
        a.lastLoginTime = lastLoginTime;
        a.passwordUpdatedAt = passwordUpdatedAt;
        a.failedAttempts = failedAttempts;
        a.firstFailTime = firstFailTime;
        a.banUntil = banUntil;
        a.sessionIp = sessionIp;
        a.sessionExpireTime = sessionExpireTime;
        a.sessionEpoch = sessionEpoch;
        a.updatedAt = updatedAt;
        return a;
    }

    @Override
    public String toString() {
        return "Account{id=" + id + ", usernameLower=" + usernameLower + ", authSource=" + authSource + "}";
    }
}
