package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.ApiBridge;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.storage.Account;
import io.github.codfish789.unilogin.storage.AccountDao;
import io.github.codfish789.unilogin.storage.PendingRestore;
import io.github.codfish789.unilogin.storage.PendingRestoreDao;
import io.github.codfish789.unilogin.storage.Storage;
import io.github.codfish789.unilogin.storage.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** SQLite storage tests: schema, constraints, WAL/BEGIN IMMEDIATE, pending_restore, purge, fail-closed. */
class StorageTest {
    private static Config cfg() {
        Config c = ConfigLoader.defaults();
        c.sqliteFile = "config/unilogin/test.db";
        c.bcryptCost = 10;
        return c;
    }

    private static Account account(String name, String source) {
        long now = System.currentTimeMillis();
        Account a = new Account();
        a.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        a.usernameCanonical = name;
        if ("OFFLINE".equals(source)) {
            a.uuid = null;
            a.offlineUuid = ApiBridge.offlineUuid(name).toString();
            a.authSource = "OFFLINE";
            a.passwordHash = "$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.";
        } else if ("PREMIUM_VERIFIED".equals(source)) {
            a.uuid = java.util.UUID.nameUUIDFromBytes(("premium:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            a.offlineUuid = ApiBridge.offlineUuid(name).toString();
            a.authSource = "PREMIUM_VERIFIED";
            a.passwordHash = null;
        } else {
            a.uuid = java.util.UUID.nameUUIDFromBytes(("unknown:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            a.offlineUuid = ApiBridge.offlineUuid(name).toString();
            a.authSource = "UNKNOWN";
            a.passwordHash = "$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.";
        }
        a.registerIp = "203.0.113.10";
        a.registerTime = now;
        a.passwordUpdatedAt = now;
        a.updatedAt = now;
        return a;
    }

    @Test
    void schemaInitializesWalAndConstraints(@TempDir Path dir) throws Exception {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init(), "sqlite init must succeed");
        assertTrue(s.isAvailable());
        Path db = dir.resolve(c.sqliteFile).toAbsolutePath();
        assertTrue(Files.exists(db));
        Class.forName("org.sqlite.JDBC");
        try (Connection raw = DriverManager.getConnection("jdbc:sqlite:" + db); Statement st = raw.createStatement()) {
            try (ResultSet rs = st.executeQuery("PRAGMA journal_mode")) {
                assertTrue(rs.next());
                assertEquals("wal", rs.getString(1).toLowerCase(java.util.Locale.ROOT), "WAL must be enabled");
            }
            List<String> tables = new ArrayList<>();
            try (ResultSet rs = st.executeQuery("SELECT name FROM sqlite_master WHERE type='table'")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            assertTrue(tables.containsAll(List.of("unilogin_meta", "unilogin_accounts", "unilogin_ip_bans", "unilogin_pending_restore")));
            try (ResultSet rs = st.executeQuery("SELECT meta_value FROM unilogin_meta WHERE meta_key='schema_version'")) {
                assertTrue(rs.next());
                assertEquals("1", rs.getString(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT meta_value FROM unilogin_meta WHERE meta_key='registration_gate'")) {
                assertTrue(rs.next());
                assertEquals("0", rs.getString(1));
            }
            // idempotent re-init on the same storage object
            assertTrue(s.init());
        }
        s.close();
        // Reopen persists schema and data
        Storage s2 = new Storage(dir, c);
        assertTrue(s2.init());
        s2.close();
    }

    @Test
    void writeTransactionsUseBeginImmediate(@TempDir Path dir) throws Exception {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        Path db = dir.resolve(c.sqliteFile).toAbsolutePath();
        Class.forName("org.sqlite.JDBC");
        Connection a = DriverManager.getConnection("jdbc:sqlite:" + db + "?transaction_mode=IMMEDIATE");
        Connection b = DriverManager.getConnection("jdbc:sqlite:" + db);
        try {
            a.setAutoCommit(false);
            try (Statement st = a.createStatement()) {
                st.executeUpdate("INSERT INTO unilogin_meta(meta_key, meta_value, updated_at) VALUES ('lock_a','1',0)");
            }
            // A holds the RESERVED/write lock from BEGIN IMMEDIATE, so another writer must fail quickly.
            try (Statement st = b.createStatement()) {
                st.execute("PRAGMA busy_timeout = 100");
                assertThrows(java.sql.SQLException.class, () ->
                        st.executeUpdate("INSERT INTO unilogin_meta(meta_key, meta_value, updated_at) VALUES ('lock_b','1',0)"));
            }
            a.rollback();
        } finally {
            a.close();
            b.close();
            s.close();
        }
    }

    @Test
    void accountConstraintsAndCrud(@TempDir Path dir) {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        try {
            Account alice = account("Alice", "OFFLINE");
            long aliceId = s.write(conn -> AccountDao.insert(conn, c.tablePrefix, alice));
            assertTrue(aliceId > 0);
            Account read = s.read(conn -> AccountDao.findByName(conn, c.tablePrefix, "alice", false));
            assertEquals("Alice", read.usernameCanonical);
            assertEquals("OFFLINE", read.authSource);
            assertNull(read.uuid);
            assertNotNull(read.offlineUuid);
            assertTrue(read.passwordHash.startsWith("$unilogin$bcrypt-sha256$"));
            assertEquals(aliceId, s.read(conn -> AccountDao.findByName(conn, c.tablePrefix, "ALICE".toLowerCase(java.util.Locale.ROOT), false)).id);
            // unique username_lower (case variants collide)
            assertThrows(StorageException.class, () -> s.write(conn -> AccountDao.insert(conn, c.tablePrefix, account("alice", "OFFLINE"))));
            // CHECK: OFFLINE must have NULL uuid
            Account badOffline = account("Bad1", "OFFLINE");
            badOffline.uuid = java.util.UUID.randomUUID().toString();
            assertThrows(StorageException.class, () -> s.write(conn -> AccountDao.insert(conn, c.tablePrefix, badOffline)));
            // CHECK: UNKNOWN must have password
            Account badUnknown = account("Bad2", "UNKNOWN");
            badUnknown.passwordHash = null;
            assertThrows(StorageException.class, () -> s.write(conn -> AccountDao.insert(conn, c.tablePrefix, badUnknown)));
            // PREMIUM_VERIFIED with NULL hash is allowed; UNKNOWN and 2 OFFLINE NULL uuids allowed
            Account premium = account("Bob", "PREMIUM_VERIFIED");
            long bobId = s.write(conn -> AccountDao.insert(conn, c.tablePrefix, premium));
            assertTrue(bobId > 0);
            Account p2 = s.read(conn -> AccountDao.findByUuid(conn, c.tablePrefix, premium.uuid, false));
            assertEquals("Bob", p2.usernameCanonical);
            assertNull(p2.passwordHash);
            // second OFFLINE account with different name
            Account carol = account("Carol", "OFFLINE");
            assertTrue(s.write(conn -> AccountDao.insert(conn, c.tablePrefix, carol)) > 0);
            // duplicate uuid rejected
            Account dupUuid = account("Other", "PREMIUM_VERIFIED");
            dupUuid.uuid = premium.uuid;
            assertThrows(StorageException.class, () -> s.write(conn -> AccountDao.insert(conn, c.tablePrefix, dupUuid)));
            assertEquals(2, s.<Integer>read(conn -> AccountDao.countByRegisterIp(conn, c.tablePrefix, "203.0.113.10")),
                    "counts only OFFLINE/UNKNOWN registrations from this register_ip");
            // update
            read.lastLoginTime = 1234L;
            read.lastLoginIp = "198.51.100.7";
            read.updatedAt = 4321L;
            s.write(conn -> {
                AccountDao.update(conn, c.tablePrefix, read);
                return null;
            });
            Account after = s.read(conn -> AccountDao.findById(conn, c.tablePrefix, aliceId, false));
            assertEquals(1234L, after.lastLoginTime);
            assertEquals("198.51.100.7", after.lastLoginIp);
            assertEquals(4321L, after.updatedAt);
            assertTrue(s.<Boolean>read(conn -> AccountDao.existsByName(conn, c.tablePrefix, "alice")));
            // delete
            assertTrue(s.<Boolean>write(conn -> AccountDao.deleteByName(conn, c.tablePrefix, "carol")));
            assertFalse(s.<Boolean>read(conn -> AccountDao.existsByName(conn, c.tablePrefix, "carol")));
        } finally {
            s.close();
        }
    }

    @Test
    void failureWindowAlgorithm() {
        long now = 1_000_000L;
        long w = 600_000L;
        long ban = 900_000L;
        long[] r = AccountDao.nextFailure(0, 0, 0, now, w, 5, ban);
        assertArrayEquals(new long[]{1, now, 0}, r);
        r = AccountDao.nextFailure(1, now - 1000, 0, now, w, 5, ban);
        assertArrayEquals(new long[]{2, now - 1000, 0}, r);
        r = AccountDao.nextFailure(4, now - 5000, 0, now, w, 5, ban);
        assertArrayEquals(new long[]{5, now - 5000, now + ban}, r);
        // active ban: unchanged
        r = AccountDao.nextFailure(5, now - 5000, now + 100, now, w, 5, ban);
        assertArrayEquals(new long[]{5, now - 5000, now + 100}, r);
        // expired ban: lazy reset then count as first failure
        r = AccountDao.nextFailure(5, now - 5000, now - 1, now, w, 5, ban);
        assertArrayEquals(new long[]{1, now, 0}, r);
        // window expired: reset
        r = AccountDao.nextFailure(4, now - w - 1, 0, now, w, 5, ban);
        assertArrayEquals(new long[]{1, now, 0}, r);
    }

    @Test
    void failureCountersAndUnban(@TempDir Path dir) {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        try {
            Account alice = account("Alice", "OFFLINE");
            long id = s.write(conn -> AccountDao.insert(conn, c.tablePrefix, alice));
            AccountDao.FailureState f1 = s.write(conn -> AccountDao.recordFailure(conn, c.tablePrefix, false, id, true, "203.0.113.10", true,
                    5000L, 600_000L, 2, 900_000L, 600_000L, 2, 300_000L));
            assertEquals(1, f1.accountFailedAttempts);
            assertEquals(0, f1.accountBanUntil);
            assertEquals(1, f1.ipFailedAttempts);
            AccountDao.FailureState f2 = s.write(conn -> AccountDao.recordFailure(conn, c.tablePrefix, false, id, true, "203.0.113.10", true,
                    6000L, 600_000L, 2, 900_000L, 600_000L, 2, 300_000L));
            assertEquals(2, f2.accountFailedAttempts);
            assertEquals(6000L + 900_000L, f2.accountBanUntil);
            assertEquals(2, f2.ipFailedAttempts);
            assertEquals(6000L + 300_000L, f2.ipBanUntil);
            // ip row present and IP ban read
            assertEquals(6000L + 300_000L - 7000L, s.<Long>read(conn -> AccountDao.ipBanRemaining(conn, c.tablePrefix, "203.0.113.10", 7000L)));
            // unknown-user failure only touches ip_bans
            AccountDao.FailureState f3 = s.write(conn -> AccountDao.recordFailure(conn, c.tablePrefix, false, -1, false, "198.51.100.1", true,
                    8000L, 600_000L, 5, 900_000L, 600_000L, 2, 300_000L));
            assertEquals(0, f3.accountFailedAttempts);
            assertEquals(1, f3.ipFailedAttempts);
            // unban account clears counters
            assertTrue(s.<Boolean>write(conn -> AccountDao.unbanAccount(conn, c.tablePrefix, "alice", 9000L)));
            Account after = s.read(conn -> AccountDao.findById(conn, c.tablePrefix, id, false));
            assertEquals(0, after.failedAttempts);
            assertEquals(0, after.firstFailTime);
            assertEquals(0, after.banUntil);
            assertFalse(s.<Boolean>write(conn -> AccountDao.unbanAccount(conn, c.tablePrefix, "nobody", 9000L)));
            // unban ip removes the row
            assertTrue(s.<Boolean>write(conn -> AccountDao.unbanIp(conn, c.tablePrefix, "203.0.113.10")));
            assertFalse(s.<Boolean>write(conn -> AccountDao.unbanIp(conn, c.tablePrefix, "203.0.113.10")));
            assertEquals(0L, s.<Long>read(conn -> AccountDao.ipBanRemaining(conn, c.tablePrefix, "203.0.113.10", 9000L)));
        } finally {
            s.close();
        }
    }

    @Test
    void oldRecoveryCannotConsumeANewerPendingRestore(@TempDir Path dir) {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        try {
            PendingRestore r = new PendingRestore();
            r.playerKey = "00000000-0000-4000-8000-000000000003";
            r.dimension = "minecraft:overworld";
            r.createdAt = 1000L;
            r.updatedAt = 1000L;
            assertFalse(s.<Boolean>read(conn -> PendingRestoreDao.exists(conn, c.tablePrefix, r.playerKey)));
            PendingRestore stored = s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, r, 1000L));
            assertTrue(s.<Boolean>read(conn -> PendingRestoreDao.exists(conn, c.tablePrefix, r.playerKey)));
            assertFalse(s.<Boolean>write(conn -> PendingRestoreDao.deleteIfUnchanged(conn, c.tablePrefix,
                    r.playerKey, stored.updatedAt - 1)));
            assertTrue(s.<Boolean>read(conn -> PendingRestoreDao.exists(conn, c.tablePrefix, r.playerKey)));
            assertTrue(s.<Boolean>write(conn -> PendingRestoreDao.deleteIfUnchanged(conn, c.tablePrefix,
                    r.playerKey, stored.updatedAt)));
            assertFalse(s.<Boolean>read(conn -> PendingRestoreDao.exists(conn, c.tablePrefix, r.playerKey)));
        } finally {
            s.close();
        }
    }

    @Test
    void pendingRestoreSaveIsAuthoritativeAndNeverOverwritten(@TempDir Path dir) {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        try {
            PendingRestore r = new PendingRestore();
            r.playerKey = "00000000-0000-4000-8000-000000000001";
            r.accountId = 7L;
            r.dimension = "minecraft:overworld";
            r.posX = 1.5;
            r.posY = 64.0;
            r.posZ = -3.25;
            r.yaw = 90f;
            r.pitch = 10f;
            r.createdAt = 1000L;
            r.updatedAt = 1000L;
            PendingRestore stored = s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, r, 1000L));
            assertNotNull(stored);
            assertEquals("minecraft:overworld", stored.dimension);
            assertEquals(1.5, stored.posX);
            assertEquals(-3.25, stored.posZ);
            assertNull(stored.inventoryBackup);
            assertNull(stored.backupFormat);
            // a second save with different position must NOT overwrite the authoritative row
            PendingRestore second = new PendingRestore();
            second.playerKey = r.playerKey;
            second.accountId = 99L;
            second.dimension = "minecraft:the_nether";
            second.posX = 999;
            second.posY = 10;
            second.posZ = 999;
            second.createdAt = 2000L;
            second.updatedAt = 2000L;
            PendingRestore again = s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, second, 2000L));
            assertEquals("minecraft:overworld", again.dimension, "existing row wins");
            assertEquals(1.5, again.posX);
            assertEquals(7L, again.accountId, "account id must not be overwritten either");
            // backfill account_id for a row whose account was not yet known
            PendingRestore n = new PendingRestore();
            n.playerKey = "00000000-0000-4000-8000-000000000002";
            n.dimension = "minecraft:overworld";
            n.posX = 0;
            n.posY = 70;
            n.posZ = 0;
            n.createdAt = 3000L;
            n.updatedAt = 3000L;
            s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, n, 3000L));
            s.write(conn -> {
                PendingRestoreDao.backfillAccount(conn, c.tablePrefix, n.playerKey, 42L, 4000L);
                return null;
            });
            PendingRestore backfilled = s.read(conn -> PendingRestoreDao.find(conn, c.tablePrefix, n.playerKey));
            assertEquals(42L, backfilled.accountId);
            // backup columns nullability: has backup requires all three
            byte[] blob = {1, 2, 3, 4, 5};
            PendingRestore b = new PendingRestore();
            b.playerKey = "00000000-0000-4000-8000-000000000003";
            b.dimension = "minecraft:overworld";
            b.posX = 1;
            b.posY = 2;
            b.posZ = 3;
            b.inventoryBackup = blob;
            b.backupFormat = "unilogin:nbt-gzip-v1";
            b.backupSha256 = io.github.codfish789.unilogin.crypto.CryptoUtil.sha256Hex(blob);
            b.createdAt = 5000L;
            b.updatedAt = 5000L;
            PendingRestore sb = s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, b, 5000L));
            assertArrayEquals(blob, sb.inventoryBackup);
            assertEquals("unilogin:nbt-gzip-v1", sb.backupFormat);
            // bad combination rejected by CHECK (backup without format)
            PendingRestore bad = new PendingRestore();
            bad.playerKey = "00000000-0000-4000-8000-000000000004";
            bad.dimension = "minecraft:overworld";
            bad.inventoryBackup = blob;
            bad.createdAt = 1;
            bad.updatedAt = 1;
            assertThrows(StorageException.class, () -> s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, bad, 1L)));
            // delete
            assertTrue(s.<Boolean>write(conn -> PendingRestoreDao.delete(conn, c.tablePrefix, r.playerKey)));
            assertNull(s.read(conn -> PendingRestoreDao.find(conn, c.tablePrefix, r.playerKey)));
        } finally {
            s.close();
        }
    }

    @Test
    void purgeDoesNotTruncateTheSetOfOnlinePlayers(@TempDir Path dir) {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        try {
            Account online = account("Protected", "OFFLINE");
            Account inactive = account("Inactive", "OFFLINE");
            online.registerTime = inactive.registerTime = 1L;
            s.write(conn -> AccountDao.insert(conn, c.tablePrefix, online));
            s.write(conn -> AccountDao.insert(conn, c.tablePrefix, inactive));
            Set<String> names = new java.util.LinkedHashSet<>();
            for (int i = 0; i < 500; i++) {
                names.add("player" + i);
            }
            names.add(online.usernameLower);
            AccountDao.PurgeBatch batch = s.write(conn ->
                    AccountDao.purgeBatch(conn, c.tablePrefix, 100L, 1000L, names, 1));
            assertEquals(1, batch.accountsDeleted);
            assertNotNull(s.read(conn -> AccountDao.findByName(conn, c.tablePrefix, online.usernameLower, false)));
            assertNull(s.read(conn -> AccountDao.findByName(conn, c.tablePrefix, inactive.usernameLower, false)));
        } finally {
            s.close();
        }
    }

    @Test
    void outstandingReaderClosesOnReturnAfterShutdown(@TempDir Path dir) throws Exception {
        Storage storage = new Storage(dir, cfg());
        assertTrue(storage.init());
        try {
            Connection retired = storage.read(connection -> {
                storage.close();
                return connection;
            });
            assertTrue(retired.isClosed());
        } finally {
            storage.close();
        }
    }

    @Test
    void outstandingReaderNeverJoinsReplacementPool(@TempDir Path dir) throws Exception {
        Storage storage = new Storage(dir, cfg());
        assertTrue(storage.init());
        try {
            Connection retired = storage.read(connection -> {
                storage.close();
                assertTrue(storage.init());
                return connection;
            });
            assertTrue(retired.isClosed());
            assertTrue(storage.<Boolean>read(connection -> !connection.isClosed()));
        } finally {
            storage.close();
        }
    }

    @Test
    void purgeBatchDeletesInactiveAndKeepsOnlineBannedAndRecent(@TempDir Path dir) {
        Config c = cfg();
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        try {
            long now = 10_000_000_000L;
            Account old = account("OldOne", "OFFLINE");
            old.registerTime = now - 100L;
            old.lastLoginTime = now - 100 * 86_400_000L;
            old.updatedAt = old.lastLoginTime;
            Account recent = account("Recent", "OFFLINE");
            recent.registerTime = now - 1000L;
            recent.lastLoginTime = now - 1000L;
            Account banned = account("Banned", "OFFLINE");
            banned.registerTime = now - 100 * 86_400_000L;
            banned.lastLoginTime = now - 100 * 86_400_000L;
            banned.banUntil = now + 1000L;
            Account online = account("Online", "OFFLINE");
            online.registerTime = now - 100 * 86_400_000L;
            online.lastLoginTime = now - 100 * 86_400_000L;
            long oldId = s.write(conn -> AccountDao.insert(conn, c.tablePrefix, old));
            s.write(conn -> AccountDao.insert(conn, c.tablePrefix, recent));
            s.write(conn -> AccountDao.insert(conn, c.tablePrefix, banned));
            long onlineId = s.write(conn -> AccountDao.insert(conn, c.tablePrefix, online));
            PendingRestore r1 = new PendingRestore();
            r1.playerKey = "pk-old";
            r1.accountId = oldId;
            r1.dimension = "minecraft:overworld";
            r1.createdAt = now - 1000;
            r1.updatedAt = now - 1000;
            r1.inventoryBackup = new byte[]{9};
            r1.backupFormat = "unilogin:nbt-gzip-v1";
            r1.backupSha256 = io.github.codfish789.unilogin.crypto.CryptoUtil.sha256Hex(new byte[]{9});
            s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, r1, r1.updatedAt));
            PendingRestore r2 = new PendingRestore();
            r2.playerKey = "pk-online";
            r2.accountId = onlineId;
            r2.dimension = "minecraft:overworld";
            r2.createdAt = now - 1000;
            r2.updatedAt = now - 1000;
            s.writeFull(conn -> PendingRestoreDao.saveIfAbsent(conn, c.tablePrefix, r2, r2.updatedAt));
            long cutoff = now - 30 * 86_400_000L;
            Set<String> onlineNames = new HashSet<>();
            onlineNames.add("online");
            AccountDao.PurgeBatch b = s.write(conn -> AccountDao.purgeBatch(conn, c.tablePrefix, cutoff, now, onlineNames, 500));
            assertEquals(1, b.accountsDeleted, "only the inactive non-online non-banned account is purged");
            assertEquals(1, b.restoresDeleted, "pending_restore of purged account is deleted");
            assertFalse(s.<Boolean>read(conn -> AccountDao.existsByName(conn, c.tablePrefix, "oldone")));
            assertNull(s.read(conn -> PendingRestoreDao.find(conn, c.tablePrefix, "pk-old")));
            assertTrue(s.<Boolean>read(conn -> AccountDao.existsByName(conn, c.tablePrefix, "recent")));
            assertTrue(s.<Boolean>read(conn -> AccountDao.existsByName(conn, c.tablePrefix, "banned")));
            assertTrue(s.<Boolean>read(conn -> AccountDao.existsByName(conn, c.tablePrefix, "online")));
            assertNotNull(s.read(conn -> PendingRestoreDao.find(conn, c.tablePrefix, "pk-online")));
        } finally {
            s.close();
        }
    }

    @Test
    void schemaFailClosedOnTooNewVersionAndUnmanagedTables(@TempDir Path dir) throws Exception {
        Config c = cfg();
        c.sqliteFile = "config/unilogin/new.db";
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        s.close();
        Path db = dir.resolve(c.sqliteFile);
        Class.forName("org.sqlite.JDBC");
        try (Connection raw = DriverManager.getConnection("jdbc:sqlite:" + db); Statement st = raw.createStatement()) {
            st.executeUpdate("UPDATE unilogin_meta SET meta_value='2' WHERE meta_key='schema_version'");
        }
        Storage tooNew = new Storage(dir, c);
        assertFalse(tooNew.init(), "schema_version 2 must fail closed");
        assertTrue(tooNew.isDeterministicFailure());
        assertFalse(tooNew.isAvailable());
        assertThrows(StorageException.class, () -> tooNew.read(conn -> 1));
        tooNew.closeResourcesQuietly();

        // unmanaged tables without schema_version
        Config c2 = cfg();
        c2.sqliteFile = "config/unilogin/unmanaged.db";
        Path db2 = dir.resolve(c2.sqliteFile);
        Files.createDirectories(db2.getParent());
        try (Connection raw = DriverManager.getConnection("jdbc:sqlite:" + db2); Statement st = raw.createStatement()) {
            st.executeUpdate("CREATE TABLE unilogin_accounts (id INTEGER PRIMARY KEY)");
        }
        Storage unmanaged = new Storage(dir, c2);
        assertFalse(unmanaged.init(), "unmanaged tables must fail closed");
        assertTrue(unmanaged.isDeterministicFailure());
        unmanaged.closeResourcesQuietly();

        // invalid schema_version text
        Config c3 = cfg();
        c3.sqliteFile = "config/unilogin/badver.db";
        Storage s3 = new Storage(dir, c3);
        assertTrue(s3.init());
        s3.close();
        Path db3 = dir.resolve(c3.sqliteFile);
        try (Connection raw = DriverManager.getConnection("jdbc:sqlite:" + db3); Statement st = raw.createStatement()) {
            st.executeUpdate("UPDATE unilogin_meta SET meta_value='abc' WHERE meta_key='schema_version'");
        }
        Storage bad = new Storage(dir, c3);
        assertFalse(bad.init());
        assertTrue(bad.isDeterministicFailure());
        bad.closeResourcesQuietly();
    }

    @Test
    void concurrentWritesAreSerializedWithoutLoss(@TempDir Path dir) throws Exception {
        Config c = cfg();
        c.writeQueueCapacity = 256;
        Storage s = new Storage(dir, c);
        assertTrue(s.init());
        int threads = 6;
        int perThread = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int tt = t;
            futures.add(pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        Account a = account("User" + tt + "x" + i, "OFFLINE");
                        s.write(conn -> AccountDao.insert(conn, c.tablePrefix, a));
                        ok.incrementAndGet();
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        start.countDown();
        for (java.util.concurrent.Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        assertEquals(threads * perThread, ok.get());
        int count = s.<Integer>read(conn -> {
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + c.tablePrefix + "accounts")) {
                rs.next();
                return rs.getInt(1);
            }
        });
        assertEquals(threads * perThread, count);
        s.close();
        // survive close/reopen
        Storage s2 = new Storage(dir, c);
        assertTrue(s2.init());
        assertEquals(threads * perThread, s2.<Integer>read(conn -> {
            try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + c.tablePrefix + "accounts")) {
                rs.next();
                return rs.getInt(1);
            }
        }));
        s2.close();
    }

    @Test
    void h2BackendInitializesWhenDriversBundled(@TempDir Path dir) {
        Config c = ConfigLoader.defaults();
        c.storageType = "H2";
        c.h2File = "config/unilogin/test-h2";
        Storage s = new Storage(dir, c);
        try {
            assertTrue(s.init(), "H2 embedded init");
            Account a = account("H2User", "OFFLINE");
            long id = s.write(conn -> AccountDao.insert(conn, c.tablePrefix, a));
            assertTrue(id > 0);
            assertEquals("H2User", s.read(conn -> AccountDao.findById(conn, c.tablePrefix, id, false)).usernameCanonical);
            assertTrue(s.useForUpdate(), "H2 uses SELECT ... FOR UPDATE");
        } finally {
            s.close();
        }
    }
}
