package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.crypto.PasswordHasher;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.storage.Account;
import io.github.codfish789.unilogin.storage.AccountDao;
import io.github.codfish789.unilogin.storage.PendingRestoreDao;
import io.github.codfish789.unilogin.storage.Storage;
import io.github.codfish789.unilogin.storage.StorageException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Authentication business logic (SCHEMA.md §3-§5, PROTOCOL.md §6.5): arrival identity resolution
 * and credential submission processing. Runs on pooled auth threads only; never touches
 * Minecraft classes. Callbacks to the main thread go through {@link PreAuthGate}.
 */
public final class AuthLogic {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private AuthLogic() {
    }

    /** Main-thread gate used to dispatch {@code UniLoginPreAuthEvent} synchronously. */
    public interface PreAuthGate {
        boolean allow(UUID playerId, String username, AuthSource source, AuthMethod method, boolean registrationAttempt);
    }

    /** Immutable-ish arrival snapshot built on the main thread at join. */
    public static final class Arrival {
        public UUID incomingUuid;
        public String username;
        public String usernameLower;
        public String offlineUuid;
        public String playerKey;
        public boolean offlineArrival;
        public boolean strongPremium;
        public String effectiveIp;
        public boolean ipConfirmed;
        public boolean viaTrustedProxy;
        public boolean ipSessionAllowed;
        public boolean ipBanAllowed;
        public boolean ipRegLimitAllowed;
        public boolean ipWhitelisted;
        public long now;
    }

    /** Result of resolving an arrival before any challenge is issued. */
    public static final class ArrivalPlan {
        public enum Kind {
            REJECT, LOCK_LOGIN, LOCK_REGISTER, AUTO_PREMIUM, AUTO_IP_SESSION, FIRST_SET_PASSWORD
        }

        public Kind kind;
        public String kickKey;
        public AuthFailureReason failureReason;
        public long banRemainingMs;
        public String auditEvent;
        public String auditAction;
        public String auditDetail;
        public Account account;
        public boolean autoProvision;
        public boolean rename;
        public boolean upgradeToPremium;
        public boolean migration;
        public boolean migrationToPremium;
        public boolean setPasswordOnly;
        public boolean strongPremium;
        public int form;

        public static ArrivalPlan reject(String kickKey, AuthFailureReason reason, long banRemainingMs,
                                         String auditEvent, String auditAction, String auditDetail) {
            ArrivalPlan p = new ArrivalPlan();
            p.kind = Kind.REJECT;
            p.kickKey = kickKey;
            p.failureReason = reason;
            p.banRemainingMs = banRemainingMs;
            p.auditEvent = auditEvent;
            p.auditAction = auditAction;
            p.auditDetail = auditDetail;
            return p;
        }
    }

    /** Result of processing an AuthSubmit credential. */
    public static final class SubmitResult {
        public enum Kind { SUCCESS_PASSWORD, REGISTERED_AND_LOGGED_IN, REGISTERED_ONLY, FAILURE, BUSY, INTERNAL }

        public Kind kind;
        public int code;
        public int action;
        public AuthMethod method;
        public int remainingAttemptsAfter;
        public long banRemainingMs;
        public long retryAfterMs;
        public boolean rotate;
        public boolean kick;
        public boolean kickTooMany;
        public AuthFailureReason failureReason;
        public int failedAttempts;
        public Account account;
        public boolean registerEvent;
        public AuthSource source;
        public boolean renamed;
        public String oldUsername;
        public String auditEvent;
        public String auditAction;
        public String auditDetail;
        public int newForm;
        public long banUntil;
        public boolean credentialsChanged;
    }

    // ------------------------------------------------------------------ resolve

    /** Resolves which path an arrival takes (SCHEMA.md §3.3-§3.4, RUNTIME.md §4.1). */
    public static ArrivalPlan resolve(Storage storage, Config cfg, Arrival a, PendingMigrations pending) {
        try {
            if (!storage.isAvailable()) {
                return ArrivalPlan.reject("unilogin.kick.storageUnavailable", AuthFailureReason.STORAGE_UNAVAILABLE, 0,
                        null, null, null);
            }
            final String pfx = cfg.tablePrefix;
            final long now = a.now;
            Account byName = storage.read(c -> AccountDao.findByName(c, pfx, a.usernameLower, false));
            Account byUuid = (!a.offlineArrival && a.incomingUuid != null)
                    ? storage.read(c -> AccountDao.findByUuid(c, pfx, a.incomingUuid.toString(), false)) : null;

            if (cfg.ipBansEnabled && a.ipBanAllowed) {
                long rem = storage.read(c -> AccountDao.ipBanRemaining(c, pfx, a.effectiveIp, now));
                if (rem > 0) {
                    ArrivalPlan p = ArrivalPlan.reject("unilogin.kick.ipTempBanned", AuthFailureReason.IP_TEMP_BANNED, rem,
                            "TEMP_BAN", "ip", null);
                    return p;
                }
            }

            if (a.offlineArrival) {
                if (byName != null) {
                    if (!byName.isOfflineSource()) {
                        return ArrivalPlan.reject("unilogin.kick.premiumBoundOffline", AuthFailureReason.PREMIUM_BOUND_OFFLINE, 0,
                                "IDENTITY_CONFLICT", "premium_bound_offline", null);
                    }
                    if (byName.banUntil > now) {
                        return ArrivalPlan.reject("unilogin.kick.accountTempBanned", AuthFailureReason.ACCOUNT_TEMP_BANNED,
                                byName.banUntil - now, "TEMP_BAN", "account", null);
                    }
                    return lockLogin(byName, false, false, false, false, false);
                }
                if (!cfg.allowRegistration) {
                    return ArrivalPlan.reject("unilogin.kick.registerDisabled", AuthFailureReason.REGISTER_DISABLED, 0, null, null, null);
                }
                return lockRegister(false, false);
            }

            // non-offline UUID arrival
            if (byUuid != null) {
                Account acc = byUuid;
                if (acc.isOfflineSource()) {
                    // inconsistent row (offline account must have uuid NULL): fail closed
                    return ArrivalPlan.reject("unilogin.kick.identityConflict", AuthFailureReason.IDENTITY_CONFLICT, 0,
                            "IDENTITY_CONFLICT", "uuid_conflict", null);
                }
                if (acc.banUntil > now) {
                    return ArrivalPlan.reject("unilogin.kick.accountTempBanned", AuthFailureReason.ACCOUNT_TEMP_BANNED,
                            acc.banUntil - now, "TEMP_BAN", "account", null);
                }
                boolean nameMatches = acc.usernameLower.equals(a.usernameLower);
                boolean rename = false;
                if (!nameMatches) {
                    if (!a.strongPremium) {
                        return ArrivalPlan.reject("unilogin.kick.identityConflict", AuthFailureReason.IDENTITY_CONFLICT, 0,
                                "IDENTITY_CONFLICT", "rename_conflict", null);
                    }
                    if (byName != null && byName.id != acc.id) {
                        return ArrivalPlan.reject("unilogin.kick.identityConflict", AuthFailureReason.IDENTITY_CONFLICT, 0,
                                "IDENTITY_CONFLICT", "rename_conflict", null);
                    }
                    rename = true;
                }
                boolean upgrade = a.strongPremium && acc.isUnknownSource();
                if (!a.strongPremium && !acc.hasPassword()) {
                    return ArrivalPlan.reject("unilogin.kick.identityConflict", AuthFailureReason.IDENTITY_CONFLICT, 0,
                            "IDENTITY_CONFLICT", "premium_bound_offline", null);
                }
                if (a.strongPremium) {
                    String policy = cfg.premiumPolicy;
                    if ("PREMIUM_AUTO_PASS".equals(policy)) {
                        return autoPremium(acc, false, rename, upgrade, true);
                    }
                    if ("PREMIUM_OPTIONAL".equals(policy)) {
                        if (!acc.hasPassword()) {
                            return autoPremium(acc, false, rename, upgrade, true);
                        }
                        return lockLogin(acc, false, false, rename, upgrade, true);
                    }
                    // REQUIRE_ALL
                    if (!acc.hasPassword()) {
                        return firstSetPassword(acc, false, rename, upgrade, true);
                    }
                    return lockLogin(acc, false, false, rename, upgrade, true);
                }
                // non-strong arrival hitting a bound account: only password login is possible
                return lockLogin(acc, false, false, false, false, false);
            }

            if (byName != null) {
                if (byName.isOfflineSource()) {
                    pending.record(a.usernameLower, a.incomingUuid.toString(), now);
                    if ("REQUIRE_MIGRATION".equals(cfg.conflictPolicy)) {
                        if (byName.banUntil > now) {
                            return ArrivalPlan.reject("unilogin.kick.accountTempBanned", AuthFailureReason.ACCOUNT_TEMP_BANNED,
                                    byName.banUntil - now, "TEMP_BAN", "account", null);
                        }
                        return lockLogin(byName, true, a.strongPremium, false, false, a.strongPremium);
                    }
                    return ArrivalPlan.reject("unilogin.kick.identityConflict", AuthFailureReason.IDENTITY_CONFLICT, 0,
                            "IDENTITY_CONFLICT", "deny_conflict", null);
                }
                pending.record(a.usernameLower, a.incomingUuid.toString(), now);
                return ArrivalPlan.reject("unilogin.kick.identityConflict", AuthFailureReason.IDENTITY_CONFLICT, 0,
                        "IDENTITY_CONFLICT", "uuid_conflict", null);
            }

            // no existing account at all (non-offline arrival)
            if (a.strongPremium) {
                if ("REQUIRE_ALL".equals(cfg.premiumPolicy)) {
                    return firstSetPassword(null, true, false, false, true);
                }
                return autoPremium(null, true, false, false, true);
            }
            if (!cfg.allowRegistration) {
                return ArrivalPlan.reject("unilogin.kick.registerDisabled", AuthFailureReason.REGISTER_DISABLED, 0, null, null, null);
            }
            return lockRegister(false, false);
        } catch (StorageException e) {
            LOG.error("UniLogin: storage error during arrival resolution (fail-closed): {}", e.getMessage());
            return ArrivalPlan.reject("unilogin.kick.storageUnavailable", AuthFailureReason.STORAGE_UNAVAILABLE, 0,
                    null, null, null);
        } catch (RuntimeException e) {
            LOG.error("UniLogin: unexpected error during arrival resolution (fail-closed): {}", e.getClass().getSimpleName());
            return ArrivalPlan.reject("unilogin.kick.internalError", AuthFailureReason.INTERNAL_ERROR, 0,
                    null, null, null);
        }
    }

    private static ArrivalPlan lockLogin(Account acc, boolean migration, boolean migrationToPremium,
                                         boolean rename, boolean upgradeToPremium, boolean strong) {
        ArrivalPlan p = new ArrivalPlan();
        p.kind = ArrivalPlan.Kind.LOCK_LOGIN;
        p.account = acc;
        p.form = Protocol.FORM_LOGIN;
        p.migration = migration;
        p.migrationToPremium = migrationToPremium;
        p.rename = rename;
        p.upgradeToPremium = upgradeToPremium;
        p.strongPremium = strong;
        return p;
    }

    private static ArrivalPlan lockRegister(boolean setPasswordOnly, boolean strong) {
        ArrivalPlan p = new ArrivalPlan();
        p.kind = ArrivalPlan.Kind.LOCK_REGISTER;
        p.form = Protocol.FORM_REGISTER;
        p.setPasswordOnly = setPasswordOnly;
        p.strongPremium = strong;
        return p;
    }

    private static ArrivalPlan firstSetPassword(Account acc, boolean provision, boolean rename,
                                                boolean upgradeToPremium, boolean strong) {
        ArrivalPlan p = new ArrivalPlan();
        p.kind = ArrivalPlan.Kind.FIRST_SET_PASSWORD;
        p.account = acc;
        p.autoProvision = provision;
        p.rename = rename;
        p.upgradeToPremium = upgradeToPremium;
        p.setPasswordOnly = true;
        p.strongPremium = strong;
        p.form = Protocol.FORM_REGISTER;
        return p;
    }

    private static ArrivalPlan autoPremium(Account acc, boolean provision, boolean rename,
                                           boolean upgradeToPremium, boolean strong) {
        ArrivalPlan p = new ArrivalPlan();
        p.kind = ArrivalPlan.Kind.AUTO_PREMIUM;
        p.account = acc;
        p.autoProvision = provision;
        p.rename = rename;
        p.upgradeToPremium = upgradeToPremium;
        p.strongPremium = strong;
        return p;
    }

    /** Builds an AUTO_IP_SESSION plan when a valid IP session exists for this offline arrival, else null. */
    public static ArrivalPlan ipSessionPlan(Storage storage, Config cfg, Arrival a) {
        if (!cfg.ipSessionEnabled || !a.ipSessionAllowed || !a.offlineArrival) {
            return null;
        }
        try {
            Account byName = storage.read(c -> AccountDao.findByName(c, cfg.tablePrefix, a.usernameLower, false));
            if (byName == null || !byName.isOfflineSource()) {
                return null;
            }
            if (byName.banUntil > a.now || byName.sessionIp == null || byName.sessionExpireTime <= a.now
                    || !byName.sessionIp.equals(a.effectiveIp)) {
                return null;
            }
            ArrivalPlan p = new ArrivalPlan();
            p.kind = ArrivalPlan.Kind.AUTO_IP_SESSION;
            p.account = byName;
            p.form = Protocol.FORM_LOGIN;
            return p;
        } catch (StorageException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ submit processing

    /** Processes a decrypted, structurally valid AuthSubmit on an auth worker thread. */
    public static SubmitResult processSubmit(Storage storage, Config cfg, PendingMigrations pending, Arrival a,
                                              PreAuthGate gate, Messages.AuthPlaintext plain, int action,
                                              int remainingBefore, long lastAcceptedAt, long now) {
        try {
            if (action == Protocol.ACTION_LOGIN) {
                return processLogin(storage, cfg, pending, a, gate, plain, remainingBefore, lastAcceptedAt, now);
            }
            if (action == Protocol.ACTION_REGISTER) {
                return processRegister(storage, cfg, a, gate, plain, remainingBefore, lastAcceptedAt, now);
            }
            return failure(Protocol.ERR_UNSUPPORTED_ACTION, action, remainingBefore, 0, true, false, false, null, 0, 0, 0);
        } catch (StorageException e) {
            LOG.error("UniLogin: storage failure during credential processing (fail-closed): {}", e.getMessage());
            return failure(Protocol.ERR_STORAGE_UNAVAILABLE, action, remainingBefore, 1000, true, false, false,
                    AuthFailureReason.STORAGE_UNAVAILABLE, 0, 0, 0);
        } catch (RuntimeException e) {
            LOG.error("UniLogin: unexpected error during credential processing (fail-closed): {}", e.getClass().getSimpleName());
            return failure(Protocol.ERR_INTERNAL, action, remainingBefore, 0, true, false, false,
                    AuthFailureReason.INTERNAL_ERROR, 0, 0, 0);
        }
    }

    private static SubmitResult processLogin(Storage st, Config cfg, PendingMigrations pending, Arrival a,
                                             PreAuthGate gate, Messages.AuthPlaintext plain,
                                             int remainingBefore, long lastAcceptedAt, long now) {
        final String pfx = cfg.tablePrefix;
        Account byName = st.read(c -> AccountDao.findByName(c, pfx, a.usernameLower, false));
        Account byUuid = (!a.offlineArrival && a.incomingUuid != null)
                ? st.read(c -> AccountDao.findByUuid(c, pfx, a.incomingUuid.toString(), false)) : null;

        Account target = null;
        boolean migration = false;
        boolean migrationToPremium = false;
        boolean rename = false;
        boolean upgrade = false;

        if (a.offlineArrival) {
            if (byName == null) {
                return notRegistered(st, cfg, a, Protocol.ACTION_LOGIN, remainingBefore, now);
            }
            if (!byName.isOfflineSource()) {
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                        AuthFailureReason.PREMIUM_BOUND_OFFLINE, 0, "IDENTITY_CONFLICT", "premium_bound_offline");
            }
            target = byName;
        } else if (byUuid != null) {
            if (byUuid.isOfflineSource()) {
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "uuid_conflict");
            }
            target = byUuid;
            boolean nameMatches = target.usernameLower.equals(a.usernameLower);
            if (!nameMatches) {
                if (!a.strongPremium) {
                    return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                            AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "rename_conflict");
                }
                if (byName != null && byName.id != target.id) {
                    return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                            AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "rename_conflict");
                }
                rename = true;
            }
            upgrade = a.strongPremium && target.isUnknownSource();
            if (!a.strongPremium && !target.hasPassword()) {
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "premium_bound_offline");
            }
        } else if (byName != null) {
            if (byName.isOfflineSource()) {
                pending.record(a.usernameLower, a.incomingUuid.toString(), now);
                if ("REQUIRE_MIGRATION".equals(cfg.conflictPolicy)) {
                    target = byName;
                    migration = true;
                    migrationToPremium = a.strongPremium;
                } else {
                    return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                            AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "deny_conflict");
                }
            } else {
                pending.record(a.usernameLower, a.incomingUuid.toString(), now);
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "uuid_conflict");
            }
        } else {
            return notRegistered(st, cfg, a, Protocol.ACTION_LOGIN, remainingBefore, now);
        }

        if (target == null) {
            return notRegistered(st, cfg, a, Protocol.ACTION_LOGIN, remainingBefore, now);
        }
        if (target.banUntil > now) {
            return terminal(Protocol.ERR_ACCOUNT_TEMP_BANNED, Protocol.ACTION_LOGIN, 0, target.banUntil - now,
                    AuthFailureReason.ACCOUNT_TEMP_BANNED, target.failedAttempts, "TEMP_BAN", "account");
        }
        if (cfg.ipBansEnabled && a.ipBanAllowed) {
            long rem = st.read(c -> AccountDao.ipBanRemaining(c, pfx, a.effectiveIp, now));
            if (rem > 0) {
                return terminal(Protocol.ERR_IP_TEMP_BANNED, Protocol.ACTION_LOGIN, 0, rem,
                        AuthFailureReason.IP_TEMP_BANNED, 0, "TEMP_BAN", "ip");
            }
        }
        if (!target.hasPassword()) {
            return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                    AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "premium_bound_offline");
        }
        if (!PasswordHasher.isWellFormed(target.passwordHash)) {
            LOG.error("UniLogin: stored password hash is malformed (account id {}); login blocked", target.id);
            return terminal(Protocol.ERR_INTERNAL, Protocol.ACTION_LOGIN, 0, 0,
                    AuthFailureReason.INTERNAL_ERROR, 0, null, null);
        }

        AuthSource expectedSource = migration
                ? (migrationToPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN)
                : sourceOf(target);
        if (!gate.allow(a.incomingUuid, a.username, expectedSource, AuthMethod.PASSWORD, false)) {
            return terminal(Protocol.ERR_PREAUTH_DENIED, Protocol.ACTION_LOGIN, remainingBefore, 0,
                    AuthFailureReason.PREAUTH_DENIED, 0, null, null);
        }

        boolean ok = PasswordHasher.verify(plain.password, target.passwordHash);
        if (!ok) {
            return wrongPassword(st, cfg, a, target, remainingBefore, lastAcceptedAt, now);
        }

        final String newHash;
        final long newPwdAt;
        if (cfg.autoUpgrade) {
            int storedCost = PasswordHasher.costOf(target.passwordHash);
            if (storedCost > 0 && storedCost < cfg.bcryptCost) {
                newHash = PasswordHasher.hash(plain.password, cfg.bcryptCost);
                newPwdAt = now;
            } else {
                newHash = null;
                newPwdAt = 0;
            }
        } else {
            newHash = null;
            newPwdAt = 0;
        }
        final boolean fMigration = migration;
        final boolean fMigToPremium = migrationToPremium;
        final boolean fRename = rename;
        final boolean fUpgrade = upgrade;
        final long expectedEpoch = target.sessionEpoch;
        final Account fTarget = target;

        LoginWrite lw = st.write(c -> doLoginSuccess(st, c, cfg, a, fTarget, fMigration, fMigToPremium, fRename, fUpgrade,
                newHash, newPwdAt, now));
        switch (lw.status) {
            case CREDENTIAL_CHANGED:
                return failure(Protocol.ERR_INVALID_PASSWORD, Protocol.ACTION_LOGIN, remainingBefore, 0, true, false, false,
                        AuthFailureReason.INVALID_PASSWORD, 0, 0, 0, true);
            case BANNED:
                return terminal(Protocol.ERR_ACCOUNT_TEMP_BANNED, Protocol.ACTION_LOGIN, 0, lw.banRemainingMs,
                        AuthFailureReason.ACCOUNT_TEMP_BANNED, 0, "TEMP_BAN", "account");
            case NAME_TAKEN:
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "rename_conflict");
            case UUID_IN_USE:
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_LOGIN, 0, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "uuid_conflict");
            case OK:
            default:
                break;
        }
        Account updated = lw.account;
        SubmitResult r = new SubmitResult();
        r.kind = SubmitResult.Kind.SUCCESS_PASSWORD;
        r.code = Protocol.OK;
        r.action = Protocol.ACTION_LOGIN;
        r.account = updated;
        r.method = AuthMethod.PASSWORD;
        r.remainingAttemptsAfter = 255;
        r.source = sourceOf(updated);
        r.renamed = lw.renamed;
        r.oldUsername = lw.oldUsername;
        if (fMigration) {
            pending.remove(a.usernameLower);
            r.auditEvent = "MIGRATION";
            r.auditAction = "auto_password";
            r.auditDetail = "oldSource=OFFLINE,newSource=" + updated.authSource + ",boundUuid=" + updated.uuid;
        } else if (lw.renamed) {
            r.auditEvent = "PREMIUM_RENAME";
            r.auditAction = null;
        }
        return r;
    }

    private static final class LoginWrite {
        enum Status { OK, CREDENTIAL_CHANGED, BANNED, NAME_TAKEN, UUID_IN_USE }

        Status status;
        Account account;
        boolean renamed;
        String oldUsername;
        long banRemainingMs;
    }

    private static LoginWrite doLoginSuccess(Storage st, Connection c, Config cfg, Arrival a, Account target,
                                             boolean migration, boolean migrationToPremium, boolean rename,
                                             boolean upgrade, String newHash, long newPwdAt, long now) throws SQLException {
        final String pfx = cfg.tablePrefix;
        boolean forUpdate = st.useForUpdate();
        LoginWrite out = new LoginWrite();
        Account cur = AccountDao.findById(c, pfx, target.id, forUpdate);
        if (cur == null || cur.passwordHash == null || !cur.passwordHash.equals(target.passwordHash)) {
            out.status = LoginWrite.Status.CREDENTIAL_CHANGED;
            return out;
        }
        if (cur.banUntil > now) {
            out.status = LoginWrite.Status.BANNED;
            out.banRemainingMs = cur.banUntil - now;
            return out;
        }
        if (rename) {
            if (AccountDao.nameTakenByOther(c, pfx, a.usernameLower, cur.id)) {
                out.status = LoginWrite.Status.NAME_TAKEN;
                return out;
            }
        }
        if (migration) {
            if (!cur.isOfflineSource() || cur.uuid != null) {
                out.status = LoginWrite.Status.CREDENTIAL_CHANGED;
                return out;
            }
            String newUuid = a.incomingUuid.toString();
            if (AccountDao.uuidTakenByOther(c, pfx, newUuid, cur.id)) {
                out.status = LoginWrite.Status.UUID_IN_USE;
                return out;
            }
            out.oldUsername = cur.usernameCanonical;
            cur.uuid = newUuid;
            cur.authSource = migrationToPremium ? "PREMIUM_VERIFIED" : "UNKNOWN";
            cur.usernameCanonical = a.username;
            cur.usernameLower = a.usernameLower;
            cur.offlineUuid = a.offlineUuid;
        } else {
            if (rename) {
                out.renamed = true;
                out.oldUsername = cur.usernameCanonical;
                if (AccountDao.offlineUuidTakenByOther(c, pfx, a.offlineUuid, cur.id)) {
                    out.status = LoginWrite.Status.NAME_TAKEN;
                    return out;
                }
                cur.usernameCanonical = a.username;
                cur.usernameLower = a.usernameLower;
                cur.offlineUuid = a.offlineUuid;
            }
            if (upgrade && cur.isUnknownSource()) {
                cur.authSource = "PREMIUM_VERIFIED";
            }
        }
        if (newHash != null) {
            cur.passwordHash = newHash;
            cur.passwordUpdatedAt = newPwdAt;
        }
        cur.lastLoginTime = now;
        cur.lastLoginIp = a.effectiveIp;
        cur.failedAttempts = 0;
        cur.firstFailTime = 0;
        cur.banUntil = 0;
        boolean issueSession = cfg.ipSessionEnabled && a.ipSessionAllowed && "OFFLINE".equals(cur.authSource);
        if (issueSession) {
            cur.sessionIp = a.effectiveIp;
            cur.sessionExpireTime = now + cfg.ipSessionTtlSeconds * 1000L;
        } else {
            cur.sessionIp = null;
            cur.sessionExpireTime = 0;
        }
        cur.sessionEpoch = cur.sessionEpoch + 1;
        cur.updatedAt = now;
        AccountDao.update(c, pfx, cur);
        out.status = LoginWrite.Status.OK;
        out.account = cur;
        return out;
    }

    private static SubmitResult wrongPassword(Storage st, Config cfg, Arrival a, Account target,
                                              int remainingBefore, long lastAcceptedAt, long now) {
        final String pfx = cfg.tablePrefix;
        final boolean countIp = cfg.ipBansEnabled && a.ipBanAllowed;
        AccountDao.FailureState fs = st.write(c -> AccountDao.recordFailure(c, pfx, st.useForUpdate(), target.id, true,
                a.effectiveIp, countIp, now,
                cfg.accountBanWindowSeconds * 1000L, cfg.accountBanThreshold, cfg.accountBanSeconds * 1000L,
                cfg.ipBanWindowSeconds * 1000L, cfg.ipBanThreshold, cfg.ipBanSeconds * 1000L));
        long accRemaining = fs.accountBanUntil > now ? fs.accountBanUntil - now : 0;
        long ipRemaining = fs.ipBanUntil > now ? fs.ipBanUntil - now : 0;
        int newRemaining = Math.max(0, remainingBefore - 1);
        if (accRemaining > 0) {
            SubmitResult r = terminal(Protocol.ERR_ACCOUNT_TEMP_BANNED, Protocol.ACTION_LOGIN, 0, accRemaining,
                    AuthFailureReason.ACCOUNT_TEMP_BANNED, fs.accountFailedAttempts, "TEMP_BAN", "account");
            r.banUntil = fs.accountBanUntil;
            return r;
        }
        if (ipRemaining > 0) {
            SubmitResult r = terminal(Protocol.ERR_IP_TEMP_BANNED, Protocol.ACTION_LOGIN, 0, ipRemaining,
                    AuthFailureReason.IP_TEMP_BANNED, fs.accountFailedAttempts, "TEMP_BAN", "ip");
            r.banUntil = fs.ipBanUntil;
            return r;
        }
        if (newRemaining <= 0) {
            SubmitResult r = failure(Protocol.ERR_INVALID_PASSWORD, Protocol.ACTION_LOGIN, 0, 0, false, true, true,
                    AuthFailureReason.INVALID_PASSWORD, fs.accountFailedAttempts, 0, 0);
            // RUNTIME §8's event enum has no LOGIN_FAILED: failed logins are ordinary server log lines,
            // only a triggered temporary ban produces an audit event (TEMP_BAN, handled above).
            return r;
        }
        long retry = clamp(cfg.minSubmitIntervalMs - (now - lastAcceptedAt), 0, 5000);
        return failure(Protocol.ERR_INVALID_PASSWORD, Protocol.ACTION_LOGIN, newRemaining, retry, true, false, false,
                AuthFailureReason.INVALID_PASSWORD, fs.accountFailedAttempts, 0, 0);
    }

    private static SubmitResult notRegistered(Storage st, Config cfg, Arrival a, int action,
                                              int remainingBefore, long now) {
        if (cfg.ipBansEnabled && a.ipBanAllowed) {
            final String pfx = cfg.tablePrefix;
            AccountDao.FailureState fs = st.write(c -> AccountDao.recordFailure(c, pfx, st.useForUpdate(), -1, false,
                    a.effectiveIp, true, now,
                    cfg.accountBanWindowSeconds * 1000L, cfg.accountBanThreshold, cfg.accountBanSeconds * 1000L,
                    cfg.ipBanWindowSeconds * 1000L, cfg.ipBanThreshold, cfg.ipBanSeconds * 1000L));
            if (fs.ipBanUntil > now) {
                SubmitResult r = terminal(Protocol.ERR_IP_TEMP_BANNED, action, remainingBefore, fs.ipBanUntil - now,
                        AuthFailureReason.IP_TEMP_BANNED, 0, "TEMP_BAN", "ip");
                r.banUntil = fs.ipBanUntil;
                return r;
            }
        }
        return failure(Protocol.ERR_NOT_REGISTERED, action, remainingBefore, 0, true, false, false,
                AuthFailureReason.NOT_REGISTERED, 0, Protocol.FORM_REGISTER, 0);
    }

    // ------------------------------------------------------------------ register

    private static SubmitResult processRegister(Storage st, Config cfg, Arrival a, PreAuthGate gate,
                                                Messages.AuthPlaintext plain, int remainingBefore,
                                                long lastAcceptedAt, long now) {
        final String pfx = cfg.tablePrefix;
        Account byName = st.read(c -> AccountDao.findByName(c, pfx, a.usernameLower, false));
        Account byUuid = (!a.offlineArrival && a.incomingUuid != null)
                ? st.read(c -> AccountDao.findByUuid(c, pfx, a.incomingUuid.toString(), false)) : null;

        boolean firstSet = false;
        boolean firstSetRename = false;
        Account target = null;
        if (byUuid != null && byUuid.isPremiumVerified() && !byUuid.hasPassword()
                && a.strongPremium && "REQUIRE_ALL".equals(cfg.premiumPolicy)) {
            if (!byUuid.usernameLower.equals(a.usernameLower)) {
                if (byName != null && byName.id != byUuid.id) {
                    return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_REGISTER, remainingBefore, 0,
                            AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "rename_conflict");
                }
                firstSetRename = true;
            }
            firstSet = true;
            target = byUuid;
        }

        if (firstSet) {
            if (!cfg.allowRegistration) {
                return failure(Protocol.ERR_REGISTER_DISABLED, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                        AuthFailureReason.REGISTER_DISABLED, 0, 0, 0);
            }
            if (target.banUntil > now) {
                return terminal(Protocol.ERR_ACCOUNT_TEMP_BANNED, Protocol.ACTION_REGISTER, 0, target.banUntil - now,
                        AuthFailureReason.ACCOUNT_TEMP_BANNED, target.failedAttempts, "TEMP_BAN", "account");
            }
            if (cfg.ipBansEnabled && a.ipBanAllowed) {
                long rem = st.read(c -> AccountDao.ipBanRemaining(c, pfx, a.effectiveIp, now));
                if (rem > 0) {
                    return terminal(Protocol.ERR_IP_TEMP_BANNED, Protocol.ACTION_REGISTER, 0, rem,
                            AuthFailureReason.IP_TEMP_BANNED, 0, "TEMP_BAN", "ip");
                }
            }
            int policyCode = checkNewPasswordPolicy(cfg, plain.password, plain.passwordBytes, a.username);
            if (policyCode != 0) {
                return failure(policyCode, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                        AuthFailureReason.PASSWORD_POLICY, 0, 0, 0);
            }
            if (!gate.allow(a.incomingUuid, a.username, AuthSource.PREMIUM_VERIFIED, AuthMethod.PASSWORD, true)) {
                return terminal(Protocol.ERR_PREAUTH_DENIED, Protocol.ACTION_REGISTER, remainingBefore, 0,
                        AuthFailureReason.PREAUTH_DENIED, 0, null, null);
            }
            final String hash = PasswordHasher.hash(plain.password, cfg.bcryptCost);
            final Account fSetTarget = target;
            final boolean fRename = firstSetRename;
            FirstSetWrite w = st.write(c -> doFirstSetPassword(st, c, cfg, a, fSetTarget, fRename, hash, now));
            if (w.status == FirstSetWrite.Status.NAME_TAKEN) {
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_REGISTER, remainingBefore, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "rename_conflict");
            }
            if (w.status == FirstSetWrite.Status.GONE) {
                return failure(Protocol.ERR_INVALID_PASSWORD, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                        AuthFailureReason.INVALID_PASSWORD, 0, 0, 0, true);
            }
            SubmitResult r = new SubmitResult();
            r.kind = SubmitResult.Kind.SUCCESS_PASSWORD;
            r.code = Protocol.OK;
            r.action = Protocol.ACTION_REGISTER;
            r.account = w.account;
            r.method = AuthMethod.PASSWORD;
            r.remainingAttemptsAfter = 255;
            r.source = sourceOf(w.account);
            r.renamed = w.renamed;
            r.oldUsername = w.oldUsername;
            if (w.renamed) {
                r.auditEvent = "PREMIUM_RENAME";
                r.auditAction = null;
            }
            return r;
        }

        if (byName != null) {
            if (!a.offlineArrival && (!byName.isOfflineSource() || byUuid != null)) {
                return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_REGISTER, remainingBefore, 0,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "uuid_conflict");
            }
            return failure(Protocol.ERR_ALREADY_REGISTERED, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                    AuthFailureReason.ALREADY_REGISTERED, 0, Protocol.FORM_LOGIN, 0);
        }
        if (byUuid != null) {
            // uuid bound to another account name
            return terminal(Protocol.ERR_IDENTITY_CONFLICT, Protocol.ACTION_REGISTER, remainingBefore, 0,
                    AuthFailureReason.IDENTITY_CONFLICT, 0, "IDENTITY_CONFLICT", "uuid_conflict");
        }
        if (!cfg.allowRegistration) {
            return failure(Protocol.ERR_REGISTER_DISABLED, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                    AuthFailureReason.REGISTER_DISABLED, 0, 0, 0);
        }
        boolean enforceIp = enforceIpLimit(cfg, a);
        if (enforceIp && cfg.maxAccountsPerIp > 0) {
            int count = st.read(c -> AccountDao.countByRegisterIp(c, pfx, a.effectiveIp));
            if (count >= cfg.maxAccountsPerIp) {
                return failure(Protocol.ERR_REGISTER_IP_LIMIT, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                        AuthFailureReason.REGISTER_IP_LIMIT, 0, 0, 0);
            }
        }
        int policyCode = checkNewPasswordPolicy(cfg, plain.password, plain.passwordBytes, a.username);
        if (policyCode != 0) {
            return failure(policyCode, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                    AuthFailureReason.PASSWORD_POLICY, 0, 0, 0);
        }
        AuthSource newSource = a.offlineArrival ? AuthSource.OFFLINE
                : (a.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN);
        if (!gate.allow(a.incomingUuid, a.username, newSource, AuthMethod.PASSWORD, true)) {
            return terminal(Protocol.ERR_PREAUTH_DENIED, Protocol.ACTION_REGISTER, remainingBefore, 0,
                    AuthFailureReason.PREAUTH_DENIED, 0, null, null);
        }
        final String hash = PasswordHasher.hash(plain.password, cfg.bcryptCost);
        InsertWrite iw = st.write(c -> doInsertAccount(st, c, cfg, a, hash, now, enforceIp));
        if (iw.status == InsertWrite.Status.IP_LIMIT) {
            return failure(Protocol.ERR_REGISTER_IP_LIMIT, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                    AuthFailureReason.REGISTER_IP_LIMIT, 0, 0, 0);
        }
        if (iw.status == InsertWrite.Status.ALREADY_EXISTS || iw.status == InsertWrite.Status.UUID_CONFLICT) {
            return failure(Protocol.ERR_ALREADY_REGISTERED, Protocol.ACTION_REGISTER, remainingBefore, 0, true, false, false,
                    AuthFailureReason.ALREADY_REGISTERED, 0, Protocol.FORM_LOGIN, 0);
        }
        SubmitResult r = new SubmitResult();
        r.code = Protocol.OK;
        r.action = Protocol.ACTION_REGISTER;
        r.account = iw.account;
        r.method = AuthMethod.PASSWORD;
        r.source = sourceOf(iw.account);
        r.registerEvent = true;
        r.failedAttempts = 0;
        if (cfg.autoLoginOnRegister) {
            r.kind = SubmitResult.Kind.REGISTERED_AND_LOGGED_IN;
            r.remainingAttemptsAfter = 255;
        } else {
            r.kind = SubmitResult.Kind.REGISTERED_ONLY;
            r.remainingAttemptsAfter = 255;
        }
        return r;
    }

    private static final class FirstSetWrite {
        enum Status { OK, GONE, NAME_TAKEN }

        Status status;
        Account account;
        boolean renamed;
        String oldUsername;
    }

    private static FirstSetWrite doFirstSetPassword(Storage st, Connection c, Config cfg, Arrival a,
                                                    Account target, boolean rename, String hash, long now) throws SQLException {
        final String pfx = cfg.tablePrefix;
        FirstSetWrite out = new FirstSetWrite();
        Account cur = AccountDao.findById(c, pfx, target.id, st.useForUpdate());
        if (cur == null || !cur.isPremiumVerified() || cur.hasPassword()) {
            out.status = FirstSetWrite.Status.GONE;
            return out;
        }
        if (rename && !cur.usernameLower.equals(a.usernameLower)) {
            if (AccountDao.nameTakenByOther(c, pfx, a.usernameLower, cur.id)
                    || AccountDao.offlineUuidTakenByOther(c, pfx, a.offlineUuid, cur.id)) {
                out.status = FirstSetWrite.Status.NAME_TAKEN;
                return out;
            }
            out.renamed = true;
            out.oldUsername = cur.usernameCanonical;
            cur.usernameCanonical = a.username;
            cur.usernameLower = a.usernameLower;
            cur.offlineUuid = a.offlineUuid;
        }
        cur.authSource = "PREMIUM_VERIFIED";
        cur.passwordHash = hash;
        cur.passwordUpdatedAt = now;
        cur.lastLoginTime = now;
        cur.lastLoginIp = a.effectiveIp;
        cur.failedAttempts = 0;
        cur.firstFailTime = 0;
        cur.banUntil = 0;
        cur.sessionIp = null;
        cur.sessionExpireTime = 0;
        cur.sessionEpoch = cur.sessionEpoch + 1;
        cur.updatedAt = now;
        AccountDao.update(c, pfx, cur);
        out.account = cur;
        out.status = FirstSetWrite.Status.OK;
        return out;
    }

    private static final class InsertWrite {
        enum Status { OK, ALREADY_EXISTS, IP_LIMIT, UUID_CONFLICT }

        Status status;
        Account account;
    }

    private static InsertWrite doInsertAccount(Storage st, Connection c, Config cfg, Arrival a,
                                               String hash, long now, boolean enforceIp) throws SQLException {
        final String pfx = cfg.tablePrefix;
        InsertWrite out = new InsertWrite();
        if (st.useForUpdate()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT meta_value FROM " + pfx + "meta WHERE meta_key = 'registration_gate' FOR UPDATE")) {
                ps.executeQuery().close();
            }
        }
        if (AccountDao.findByName(c, pfx, a.usernameLower, false) != null) {
            out.status = InsertWrite.Status.ALREADY_EXISTS;
            return out;
        }
        if (enforceIp && cfg.maxAccountsPerIp > 0) {
            int cnt = AccountDao.countByRegisterIp(c, pfx, a.effectiveIp);
            if (cnt >= cfg.maxAccountsPerIp) {
                out.status = InsertWrite.Status.IP_LIMIT;
                return out;
            }
        }
        Account na = new Account();
        na.usernameLower = a.usernameLower;
        na.usernameCanonical = a.username;
        na.uuid = a.offlineArrival ? null : (a.incomingUuid == null ? null : a.incomingUuid.toString());
        na.offlineUuid = a.offlineUuid;
        na.authSource = a.offlineArrival ? "OFFLINE" : (a.strongPremium ? "PREMIUM_VERIFIED" : "UNKNOWN");
        na.passwordHash = hash;
        na.registerIp = a.effectiveIp;
        na.registerTime = now;
        na.passwordUpdatedAt = now;
        na.updatedAt = now;
        boolean autoLogin = cfg.autoLoginOnRegister;
        if (autoLogin) {
            na.lastLoginTime = now;
            na.lastLoginIp = a.effectiveIp;
            na.sessionEpoch = 1;
            if (cfg.ipSessionEnabled && a.ipSessionAllowed && "OFFLINE".equals(na.authSource)) {
                na.sessionIp = a.effectiveIp;
                na.sessionExpireTime = now + cfg.ipSessionTtlSeconds * 1000L;
            }
        }
        try {
            long id = AccountDao.insert(c, pfx, na);
            na.id = id;
        } catch (SQLException e) {
            if (isUniqueViolation(e)) {
                out.status = InsertWrite.Status.ALREADY_EXISTS;
                return out;
            }
            throw e;
        }
        if (a.playerKey != null) {
            PendingRestoreDao.backfillAccount(c, pfx, a.playerKey, na.id, now);
        }
        out.account = na;
        out.status = InsertWrite.Status.OK;
        return out;
    }

    private static boolean isUniqueViolation(SQLException e) {
        String state = e.getSQLState();
        if (state != null && state.startsWith("23")) {
            return true;
        }
        String msg = e.getMessage();
        if (msg == null) {
            return false;
        }
        String m = msg.toLowerCase(Locale.ROOT);
        return m.contains("unique") || m.contains("duplicate entry");
    }

    // ------------------------------------------------------------------ password policy

    /**
     * New-password policy (REGISTER / first-set-password / change / admin register): length
     * (4/5) -> charset (6) -> equals username (7) -> weak list (8). LOGIN never calls this.
     */
    public static int checkNewPasswordPolicy(Config cfg, String password, byte[] passwordBytes, String username) {
        if (password == null) {
            password = "";
        }
        if (passwordBytes == null) {
            passwordBytes = password.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        if (passwordBytes.length < cfg.minPasswordLength) {
            return Protocol.ERR_PASSWORD_TOO_SHORT;
        }
        if (passwordBytes.length > cfg.maxPasswordLength) {
            return Protocol.ERR_PASSWORD_TOO_LONG;
        }
        if (!WhitelistRegex.matches(cfg.whitelistPattern, password)) {
            return Protocol.ERR_PASSWORD_CHARSET;
        }
        for (int i = 0; i < password.length(); i++) {
            if (Protocol.HARD_CHARSET.indexOf(password.charAt(i)) < 0) {
                return Protocol.ERR_PASSWORD_CHARSET;
            }
        }
        if (cfg.forbidUsername && username != null && password.equalsIgnoreCase(username)) {
            return Protocol.ERR_PASSWORD_EQUALS_USERNAME;
        }
        if (isWeak(cfg, password)) {
            return Protocol.ERR_PASSWORD_WEAK;
        }
        return 0;
    }

    public static boolean isWeak(Config cfg, String password) {
        if (cfg.weakPasswordBlacklist == null || cfg.weakPasswordBlacklist.isEmpty()) {
            return false;
        }
        return cfg.weakPasswordBlacklist.contains(password.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ helpers

    public static boolean enforceIpLimit(Config cfg, Arrival a) {
        if (cfg.maxAccountsPerIp <= 0) {
            return false;
        }
        if (!a.ipConfirmed) {
            return false;
        }
        if (a.viaTrustedProxy && !a.ipRegLimitAllowed) {
            return false;
        }
        return !a.ipWhitelisted;
    }

    public static AuthSource sourceOf(Account a) {
        if (a == null || a.authSource == null) {
            return AuthSource.UNKNOWN;
        }
        try {
            return AuthSource.valueOf(a.authSource);
        } catch (IllegalArgumentException e) {
            return AuthSource.UNKNOWN;
        }
    }

    private static long clamp(long v, long min, long max) {
        return Math.max(min, Math.min(max, v));
    }

    private static SubmitResult failure(int code, int action, int remainingAfter, long retryAfterMs, boolean rotate,
                                        boolean kick, boolean kickTooMany, AuthFailureReason reason, int failedAttempts,
                                        int newForm, long banRemainingMs) {
        return failure(code, action, remainingAfter, retryAfterMs, rotate, kick, kickTooMany, reason, failedAttempts,
                newForm, banRemainingMs, false);
    }

    private static SubmitResult failure(int code, int action, int remainingAfter, long retryAfterMs, boolean rotate,
                                        boolean kick, boolean kickTooMany, AuthFailureReason reason, int failedAttempts,
                                        int newForm, long banRemainingMs, boolean credentialsChanged) {
        SubmitResult r = new SubmitResult();
        r.kind = SubmitResult.Kind.FAILURE;
        r.code = code;
        r.action = action;
        r.remainingAttemptsAfter = remainingAfter;
        r.retryAfterMs = clamp(retryAfterMs, 0, 5000);
        r.rotate = rotate;
        r.kick = kick;
        r.kickTooMany = kickTooMany;
        r.failureReason = reason;
        r.failedAttempts = failedAttempts;
        r.newForm = newForm;
        r.banRemainingMs = banRemainingMs;
        r.credentialsChanged = credentialsChanged;
        return r;
    }

    private static SubmitResult terminal(int code, int action, int remainingAfter, long banRemainingMs,
                                         AuthFailureReason reason, int failedAttempts, String auditEvent, String auditAction) {
        SubmitResult r = new SubmitResult();
        r.kind = SubmitResult.Kind.FAILURE;
        r.code = code;
        r.action = action;
        r.remainingAttemptsAfter = remainingAfter;
        r.kick = true;
        r.rotate = false;
        r.banRemainingMs = Math.max(0, banRemainingMs);
        r.failureReason = reason;
        r.failedAttempts = failedAttempts;
        r.auditEvent = auditEvent;
        r.auditAction = auditAction;
        return r;
    }

    /** Used by admin/self-service commands to validate new passwords (same policy as registration). */
    public static int validateNewPassword(Config cfg, String password, String username) {
        return checkNewPasswordPolicy(cfg, password, password.getBytes(java.nio.charset.StandardCharsets.UTF_8), username);
    }

    /** Counts online-filtered purge batch helper (SCHEMA.md §11). */
    public static AccountDao.PurgeBatch purge(Storage st, Config cfg, long cutoff, long now, Set<String> onlineLower) {
        return st.write(c -> AccountDao.purgeBatch(c, cfg.tablePrefix, cutoff, now, onlineLower, 500));
    }

    /** Helper for admin unban: determine IP vs account outside (caller decides). */
    public static boolean unbanAccount(Storage st, Config cfg, String lower, long now) {
        return st.write(c -> AccountDao.unbanAccount(c, cfg.tablePrefix, lower, now));
    }

    public static boolean unbanIp(Storage st, Config cfg, String ip) {
        return st.write(c -> AccountDao.unbanIp(c, cfg.tablePrefix, ip));
    }

    /**
     * Hardening spec 1: registration failure codes that consume the shared per-connection attempt
     * budget (same budget as login). Infrastructure/state/usage errors are not counted.
     */
    public static boolean registerFailureCounts(int code) {
        switch (code) {
            case Protocol.ERR_PASSWORD_TOO_SHORT:
            case Protocol.ERR_PASSWORD_TOO_LONG:
            case Protocol.ERR_PASSWORD_CHARSET:
            case Protocol.ERR_PASSWORD_EQUALS_USERNAME:
            case Protocol.ERR_PASSWORD_WEAK:
            case Protocol.ERR_CONFIRM_MISMATCH:
            case Protocol.ERR_USERNAME_MISMATCH:
            case Protocol.ERR_ALREADY_REGISTERED:
            case Protocol.ERR_REGISTER_DISABLED:
            case Protocol.ERR_REGISTER_IP_LIMIT:
                return true;
            default:
                return false;
        }
    }

    /** Remaining shared attempt budget after a registration failure (counted codes decrement, floor 0). */
    public static int registerFailureRemaining(int remainingBefore, int code) {
        int r = Math.max(0, Math.min(255, remainingBefore));
        return registerFailureCounts(code) ? Math.max(0, r - 1) : r;
    }

}
