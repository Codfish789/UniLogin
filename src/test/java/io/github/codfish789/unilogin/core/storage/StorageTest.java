package io.github.codfish789.unilogin.core.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.password.PasswordHasher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Real SQLite (and H2) storage tests: schema, accounts, failure counting/ban, sessions, pending_restore, purge. */
class StorageTest {
    @TempDir
    Path tmp;

    private static Config sqliteConfig(Path db) {
        Config b = Config.defaults();
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(db.toString(), 5000, "NORMAL", 1000),
                b.storage.h2, b.storage.jdbc, b.storage.pool, b.storage.writeQueue, 10000, 24, b.storage.reconnect);
        return b.withStorage(st);
    }

    private static Config h2Config(Path file) {
        Config b = Config.defaults();
        Config.Storage st = new Config.Storage("H2", "unilogin_",
                b.storage.sqlite, new Config.H2(file.toString()), b.storage.jdbc, b.storage.pool, b.storage.writeQueue,
                10000, 24, b.storage.reconnect);
        return b.withStorage(st);
    }

    private static Storage.NewAccount newAccount(String lower, String canonical, String source, String uuid, String hash,
                                                 String ip, long now) {
        Storage.NewAccount n = new Storage.NewAccount();
        n.usernameLower = lower;
        n.usernameCanonical = canonical;
        n.uuid = uuid;
        n.offlineUuid = AuthManagerForTest.offlineUuid(canonical);
        n.authSource = source;
        n.passwordHash = hash;
        n.registerIp = ip;
        n.registerTime = now;
        n.passwordUpdatedAt = hash == null ? 0 : now;
        return n;
    }

    static final class AuthManagerForTest {
        static String offlineUuid(String name) {
            return java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        }
    }

    @Test
    void sqliteSnapshotClaimsSurviveRestartAndRejectStaleConsume() throws Exception {
        exerciseRestoreClaims(sqliteConfig(tmp.resolve("claims.db")));
    }

    @Test
    void h2SnapshotClaimsSurviveRestartAndRejectStaleConsume() throws Exception {
        exerciseRestoreClaims(h2Config(tmp.resolve("claims")));
    }

    private void exerciseRestoreClaims(Config config) throws Exception {
        PendingRestore original = new PendingRestore("backup-key", null, "minecraft:overworld",
                4.5, 64.0, 7.25, 45f, 15f, new byte[]{9, 4}, "unilogin:nbt-gzip-v1", "abc", 1700L, 1700L);
        PendingRestore empty = new PendingRestore("backup-key", null, "minecraft:the_nether",
                0, 2, 0, 0, 0, null, null, null, 1701L, 1701L);
        Storage writer = new Storage(config, tmp);
        writer.open();
        try {
            java.util.concurrent.CompletableFuture<PendingRestore> first = writer.claimPendingRestore(original);
            java.util.concurrent.CompletableFuture<PendingRestore> second = writer.claimPendingRestore(empty);
            assertTrue(original.sameSnapshot(Storage.now(first)));
            assertTrue(original.sameSnapshot(Storage.now(second)));
        } finally {
            writer.close();
        }
        Storage reader = new Storage(config, tmp);
        reader.open();
        try {
            PendingRestore saved = Storage.now(reader.findPendingRestore(original.playerKey)).get();
            assertTrue(original.sameSnapshot(saved));
            Storage.now(reader.updatePendingRestoreAccount(original.playerKey, 81L, 1702L));
            PendingRestore backfilled = Storage.now(reader.findPendingRestore(original.playerKey)).get();
            assertTrue(saved.sameSnapshot(backfilled), "registration does not replace the snapshot");
            assertThrows(StorageException.class, () -> Storage.now(reader.deletePendingRestoreIfUnchanged(saved)));
            assertTrue(original.sameSnapshot(Storage.now(reader.findPendingRestore(original.playerKey)).get()));
            Storage.now(reader.deletePendingRestoreIfUnchanged(backfilled));
            assertFalse(Storage.now(reader.findPendingRestore(original.playerKey)).isPresent());

            assertTrue(empty.sameSnapshot(Storage.now(reader.claimPendingRestore(empty))));
            assertThrows(StorageException.class, () -> Storage.now(reader.deletePendingRestoreIfUnchanged(backfilled)));
            assertTrue(empty.sameSnapshot(Storage.now(reader.findPendingRestore(empty.playerKey)).get()));
            Storage.now(reader.deletePendingRestoreIfUnchanged(empty));
            assertFalse(Storage.now(reader.findPendingRestore(empty.playerKey)).isPresent());
        } finally {
            reader.close();
        }
    }

    @Test
    void sqliteTriggerRejectionIsAStorageErrorAndRegistrationCanBeRetried() throws Exception {
        Path db = tmp.resolve("reject-registration.db");
        Storage storage = new Storage(sqliteConfig(db), tmp);
        storage.open();
        try (java.sql.Connection oracle = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db);
             java.sql.Statement statement = oracle.createStatement()) {
            Storage.NewAccount account = newAccount("retry", "Retry", "OFFLINE", null, "hash", "203.0.113.8", 1700L);
            statement.execute("CREATE TRIGGER refuse_registration BEFORE INSERT ON unilogin_accounts "
                    + "BEGIN SELECT RAISE(ABORT, 'UNIQUE constraint failed: trigger rejection'); END");
            StorageException rejected = assertThrows(StorageException.class,
                    () -> Storage.now(storage.insertAccount(account)));
            assertFalse(rejected.isUniqueViolation());
            assertFalse(Storage.now(storage.findByName("retry")).isPresent());
            statement.execute("DROP TRIGGER refuse_registration");
            Storage.now(storage.insertAccount(account));
            assertTrue(Storage.now(storage.findByName("retry")).isPresent());
            StorageException duplicate = assertThrows(StorageException.class,
                    () -> Storage.now(storage.insertAccount(account)));
            assertTrue(duplicate.isUniqueViolation());
        } finally {
            storage.close();
        }
    }

    @Test
    void integrityErrorsRequireDuplicateKeyEvidence() {
        assertFalse(Storage.isUnique(new java.sql.SQLException("CHECK constraint failed", null, 19)));
        assertFalse(Storage.isUnique(new java.sql.SQLException("foreign key", "23000", 1452)));
        assertFalse(Storage.isUnique(new java.sql.SQLException("Duplicate entry", "23000", 1644)));
        assertTrue(Storage.isUnique(new java.sql.SQLException("duplicate", "23000", 1062)));
        assertTrue(Storage.isUnique(new java.sql.SQLException("duplicate", "23505")));
    }

    @Test
    void sqliteCommitErrorLeavesNoHalfWrittenSnapshotAndAllowsRetry() throws Exception {
        Path db = tmp.resolve("reject.db");
        Storage writer = new Storage(sqliteConfig(db), tmp);
        writer.open();
        try (java.sql.Connection oracle = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db);
             java.sql.Statement statement = oracle.createStatement()) {
            statement.execute("CREATE TRIGGER prevent_restore AFTER INSERT ON unilogin_pending_restore "
                    + "BEGIN SELECT RAISE(ABORT, 'test only'); END");
            PendingRestore pending = new PendingRestore("test-only", null, "minecraft:overworld",
                    5, 62, 5, 0, 0, new byte[]{7}, "unilogin:nbt-gzip-v1", "abc", 1400L, 1400L);
            assertThrows(StorageException.class, () -> Storage.now(writer.claimPendingRestore(pending)));
            statement.execute("DROP TRIGGER prevent_restore");
            assertFalse(Storage.now(writer.findPendingRestore(pending.playerKey)).isPresent());
            assertTrue(pending.sameSnapshot(Storage.now(writer.claimPendingRestore(pending))));
        } finally {
            writer.close();
        }
    }

    @Test
    void sqliteLifecycleAccountsFailuresSessionsAndPersistence() throws Exception {
        Path db = tmp.resolve("unilogin.db");
        Config cfg = sqliteConfig(db);
        long now = 1_800_000_000_000L;
        String hash = PasswordHasher.hash("Good_Pass1".getBytes(java.nio.charset.StandardCharsets.UTF_8), 10);
        long id;
        Storage storage = new Storage(cfg, tmp);
        storage.open();
        try {
            assertTrue(Files.exists(db), "sqlite db file created");
            assertEquals(0, Storage.now(storage.countAccountsByIp("203.0.113.7")));
            id = Storage.now(storage.insertAccount(newAccount("alice", "Alice", "OFFLINE", null, hash, "203.0.113.7", now)));
            assertTrue(id > 0);
            assertTrue(Files.exists(tmp.resolve("unilogin.db-wal")), "WAL file present while connection is open");
            Account a = Storage.now(storage.findByName("alice")).orElseThrow();
            assertEquals("Alice", a.usernameCanonical);
            assertEquals("OFFLINE", a.authSource);
            assertNull(a.uuid);
            assertNotNull(a.passwordHash);
            assertEquals(1, Storage.now(storage.countAccountsByIp("203.0.113.7")));
            assertTrue(Storage.now(storage.findByUuid(AuthManagerForTest.offlineUuid("Alice"))).isEmpty());
            // unique username_lower / offline_uuid
            StorageException dup = assertThrows(StorageException.class,
                    () -> Storage.now(storage.insertAccount(newAccount("alice", "ALICE", "OFFLINE", null, hash, "203.0.113.8", now))));
            assertTrue(dup.isUniqueViolation(), "duplicate username_lower is a unique violation");

            // successful login signs an IP session and bumps epoch, clears failures
            Storage.now(storage.recordLoginSuccess(id, now + 1000, "203.0.113.7", true, "203.0.113.7", now + 1_801_800_000_000L, null));
            a = Storage.now(storage.findById(id)).orElseThrow();
            assertEquals(now + 1000, a.lastLoginTime);
            assertEquals("203.0.113.7", a.sessionIp);
            assertEquals(now + 1_801_800_000_000L, a.sessionExpireTime);
            assertEquals(1, a.sessionEpoch);

            // failure threshold 3 within window -> ban, then success clears it
            Storage.FailureOutcome f1 = Storage.now(storage.recordFailure(id, "203.0.113.7", now + 2000, true, 3, 600, 900, false, 5, 600, 900));
            assertFalse(f1.accountBanned);
            assertEquals(1, f1.accountFailed);
            Storage.FailureOutcome f2 = Storage.now(storage.recordFailure(id, null, now + 2500, true, 3, 600, 900, false, 5, 600, 900));
            assertEquals(2, f2.accountFailed);
            Storage.FailureOutcome f3 = Storage.now(storage.recordFailure(id, null, now + 3000, true, 3, 600, 900, false, 5, 600, 900));
            assertTrue(f3.accountBanned);
            assertEquals(now + 3000 + 900_000L, f3.accountBanUntil);
            assertEquals(3, f3.accountFailed);
            a = Storage.now(storage.findById(id)).orElseThrow();
            assertTrue(a.banUntil > now + 3000);

            // IP failure rows are independent and persist
            Storage.FailureOutcome ip1 = Storage.now(storage.recordFailure(0, "198.51.100.9", now + 4000, false, 0, 0, 0, true, 2, 600, 300));
            assertFalse(ip1.ipBanned);
            Storage.FailureOutcome ip2 = Storage.now(storage.recordFailure(0, "198.51.100.9", now + 5000, false, 0, 0, 0, true, 2, 600, 300));
            assertTrue(ip2.ipBanned);
            assertEquals(2, ip2.ipFailed);
            assertEquals(1, Storage.now(storage.unbanIp("198.51.100.9")));

            // password change, logout, unban
            String hash2 = PasswordHasher.hash("Other_Pass2".getBytes(java.nio.charset.StandardCharsets.UTF_8), 10);
            Storage.now(storage.changePassword(id, hash2, now + 6000, false));
            a = Storage.now(storage.findById(id)).orElseThrow();
            assertEquals(hash2, a.passwordHash);
            assertNull(a.sessionIp);
            assertEquals(0, a.sessionExpireTime);
            assertEquals(2, a.sessionEpoch);
            Storage.now(storage.logout(id, now + 7000));
            a = Storage.now(storage.findById(id)).orElseThrow();
            assertEquals(3, a.sessionEpoch);
            assertEquals(1, Storage.now(storage.unbanAccount("alice", now + 8000)));
            a = Storage.now(storage.findById(id)).orElseThrow();
            assertEquals(0, a.banUntil);
            assertEquals(0, a.failedAttempts);

            // pending_restore: first write wins, must not be overwritten by an empty snapshot
            PendingRestore row = new PendingRestore("player-key-1", id, "minecraft:overworld", 1.5, 64.0, -3.5, 90f, 10f,
                    new byte[]{1, 2, 3}, "unilogin:nbt-gzip-v1", "abc", now, now);
            Storage.now(storage.upsertPendingRestore(row));
            PendingRestore row2 = new PendingRestore("player-key-1", id, "minecraft:the_nether", 0, 0, 0, 0, 0,
                    null, null, null, now, now + 1);
            Storage.now(storage.upsertPendingRestore(row2));
            PendingRestore got = Storage.now(storage.findPendingRestore("player-key-1")).orElseThrow();
            assertEquals("minecraft:overworld", got.dimension);
            assertEquals(1.5, got.posX);
            assertNotNull(got.inventoryBackup);
            Storage.now(storage.updatePendingRestoreAccount("player-key-1", id, now + 2));
            Storage.now(storage.deletePendingRestore("player-key-1"));
            assertTrue(Storage.now(storage.findPendingRestore("player-key-1")).isEmpty());
        } finally {
            storage.close();
        }
        // reopen: data survived shutdown/checkpoint
        Storage reopened = new Storage(cfg, tmp);
        reopened.open();
        try {
            Account a = Storage.now(reopened.findByName("alice")).orElseThrow();
            assertEquals(id, a.id);
            assertTrue(a.passwordHash.startsWith("$unilogin$bcrypt-sha256$"));
        } finally {
            reopened.close();
        }
    }

    @Test
    void firstPasswordBindAndPurge() throws Exception {
        Path db = tmp.resolve("purge.db");
        Config cfg = sqliteConfig(db);
        long now = System.currentTimeMillis();
        Storage storage = new Storage(cfg, tmp);
        storage.open();
        try {
            // PREMIUM_VERIFIED with NULL hash -> first set password allowed once
            long pid = Storage.now(storage.insertAccount(newAccount("prem", "Prem", "PREMIUM_VERIFIED",
                    "11111111-1111-4111-8111-111111111111", null, "203.0.113.10", now)));
            assertTrue(Storage.now(storage.setFirstPassword(pid, "$unilogin$bcrypt-sha256$12$" + "a".repeat(53), now + 1)));
            assertFalse(Storage.now(storage.setFirstPassword(pid, "$unilogin$bcrypt-sha256$12$" + "b".repeat(53), now + 2)));
            // bind uuid on an OFFLINE account
            long oid = Storage.now(storage.insertAccount(newAccount("offline", "Offline", "OFFLINE", null,
                    "$unilogin$bcrypt-sha256$12$" + "c".repeat(53), "203.0.113.11", now)));
            Storage.now(storage.bindUuid(oid, "22222222-2222-4222-8222-222222222222", "PREMIUM_VERIFIED", null, null, null, now + 3));
            Account off = Storage.now(storage.findById(oid)).orElseThrow();
            assertEquals("22222222-2222-4222-8222-222222222222", off.uuid);
            assertEquals("PREMIUM_VERIFIED", off.authSource);
            assertNotNull(off.passwordHash, "binding keeps the existing password");

            // purge: old inactive account removed, recent account kept, old restore rows removed
            Storage.NewAccount old = newAccount("olduser", "Olduser", "OFFLINE", null,
                    "$unilogin$bcrypt-sha256$12$" + "d".repeat(53), "203.0.113.12", now - 10 * 86400000L);
            long oldId = Storage.now(storage.insertAccount(old));
            long cutoff = now - 5 * 86400000L;
            long[] deleted = Storage.now(storage.purge(cutoff, now));
            assertEquals(1, deleted[0]);
            assertTrue(Storage.now(storage.findById(oldId)).isEmpty());
            assertTrue(Storage.now(storage.findById(oid)).isPresent());
        } finally {
            storage.close();
        }
    }

    @Test
    void h2BackendInitializesAndPersists() throws Exception {
        Path file = tmp.resolve("unilogin-h2");
        Config cfg = h2Config(file);
        long now = 1_800_000_000_000L;
        String hash = PasswordHasher.hash("Good_Pass1".getBytes(java.nio.charset.StandardCharsets.UTF_8), 10);
        Storage storage = new Storage(cfg, tmp);
        storage.open();
        try {
            long id = Storage.now(storage.insertAccount(newAccount("h2user", "H2User", "OFFLINE", null, hash, "203.0.113.20", now)));
            assertTrue(id > 0);
            Account a = Storage.now(storage.findByName("h2user")).orElseThrow();
            assertEquals("OFFLINE", a.authSource);
            assertTrue(Storage.now(storage.recordFailure(id, null, now + 1, true, 2, 600, 60, false, 0, 0, 0)).accountFailed == 1);
        } finally {
            storage.close();
        }
        assertTrue(Files.exists(tmp.resolve("unilogin-h2.mv.db")));
    }

    @Test
    void failureWindowIsPureAndResetsAfterExpiry() {
        Storage.FailureUpdate u = Storage.nextFailure(0, 0, 0, 1000L, 600_000L, 3, 90_000L);
        assertEquals(1, u.failedAttempts);
        assertEquals(1000L, u.firstFailTime);
        assertEquals(0L, u.banUntil);
        u = Storage.nextFailure(1, 1000L, 0, 2000L, 600_000L, 3, 90_000L);
        assertEquals(2, u.failedAttempts);
        u = Storage.nextFailure(2, 1000L, 0, 3000L, 600_000L, 3, 90_000L);
        assertEquals(3, u.failedAttempts);
        assertEquals(93_000L, u.banUntil);
        // expired ban + stale window: fresh count
        u = Storage.nextFailure(3, 1000L, 5000L, 10_000L, 600_000L, 3, 90_000L);
        assertEquals(1, u.failedAttempts);
        assertEquals(10_000L, u.firstFailTime);
        assertEquals(0L, u.banUntil);
        // active ban stays unchanged
        u = Storage.nextFailure(1, 1000L, 500_000L, 10_000L, 600_000L, 3, 90_000L);
        assertEquals(1, u.failedAttempts);
        assertEquals(500_000L, u.banUntil);
    }
}
