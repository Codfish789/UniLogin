package io.github.codfish789.unilogin.db;

import io.github.codfish789.unilogin.config.UniLoginConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** SQLite/H2 storage semantics tests (SCHEMA.md). Throw-away databases under build/test-db. */
public class StorageTest {

    private File dir;
    private UniLoginConfig cfg;
    private Storage storage;

    @Before
    public void setUp() {
        dir = new File("build/test-db/storage-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        cfg = new UniLoginConfig();
        cfg.storage.sqlite.busyTimeoutMs = 2000;
        cfg.storage.writeQueue.capacity = 512;
    }

    @After
    public void tearDown() {
        if (storage != null) {
            try {
                storage.close();
            } catch (RuntimeException ignored) {
                // ignored
            }
            storage = null;
        }
    }

    private static Records.Registration reg(String name, String pwHash, String ip, String offlineUuid) {
        Records.Registration r = new Records.Registration();
        r.usernameCanonical = name;
        r.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        r.authSource = "OFFLINE";
        r.offlineUuid = offlineUuid;
        r.passwordHash = pwHash;
        r.registerIp = ip;
        r.now = 1_000_000L;
        return r;
    }

    @Test
    public void freshDatabaseSchemaCrudAndReopen() {
        storage = Storage.open(cfg, dir);
        assertTrue(new File(dir, "config/unilogin/unilogin.db").isFile());

        Records.Registration r = reg("Steve", "hash1", "203.0.113.10", "off-uuid-1");
        r.enforceIpLimit = true;
        r.maxPerIp = 3;
        Records.Account a = storage.register(r);
        assertEquals("Steve", a.usernameCanonical);
        assertEquals("steve", a.usernameLower);
        assertEquals("OFFLINE", a.authSource);
        assertEquals("203.0.113.10", a.registerIp);
        assertEquals(0, a.lastLoginTime);
        assertTrue(a.id > 0);
        assertNotNull(storage.findAccountByUsernameLower("steve"));
        assertNull(storage.findAccountByUsernameLower("Steve"));
        assertNull(storage.findAccountByUuid("off-uuid-1"));
        assertTrue(storage.isRegistered("steve"));
        assertFalse(storage.isRegistered("alex"));

        // duplicate username (case-insensitive) is rejected, no overwrite
        try {
            storage.register(reg("STEVE", "hash2", "203.0.113.11", "off-uuid-2"));
            fail("duplicate username registered");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.DUPLICATE, e.kind);
        }
        assertEquals("hash1", storage.findAccountByUsernameLower("steve").passwordHash);

        // IP limit: 3 password accounts; 4th rejected
        Records.Registration r2 = reg("Alex", "h", "203.0.113.10", "off-uuid-2");
        r2.enforceIpLimit = true;
        r2.maxPerIp = 3;
        storage.register(r2);
        Records.Registration r3 = reg("Bob", "h", "203.0.113.10", "off-uuid-3");
        r3.enforceIpLimit = true;
        r3.maxPerIp = 3;
        storage.register(r3);
        try {
            Records.Registration r4 = reg("Carol", "h", "203.0.113.10", "off-uuid-4");
            r4.enforceIpLimit = true;
            r4.maxPerIp = 3;
            storage.register(r4);
            fail("4th account from same IP allowed");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.IP_LIMIT, e.kind);
        }
        // whitelisted IP bypasses limit
        Records.Registration r5 = reg("Carol", "h", "203.0.113.10", "off-uuid-5");
        r5.enforceIpLimit = true;
        r5.maxPerIp = 3;
        r5.ipWhitelisted = true;
        storage.register(r5);
        assertNotNull(storage.findAccountByUsernameLower("carol"));

        storage.close();
        storage = Storage.open(cfg, dir); // reopen: data survives, schema idempotent
        assertEquals("Steve", storage.findAccountByUsernameLower("steve").usernameCanonical);
    }

    @Test
    public void loginSuccessPasswordUpgradeAndRename() {
        storage = Storage.open(cfg, dir);
        Records.Account a = storage.register(reg("Steve", "oldhash", "203.0.113.10", "off-1"));
        Records.LoginUpdate u = new Records.LoginUpdate();
        u.accountId = a.id;
        u.expectedPasswordHash = "oldhash";
        u.newPasswordHash = "newhash";
        u.loginIp = "203.0.113.20";
        u.now = 2_000_000L;
        u.sessionIp = null;
        Records.Account after = storage.recordLoginSuccess(u);
        assertEquals("newhash", after.passwordHash);
        assertEquals(2_000_000L, after.lastLoginTime);
        assertEquals("203.0.113.20", after.lastLoginIp);
        assertEquals(2_000_000L, after.passwordUpdatedAt);
        assertEquals(1L, after.sessionEpoch);
        assertNull(after.sessionIp);

        // stale hash (concurrent password change) -> CREDENTIALS_CHANGED, no update
        Records.LoginUpdate stale = new Records.LoginUpdate();
        stale.accountId = a.id;
        stale.expectedPasswordHash = "oldhash";
        stale.now = 3_000_000L;
        try {
            storage.recordLoginSuccess(stale);
            fail("stale password verification accepted");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.CREDENTIALS_CHANGED, e.kind);
        }
        assertEquals(2_000_000L, storage.findAccountById(a.id).lastLoginTime);

        // rename (premium rename is decided upstream; storage checks uniqueness)
        Records.LoginUpdate rename = new Records.LoginUpdate();
        rename.accountId = a.id;
        rename.expectedPasswordHash = "newhash";
        rename.newUsernameLower = "alex";
        rename.newUsernameCanonical = "Alex";
        rename.newOfflineUuid = "off-alex";
        rename.loginIp = "203.0.113.20";
        rename.now = 4_000_000L;
        Records.Account renamed = storage.recordLoginSuccess(rename);
        assertEquals("alex", renamed.usernameLower);
        assertEquals("Alex", renamed.usernameCanonical);
        assertNull(storage.findAccountByUsernameLower("steve"));

        // password change self-service: expected old hash guard + session revocation
        Records.Account afterAdmin = storage.changePassword(a.id, "newhash", "thirdhash", 5_000_000L, false);
        assertEquals("thirdhash", afterAdmin.passwordHash);
        assertEquals(3L, afterAdmin.sessionEpoch); // login(+1), rename(+1), password change(+1)
        try {
            storage.changePassword(a.id, "newhash", "fourthhash", 6_000_000L, false);
            fail("stale old hash accepted for password change");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.CREDENTIALS_CHANGED, e.kind);
        }
        // admin change clears failures/ban and needs no old hash
        Records.Account adminChanged = storage.changePassword(a.id, null, "adminhash", 7_000_000L, true);
        assertEquals("adminhash", adminChanged.passwordHash);
        assertEquals(0, adminChanged.failedAttempts);
        assertEquals(0L, adminChanged.banUntil);
    }

    @Test
    public void failureWindowBansAccountAndIpIndependently() {
        storage = Storage.open(cfg, dir);
        Records.Account a = storage.register(reg("Steve", "h", "203.0.113.10", "off-1"));
        long now = 10_000_000L;
        Records.FailureOutcome out = null;
        for (int i = 1; i <= 5; i++) {
            out = storage.recordLoginFailure(a.id, true, false, null, now, 5, 600_000L, 900_000L,
                    10, 600_000L, 900_000L);
            assertEquals(i, out.accountFailedAttempts);
            if (i < 5) {
                assertFalse(out.accountBanned);
                assertEquals(0L, out.accountBanUntil);
            }
        }
        assertNotNull(out);
        assertTrue(out.accountBanned);
        assertEquals(now + 900_000L, out.accountBanUntil);
        Records.Account banned = storage.findAccountById(a.id);
        assertEquals(5, banned.failedAttempts);
        assertEquals(now + 900_000L, banned.banUntil);
        assertNull(banned.sessionIp);
        assertEquals(1L, banned.sessionEpoch);

        // already banned: unchanged
        Records.FailureOutcome existing = storage.recordLoginFailure(a.id, true, false, null,
                now + 1000, 5, 600_000L, 900_000L, 10, 600_000L, 900_000L);
        assertTrue(existing.accountBanned);
        assertEquals(now + 900_000L, existing.accountBanUntil);

        // after ban expiry, next failure resets the window (failed=1, no new ban yet)
        long afterExpiry = now + 900_001L;
        Records.FailureOutcome expired = storage.recordLoginFailure(a.id, true, false, null,
                afterExpiry, 5, 600_000L, 900_000L, 10, 600_000L, 900_000L);
        assertFalse(expired.accountBanned);
        assertEquals(1, expired.accountFailedAttempts);
        assertEquals(0L, expired.accountBanUntil);

        // window rollover: 5 failures spread beyond the 10-minute window do not ban
        Records.Account b = storage.register(reg("Alex", "h", "203.0.113.10", "off-2"));
        long t = 20_000_000L;
        int[] expected = {1, 2, 3, 1, 2};
        for (int i = 0; i < expected.length; i++) {
            Records.FailureOutcome o = storage.recordLoginFailure(b.id, true, false, null, t,
                    5, 600_000L, 900_000L, 10, 600_000L, 900_000L);
            assertEquals("step " + i, expected[i], o.accountFailedAttempts);
            assertFalse(o.accountBanned);
            t += (i == 2 ? 600_001L : 1000L);
        }

        // IP dimension enabled: 10 failures from a confirmed IP ban it; account untouched when accountId=0
        String ip = "198.51.100.7";
        long ipNow = 30_000_000L;
        Records.FailureOutcome ipOut = null;
        for (int i = 1; i <= 10; i++) {
            ipOut = storage.recordLoginFailure(0, true, true, ip, ipNow, 5, 600_000L, 900_000L,
                    10, 600_000L, 900_000L);
            assertEquals(i, ipOut.ipFailedAttempts);
        }
        assertNotNull(ipOut);
        assertTrue(ipOut.ipBanned);
        assertEquals(ipNow + 900_000L, ipOut.ipBanUntil);
        // unban IP deletes the row; second call is a no-op
        assertTrue(storage.unbanIp(ip, ipNow + 1));
        assertFalse(storage.unbanIp(ip, ipNow + 1));
        // account unban resets counters/ban
        assertTrue(storage.unbanAccount(a.id, now + 2));
        Records.Account unbanned = storage.findAccountById(a.id);
        assertEquals(0, unbanned.failedAttempts);
        assertEquals(0L, unbanned.banUntil);
        // success login clears account failure counters but never touches ip_bans
        Records.FailureOutcome ipAgain = storage.recordLoginFailure(0, true, true, ip, ipNow + 10,
                5, 600_000L, 900_000L, 10, 600_000L, 900_000L);
        assertEquals(1, ipAgain.ipFailedAttempts);
        Records.LoginUpdate ok = new Records.LoginUpdate();
        ok.accountId = b.id;
        ok.expectedPasswordHash = "h";
        ok.loginIp = "203.0.113.10";
        ok.now = ipNow + 20;
        storage.recordLoginSuccess(ok);
        // IP counter survives the successful login
        Records.FailureOutcome ipAfter = storage.recordLoginFailure(0, true, true, ip, ipNow + 30,
                5, 600_000L, 900_000L, 10, 600_000L, 900_000L);
        assertEquals(2, ipAfter.ipFailedAttempts);
    }

    @Test
    public void loginRejectsBannedAccount() {
        storage = Storage.open(cfg, dir);
        Records.Account a = storage.register(reg("Steve", "h", "203.0.113.10", "off-1"));
        for (int i = 0; i < 5; i++) {
            storage.recordLoginFailure(a.id, true, false, null, 1000L + i, 5, 600_000L, 900_000L,
                    10, 600_000L, 900_000L);
        }
        Records.LoginUpdate u = new Records.LoginUpdate();
        u.accountId = a.id;
        u.expectedPasswordHash = "h";
        u.now = 2000L;
        try {
            storage.recordLoginSuccess(u);
            fail("banned account logged in");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.BANNED, e.kind);
            assertEquals(1004L + 900_000L, e.banUntil);
        }
        // after expiry, login clears the ban lazily
        u.now = 1004L + 900_000L + 1;
        Records.Account after = storage.recordLoginSuccess(u);
        assertEquals(0L, after.banUntil);
        assertEquals(0, after.failedAttempts);
    }

    @Test
    public void ipSessionFieldsFollowSuccessfulLogin() {
        storage = Storage.open(cfg, dir);
        Records.Account a = storage.register(reg("Steve", "h", "203.0.113.10", "off-1"));
        Records.LoginUpdate u = new Records.LoginUpdate();
        u.accountId = a.id;
        u.expectedPasswordHash = "h";
        u.loginIp = "203.0.113.10";
        u.now = 5000L;
        u.sessionIp = "203.0.113.10";
        u.sessionExpireTime = 5000L + 1800_000L;
        Records.Account after = storage.recordLoginSuccess(u);
        assertEquals("203.0.113.10", after.sessionIp);
        assertEquals(5000L + 1800_000L, after.sessionExpireTime);
        Records.Account loggedOut = storage.logout(a.id, 6000L);
        assertNull(loggedOut.sessionIp);
        assertEquals(0L, loggedOut.sessionExpireTime);
        assertEquals(2L, loggedOut.sessionEpoch);
    }

    @Test
    public void uuidBindingAndPendingRestore() {
        storage = Storage.open(cfg, dir);
        Records.Registration r = reg("Steve", "h", "203.0.113.10", "off-1");
        Records.Account a = storage.register(r);
        // pending restore row created before registration (account_id NULL), then backfilled
        Records.PendingRestore p = new Records.PendingRestore();
        p.playerKey = "off-1";
        p.dimension = "0";
        p.posX = 1.5;
        p.posY = 64.0;
        p.posZ = -3.25;
        p.yaw = 90f;
        p.pitch = 10f;
        p.createdAt = 100L;
        p.updatedAt = 100L;
        assertTrue(storage.insertPendingRestore(p));
        // existing row is authoritative: a second insert does not overwrite position
        Records.PendingRestore p2 = new Records.PendingRestore();
        p2.playerKey = "off-1";
        p2.dimension = "7";
        p2.posX = 999;
        p2.updatedAt = 200L;
        assertFalse(storage.insertPendingRestore(p2));
        Records.PendingRestore stored = storage.findPendingRestore("off-1");
        assertEquals("0", stored.dimension);
        assertEquals(1.5, stored.posX, 0.0);
        assertEquals(100L, stored.createdAt);
        // backfill by registration key (offline_uuid)
        storage.register(reg("Alex", "h2", "203.0.113.10", "off-2"));
        assertTrue(storage.backfillPendingAccount("off-1", a.id, 300L));
        assertEquals(Long.valueOf(a.id), storage.findPendingRestore("off-1").accountId);
        // inventory backup round-trip with sha256-style columns
        Records.PendingRestore backup = new Records.PendingRestore();
        backup.playerKey = "off-9";
        backup.accountId = a.id;
        backup.dimension = "0";
        backup.posX = 0;
        backup.posY = 0;
        backup.posZ = 0;
        backup.inventoryBackup = new byte[]{1, 2, 3, 4};
        backup.backupFormat = "unilogin:nbt-gzip-v1";
        backup.backupSha256 = "abc";
        backup.createdAt = 1000L;
        backup.updatedAt = 1000L;
        assertTrue(storage.insertPendingRestore(backup));
        assertEquals(4, storage.findPendingRestore("off-9").inventoryBackup.length);
        assertTrue(storage.deletePendingRestore("off-9"));
        assertNull(storage.findPendingRestore("off-9"));
        assertNull(storage.findPendingRestore("off-1").inventoryBackup);

        // admin binduuid
        Records.Account bound = storage.adminBindUuid(a.id, "11111111-2222-4333-8444-555555555555", 400L);
        assertEquals("PREMIUM_VERIFIED", bound.authSource);
        assertEquals("11111111-2222-4333-8444-555555555555", bound.uuid);
        assertNotNull(storage.findAccountByUuid("11111111-2222-4333-8444-555555555555"));
        // idempotent rebind
        assertEquals("11111111-2222-4333-8444-555555555555",
                storage.adminBindUuid(a.id, "11111111-2222-4333-8444-555555555555", 401L).uuid);
        // another account cannot take the same UUID
        Records.Account b = storage.findAccountByUsernameLower("alex");
        try {
            storage.adminBindUuid(b.id, "11111111-2222-4333-8444-555555555555", 402L);
            fail("UUID reuse allowed");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.UUID_IN_USE, e.kind);
        }
        // an already-bound account cannot be rebound to a different UUID
        try {
            storage.adminBindUuid(a.id, "99999999-2222-4333-8444-555555555555", 403L);
            fail("already-bound account rebound");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.UUID_ALREADY_BOUND, e.kind);
        }
    }

    @Test
    public void purgeRespectsInactivityOnlineAndActiveBans() {
        storage = Storage.open(cfg, dir);
        long now = 100L * 86_400_000L;
        Records.Account old = storage.register(reg("Old", "h", "203.0.113.10", "off-old"));
        // old.lastLoginTime=0, registerTime=1_000_000 -> inactive
        Records.Account online = storage.register(reg("Online", "h", "203.0.113.10", "off-online"));
        Records.Account banned = storage.register(reg("Banned", "h", "203.0.113.10", "off-banned"));
        Records.Account active = storage.register(reg("Active", "h", "203.0.113.10", "off-active"));
        // mark active login recently, banned ban active
        Records.LoginUpdate lu = new Records.LoginUpdate();
        lu.accountId = active.id;
        lu.expectedPasswordHash = "h";
        lu.loginIp = "203.0.113.10";
        lu.now = now - 1000L;
        storage.recordLoginSuccess(lu);
        for (int i = 0; i < 5; i++) {
            storage.recordLoginFailure(banned.id, true, false, null, now - 10L, 5, 600_000L, 900_000L,
                    10, 600_000L, 900_000L);
        }
        // pending rows: one for old account, one with no account but stale updated_at
        Records.PendingRestore p = new Records.PendingRestore();
        p.playerKey = "key-old";
        p.accountId = old.id;
        p.dimension = "0";
        p.createdAt = 1L;
        p.updatedAt = 1L;
        assertTrue(storage.insertPendingRestore(p));
        Records.PendingRestore stale = new Records.PendingRestore();
        stale.playerKey = "key-stale";
        stale.dimension = "0";
        stale.createdAt = 1L;
        stale.updatedAt = 1L;
        assertTrue(storage.insertPendingRestore(stale));

        Records.PurgeResult res = storage.purge(30,
                new HashSet<String>(Arrays.asList("online")), now);
        assertEquals(1, res.accountsDeleted);
        assertFalse(res.partial);
        assertNull(storage.findAccountByUsernameLower("old"));
        assertNotNull(storage.findAccountByUsernameLower("online"));
        assertNotNull(storage.findAccountByUsernameLower("banned"));
        assertNotNull(storage.findAccountByUsernameLower("active"));
        assertNull(storage.findPendingRestore("key-old"));
        assertNull(storage.findPendingRestore("key-stale"));
        // unregister does not delete pending_restore
        Records.PendingRestore keep = new Records.PendingRestore();
        keep.playerKey = "key-online";
        keep.accountId = online.id;
        keep.dimension = "0";
        keep.createdAt = 1L;
        keep.updatedAt = 1L;
        assertTrue(storage.insertPendingRestore(keep));
        assertTrue(storage.deleteAccount(online.id));
        assertNotNull(storage.findPendingRestore("key-online"));
    }

    @Test
    public void maintenanceDeletesExpiredIpBans() {
        storage = Storage.open(cfg, dir);
        long now = 100_000L;
        for (int i = 0; i < 10; i++) {
            storage.recordLoginFailure(0, true, true, "198.51.100.9", now, 5, 600_000L, 900_000L,
                    10, 600_000L, 900_000L);
        }
        // before expiry nothing deleted
        assertEquals(0, storage.maintenance(now + 1000L, 600_000L));
        // after ban expiry row deleted
        assertEquals(1, storage.maintenance(now + 900_001L, 600_000L));
        assertEquals(0, storage.maintenance(now + 900_002L, 600_000L));
    }

    @Test
    public void h2BackendWorksWithSameSchema() {
        cfg.storage.type = "H2";
        storage = Storage.open(cfg, dir);
        Records.Account a = storage.register(reg("Steve", "h", "203.0.113.10", "off-1"));
        assertNotNull(storage.findAccountByUsernameLower("steve"));
        Records.LoginUpdate u = new Records.LoginUpdate();
        u.accountId = a.id;
        u.expectedPasswordHash = "h";
        u.loginIp = "203.0.113.10";
        u.now = 9000L;
        assertEquals(9000L, storage.recordLoginSuccess(u).lastLoginTime);
        storage.close();
        storage = Storage.open(cfg, dir);
        assertEquals("h", storage.findAccountByUsernameLower("steve").passwordHash);
    }

    @Test
    public void unmanagedAndFutureSchemaFailClosed() throws Exception {
        // unmanaged database: an accounts table exists but there is no meta/schema_version
        File d1 = new File(dir, "unmanaged");
        d1.mkdirs();
        File db = new File(d1, "config/unilogin/unilogin.db");
        db.getParentFile().mkdirs();
        Class.forName("org.sqlite.JDBC");
        Connection c = DriverManager.getConnection("jdbc:sqlite:" + db.getAbsolutePath());
        Statement st = c.createStatement();
        st.execute("CREATE TABLE unilogin_accounts (id INTEGER PRIMARY KEY)");
        st.close();
        c.close();
        try {
            Storage.open(cfg, d1);
            fail("unmanaged schema accepted");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.UNAVAILABLE, e.kind);
        }

        // future schema_version must fail closed and not modify the database
        File d2 = new File(dir, "future");
        d2.mkdirs();
        cfg.storage.type = "SQLITE";
        Storage s = Storage.open(cfg, d2);
        s.close();
        File db2 = new File(d2, "config/unilogin/unilogin.db");
        Connection c2 = DriverManager.getConnection("jdbc:sqlite:" + db2.getAbsolutePath());
        Statement st2 = c2.createStatement();
        st2.execute("UPDATE unilogin_meta SET meta_value='2' WHERE meta_key='schema_version'");
        st2.close();
        c2.close();
        try {
            Storage.open(cfg, d2);
            fail("future schema version accepted");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.UNAVAILABLE, e.kind);
        }
        Connection c3 = DriverManager.getConnection("jdbc:sqlite:" + db2.getAbsolutePath());
        Statement st3 = c3.createStatement();
        java.sql.ResultSet rs = st3.executeQuery("SELECT meta_value FROM unilogin_meta WHERE meta_key='schema_version'");
        assertTrue(rs.next());
        assertEquals("2", rs.getString(1)); // not downgraded/overwritten
        rs.close();
        st3.close();
        c3.close();
        // garbage schema_version also fails closed
        Connection c4 = DriverManager.getConnection("jdbc:sqlite:" + db2.getAbsolutePath());
        c4.createStatement().execute("UPDATE unilogin_meta SET meta_value='abc' WHERE meta_key='schema_version'");
        c4.close();
        try {
            Storage.open(cfg, d2);
            fail("garbage schema version accepted");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.UNAVAILABLE, e.kind);
        }
    }

    @Test
    public void closedStorageFailsClosed() {
        storage = Storage.open(cfg, dir);
        storage.close();
        try {
            storage.findAccountByUsernameLower("steve");
            fail("closed storage returned a value");
        } catch (StorageException e) {
            assertEquals(StorageException.Kind.CLOSED, e.kind);
        }
    }

    @Test
    public void ddlSplitterHandlesQuotesAndConstraints() {
        java.util.List<String> stmts = Storage.splitSql("CREATE TABLE a (x VARCHAR(5) CHECK (x IN ('a','b'))); -- c\nCREATE INDEX i ON a(x);");
        assertEquals(2, stmts.size());
        assertTrue(stmts.get(0).startsWith("CREATE TABLE a"));
        assertTrue(stmts.get(1).startsWith("CREATE INDEX i"));
    }

    @Test
    public void sqliteUrlUsesImmediateTransactionMode() {
        // transaction_mode=IMMEDIATE makes sqlite-jdbc issue BEGIN IMMEDIATE on setAutoCommit(false);
        // separately verified by a two-connection lock probe (second BEGIN IMMEDIATE gets SQLITE_BUSY).
        String url = Storage.sqliteUrl("C:\\tmp\\unilogin.db");
        assertTrue(url.startsWith("jdbc:sqlite:"));
        assertTrue(url.endsWith("?transaction_mode=IMMEDIATE"));
        assertTrue(Storage.splitSql("BEGIN IMMEDIATE; COMMIT;").size() == 2);
    }

    @Test
    public void readOnlyPoolConnectionsRejectWrites() throws Exception {
        storage = Storage.open(cfg, dir);
        storage.register(reg("Steve", "h", "203.0.113.10", "off-1"));
        Connection rc = storage.borrowReadConnection();
        try {
            // reads work on the pooled read-only connection
            try (Statement st = rc.createStatement();
                 java.sql.ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM unilogin_accounts")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
            // PRAGMA query_only=ON must reject INSERT/UPDATE/DELETE on a read connection
            boolean insertRejected = false;
            try (Statement st = rc.createStatement()) {
                st.executeUpdate("INSERT INTO unilogin_accounts (username_lower, username_canonical, "
                        + "auth_source, register_ip, register_time, updated_at) "
                        + "VALUES ('evil','Evil','OFFLINE','1.2.3.4',1,1)");
            } catch (java.sql.SQLException expected) {
                insertRejected = true;
            }
            assertTrue("read-only connection accepted INSERT", insertRejected);
            boolean deleteRejected = false;
            try (Statement st = rc.createStatement()) {
                st.executeUpdate("DELETE FROM unilogin_accounts");
            } catch (java.sql.SQLException expected) {
                deleteRejected = true;
            }
            assertTrue("read-only connection accepted DELETE", deleteRejected);
        } finally {
            storage.releaseReadConnection(rc);
        }
        assertNull(storage.findAccountByUsernameLower("evil"));
        assertNotNull(storage.findAccountByUsernameLower("steve"));
    }

    @Test
    public void concurrentReadsAndWritesUseSeparatePoolsAndDrainCleanly() throws Exception {
        storage = Storage.open(cfg, dir);
        final Records.Account a = storage.register(reg("Steve", "h", "203.0.113.10", "off-1"));
        final int writerThreads = 4;
        final int writesEach = 15;
        final int readerThreads = 6;
        final int readsEach = 40;
        final java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<Throwable>();
        final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.List<Thread> threads = new java.util.ArrayList<Thread>();
        for (int i = 0; i < writerThreads; i++) {
            final int wi = i;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        start.await();
                        for (int j = 0; j < writesEach; j++) {
                            String name = "W" + wi + "_" + j;
                            Records.Registration r = reg(name, "h", "203.0.113." + (20 + wi),
                                    "off-w-" + wi + "-" + j);
                            r.now = 2_000_000L + j;
                            storage.register(r);
                            storage.recordLoginFailure(a.id, true, false, null, 100_000L + j,
                                    1000, 86_400_000L, 900_000L, 10, 600_000L, 900_000L);
                            storage.findAccountByUsernameLower(name.toLowerCase(java.util.Locale.ROOT));
                        }
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    }
                }
            }, "test-writer-" + i);
            t.start();
            threads.add(t);
        }
        for (int i = 0; i < readerThreads; i++) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        start.await();
                        for (int j = 0; j < readsEach; j++) {
                            if (storage.findAccountByUsernameLower("steve") == null) {
                                throw new AssertionError("reader saw null account by username");
                            }
                            if (!storage.isRegistered("steve")) {
                                throw new AssertionError("reader saw not-registered");
                            }
                            if (storage.findAccountById(a.id) == null) {
                                throw new AssertionError("reader saw null account by id");
                            }
                        }
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    }
                }
            }, "test-reader-" + i);
            t.start();
            threads.add(t);
        }
        start.countDown();
        for (Thread t : threads) {
            t.join(30_000);
            assertFalse("thread hung: " + t.getName(), t.isAlive());
        }
        if (failure.get() != null) {
            throw new AssertionError("concurrent read/write failure: " + failure.get(), failure.get());
        }
        // all 60 failure increments applied exactly once, all 60 registrations visible
        assertEquals(writerThreads * writesEach, storage.findAccountById(a.id).failedAttempts);
        for (int wi = 0; wi < writerThreads; wi++) {
            for (int j = 0; j < writesEach; j++) {
                assertNotNull(storage.findAccountByUsernameLower(("W" + wi + "_" + j).toLowerCase()));
            }
        }
        // shutdown drains reads then writes, checkpoints, and the state survives reopen
        storage.close();
        storage = Storage.open(cfg, dir);
        assertEquals(writerThreads * writesEach, storage.findAccountById(a.id).failedAttempts);
        assertNotNull(storage.findAccountByUsernameLower("steve"));
    }

    @Test
    public void sqliteDdlIsCanonicalTwelveStatements() throws Exception {
        java.io.InputStream in = Storage.class.getClassLoader().getResourceAsStream("assets/unilogin/sql/sqlite.sql");
        assertNotNull("bundled SQLite DDL resource", in);
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                bos.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        byte[] raw = bos.toByteArray();
        assertEquals("canonical SQLite DDL is 3,127 bytes", 3127, raw.length);
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] dig = md.digest(raw);
        StringBuilder hex = new StringBuilder();
        for (byte b : dig) {
            hex.append(String.format("%02x", b & 0xff));
        }
        assertEquals("canonical SQLite DDL SHA-256",
                "4ce36dcdc229a702da64670a3529d41551559b0cb16c85e05d0a75620aac3791", hex.toString());
        String ddl = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
        java.util.List<String> stmts = Storage.splitSql(ddl);
        assertEquals("canonical SQLite DDL has 12 statements (4 tables + 8 indexes)", 12, stmts.size());
        int tables = 0;
        int indexes = 0;
        for (String s : stmts) {
            if (s.startsWith("CREATE TABLE IF NOT EXISTS ")) {
                tables++;
            }
            if (s.startsWith("CREATE INDEX IF NOT EXISTS ") || s.startsWith("CREATE UNIQUE INDEX IF NOT EXISTS ")) {
                indexes++;
            }
            assertFalse("statement must be single-line: " + s, s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0);
        }
        assertEquals("4 canonical tables", 4, tables);
        assertEquals("8 canonical indexes", 8, indexes);
        assertTrue(ddl.contains("PRIMARY KEY (meta_key)"));
        assertTrue(ddl.contains("CONSTRAINT ck_unilogin_accounts_auth_source CHECK"));
        assertTrue(ddl.contains("CONSTRAINT ck_unilogin_accounts_source CHECK"));
        assertTrue(ddl.contains("CONSTRAINT ck_unilogin_pending_restore_backup CHECK"));
        assertTrue(ddl.contains("CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower"));
        assertTrue(ddl.contains("CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at"));
        assertFalse("stale nested sql/sql duplicate directory must be absent",
                new File("src/main/resources/assets/unilogin/sql/sql").exists());
        // prefix substitution remains at the loader: unilogin_ -> configured prefix.
        String storageSrc = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get("src/main/java/io/github/codfish789/unilogin/db/Storage.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(storageSrc.contains("script.replace(\"unilogin_\", prefix)"));
    }
}
