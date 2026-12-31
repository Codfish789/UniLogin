package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.core.ApiBridge;
import io.github.codfish789.unilogin.core.AuthLogic;
import io.github.codfish789.unilogin.core.AuthLogic.Arrival;
import io.github.codfish789.unilogin.core.AuthLogic.ArrivalPlan;
import io.github.codfish789.unilogin.core.AuthLogic.SubmitResult;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.PendingMigrations;
import io.github.codfish789.unilogin.crypto.PasswordHasher;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.storage.Account;
import io.github.codfish789.unilogin.storage.AccountDao;
import io.github.codfish789.unilogin.storage.Storage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Business logic tests (no Minecraft classes): arrival resolution, registration/login transactions,
 * policy, bans, conflict/migration, premium policies and IP limits against real SQLite.
 */
class AuthLogicFlowTest {
    private static final String IP = "203.0.113.10";

    private static final class Ctx {
        Storage storage;
        Config cfg;
        PendingMigrations pending = new PendingMigrations();
        AtomicBoolean allowPreAuth = new AtomicBoolean(true);
        AuthLogic.PreAuthGate gate = (id, name, source, method, reg) -> allowPreAuth.get();
    }

    private Ctx ctx(Path dir) {
        Config cfg = ConfigLoader.defaults();
        cfg.sqliteFile = "config/unilogin/auth.db";
        cfg.bcryptCost = 10;
        Storage s = new Storage(dir, cfg);
        assertTrue(s.init(), "storage init");
        Ctx c = new Ctx();
        c.storage = s;
        c.cfg = cfg;
        return c;
    }

    private static Arrival offline(String name, String ip) {
        Arrival a = new Arrival();
        a.username = name;
        a.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        a.offlineUuid = ApiBridge.offlineUuid(name).toString();
        a.incomingUuid = UUID.fromString(a.offlineUuid);
        a.playerKey = a.offlineUuid;
        a.offlineArrival = true;
        a.strongPremium = false;
        a.effectiveIp = ip;
        a.ipConfirmed = true;
        a.ipSessionAllowed = false;
        a.ipBanAllowed = true;
        a.ipRegLimitAllowed = true;
        a.ipWhitelisted = false;
        a.now = System.currentTimeMillis();
        return a;
    }

    private static Arrival premium(String name, String ip, boolean strong) {
        Arrival a = new Arrival();
        a.username = name;
        a.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        a.offlineUuid = ApiBridge.offlineUuid(name).toString();
        a.incomingUuid = UUID.nameUUIDFromBytes(("premium-uuid:" + name).getBytes(StandardCharsets.UTF_8));
        a.playerKey = a.incomingUuid.toString();
        a.offlineArrival = false;
        a.strongPremium = strong;
        a.effectiveIp = ip;
        a.ipConfirmed = true;
        a.ipSessionAllowed = false;
        a.ipBanAllowed = true;
        a.ipRegLimitAllowed = true;
        a.ipWhitelisted = false;
        a.now = System.currentTimeMillis();
        return a;
    }

    private static Messages.AuthPlaintext plain(String username, String password, int action) {
        Messages.AuthPlaintext p = new Messages.AuthPlaintext();
        p.username = username;
        p.password = password;
        p.passwordBytes = password.getBytes(StandardCharsets.UTF_8);
        p.action = action;
        return p;
    }

    private static SubmitResult submit(Ctx c, Arrival a, String password, int action, int remainingBefore) {
        return AuthLogic.processSubmit(c.storage, c.cfg, c.pending, a, c.gate, plain(a.username, password, action),
                action, remainingBefore, 0L, System.currentTimeMillis());
    }

    @Test
    void registerThenLoginThenWrongPasswordThenLogin(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            Arrival a = offline("Alice", IP);
            ArrivalPlan plan = AuthLogic.resolve(c.storage, c.cfg, a, c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_REGISTER, plan.kind);
            assertEquals(Protocol.FORM_REGISTER, plan.form);

            SubmitResult reg = submit(c, a, "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, reg.kind);
            assertEquals(Protocol.OK, reg.code);
            assertEquals(Protocol.ACTION_REGISTER, reg.action);
            assertEquals(AuthMethod.PASSWORD, reg.method);
            assertTrue(reg.registerEvent);
            assertEquals(AuthSource.OFFLINE, reg.source);
            Account acc = reg.account;
            assertNotNull(acc);
            assertNull(acc.uuid);
            assertEquals(a.offlineUuid, acc.offlineUuid);
            assertTrue(PasswordHasher.isWellFormed(acc.passwordHash));
            assertTrue(PasswordHasher.verify("Abcdef1!", acc.passwordHash));
            assertEquals(acc.registerTime, acc.lastLoginTime);
            assertEquals(1, acc.sessionEpoch);

            Arrival a2 = offline("Alice", IP);
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, AuthLogic.resolve(c.storage, c.cfg, a2, c.pending).kind);

            SubmitResult wrong = submit(c, a2, "WrongPass1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(SubmitResult.Kind.FAILURE, wrong.kind);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, wrong.code);
            assertEquals(2, wrong.remainingAttemptsAfter);
            assertEquals(AuthFailureReason.INVALID_PASSWORD, wrong.failureReason);
            assertEquals(1, wrong.failedAttempts);
            Account afterWrong = c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "alice", false));
            assertEquals(1, afterWrong.failedAttempts);

            SubmitResult ok = submit(c, a2, "Abcdef1!", Protocol.ACTION_LOGIN, 2);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, ok.kind);
            assertEquals(Protocol.OK, ok.code);
            assertEquals(Protocol.ACTION_LOGIN, ok.action);
            assertEquals(AuthMethod.PASSWORD, ok.method);
            assertEquals(AuthSource.OFFLINE, ok.source);
            assertEquals(0, ok.account.failedAttempts);
            assertEquals(2, ok.account.sessionEpoch);
            assertTrue(ok.account.lastLoginTime > 0);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void notRegisteredAndAlreadyRegisteredCodes(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            Arrival ghost = offline("Ghost", IP);
            SubmitResult r = submit(c, ghost, "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_NOT_REGISTERED, r.code);
            assertEquals(AuthFailureReason.NOT_REGISTERED, r.failureReason);
            assertEquals(Protocol.FORM_REGISTER, r.newForm);
            assertTrue(r.rotate);
            assertFalse(r.kick);

            Arrival alice = offline("Alice", IP);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, alice, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            SubmitResult again = submit(c, alice, "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            assertEquals(Protocol.ERR_ALREADY_REGISTERED, again.code);
            assertEquals(AuthFailureReason.ALREADY_REGISTERED, again.failureReason);
            assertEquals(Protocol.FORM_LOGIN, again.newForm);
            assertTrue(again.rotate);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void newPasswordPolicyOrderAndCodes(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            assertEquals(Protocol.ERR_PASSWORD_TOO_SHORT, submit(c, offline("Shorty", IP), "Abc12", Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_TOO_LONG, submit(c, offline("Longy", IP), "A".repeat(65), Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_CHARSET, submit(c, offline("Spacey", IP), "Abc 123", Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_CHARSET, submit(c, offline("Slashy", IP), "Abc/123", Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_CHARSET, submit(c, offline("Quoty", IP), "Abc\"123", Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_CHARSET, submit(c, offline("Unicode", IP), "Abc\u4e2d123", Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_EQUALS_USERNAME, submit(c, offline("Equals12", IP), "equals12", Protocol.ACTION_REGISTER, 3).code);
            assertEquals(Protocol.ERR_PASSWORD_WEAK, submit(c, offline("WeakUser", IP), "password", Protocol.ACTION_REGISTER, 3).code);
            // policy failures never create accounts nor count as password failures
            for (String n : new String[]{"Shorty", "Longy", "Spacey", "Slashy", "Quoty", "Unicode", "Equals12", "WeakUser"}) {
                assertNull(c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, n.toLowerCase(java.util.Locale.ROOT), false)), n);
            }
            // allowed 128-char password when maxLength is raised
            c.cfg.maxPasswordLength = 128;
            c.cfg.minPasswordLength = 6;
            String p128 = "A".repeat(127) + "!";
            SubmitResult r128 = submit(c, offline("Maxy", IP), p128, Protocol.ACTION_REGISTER, 3);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, r128.kind);
            assertTrue(PasswordHasher.verify(p128, r128.account.passwordHash));
            // 129 bytes > hard max is rejected
            assertEquals(Protocol.ERR_PASSWORD_TOO_LONG, submit(c, offline("OverMax", IP), "A".repeat(129), Protocol.ACTION_REGISTER, 3).code);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void loginNeverAppliesCurrentPasswordPolicyOnlyHash(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            Arrival a = offline("PolicyOld", IP);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, a, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            // tighten policy: old password would now fail length + charset; LOGIN must still verify the hash
            c.cfg.minPasswordLength = 12;
            c.cfg.maxPasswordLength = 32;
            c.cfg.whitelistRegex = "^[A-Za-z0-9]+$";
            c.cfg.whitelistPattern = Pattern.compile(c.cfg.whitelistRegex);
            Arrival a2 = offline("PolicyOld", IP);
            SubmitResult ok = submit(c, a2, "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, ok.kind, "LOGIN must not apply new-password policy");
            // empty password on LOGIN is a normal wrong-password failure (counts), not a policy error
            SubmitResult empty = submit(c, offline("PolicyOld", IP), "", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, empty.code);
            assertEquals(2, empty.remainingAttemptsAfter);
            // registration under tightened policy rejects the old-style password
            assertEquals(Protocol.ERR_PASSWORD_TOO_SHORT, submit(c, offline("TightNew", IP), "Abcdef1!", Protocol.ACTION_REGISTER, 3).code);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void accountBanAfterThresholdAndRejectOnNextJoin(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            c.cfg.accountBanThreshold = 2;
            c.cfg.accountBanWindowSeconds = 600;
            c.cfg.accountBanSeconds = 900;
            Arrival a = offline("BanUser", IP);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, a, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            SubmitResult first = submit(c, offline("BanUser", IP), "WrongPass1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, first.code);
            assertEquals(2, first.remainingAttemptsAfter);
            assertNull(first.auditEvent, "ordinary password failures must not emit a non-enum audit event (no LOGIN_FAILED)");
            long before = System.currentTimeMillis();
            SubmitResult second = submit(c, offline("BanUser", IP), "WrongPass1!", Protocol.ACTION_LOGIN, 2);
            assertEquals(SubmitResult.Kind.FAILURE, second.kind);
            assertEquals(Protocol.ERR_ACCOUNT_TEMP_BANNED, second.code);
            assertEquals(AuthFailureReason.ACCOUNT_TEMP_BANNED, second.failureReason);
            assertEquals("TEMP_BAN", second.auditEvent, "threshold-triggered ban is the only auth failure with an audit event");
            assertEquals("account", second.auditAction);
            assertTrue(second.kick);
            assertFalse(second.kickTooMany);
            assertTrue(second.banRemainingMs > 0 && second.banRemainingMs <= 900_000L);
            assertTrue(second.banRemainingMs >= 900_000L - (System.currentTimeMillis() - before) - 50L);
            Account acc = c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "banuser", false));
            assertEquals(2, acc.failedAttempts);
            assertTrue(acc.banUntil > System.currentTimeMillis());
            // banned at join: rejected before any challenge
            ArrivalPlan plan = AuthLogic.resolve(c.storage, c.cfg, offline("BanUser", IP), c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, plan.kind);
            assertEquals(AuthFailureReason.ACCOUNT_TEMP_BANNED, plan.failureReason);
            assertEquals("unilogin.kick.accountTempBanned", plan.kickKey);
            assertTrue(plan.banRemainingMs > 0);
            // even the correct password is rejected while banned (no verification)
            SubmitResult banned = submit(c, offline("BanUser", IP), "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_ACCOUNT_TEMP_BANNED, banned.code);
            assertTrue(banned.kick);
            // unban restores login
            c.storage.write(conn -> AccountDao.unbanAccount(conn, c.cfg.tablePrefix, "banuser", System.currentTimeMillis()));
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, submit(c, offline("BanUser", IP), "Abcdef1!", Protocol.ACTION_LOGIN, 3).kind);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void tooManyAttemptsKicksWithCode25AfterAuthResult1(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            c.cfg.accountBanThreshold = 50;
            Arrival a = offline("Kicky", IP);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, a, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            SubmitResult r1 = submit(c, offline("Kicky", IP), "WrongPass1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, r1.code);
            assertEquals(2, r1.remainingAttemptsAfter);
            assertFalse(r1.kick);
            assertTrue(r1.rotate);
            SubmitResult r2 = submit(c, offline("Kicky", IP), "WrongPass1!", Protocol.ACTION_LOGIN, 2);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, r2.code);
            assertEquals(1, r2.remainingAttemptsAfter);
            assertFalse(r2.kick);
            SubmitResult r3 = submit(c, offline("Kicky", IP), "WrongPass1!", Protocol.ACTION_LOGIN, 1);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, r3.code, "last failure is still an AuthResult(1, remainingAttempts=0)");
            assertEquals(0, r3.remainingAttemptsAfter);
            assertTrue(r3.kickTooMany, "then a KICK(25) follows");
            assertTrue(r3.kick);
            assertEquals(0, r3.banRemainingMs);
            assertNull(r3.auditEvent, "KICK(25) without a ban must not emit LOGIN_FAILED or any non-enum audit event");
            // all three attempts counted in the account window
            Account acc = c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "kicky", false));
            assertEquals(3, acc.failedAttempts);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void ipBanDimensionCountsNotRegisteredAndRejectsJoin(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            c.cfg.ipBansEnabled = true;
            c.cfg.ipBanThreshold = 2;
            c.cfg.ipBanSeconds = 900;
            Arrival ghost = offline("Ghost", IP);
            SubmitResult r1 = submit(c, ghost, "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_NOT_REGISTERED, r1.code);
            SubmitResult r2 = submit(c, offline("Ghost", IP), "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_IP_TEMP_BANNED, r2.code);
            assertEquals(AuthFailureReason.IP_TEMP_BANNED, r2.failureReason);
            assertEquals("TEMP_BAN", r2.auditEvent);
            assertEquals("ip", r2.auditAction);
            assertTrue(r2.kick);
            assertTrue(r2.banRemainingMs > 0);
            ArrivalPlan plan = AuthLogic.resolve(c.storage, c.cfg, offline("Anyone", IP), c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, plan.kind);
            assertEquals(AuthFailureReason.IP_TEMP_BANNED, plan.failureReason);
            // other IP unaffected
            ArrivalPlan other = AuthLogic.resolve(c.storage, c.cfg, offline("Anyone", "198.51.100.9"), c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_REGISTER, other.kind);
            // IP dimension disabled by default: unknown-user failures never write ip_bans
            Config cfg2 = ConfigLoader.defaults();
            assertEquals(false, cfg2.ipBansEnabled);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void ipRegistrationLimitAndWhitelist(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            c.cfg.maxAccountsPerIp = 1;
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN,
                    submit(c, offline("FirstOne", IP), "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            SubmitResult limited = submit(c, offline("SecondOne", IP), "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            assertEquals(Protocol.ERR_REGISTER_IP_LIMIT, limited.code);
            assertEquals(AuthFailureReason.REGISTER_IP_LIMIT, limited.failureReason);
            assertTrue(limited.rotate);
            assertNull(c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "secondone", false)));
            // different IP allowed
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN,
                    submit(c, offline("ThirdOne", "198.51.100.7"), "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            // whitelist bypass
            Arrival wl = offline("WhiteOne", IP);
            wl.ipWhitelisted = true;
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, wl, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            // loopback / unconfirmed IP: limit not enforced
            Arrival lo = offline("LoopOne", "127.0.0.1");
            lo.ipConfirmed = false;
            lo.ipRegLimitAllowed = false;
            lo.ipBanAllowed = false;
            lo.ipSessionAllowed = false;
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, lo, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            Arrival lo2 = offline("LoopTwo", "127.0.0.1");
            lo2.ipConfirmed = false;
            lo2.ipRegLimitAllowed = false;
            lo2.ipBanAllowed = false;
            lo2.ipSessionAllowed = false;
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, lo2, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void conflictDenyThenRequireMigrationWithOldPassword(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            Arrival off = offline("Carol", IP);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, off, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            Arrival prem = premium("Carol", IP, false);
            // default DENY_CONFLICT
            ArrivalPlan denied = AuthLogic.resolve(c.storage, c.cfg, prem, c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, denied.kind);
            assertEquals(AuthFailureReason.IDENTITY_CONFLICT, denied.failureReason);
            assertEquals("unilogin.kick.identityConflict", denied.kickKey);
            assertNotNull(c.pending.peek("carol", System.currentTimeMillis(), 30), "pending migration recorded");
            // REQUIRE_MIGRATION: old password still required, then binds the non-offline UUID
            c.cfg.conflictPolicy = "REQUIRE_MIGRATION";
            ArrivalPlan plan = AuthLogic.resolve(c.storage, c.cfg, prem, c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, plan.kind);
            assertTrue(plan.migration);
            assertFalse(plan.migrationToPremium);
            SubmitResult wrong = submit(c, prem, "WrongPass1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_INVALID_PASSWORD, wrong.code);
            SubmitResult ok = submit(c, premium("Carol", IP, false), "Abcdef1!", Protocol.ACTION_LOGIN, 2);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, ok.kind);
            Account migrated = c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "carol", false));
            assertEquals(prem.incomingUuid.toString(), migrated.uuid);
            assertEquals("UNKNOWN", migrated.authSource, "non-strong arrival migrates to UNKNOWN");
            assertTrue(PasswordHasher.verify("Abcdef1!", migrated.passwordHash), "old password preserved");
            assertNull(c.pending.peek("carol", System.currentTimeMillis(), 30), "pending entry consumed");
            // now bound account: password login still works, offline arrival is rejected
            ArrivalPlan again = AuthLogic.resolve(c.storage, c.cfg, premium("Carol", IP, false), c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, again.kind);
            ArrivalPlan offlineBlocked = AuthLogic.resolve(c.storage, c.cfg, offline("Carol", IP), c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, offlineBlocked.kind);
            assertEquals(AuthFailureReason.PREMIUM_BOUND_OFFLINE, offlineBlocked.failureReason);
            assertEquals("unilogin.kick.premiumBoundOffline", offlineBlocked.kickKey);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD,
                    submit(c, premium("Carol", IP, false), "Abcdef1!", Protocol.ACTION_LOGIN, 3).kind);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void unknownRegistrationAndBoundNonOfflineConflict(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            Arrival dave = premium("Dave", IP, false);
            ArrivalPlan p = AuthLogic.resolve(c.storage, c.cfg, dave, c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_REGISTER, p.kind);
            SubmitResult reg = submit(c, dave, "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, reg.kind);
            assertEquals(AuthSource.UNKNOWN, reg.source);
            Account acc = c.storage.read(conn -> AccountDao.findByUuid(conn, c.cfg.tablePrefix, dave.incomingUuid.toString(), false));
            assertNotNull(acc);
            assertEquals("UNKNOWN", acc.authSource);
            assertEquals(dave.incomingUuid.toString(), acc.uuid);
            assertTrue(acc.hasPassword());
            // same non-offline uuid logs in with password
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, AuthLogic.resolve(c.storage, c.cfg, premium("Dave", IP, false), c.pending).kind);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, submit(c, premium("Dave", IP, false), "Abcdef1!", Protocol.ACTION_LOGIN, 3).kind);
            // another non-offline UUID claiming the same name is a conflict
            Arrival otherUuid = premium("Dave", IP, false);
            otherUuid.incomingUuid = UUID.nameUUIDFromBytes("other-premium-uuid".getBytes(StandardCharsets.UTF_8));
            ArrivalPlan conflict = AuthLogic.resolve(c.storage, c.cfg, otherUuid, c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, conflict.kind);
            assertEquals(AuthFailureReason.IDENTITY_CONFLICT, conflict.failureReason);
            // offline arrival with the bound name is rejected
            ArrivalPlan off = AuthLogic.resolve(c.storage, c.cfg, offline("Dave", IP), c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, off.kind);
            assertEquals(AuthFailureReason.PREMIUM_BOUND_OFFLINE, off.failureReason);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void premiumPoliciesAndFirstSetPassword(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            // no account + strong premium + AUTO_PASS => auto provision plan
            ArrivalPlan plan = AuthLogic.resolve(c.storage, c.cfg, premium("Eve", IP, true), c.pending);
            assertEquals(ArrivalPlan.Kind.AUTO_PREMIUM, plan.kind);
            assertTrue(plan.autoProvision);
            assertTrue(plan.strongPremium);
            // REQUIRE_ALL with no account => first set password plan (account provisioned by AuthManager)
            c.cfg.premiumPolicy = "REQUIRE_ALL";
            ArrivalPlan first = AuthLogic.resolve(c.storage, c.cfg, premium("Eve", IP, true), c.pending);
            assertEquals(ArrivalPlan.Kind.FIRST_SET_PASSWORD, first.kind);
            assertTrue(first.autoProvision);
            // insert the auto-provisioned premium account (NULL password)
            Account ev = new Account();
            ev.usernameLower = "eve";
            ev.usernameCanonical = "Eve";
            ev.uuid = premium("Eve", IP, true).incomingUuid.toString();
            ev.offlineUuid = ApiBridge.offlineUuid("Eve").toString();
            ev.authSource = "PREMIUM_VERIFIED";
            ev.passwordHash = null;
            ev.registerIp = IP;
            ev.registerTime = System.currentTimeMillis();
            ev.updatedAt = ev.registerTime;
            long eveId = c.storage.write(conn -> AccountDao.insert(conn, c.cfg.tablePrefix, ev));
            ev.id = eveId;
            // REQUIRE_ALL + NULL hash => first-set-password; REGISTER action sets it without creating a new row
            ArrivalPlan p2 = AuthLogic.resolve(c.storage, c.cfg, premium("Eve", IP, true), c.pending);
            assertEquals(ArrivalPlan.Kind.FIRST_SET_PASSWORD, p2.kind);
            assertFalse(p2.autoProvision);
            SubmitResult set = submit(c, premium("Eve", IP, true), "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, set.kind);
            assertFalse(set.registerEvent, "first-set-password does not create a new account");
            Account eveAfter = c.storage.read(conn -> AccountDao.findById(conn, c.cfg.tablePrefix, eveId, false));
            assertEquals("PREMIUM_VERIFIED", eveAfter.authSource);
            assertTrue(PasswordHasher.verify("Abcdef1!", eveAfter.passwordHash));
            int regCount = c.storage.<Integer>read(conn -> AccountDao.countByRegisterIp(conn, c.cfg.tablePrefix, IP));
            assertEquals(0, regCount, "only OFFLINE/UNKNOWN registrations count; a premium first-set-password does not");
            // REQUIRE_ALL with hash => password login
            ArrivalPlan p3 = AuthLogic.resolve(c.storage, c.cfg, premium("Eve", IP, true), c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, p3.kind);
            // OPTIONAL with hash => password login; with NULL hash => auto
            c.cfg.premiumPolicy = "PREMIUM_OPTIONAL";
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, AuthLogic.resolve(c.storage, c.cfg, premium("Eve", IP, true), c.pending).kind);
            // AUTO_PASS with hash => auto (existing account, no provision)
            c.cfg.premiumPolicy = "PREMIUM_AUTO_PASS";
            ArrivalPlan auto = AuthLogic.resolve(c.storage, c.cfg, premium("Eve", IP, true), c.pending);
            assertEquals(ArrivalPlan.Kind.AUTO_PREMIUM, auto.kind);
            assertFalse(auto.autoProvision);
            // non-strong arrival with NULL hash => identity conflict (no credentials)
            Account frank = new Account();
            frank.usernameLower = "frank";
            frank.usernameCanonical = "Frank";
            frank.uuid = premium("Frank", IP, false).incomingUuid.toString();
            frank.offlineUuid = ApiBridge.offlineUuid("Frank").toString();
            frank.authSource = "PREMIUM_VERIFIED";
            frank.registerIp = IP;
            frank.registerTime = System.currentTimeMillis();
            frank.updatedAt = frank.registerTime;
            c.storage.write(conn -> AccountDao.insert(conn, c.cfg.tablePrefix, frank));
            ArrivalPlan fr = AuthLogic.resolve(c.storage, c.cfg, premium("Frank", IP, false), c.pending);
            assertEquals(ArrivalPlan.Kind.REJECT, fr.kind);
            assertEquals(AuthFailureReason.IDENTITY_CONFLICT, fr.failureReason);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void preAuthCancellationAbortsWithoutCountingOrWriting(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            c.allowPreAuth.set(false);
            Arrival a = offline("Cancelled", IP);
            SubmitResult reg = submit(c, a, "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            assertEquals(Protocol.ERR_PREAUTH_DENIED, reg.code);
            assertEquals(AuthFailureReason.PREAUTH_DENIED, reg.failureReason);
            assertTrue(reg.kick);
            assertNull(c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "cancelled", false)));
            // login attempt cancelled: no failure count, no success
            c.allowPreAuth.set(true);
            Arrival okUser = offline("PreUser", IP);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, okUser, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            c.allowPreAuth.set(false);
            SubmitResult denied = submit(c, offline("PreUser", IP), "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(Protocol.ERR_PREAUTH_DENIED, denied.code);
            assertEquals(0, c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "preuser", false)).failedAttempts);
        } finally {
            c.storage.close();
        }
    }

    @Test
    void ipSessionIsNotIssuedByDefaultAndIssuedOnlyForOfflinePasswordSuccess(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            // default disabled
            Arrival a = offline("SessionUser", IP);
            SubmitResult reg = submit(c, a, "Abcdef1!", Protocol.ACTION_REGISTER, 3);
            Account acc = reg.account;
            assertNull(acc.sessionIp);
            assertEquals(0, acc.sessionExpireTime);
            // enable IP session: next PASSWORD success issues it
            c.cfg.ipSessionEnabled = true;
            c.cfg.ipSessionTtlSeconds = 1800;
            Arrival a2 = offline("SessionUser", IP);
            a2.ipSessionAllowed = true;
            SubmitResult ok = submit(c, a2, "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, ok.kind);
            assertNotNull(ok.account.sessionIp);
            assertEquals(IP, ok.account.sessionIp);
            assertTrue(ok.account.sessionExpireTime > System.currentTimeMillis());
            // a subsequent ipSessionPlan is offered for the same IP and offline arrival
            Arrival a3 = offline("SessionUser", IP);
            a3.ipSessionAllowed = true;
            ArrivalPlan ipPlan = AuthLogic.ipSessionPlan(c.storage, c.cfg, a3);
            assertNotNull(ipPlan);
            assertEquals(ArrivalPlan.Kind.AUTO_IP_SESSION, ipPlan.kind);
            // different IP => no plan
            Arrival a4 = offline("SessionUser", "198.51.100.20");
            a4.ipSessionAllowed = true;
            assertNull(AuthLogic.ipSessionPlan(c.storage, c.cfg, a4));
            // loopback/unconfirmed => no plan
            Arrival a5 = offline("SessionUser", "127.0.0.1");
            a5.ipConfirmed = false;
            a5.ipSessionAllowed = false;
            assertNull(AuthLogic.ipSessionPlan(c.storage, c.cfg, a5));
            // IP session disabled again => no plan
            c.cfg.ipSessionEnabled = false;
            assertNull(AuthLogic.ipSessionPlan(c.storage, c.cfg, a3));
        } finally {
            c.storage.close();
        }
    }

    @Test
    void emptyPasswordRegistrationIsPolicyFailureAndNotCounted(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            Arrival a = offline("EmptyPw", IP);
            SubmitResult r = submit(c, a, "", Protocol.ACTION_REGISTER, 3);
            assertEquals(Protocol.ERR_PASSWORD_TOO_SHORT, r.code);
            assertFalse(r.kick);
            assertTrue(r.rotate);
            assertNull(c.storage.read(conn -> AccountDao.findByName(conn, c.cfg.tablePrefix, "emptypw", false)));
        } finally {
            c.storage.close();
        }
    }

    @Test
    void strongPremiumUpgradeOfUnknownAccountOnPasswordLogin(@TempDir Path dir) {
        Ctx c = ctx(dir);
        try {
            // register UNKNOWN with password via non-strong non-offline arrival
            Arrival unknown = premium("Gina", IP, false);
            assertEquals(SubmitResult.Kind.REGISTERED_AND_LOGGED_IN, submit(c, unknown, "Abcdef1!", Protocol.ACTION_REGISTER, 3).kind);
            // later arrives strong: AUTO_PASS => auto plan with upgrade flag
            Arrival strong = premium("Gina", IP, true);
            ArrivalPlan plan = AuthLogic.resolve(c.storage, c.cfg, strong, c.pending);
            assertEquals(ArrivalPlan.Kind.AUTO_PREMIUM, plan.kind);
            assertTrue(plan.upgradeToPremium);
            // under REQUIRE_ALL, password login upgrades source to PREMIUM_VERIFIED
            c.cfg.premiumPolicy = "REQUIRE_ALL";
            ArrivalPlan p = AuthLogic.resolve(c.storage, c.cfg, premium("Gina", IP, true), c.pending);
            assertEquals(ArrivalPlan.Kind.LOCK_LOGIN, p.kind);
            assertTrue(p.upgradeToPremium);
            SubmitResult ok = submit(c, premium("Gina", IP, true), "Abcdef1!", Protocol.ACTION_LOGIN, 3);
            assertEquals(SubmitResult.Kind.SUCCESS_PASSWORD, ok.kind);
            assertEquals("PREMIUM_VERIFIED", ok.account.authSource);
        } finally {
            c.storage.close();
        }
    }
}
