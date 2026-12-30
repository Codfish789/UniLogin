package io.github.codfish789.unilogin.core.db;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.security.PasswordHasher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseTest {
    @TempDir
    Path tmp;

    private UniLoginConfig.Storage storage(String type, String path) throws Exception {
        String json;
        if ("SQLITE".equals(type)) {
            json = "{\"configVersion\":1,\"storage\":{\"type\":\"SQLITE\",\"sqlite\":{\"file\":\"" + path.replace("\\", "/") + "\"}}}";
        } else if ("H2".equals(type)) {
            json = "{\"configVersion\":1,\"storage\":{\"type\":\"H2\",\"h2\":{\"file\":\"" + path.replace("\\", "/") + "\"}}}";
        } else {
            json = "{\"configVersion\":1,\"storage\":{\"type\":\"" + type + "\",\"jdbc\":{\"url\":\"" + path + "\",\"username\":\"u\"}}}";
        }
        Path f = Files.createTempFile(tmp, "cfg", ".json");
        Files.writeString(f, json, StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult r = UniLoginConfig.load(f, null, false);
        assertFalse(r.fatal);
        assertEquals(type, r.config.storage.type);
        if ("SQLITE".equals(type) || "H2".equals(type)) {
            String selected = "H2".equals(type) ? r.config.storage.h2File : r.config.storage.sqliteFile;
            assertEquals(path.replace('\\', '/'), selected, "embedded tests must stay in the temporary directory");
        }
        return r.config.storage;
    }

    private Database open(UniLoginConfig.Storage s) throws Exception {
        Database db = new Database(s, s1 -> { }, s1 -> { });
        db.init();
        return db;
    }

    private static String offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static Database.RegisterParams reg(String name, String source, String uuid, String hash, String ip) {
        Database.RegisterParams p = new Database.RegisterParams();
        p.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        p.usernameCanonical = name;
        p.uuid = uuid;
        p.offlineUuid = offlineUuid(name);
        p.authSource = source;
        p.passwordHash = hash;
        p.registerIp = ip;
        p.now = 10_000L;
        p.maxAccountsPerIp = 3;
        p.ipLimitApplies = true;
        p.autoLogin = false;
        return p;
    }

    @Test
    void sqliteSchemaCrudAndLogin() throws Exception {
        Path dbFile = tmp.resolve("data/unilogin.db");
        UniLoginConfig.Storage s = storage("SQLITE", dbFile.toString());
        Database db = open(s);
        try {
            assertTrue(db.isReady());
            // schema tables + meta
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile); Statement st = c.createStatement()) {
                Set<String> tables = new HashSet<>();
                try (ResultSet rs = st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'")) {
                    while (rs.next()) {
                        tables.add(rs.getString(1));
                    }
                }
                assertTrue(tables.containsAll(List.of("unilogin_meta", "unilogin_accounts", "unilogin_ip_bans", "unilogin_pending_restore")), tables.toString());
                try (ResultSet rs = st.executeQuery("SELECT meta_value FROM unilogin_meta WHERE meta_key='schema_version'")) {
                    assertTrue(rs.next());
                    assertEquals("1", rs.getString(1));
                }
                try (ResultSet rs = st.executeQuery("PRAGMA journal_mode")) {
                    assertTrue(rs.next());
                    assertEquals("wal", rs.getString(1).toLowerCase());
                }
                // idempotent re-open does not fail and keeps data
            }
            assertNull(db.findAccountByUsernameLower("alice"));
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            Database.RegisterResult r = db.register(reg("Alice", "OFFLINE", null, hash, "203.0.113.9"));
            assertEquals(ResultCode.OK, r.code);
            assertTrue(r.accountId > 0);
            assertNotNull(r.account);
            assertEquals("Alice", r.account.usernameCanonical);
            assertEquals("alice", r.account.usernameLower);
            assertNull(r.account.uuid);
            assertEquals(offlineUuid("Alice"), r.account.offlineUuid);
            assertEquals("OFFLINE", r.account.authSource);
            assertEquals(0, r.account.lastLoginTime);
            assertEquals(0, r.account.sessionExpireTime);

            // duplicate rejected by unique index; original untouched
            Database.RegisterResult dup = db.register(reg("ALICE", "OFFLINE", null, hash, "203.0.113.9"));
            assertEquals(ResultCode.ERR_ALREADY_REGISTERED, dup.code);
            assertEquals(r.accountId, db.findAccountByUsernameLower("alice").id);

            // login success clears failures, updates last login, bumps epoch, no session (not granted)
            Database.FailureParams fp = failParams(r.accountId, "203.0.113.9", false, 5, 600_000L, 900_000L, 10_000L);
            Database.FailureOutcome fo = db.recordFailure(fp);
            assertEquals(1, fo.failedAttempts);
            assertEquals(1, db.findAccountById(r.accountId).failedAttempts);

            Database.LoginParams lp = new Database.LoginParams();
            lp.accountId = r.accountId;
            lp.expectedPasswordHash = hash;
            lp.expectedSource = "OFFLINE";
            lp.now = 20_000L;
            lp.ip = "203.0.113.9";
            lp.grantIpSession = false;
            Database.LoginResult lr = db.completeLogin(lp);
            assertEquals(Database.AccountStatus.OK, lr.status);
            assertEquals(20_000L, lr.account.lastLoginTime);
            assertEquals("203.0.113.9", lr.account.lastLoginIp);
            assertEquals(0, lr.account.failedAttempts);
            assertEquals(0, lr.account.firstFailTime);
            assertEquals(0, lr.account.banUntil);
            assertNull(lr.account.sessionIp);
            assertEquals(0, lr.account.sessionExpireTime);
            assertEquals(1, lr.account.sessionEpoch);

            // stale hash verification must not pass (concurrent password change)
            Database.LoginParams stale = new Database.LoginParams();
            stale.accountId = r.accountId;
            stale.expectedPasswordHash = "some-old-hash";
            stale.now = 21_000L;
            stale.ip = "203.0.113.9";
            assertEquals(Database.AccountStatus.HASH_CHANGED, db.completeLogin(stale).status);

            // session issuance only when granted
            Database.LoginParams sess = new Database.LoginParams();
            sess.accountId = r.accountId;
            sess.expectedPasswordHash = hash;
            sess.now = 22_000L;
            sess.ip = "203.0.113.9";
            sess.grantIpSession = true;
            sess.sessionExpireTime = 1_822_000L;
            Database.LoginResult sl = db.completeLogin(sess);
            assertEquals(Database.AccountStatus.OK, sl.status);
            assertEquals("203.0.113.9", sl.account.sessionIp);
            assertEquals(1_822_000L, sl.account.sessionExpireTime);
            assertEquals(2, sl.account.sessionEpoch);

            // logout clears session and bumps epoch
            assertTrue(db.clearSession(r.accountId, 23_000L));
            Database.AccountRecord afterLogout = db.findAccountById(r.accountId);
            assertNull(afterLogout.sessionIp);
            assertEquals(0, afterLogout.sessionExpireTime);
            assertEquals(3, afterLogout.sessionEpoch);
        } finally {
            db.shutdown();
        }

        // Reopen: data persisted after clean shutdown (checkpointed WAL)
        Database db2 = open(s);
        try {
            Database.AccountRecord acc = db2.findAccountByUsernameLower("alice");
            assertNotNull(acc);
            assertEquals(22_000L, acc.lastLoginTime);
            assertEquals("OFFLINE", acc.authSource);
        } finally {
            db2.shutdown();
        }
    }

    private static Database.FailureParams failParams(Long accountId, String ip, boolean ipEnabled, int threshold,
                                                     long windowMs, long banMs, long now) {
        Database.FailureParams fp = new Database.FailureParams();
        fp.accountId = accountId;
        fp.ip = ip;
        fp.accountEnabled = true;
        fp.ipEnabled = ipEnabled;
        fp.accountThreshold = threshold;
        fp.accountWindowMs = windowMs;
        fp.accountBanMs = banMs;
        // In the ban-dimension test (account threshold 3) the IP threshold is 5.
        fp.ipThreshold = threshold == 3 ? 5 : threshold;
        fp.ipWindowMs = windowMs;
        fp.ipBanMs = banMs;
        fp.now = now;
        return fp;
    }

    @Test
    void nextFailureWindowBanAndExpiry() {
        // first failure starts the window
        long[] a = Database.nextFailure(0, 0, 0, 1000, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{1, 1000, 0}, a);
        a = Database.nextFailure(1, 1000, 0, 2000, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{2, 1000, 0}, a);
        a = Database.nextFailure(2, 1000, 0, 3000, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{3, 1000, 903_000}, a, "threshold triggers ban = now + banMs");
        // in-window failures count; window expiry restarts at 1
        a = Database.nextFailure(2, 1000, 0, 1000 + 600_000, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{3, 1000, 1000 + 600_000 + 900_000}, a, "exact window boundary still in window (now - firstFail > window)");
        a = Database.nextFailure(2, 1000, 0, 1000 + 600_001, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{1, 1000 + 600_001, 0}, a, "window expired -> restart at 1");
        // while banned: unchanged
        a = Database.nextFailure(5, 1000, 5_000_000, 4_000_000, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{5, 1000, 5_000_000}, a);
        // after ban expiry: lazy reset then count this failure as 1
        a = Database.nextFailure(5, 1000, 5_000_000, 5_000_000, 600_000, 3, 900_000);
        assertArrayEquals(new long[]{1, 5_000_000, 0}, a);
    }

    @Test
    void failureCountersBanAndIpDimension() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("ban.db").toString());
        Database db = open(s);
        try {
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            Database.RegisterResult r = db.register(reg("Bob", "OFFLINE", null, hash, "198.51.100.7"));
            assertEquals(ResultCode.OK, r.code);
            long id = r.accountId;

            // account threshold 3, ip threshold 5; each failure counts in both dimensions
            for (int i = 1; i <= 2; i++) {
                Database.FailureOutcome o = db.recordFailure(failParams(id, "198.51.100.7", true, 3, 600_000L, 900_000L, 100_000L * i));
                assertEquals(i, o.failedAttempts);
                assertEquals(0, o.accountBanUntil);
                assertEquals(0, o.ipBanUntil);
            }
            // success clears account failures but NOT IP failures
            Database.LoginParams lp = new Database.LoginParams();
            lp.accountId = id;
            lp.expectedPasswordHash = hash;
            lp.now = 250_000L;
            lp.ip = "198.51.100.7";
            assertEquals(Database.AccountStatus.OK, db.completeLogin(lp).status);
            assertEquals(0, db.findAccountById(id).failedAttempts);

            // after success, IP still has 2 failures under its window (window 600s from 100s) -> 3rd at 260s, 4th at 270s, 5th triggers IP ban
            Database.FailureOutcome o3 = db.recordFailure(failParams(id, "198.51.100.7", true, 3, 600_000L, 900_000L, 260_000L));
            assertEquals(1, o3.failedAttempts);
            assertEquals(0, o3.ipBanUntil);
            Database.FailureOutcome o4 = db.recordFailure(failParams(id, "198.51.100.7", true, 3, 600_000L, 900_000L, 270_000L));
            assertEquals(2, o4.failedAttempts);
            assertEquals(0, o4.ipBanUntil);
            // threshold for account reached at 3 -> account ban triggers at 280s; IP also reaches its 5th failure in the same txn
            Database.FailureOutcome o5 = db.recordFailure(failParams(id, "198.51.100.7", true, 3, 600_000L, 900_000L, 280_000L));
            assertEquals(3, o5.failedAttempts);
            assertEquals(280_000L + 900_000L, o5.accountBanUntil);
            assertEquals(280_000L + 900_000L, o5.ipBanUntil);
            // banned account: login is refused with remaining time
            Database.LoginParams banned = new Database.LoginParams();
            banned.accountId = id;
            banned.expectedPasswordHash = hash;
            banned.now = 300_000L;
            banned.ip = "198.51.100.7";
            Database.LoginResult br = db.completeLogin(banned);
            assertEquals(Database.AccountStatus.BANNED, br.status);
            assertEquals(280_000L + 900_000L - 300_000L, br.banRemainingMs);
            // admin unban clears account counters and ban, but the IP ban stays (independent dimensions)
            assertTrue(db.clearAccountFailures(id, 310_000L));
            assertEquals(0, db.findAccountById(id).failedAttempts);
            assertEquals(0, db.findAccountById(id).banUntil);
            assertTrue(db.findIpBanUntil("198.51.100.7") > 0);

            // IP-only failures (NOT_REGISTERED path: no account) accumulate for an IP up to the IP threshold (5)
            String ip2 = "203.0.113.77";
            for (int i = 1; i <= 4; i++) {
                Database.FailureOutcome o = db.recordFailure(failParams(null, ip2, true, 3, 600_000L, 900_000L, 320_000L + i));
                assertEquals(0, o.ipBanUntil);
                assertEquals(0, o.failedAttempts);
            }
            Database.FailureOutcome ipBan = db.recordFailure(failParams(null, ip2, true, 3, 600_000L, 900_000L, 330_000L));
            assertEquals(330_000L + 900_000L, ipBan.ipBanUntil);
            assertTrue(db.findIpBanUntil(ip2) > 0);
            // deleting IP ban is idempotent
            assertTrue(db.deleteIpBan(ip2, 340_000L));
            assertEquals(0, db.findIpBanUntil(ip2));
            assertFalse(db.deleteIpBan(ip2, 340_000L));

            // IP dimension disabled: no ip_bans writes at all
            Database.FailureOutcome noIp = db.recordFailure(failParams(id, "203.0.113.44", false, 50, 600_000L, 900_000L, 340_000L));
            assertEquals(0, noIp.ipBanUntil);
            assertEquals(0, db.findIpBanUntil("203.0.113.44"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void registrationIpLimitAndSources() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("limit.db").toString());
        Database db = open(s);
        try {
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            Database.RegisterParams p1 = reg("User1", "OFFLINE", null, hash, "203.0.113.50");
            p1.maxAccountsPerIp = 2;
            assertEquals(ResultCode.OK, db.register(p1).code);
            Database.RegisterParams p2 = reg("User2", "OFFLINE", null, hash, "203.0.113.50");
            p2.maxAccountsPerIp = 2;
            assertEquals(ResultCode.OK, db.register(p2).code);
            Database.RegisterParams p3 = reg("User3", "OFFLINE", null, hash, "203.0.113.50");
            p3.maxAccountsPerIp = 2;
            assertEquals(ResultCode.ERR_REGISTER_IP_LIMIT, db.register(p3).code);
            // other IP unaffected
            Database.RegisterParams other = reg("User4", "OFFLINE", null, hash, "203.0.113.51");
            other.maxAccountsPerIp = 2;
            assertEquals(ResultCode.OK, db.register(other).code);
            // premium auto-provision is not counted against the password-account IP limit
            Database.RegisterParams prem = reg("PremiumGuy", "PREMIUM_VERIFIED", "11111111-1111-4111-8111-111111111111", null, "203.0.113.50");
            prem.maxAccountsPerIp = 2;
            assertEquals(ResultCode.OK, db.register(prem).code);
            // admin registration (register_ip ADMIN) ignores the limit
            Database.RegisterParams adm = reg("AdminMade", "OFFLINE", null, hash, "ADMIN");
            adm.maxAccountsPerIp = 2;
            assertEquals(ResultCode.OK, db.register(adm).code);
            // limit does not apply when IP is not confirmed (loopback)
            Database.RegisterParams loop = reg("LoopUser", "OFFLINE", null, hash, "203.0.113.50");
            loop.maxAccountsPerIp = 2;
            loop.ipLimitApplies = false;
            assertEquals(ResultCode.OK, db.register(loop).code);

            // UNKNOWN account requires uuid + hash (DB CHECK / app invariants)
            Database.RegisterParams unk = reg("UnknownGuy", "UNKNOWN", "22222222-2222-4222-8222-222222222222", hash, "203.0.113.99");
            unk.maxAccountsPerIp = 3;
            Database.RegisterResult ur = db.register(unk);
            assertEquals(ResultCode.OK, ur.code);
            assertEquals("UNKNOWN", ur.account.authSource);
            // OFFLINE with uuid must be rejected by the CHECK constraint -> storage failure (Fail-Closed)
            Database.RegisterParams bad = reg("BadOffline", "OFFLINE", "33333333-3333-4333-8333-333333333333", hash, "203.0.113.98");
            assertThrows(Database.StorageException.class, () -> db.register(bad));
            assertNull(db.findAccountByUsernameLower("badoffline"));
            // UNKNOWN without password rejected
            Database.RegisterParams bad2 = reg("BadUnknown", "UNKNOWN", "44444444-4444-4444-8444-444444444444", null, "203.0.113.97");
            assertThrows(Database.StorageException.class, () -> db.register(bad2));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void pendingRestoreAuthoritativeAndBackfill() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("restore.db").toString());
        Database db = open(s);
        try {
            byte[] backup = "fake-nbt-bytes".getBytes(StandardCharsets.UTF_8);
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(backup);
            String shaHex = hex(sha);
            Database.PendingRestore row = new Database.PendingRestore("player-key-1", null, "minecraft:overworld",
                    1.5, 64.0, -3.25, 90f, -10f, backup, "unilogin:nbt-gzip-v1", shaHex, 1000L, 1000L);
            Database.PendingRestore stored = db.insertPendingRestoreIfAbsent(row);
            assertEquals("player-key-1", stored.playerKey);
            assertNull(stored.accountId);
            assertEquals(1.5, stored.posX);
            assertEquals(90f, stored.yaw);
            assertArrayEquals(backup, stored.inventoryBackup);
            assertEquals("unilogin:nbt-gzip-v1", stored.backupFormat);

            // existing row is authoritative: a second insert must not overwrite position/inventory
            Database.PendingRestore second = new Database.PendingRestore("player-key-1", null, "minecraft:the_nether",
                    9, 9, 9, 0f, 0f, null, null, null, 2000L, 2000L);
            Database.PendingRestore afterSecond = db.insertPendingRestoreIfAbsent(second);
            assertEquals("minecraft:overworld", afterSecond.dimension);
            assertEquals(1.5, afterSecond.posX);
            assertArrayEquals(backup, afterSecond.inventoryBackup);
            assertNull(afterSecond.accountId, "existing row is not overwritten by a position-only insert");

            // registration backfills account_id when pending row exists
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            Database.RegisterParams rp = reg("RestoreGuy", "OFFLINE", null, hash, "203.0.113.60");
            rp.pendingRestoreKey = "player-key-1";
            Database.RegisterResult rr = db.register(rp);
            assertEquals(ResultCode.OK, rr.code);
            Database.PendingRestore backfilled = db.findPendingRestore("player-key-1");
            assertEquals((Long) rr.accountId, backfilled.accountId);
            assertEquals(stored.updatedAt, backfilled.updatedAt, "register backfill keeps optimistic updated_at");

            // restore commit: optimistic delete with wrong version leaves the row, correct version removes it
            assertTrue(db.deletePendingRestore("player-key-1", 999L));
            assertNotNull(db.findPendingRestore("player-key-1"));
            assertTrue(db.deletePendingRestore("player-key-1", backfilled.updatedAt));
            assertNull(db.findPendingRestore("player-key-1"));
            // idempotent second delete
            assertTrue(db.deletePendingRestore("player-key-1", backfilled.updatedAt));

            // unregister keeps pending_restore rows
            Database.PendingRestore r2 = new Database.PendingRestore("player-key-2", rr.accountId, "minecraft:overworld",
                    0, 70, 0, 0f, 0f, null, null, null, 3000L, 3000L);
            db.insertPendingRestoreIfAbsent(r2);
            assertTrue(db.deleteAccount(rr.accountId));
            assertNotNull(db.findPendingRestore("player-key-2"), "unregister must retain pending_restore");

            // CHECK constraint: partial backup columns rejected
            Database.PendingRestore bad = new Database.PendingRestore("bad-key", null, "minecraft:overworld", 0, 0, 0, 0, 0,
                    backup, null, null, 1L, 1L);
            assertThrows(Database.StorageException.class, () -> db.insertPendingRestoreIfAbsent(bad));
            assertNull(db.findPendingRestore("bad-key"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void pendingRestoreConsumeBackfillAndVersionInvariants() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("consume.db").toString());
        Database db = open(s);
        try {
            long base = 5000L;
            Database.PendingRestore row = new Database.PendingRestore("k-consume", null, "minecraft:overworld",
                    10.5, 70.0, -20.25, 45f, 10f, new byte[]{1, 2, 3, 4}, "unilogin:nbt-gzip-v1",
                    "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff", base, base);
            Database.PendingRestore stored = db.insertPendingRestoreIfAbsent(row);
            assertEquals(base, stored.updatedAt);
            // Optimistic consume: wrong version must NOT delete and must report false (row still present).
            assertFalse(db.consumePendingRestore("k-consume", base - 1));
            assertNotNull(db.findPendingRestore("k-consume"), "version mismatch must keep recovery data");
            // Backfilling account_id must not change updated_at, so the armed session's version remains valid.
            long accId = db.register(reg("Consumer", "OFFLINE", null,
                    PasswordHasher.hash("Passw0rd!", 10, new SecureRandom()), "203.0.113.20")).accountId;
            Database.PendingRestore afterBackfill = db.backfillPendingRestoreAccount("k-consume", accId, 9999L);
            assertNotNull(afterBackfill);
            assertEquals((Long) accId, afterBackfill.accountId);
            assertEquals(base, afterBackfill.updatedAt, "account_id backfill must keep the optimistic version");
            assertEquals("minecraft:overworld", afterBackfill.dimension);
            assertArrayEquals(new byte[]{1, 2, 3, 4}, afterBackfill.inventoryBackup);
            // Backfill is idempotent and never overwrites an existing account_id.
            db.backfillPendingRestoreAccount("k-consume", accId + 100, 10001L);
            assertEquals((Long) accId, db.findPendingRestore("k-consume").accountId);
            // Correct version consumes the row exactly once.
            assertTrue(db.consumePendingRestore("k-consume", base));
            assertNull(db.findPendingRestore("k-consume"));
            // Already absent -> idempotent success.
            assertTrue(db.consumePendingRestore("k-consume", base));
            assertTrue(db.consumePendingRestore("no-such-key", 123L));

            // Registration with pendingRestoreKey backfills account_id but leaves updated_at intact.
            Database.PendingRestore row2 = new Database.PendingRestore("k-reg", null, "minecraft:the_nether",
                    1.0, 64.0, 2.0, 0f, 0f, null, null, null, 7000L, 7000L);
            db.insertPendingRestoreIfAbsent(row2);
            Database.RegisterParams p = reg("RegBackfill", "OFFLINE", null,
                    PasswordHasher.hash("Passw0rd!", 10, new SecureRandom()), "203.0.113.21");
            p.pendingRestoreKey = "k-reg";
            Database.RegisterResult rr = db.register(p);
            assertEquals(ResultCode.OK, rr.code);
            Database.PendingRestore afterReg = db.findPendingRestore("k-reg");
            assertEquals((Long) rr.accountId, afterReg.accountId);
            assertEquals(7000L, afterReg.updatedAt, "register backfill must keep optimistic version");
            assertEquals(1.0, afterReg.posX);
            assertFalse(db.consumePendingRestore("k-reg", 6999L), "stale version must be rejected");
            assertTrue(db.consumePendingRestore("k-reg", 7000L));
            assertNull(db.findPendingRestore("k-reg"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void bindRenameAndPasswordChange() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("bind.db").toString());
        Database db = open(s);
        try {
            SecureRandom rnd = new SecureRandom();
            String h1 = PasswordHasher.hash("Passw0rd!", 10, rnd);
            String h2 = PasswordHasher.hash("NewPassw0rd!", 10, rnd);
            long alice = db.register(reg("Alice", "OFFLINE", null, h1, "203.0.113.10")).accountId;
            long bob = db.register(reg("Bob", "OFFLINE", null, h1, "203.0.113.11")).accountId;
            String uuidA = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
            String uuidB = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

            Database.BindOutcome b1 = db.bindUuidAdmin(alice, uuidA, 1000L);
            assertEquals(Database.AccountStatus.OK, b1.status);
            assertEquals(uuidA, b1.account.uuid);
            assertEquals("PREMIUM_VERIFIED", b1.account.authSource);
            // idempotent
            assertEquals(Database.AccountStatus.OK, db.bindUuidAdmin(alice, uuidA, 1100L).status);
            // different existing binding -> UUID_ALREADY_BOUND
            assertEquals(Database.AccountStatus.UUID_ALREADY_BOUND, db.bindUuidAdmin(alice, uuidB, 1200L).status);
            // uuid owned by another account -> UUID_IN_USE
            assertEquals(Database.AccountStatus.UUID_IN_USE, db.bindUuidAdmin(bob, uuidA, 1300L).status);
            assertEquals(Database.AccountStatus.NOT_FOUND, db.bindUuidAdmin(99999L, uuidB, 1300L).status);

            // username rename on premium login: success + conflict
            Database.LoginParams rename = new Database.LoginParams();
            rename.accountId = alice;
            rename.expectedSource = "PREMIUM_VERIFIED";
            rename.now = 2000L;
            rename.ip = "203.0.113.10";
            rename.renameLower = "alicia";
            rename.renameCanonical = "Alicia";
            rename.renameOfflineUuid = offlineUuid("Alicia");
            Database.LoginResult rn = db.completeLogin(rename);
            assertEquals(Database.AccountStatus.OK, rn.status);
            assertEquals("alicia", rn.account.usernameLower);
            assertEquals("Alicia", rn.account.usernameCanonical);
            assertEquals(uuidA, rn.account.uuid, "rename keeps bound uuid");
            assertEquals(offlineUuid("Alicia"), rn.account.offlineUuid);
            assertNull(db.findAccountByUsernameLower("alice"));
            // conflict: rename onto existing username
            Database.LoginParams conflict = new Database.LoginParams();
            conflict.accountId = alice;
            conflict.now = 2100L;
            conflict.ip = "203.0.113.10";
            conflict.renameLower = "bob";
            conflict.renameCanonical = "Bob";
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(conflict).status);
            assertEquals("alicia", db.findAccountById(alice).usernameLower);

            // change password: self-service requires the expected old hash; admin reset clears failures
            db.recordFailure(failParams(bob, "203.0.113.11", false, 5, 600_000L, 900_000L, 3000L));
            assertEquals(Database.ChangeResult.HASH_CHANGED, db.changePassword(bob, "wrong-old", h2, false, 3100L));
            assertEquals(h1, db.findAccountById(bob).passwordHash);
            assertEquals(Database.ChangeResult.OK, db.changePassword(bob, h1, h2, false, 3200L));
            assertEquals(h2, db.findAccountById(bob).passwordHash);
            assertEquals(1, db.findAccountById(bob).failedAttempts, "self change keeps failure counters");
            assertEquals(Database.ChangeResult.OK, db.changePassword(bob, null, h1, true, 3300L));
            Database.AccountRecord bobAfter = db.findAccountById(bob);
            assertEquals(0, bobAfter.failedAttempts);
            assertEquals(0, bobAfter.banUntil);
            assertEquals(h1, bobAfter.passwordHash);
            assertEquals(Database.ChangeResult.NOT_FOUND, db.changePassword(99999L, null, h1, true, 3400L));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void concurrentRegistrationAndFailureCounters() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("conc.db").toString());
        Database db = open(s);
        try {
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            int n = 8;
            ExecutorService pool = Executors.newFixedThreadPool(n);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<ResultCode>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    Database.RegisterParams p = reg("SameName", "OFFLINE", null, hash, "203.0.113." + (70 + idx));
                    p.maxAccountsPerIp = 100;
                    return db.register(p).code;
                }));
            }
            start.countDown();
            int ok = 0;
            int dup = 0;
            for (Future<ResultCode> f : futures) {
                ResultCode rc = f.get(20, TimeUnit.SECONDS);
                if (rc == ResultCode.OK) {
                    ok++;
                } else if (rc == ResultCode.ERR_ALREADY_REGISTERED) {
                    dup++;
                } else {
                    fail("unexpected register result: " + rc);
                }
            }
            assertEquals(1, ok, "exactly one concurrent registration may succeed");
            assertEquals(n - 1, dup);
            assertEquals(1, countRows(db, "SameName"));

            // Concurrent failure counting: sum of increments must be exact (no lost updates)
            long id = db.findAccountByUsernameLower("samename").id;
            int threads = 8;
            int perThread = 5;
            ExecutorService pool2 = Executors.newFixedThreadPool(threads);
            List<Future<?>> fs = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final long now = 10_000L + t;
                fs.add(pool2.submit(() -> {
                    try {
                        for (int i = 0; i < perThread; i++) {
                            db.recordFailure(failParams(id, null, false, 100000, 600_000L, 900_000L, now));
                        }
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }));
            }
            for (Future<?> f : fs) {
                f.get(30, TimeUnit.SECONDS);
            }
            pool.shutdown();
            pool2.shutdown();
            assertEquals(threads * perThread, db.findAccountById(id).failedAttempts);
        } finally {
            db.shutdown();
        }
    }

    private static int countRows(Database db, String lower) throws Exception {
        // count via find (unique) — enough to prove one row survived
        return db.findAccountByUsernameLower(lower.toLowerCase(java.util.Locale.ROOT)) != null ? 1 : 0;
    }

    private static Database.LoginParams ipLogin(Database db, String name, String source, long expiresAt) throws Exception {
        String ip = "203.0.113.9";
        String uuid = "OFFLINE".equals(source) ? null : UUID.randomUUID().toString();
        Database.RegisterParams rp = reg(name, source, uuid, "original-hash", ip);
        rp.autoLogin = true;
        rp.sessionIp = ip;
        rp.sessionExpireTime = expiresAt;
        Database.AccountRecord account = db.register(rp).account;
        Database.LoginParams login = new Database.LoginParams();
        login.accountId = account.id;
        login.expectedSessionEpoch = account.sessionEpoch;
        login.now = System.currentTimeMillis();
        login.ip = ip;
        login.grantIpSession = true;
        login.sessionExpireTime = login.now + 600_000L;
        return login;
    }

    @Test
    void revokedIpSessionCannotBeRestoredByQueuedLogin() throws Exception {
        Database db = open(storage("SQLITE", tmp.resolve("revoked-session.db").toString()));
        try {
            long expiry = System.currentTimeMillis() + 600_000L;
            Database.LoginParams loggedOut = ipLogin(db, "LoggedOut", "OFFLINE", expiry);
            assertTrue(db.clearSession(loggedOut.accountId, loggedOut.now));
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(loggedOut).status);
            Database.AccountRecord afterLogout = db.findAccountById(loggedOut.accountId);
            assertNull(afterLogout.sessionIp);
            assertEquals(loggedOut.expectedSessionEpoch + 1L, afterLogout.sessionEpoch);

            Database.LoginParams changed = ipLogin(db, "Changed", "OFFLINE", expiry);
            assertEquals(Database.ChangeResult.OK, db.changePassword(changed.accountId, "original-hash",
                    "replacement-hash", false, changed.now));
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(changed).status);
            Database.AccountRecord afterChange = db.findAccountById(changed.accountId);
            assertEquals("replacement-hash", afterChange.passwordHash);
            assertNull(afterChange.sessionIp);
            assertEquals(changed.expectedSessionEpoch + 1L, afterChange.sessionEpoch);
        } finally {
            db.shutdown();
        }
    }

    @Test
    void ipLoginRechecksAddressSourceExpiryAndEpochUnderLock() throws Exception {
        Database db = open(storage("H2", tmp.resolve("session-guard").toString()));
        try {
            long now = System.currentTimeMillis();
            Database.LoginParams expired = ipLogin(db, "Expired", "OFFLINE", now - 1);
            expired.now = now - 10_000; // the session was valid before the write was queued
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(expired).status);

            Database.LoginParams other = ipLogin(db, "OtherSource", "UNKNOWN", now + 600_000);
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(other).status);

            Database.LoginParams login = ipLogin(db, "ValidSession", "OFFLINE", now + 600_000);
            login.ip = null;
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(login).status);
            login.ip = "203.0.113.10";
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(login).status);
            login.ip = "203.0.113.9";
            Database.LoginResult success = db.completeLogin(login);
            assertEquals(Database.AccountStatus.OK, success.status);
            assertEquals(login.expectedSessionEpoch + 1L, success.account.sessionEpoch);
            // The same IP has a fresh session, but this request still refers to the previous epoch.
            assertEquals(Database.AccountStatus.IDENTITY_CONFLICT, db.completeLogin(login).status);
            assertEquals(success.account.sessionEpoch, db.findAccountById(login.accountId).sessionEpoch);
        } finally {
            db.shutdown();
        }
    }

    @Test
    void purgeLooksPastFullOnlineBatch() throws Exception {
        Database db = open(storage("SQLITE", tmp.resolve("online-purge.db").toString()));
        try {
            execDb(db, "WITH RECURSIVE ids(id) AS (VALUES(1) UNION ALL SELECT id+1 FROM ids WHERE id<501)"
                    + " INSERT INTO unilogin_accounts (id, username_lower, username_canonical, auth_source,"
                    + " password_hash, register_ip, register_time, updated_at)"
                    + " SELECT id, 'user'||id, 'User'||id, 'OFFLINE', 'hash', '203.0.113.1', 1, 1 FROM ids");
            Set<Long> online = new HashSet<>();
            for (long id = 1; id <= 500; id++) {
                online.add(id);
            }
            Database.PurgeResult result = db.purge(30, 100L * 86_400_000L, online);
            assertTrue(result.complete);
            assertEquals(1, result.accountsDeleted);
            assertNotNull(db.findAccountById(1));
            assertNotNull(db.findAccountById(500));
            assertNull(db.findAccountById(501));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void purgeKeepsRecentRestoreAfterUnregisterUntilItExpires() throws Exception {
        Database db = open(storage("SQLITE", tmp.resolve("unregister-purge.db").toString()));
        try {
            long now = 100L * 86_400_000L;
            long id = db.register(reg("Retained", "OFFLINE", null, "hash", "203.0.113.1")).accountId;
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("player-key", id, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, now, now));
            assertTrue(db.deleteAccount(id));
            Database.PurgeResult fresh = db.purge(30, now, Collections.emptySet());
            assertTrue(fresh.complete);
            assertEquals(0, fresh.restoresDeleted);
            assertNotNull(db.findPendingRestore("player-key"));
            Database.PurgeResult stale = db.purge(30, now + 31L * 86_400_000L, Collections.emptySet());
            assertTrue(stale.complete);
            assertEquals(0, stale.accountsDeleted);
            assertEquals(1, stale.restoresDeleted);
            assertNull(db.findPendingRestore("player-key"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void purgeRollsBackPendingRestoreWhenAccountDeleteFails() throws Exception {
        Database db = open(storage("SQLITE", tmp.resolve("rollback-purge.db").toString()));
        try {
            long now = 100L * 86_400_000L;
            long id = db.register(reg("Rollback", "OFFLINE", null, "hash", "203.0.113.2")).accountId;
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("player-key", id, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, now, now));
            execDb(db, "CREATE TRIGGER deny_purge BEFORE DELETE ON unilogin_accounts"
                    + " BEGIN SELECT RAISE(ABORT, 'test rollback'); END");
            Database.PurgeResult result = db.purge(30, now, Collections.emptySet());
            assertFalse(result.complete);
            assertEquals(0, result.accountsDeleted);
            assertEquals(0, result.restoresDeleted);
            assertNotNull(db.findAccountById(id));
            assertNotNull(db.findPendingRestore("player-key"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void purgeRespectsInactivityOnlineAndBans() throws Exception {
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("purge.db").toString());
        Database db = open(s);
        try {
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            long old = db.register(reg("OldPlayer", "OFFLINE", null, hash, "203.0.113.1")).accountId;
            long active = db.register(reg("ActivePlayer", "OFFLINE", null, hash, "203.0.113.2")).accountId;
            long banned = db.register(reg("BannedPlayer", "OFFLINE", null, hash, "203.0.113.3")).accountId;
            long inactive = db.register(reg("Inactive", "OFFLINE", null, hash, "203.0.113.4")).accountId;
            long now = 100L * 86_400_000L; // 100 days
            // OldPlayer: logged in 40 days ago -> purged by purge 30
            setLastLogin(db, old, now - 40L * 86_400_000L);
            // ActivePlayer: logged in 1 day ago -> kept
            setLastLogin(db, active, now - 1L * 86_400_000L);
            // BannedPlayer: last login 50 days ago but active ban -> kept
            setLastLogin(db, banned, now - 50L * 86_400_000L);
            db.recordFailure(withNow(failParams(banned, null, false, 1, 600_000L, 86_400_000L * 10, now - 50L * 86_400_000L), now));
            // Inactive: never logged in, registered 60 days ago -> purged
            setRegisterTime(db, inactive, now - 60L * 86_400_000L);
            // pending rows: one tied to old account (purged), one stale updated_at, one fresh tied to active (kept)
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("old-key", old, "minecraft:overworld", 0, 0, 0, 0, 0, null, null, null, 1L, now - 40L * 86_400_000L));
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("active-key", active, "minecraft:overworld", 0, 0, 0, 0, 0, null, null, null, 1L, now - 1L * 86_400_000L));
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("stale-key", null, "minecraft:overworld", 0, 0, 0, 0, 0, null, null, null, 1L, now - 40L * 86_400_000L));

            Database.PurgeResult pr = db.purge(30, now, Set.of(active));
            assertTrue(pr.complete);
            assertEquals(2, pr.accountsDeleted, "OldPlayer and Inactive purged");
            assertEquals(2, pr.restoresDeleted, "old snapshot + stale snapshot removed; active snapshot kept");
            assertNull(db.findAccountById(old));
            assertNull(db.findAccountById(inactive));
            assertNotNull(db.findAccountById(active));
            assertNotNull(db.findAccountById(banned), "actively banned account is kept");
            assertNotNull(db.findPendingRestore("active-key"));
            assertNull(db.findPendingRestore("old-key"));
            assertNull(db.findPendingRestore("stale-key"));

            // online accounts are never purged even if inactive
            long onlineOld = db.register(reg("OnlineOld", "OFFLINE", null, hash, "203.0.113.5")).accountId;
            setLastLogin(db, onlineOld, now - 90L * 86_400_000L);
            Database.PurgeResult pr2 = db.purge(30, now, Set.of(onlineOld));
            assertTrue(pr2.complete);
            assertEquals(0, pr2.accountsDeleted);
            assertNotNull(db.findAccountById(onlineOld));
        } finally {
            db.shutdown();
        }
    }

    private static Database.FailureParams withNow(Database.FailureParams p, long now) {
        p.now = now;
        return p;
    }

    private static void setLastLogin(Database db, long id, long t) throws Exception {
        execDb(db, "UPDATE unilogin_accounts SET last_login_time=" + t + " WHERE id=" + id);
    }

    private static void setRegisterTime(Database db, long id, long t) throws Exception {
        execDb(db, "UPDATE unilogin_accounts SET register_time=" + t + " WHERE id=" + id);
    }

    private static void execDb(Database db, String sql) throws Exception {
        // test-only direct connection to the same SQLite file
        String url = db.testJdbcUrl();
        try (Connection c = DriverManager.getConnection(url); Statement st = c.createStatement()) {
            st.execute("PRAGMA busy_timeout=5000");
            st.executeUpdate(sql);
        }
    }

    @Test
    void failClosedOnCorruptOrUnmanagedStorage() throws Exception {
        // unmanaged tables without schema_version -> Fail-Closed
        Path unmanaged = tmp.resolve("unmanaged.db");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + unmanaged); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE unilogin_accounts (id INTEGER PRIMARY KEY)");
        }
        UniLoginConfig.Storage s1 = storage("SQLITE", unmanaged.toString());
        Database db1 = new Database(s1, x -> { }, x -> { });
        Database.StorageException ex = assertThrows(Database.StorageException.class, db1::init);
        assertEquals(ResultCode.ERR_STORAGE_UNAVAILABLE, ex.code());
        assertFalse(db1.isReady());
        // the database was not taken over: no schema_version, no other business tables created
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + unmanaged); Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'")) {
            Set<String> tables = new HashSet<>();
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
            assertEquals(Set.of("unilogin_accounts", "unilogin_meta"), tables);
        }
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + unmanaged); Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM unilogin_meta")) {
            rs.next();
            assertEquals(0, rs.getInt(1), "unmanaged DB must not be modified");
        }

        // schema too new -> Fail-Closed
        Path newer = tmp.resolve("newer.db");
        UniLoginConfig.Storage s2 = storage("SQLITE", newer.toString());
        Database db2 = open(s2);
        db2.shutdown();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + newer); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE unilogin_meta SET meta_value='2' WHERE meta_key='schema_version'");
        }
        Database db3 = new Database(s2, x -> { }, x -> { });
        Database.StorageException ex3 = assertThrows(Database.StorageException.class, db3::init);
        assertEquals(ResultCode.ERR_STORAGE_UNAVAILABLE, ex3.code());
        assertFalse(db3.isReady());
        // missing table with schema_version=1 -> Fail-Closed
        Path missing = tmp.resolve("missing.db");
        UniLoginConfig.Storage s3 = storage("SQLITE", missing.toString());
        Database db4 = open(s3);
        db4.shutdown();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + missing); Statement st = c.createStatement()) {
            st.executeUpdate("DROP TABLE unilogin_pending_restore");
        }
        Database db5 = new Database(s3, x -> { }, x -> { });
        assertThrows(Database.StorageException.class, db5::init);
        assertFalse(db5.isReady());

        // closed/unavailable storage refuses writes (Fail-Closed)
        Database db6 = open(storage("SQLITE", tmp.resolve("closed.db").toString()));
        db6.shutdown();
        assertThrows(Database.StorageException.class, () -> db6.register(reg("X", "OFFLINE", null, PasswordHasher.hash("Passw0rd!", 10, new SecureRandom()), "203.0.113.1")));
        assertFalse(db6.isReady());
    }

    @Test
    void h2EmbeddedBackendWorks() throws Exception {
        UniLoginConfig.Storage s = storage("H2", tmp.resolve("h2/unilogin-h2").toString());
        Database db = open(s);
        try {
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            Database.RegisterResult r = db.register(reg("H2User", "OFFLINE", null, hash, "203.0.113.5"));
            assertEquals(ResultCode.OK, r.code);
            assertEquals("h2user", db.findAccountByUsernameLower("h2user").usernameLower);
            Database.LoginParams lp = new Database.LoginParams();
            lp.accountId = r.accountId;
            lp.expectedPasswordHash = hash;
            lp.now = 5000L;
            lp.ip = "203.0.113.5";
            assertEquals(Database.AccountStatus.OK, db.completeLogin(lp).status);
            Database.PendingRestore pr = new Database.PendingRestore("h2-key", r.accountId, "minecraft:overworld", 1, 2, 3, 0, 0, null, null, null, 1, 1);
            db.insertPendingRestoreIfAbsent(pr);
            assertNotNull(db.findPendingRestore("h2-key"));
            db.deletePendingRestore("h2-key", 0);
            assertNull(db.findPendingRestore("h2-key"));
            // one failed attempt with threshold 1 creates an ip_bans row banned until 5000; cleanup at 5000 removes it
            Database.FailureOutcome fo = db.recordFailure(failParams(r.accountId, "203.0.113.5", true, 1, 600_000L, 1000L, 4000L));
            assertEquals(5000L, fo.ipBanUntil);
            assertEquals(1, db.cleanupExpiredIpBans(5000L, 600_000L));
            assertEquals(0, db.cleanupExpiredIpBans(5000L, 600_000L));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void h2LegacyEmptyCredentialsFallbackWorks() throws Exception {
        // M-06: create a legacy H2 database initialized with empty user "" / password "",
        // then verify Database opens it automatically via SQLState 28000 fallback.
        Path h2Base = tmp.resolve("legacy-h2/unilogin-legacy");
        Files.createDirectories(h2Base.getParent());
        String url = "jdbc:h2:file:" + h2Base.toAbsolutePath().toString().replace("\\", "/")
                + ";MODE=MYSQL;DATABASE_TO_LOWER=TRUE;AUTO_RECONNECT=FALSE";
        Class.forName("org.h2.Driver");
        try (Connection c = DriverManager.getConnection(url, "", ""); Statement st = c.createStatement()) {
            st.execute("SELECT 1");
        }
        UniLoginConfig.Storage s = storage("H2", h2Base.toString());
        Database db = open(s);
        try {
            assertTrue(db.isReady());
            String hash = PasswordHasher.hash("Passw0rd!", 10, new SecureRandom());
            Database.RegisterResult r = db.register(reg("LegacyH2", "OFFLINE", null, hash, "203.0.113.9"));
            assertEquals(ResultCode.OK, r.code);
            assertNotNull(db.findAccountByUsernameLower("legacyh2"));
        } finally {
            db.shutdown();
        }
    }

    @Test
    void purgeCleansOrphanPendingRestoresEvenWhenZeroAccountsDeleted() throws Exception {
        // M-10: purge() must delete stale orphan pending_restore rows even if 0 accounts qualify.
        UniLoginConfig.Storage s = storage("SQLITE", tmp.resolve("orphan-purge.db").toString());
        Database db = open(s);
        try {
            long now = 100L * 86_400_000L;
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("orphan-1", null, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, 1L, now - 45L * 86_400_000L));
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore("fresh-1", null, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, 1L, now - 2L * 86_400_000L));
            Database.PurgeResult pr = db.purge(30, now, Collections.emptySet());
            assertTrue(pr.complete);
            assertEquals(0, pr.accountsDeleted);
            assertEquals(1, pr.restoresDeleted, "orphan pending_restore older than cutoff must be cleaned");
            assertNull(db.findPendingRestore("orphan-1"));
            assertNotNull(db.findPendingRestore("fresh-1"));
        } finally {
            db.shutdown();
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }
}
