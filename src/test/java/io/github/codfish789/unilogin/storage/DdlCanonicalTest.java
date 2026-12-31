package io.github.codfish789.unilogin.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/**
 * Canonical SQLite DDL unification (hardening spec 4): 12 single-line statements (4 tables + 8
 * indexes), unilogin_ literals in the constant with load-time prefix substitution.
 */
class DdlCanonicalTest {
    /** Exact copy of hardening/canonical_sqlite.sql (12 statements / 3,127 bytes). */
    private static final String CANONICAL = """
            CREATE TABLE IF NOT EXISTS unilogin_meta ( meta_key VARCHAR(64) NOT NULL, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (meta_key) );
            CREATE TABLE IF NOT EXISTS unilogin_accounts ( id INTEGER PRIMARY KEY AUTOINCREMENT, username_lower VARCHAR(32) NOT NULL COLLATE BINARY, username_canonical VARCHAR(32) NOT NULL, uuid VARCHAR(36) NULL COLLATE BINARY, offline_uuid VARCHAR(36) NULL COLLATE BINARY, auth_source VARCHAR(16) NOT NULL, password_hash VARCHAR(100) NULL, register_ip VARCHAR(45) NOT NULL COLLATE BINARY, last_login_ip VARCHAR(45) NULL COLLATE BINARY, register_time BIGINT NOT NULL, last_login_time BIGINT NOT NULL DEFAULT 0, password_updated_at BIGINT NOT NULL DEFAULT 0, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, session_ip VARCHAR(45) NULL COLLATE BINARY, session_expire_time BIGINT NOT NULL DEFAULT 0, session_epoch BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT ck_unilogin_accounts_source CHECK ( (auth_source = 'OFFLINE' AND uuid IS NULL AND password_hash IS NOT NULL) OR (auth_source = 'UNKNOWN' AND uuid IS NOT NULL AND password_hash IS NOT NULL) OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL) ) );
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_ip_bans ( ip_address VARCHAR(45) NOT NULL COLLATE BINARY, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, PRIMARY KEY (ip_address) );
            CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_pending_restore ( player_key VARCHAR(64) NOT NULL COLLATE BINARY, account_id BIGINT NULL, dimension VARCHAR(128) NOT NULL, pos_x DOUBLE NOT NULL, pos_y DOUBLE NOT NULL, pos_z DOUBLE NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, inventory_backup BLOB NULL, backup_format VARCHAR(32) NULL, backup_sha256 VARCHAR(64) NULL COLLATE BINARY, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (player_key), CONSTRAINT ck_unilogin_pending_restore_backup CHECK ( (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL) OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL) ) );
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
            """;

    private static List<String> canonicalStatements() {
        List<String> out = new ArrayList<>();
        for (String line : CANONICAL.split("\n")) {
            String s = line.trim();
            if (!s.isEmpty()) out.add(s.endsWith(";") ? s.substring(0, s.length() - 1) : s);
        }
        return out;
    }

    @Test
    void sqliteDdlMatchesCanonicalTwelveSingleLineStatements() {
        List<String> expected = canonicalStatements();
        assertEquals(12, expected.size(), "canonical = 4 tables + 8 indexes");
        assertEquals(expected, Ddl.statements("SQLITE", "unilogin_"),
                "Ddl.SQLITE must be exactly the canonical 12 single-line statements");
        int nonEmpty = 0;
        for (String line : Ddl.SQLITE.split("\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            nonEmpty++;
            assertTrue(s.endsWith(";"), "canonical DDL line ends with semicolon: " + s.substring(0, Math.min(60, s.length())));
            assertEquals(s.length() - 1, s.indexOf(';'), "exactly one statement per line");
        }
        assertEquals(12, nonEmpty, "Ddl.SQLITE has exactly 12 non-empty lines");
    }

    @Test
    void sqliteDdlKeepsUniloginLiteralsAndPrefixSubstitution() {
        assertTrue(Ddl.SQLITE.contains("CREATE TABLE IF NOT EXISTS unilogin_meta ( meta_key VARCHAR(64)"));
        assertTrue(Ddl.SQLITE.contains("uq_unilogin_accounts_username_lower"));
        List<String> custom = Ddl.statements("SQLITE", "custom_");
        assertEquals(12, custom.size());
        for (String s : custom) {
            assertFalse(s.contains("unilogin_"), "prefix replaced everywhere: " + s);
            assertTrue(s.contains("custom_"), "custom prefix present: " + s);
        }
        assertTrue(custom.get(0).startsWith("CREATE TABLE IF NOT EXISTS custom_meta ("));
        assertTrue(custom.get(2).contains("uq_custom_accounts_username_lower"));
        // Other dialects remain available and keep unilogin_ literals.
        assertFalse(Ddl.statements("H2", "unilogin_").isEmpty());
        assertTrue(Ddl.statements("H2", "unilogin_").get(0).contains("unilogin_meta"));
        assertFalse(Ddl.statements("MYSQL", "unilogin_").isEmpty());
        assertFalse(Ddl.statements("POSTGRESQL", "unilogin_").isEmpty());
    }

    @Test
    void canonicalSqliteDdlExecutesAndCreatesFourTablesEightIndexes() throws Exception {
        List<String> stmts = canonicalStatements();
        Class.forName("org.sqlite.JDBC");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:"); Statement st = c.createStatement()) {
            for (String s : stmts) st.executeUpdate(s);
            Set<String> tables = new TreeSet<>();
            Set<String> indexes = new TreeSet<>();
            try (ResultSet rs = st.executeQuery("SELECT type, name FROM sqlite_master WHERE name NOT LIKE 'sqlite_%'")) {
                while (rs.next()) {
                    if ("table".equals(rs.getString(1))) tables.add(rs.getString(2));
                    else if ("index".equals(rs.getString(1))) indexes.add(rs.getString(2));
                }
            }
            assertEquals(new TreeSet<>(List.of("unilogin_meta", "unilogin_accounts",
                    "unilogin_ip_bans", "unilogin_pending_restore")), tables, "4 tables created");
            assertEquals(8, indexes.size(), "8 indexes created: " + indexes);
            assertTrue(indexes.containsAll(List.of(
                    "uq_unilogin_accounts_username_lower", "uq_unilogin_accounts_uuid",
                    "uq_unilogin_accounts_offline_uuid", "idx_unilogin_accounts_register_ip",
                    "idx_unilogin_accounts_ban_until", "idx_unilogin_ip_bans_ban_until",
                    "idx_unilogin_pending_restore_account", "idx_unilogin_pending_restore_updated_at")),
                    "canonical index names: " + indexes);
        }
    }
}
