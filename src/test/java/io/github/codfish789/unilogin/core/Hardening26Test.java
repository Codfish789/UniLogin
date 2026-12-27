package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hardening (2026-12-28): 26.4.1 void-restore concurrency guard, shared registration attempt
 * budget (3 -> kick), canonical SQLite DDL and the storage.pool.maxLifetimeMs upper bound.
 * Source-pin tests (main classes reference Minecraft types and are not on the test classpath).
 */
class Hardening26Test {
    private static final String LD = "neoforge";

    @TempDir
    Path tmp;

    private static String src(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    private static final String[] CANONICAL_LINES = {
        "CREATE TABLE IF NOT EXISTS unilogin_meta ( meta_key VARCHAR(64) NOT NULL, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (meta_key) );",
        "CREATE TABLE IF NOT EXISTS unilogin_accounts ( id INTEGER PRIMARY KEY AUTOINCREMENT, username_lower VARCHAR(32) NOT NULL COLLATE BINARY, username_canonical VARCHAR(32) NOT NULL, uuid VARCHAR(36) NULL COLLATE BINARY, offline_uuid VARCHAR(36) NULL COLLATE BINARY, auth_source VARCHAR(16) NOT NULL, password_hash VARCHAR(100) NULL, register_ip VARCHAR(45) NOT NULL COLLATE BINARY, last_login_ip VARCHAR(45) NULL COLLATE BINARY, register_time BIGINT NOT NULL, last_login_time BIGINT NOT NULL DEFAULT 0, password_updated_at BIGINT NOT NULL DEFAULT 0, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, session_ip VARCHAR(45) NULL COLLATE BINARY, session_expire_time BIGINT NOT NULL DEFAULT 0, session_epoch BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT ck_unilogin_accounts_source CHECK ( (auth_source = 'OFFLINE' AND uuid IS NULL AND password_hash IS NOT NULL) OR (auth_source = 'UNKNOWN' AND uuid IS NOT NULL AND password_hash IS NOT NULL) OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL) ) );",
        "CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);",
        "CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);",
        "CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);",
        "CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);",
        "CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);",
        "CREATE TABLE IF NOT EXISTS unilogin_ip_bans ( ip_address VARCHAR(45) NOT NULL COLLATE BINARY, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, PRIMARY KEY (ip_address) );",
        "CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);",
        "CREATE TABLE IF NOT EXISTS unilogin_pending_restore ( player_key VARCHAR(64) NOT NULL COLLATE BINARY, account_id BIGINT NULL, dimension VARCHAR(128) NOT NULL, pos_x DOUBLE NOT NULL, pos_y DOUBLE NOT NULL, pos_z DOUBLE NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, inventory_backup BLOB NULL, backup_format VARCHAR(32) NULL, backup_sha256 VARCHAR(64) NULL COLLATE BINARY, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (player_key), CONSTRAINT ck_unilogin_pending_restore_backup CHECK ( (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL) OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL) ) );",
        "CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);",
        "CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);",
    };

    @Test
    void onDisconnectDefersToServerThreadAndProtectionTickIsGuarded() throws Exception {
        String s = src("src/main/java/io/github/codfish789/unilogin/" + LD + "/UniLoginServer.java");
        int a = s.indexOf("public void onDisconnect(ServerPlayer player) {");
        assertTrue(a > 0, "onDisconnect present");
        String method = s.substring(a, Math.min(s.length(), a + 800));
        assertTrue(method.contains("if (server != null && !server.isSameThread())"),
                "onDisconnect must hop off-thread callers to the server thread");
        assertTrue(method.contains("server.execute(() -> onDisconnect(player))"),
                "off-thread disconnect is deferred via server.execute");
        int tick = s.indexOf("public void onTick(MinecraftServer ms) {");
        assertTrue(tick > 0);
        String tickBody = s.substring(tick, Math.min(s.length(), tick + 800));
        assertTrue(tickBody.contains("try {\n            ProtectionManager.tick(ms, this);"),
                "ProtectionManager.tick wrapped in try/catch");
        assertTrue(tickBody.contains("protection tick failed"), "protection tick fault is logged, not fatal");
    }

    @Test
    void restoreFromVoidIsServerThreadOnlyAndReentrancyGuarded() throws Exception {
        String p = src("src/main/java/io/github/codfish789/unilogin/" + LD + "/ProtectionManager.java");
        int a = p.indexOf("public static boolean restoreFromVoid(AuthSession s, ServerPlayer player, boolean resumeChunkTracking) {");
        assertTrue(a > 0, "restoreFromVoid public wrapper present");
        int b = p.indexOf("private static boolean restoreFromVoidLocked", a);
        assertTrue(b > a, "original body renamed to restoreFromVoidLocked");
        String wrapper = p.substring(a, b);
        assertTrue(wrapper.contains("!serverOf(player).isSameThread()"),
                "off-thread restore returns false (no world mutation)");
        assertTrue(wrapper.contains("synchronized (s)"), "restore serialized on the session");
        assertTrue(wrapper.contains("s.isolationRestoring"), "reentrancy flag checked");
        assertTrue(wrapper.contains("return restoreFromVoidLocked(s, player, resumeChunkTracking);"));
        String sess = src("src/main/java/io/github/codfish789/unilogin/" + LD + "/AuthSession.java");
        assertTrue(sess.contains("boolean isolationRestoring;"), "AuthSession reentrancy flag field");
    }

    @Test
    void registrationFailuresShareAttemptBudgetAndKickOnThird() throws Exception {
        String s = src("src/main/java/io/github/codfish789/unilogin/" + LD + "/UniLoginServer.java");
        assertTrue(s.contains("boolean registerFailure = action == ProtocolConstants.ACTION_REGISTER && registerFailureCounts(o.code);"),
                "applyOutcome counts ACTION_REGISTER failures via registerFailureCounts");
        assertTrue(s.contains("int remaining = Math.max(0, s.remainingAttempts - 1);"),
                "counted register failure decrements the shared attempt budget");
        assertTrue(s.contains("o.remainingAttempts = remaining;"), "remaining is returned in the AuthResult");
        assertTrue(s.contains("o.kickReason = ResultCode.ERR_TOO_MANY_ATTEMPTS.code();"),
                "third register failure kicks with ERR_TOO_MANY_ATTEMPTS (25)");
        assertTrue(s.contains("o.kickKey = \"unilogin.kick.tooManyAttempts\";"),
                "kick uses the existing localized tooManyAttempts message");
        assertTrue(s.contains("o.rotate = false;"), "terminal register failure does not rotate the challenge");
        int h = s.indexOf("static boolean registerFailureCounts(int code) {");
        assertTrue(h > 0, "registerFailureCounts helper present");
        String helper = s.substring(h, s.indexOf("}", h));
        for (String c : new String[]{"ERR_PASSWORD_TOO_SHORT", "ERR_PASSWORD_TOO_LONG", "ERR_PASSWORD_CHARSET",
                "ERR_PASSWORD_EQUALS_USERNAME", "ERR_PASSWORD_WEAK", "ERR_CONFIRM_MISMATCH",
                "ERR_USERNAME_MISMATCH", "ERR_ALREADY_REGISTERED", "ERR_REGISTER_DISABLED", "ERR_REGISTER_IP_LIMIT"}) {
            assertTrue(helper.contains(c), "counted register failure code: " + c);
        }
        for (String c : new String[]{"ERR_RATE_LIMITED", "ERR_REQUEST_IN_FLIGHT", "ERR_SERVER_BUSY",
                "ERR_PREAUTH_DENIED", "ERR_IDENTITY_CONFLICT", "ERR_STORAGE_UNAVAILABLE", "ERR_INTERNAL",
                "ERR_TOO_MANY_ATTEMPTS", "ERR_IDLE_TIMEOUT", "ERR_BAD_REQUEST", "ERR_PROTOCOL_VIOLATION",
                "ERR_NOT_AUTHENTICATED", "ERR_ALREADY_AUTHENTICATED", "ERR_NO_PERMISSION",
                "ERR_COMMAND_NOT_ALLOWED", "ERR_NOT_REGISTERED"}) {
            assertFalse(helper.contains(c), "must NOT count: " + c);
        }
        // feedback first, terminal kick after it (same order as the login-exhausted path)
        int ao = s.indexOf("private void applyOutcome(AuthSession s, long token, Outcome o) {");
        assertTrue(ao > 0);
        String body = s.substring(ao, s.indexOf("// ------------------------------------------------------------------ tick", ao));
        assertTrue(body.indexOf("if (fromCommand) {") < body.indexOf("if (o.terminal) {"),
                "error feedback (chat or AuthResult) is sent before the terminal KICK/disconnect block");
    }

    @Test
    void unsupportedActionErrorResetsWireActionToZero() throws Exception {
        String s = src("src/main/java/io/github/codfish789/unilogin/" + LD + "/UniLoginServer.java");
        int a = s.indexOf("r.errorCode = ResultCode.ERR_UNSUPPORTED_ACTION.code();");
        assertTrue(a > 0);
        String nearby = s.substring(a, Math.min(s.length(), a + 320));
        assertTrue(nearby.contains("r.action = 0;"),
                "RT-06: unsupported-action AuthResult must carry action 0 (wire codec requires 0..2)");
    }

    @Test
    void sqliteSchemaMatchesCanonicalTwelveStatementDdl() throws Exception {
        String s = src("src/main/java/io/github/codfish789/unilogin/core/db/Database.java");
        assertFalse(s.contains("SQLITE_ACCOUNTS_DDL"), "old multiline accounts DDL constant removed");
        int a = s.indexOf("private static final String SQLITE_SCHEMA = \"\"");
        int b = s.indexOf("private static final String MYSQL_SCHEMA", a);
        assertTrue(a > 0 && b > a, "SQLITE_SCHEMA constant present");
        Matcher m = Pattern.compile("\\+\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(s.substring(a, b));
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String lit = m.group(1).replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\");
            sb.append(lit);
        }
        StringBuilder expected = new StringBuilder();
        for (int i = 0; i < CANONICAL_LINES.length; i++) {
            if (i > 0) {
                expected.append('\n');
            }
            expected.append(CANONICAL_LINES[i].replace("unilogin_", "{p}"));
        }
        assertEquals(expected.toString(), sb.toString(), "SQLite DDL must be the canonical 12 statements with {p}");
        assertEquals(12, CANONICAL_LINES.length, "canonical DDL has 12 statements");
    }

    @Test
    void maxLifetimeUpperBoundIs86400000() throws Exception {
        Path f = tmp.resolve("maxlife.json");
        Files.writeString(f, "{\"configVersion\":1,\"storage\":{\"pool\":{\"maxLifetimeMs\":86400000}}}", StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult ok = UniLoginConfig.load(f, null, false);
        assertEquals(86400000, ok.config.storage.poolMaxLifetimeMs, "86,400,000 is accepted (was capped at 3,600,000)");
        Files.writeString(f, "{\"configVersion\":1,\"storage\":{\"pool\":{\"maxLifetimeMs\":86400001}}}", StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult bad = UniLoginConfig.load(f, null, false);
        assertEquals(1800000, bad.config.storage.poolMaxLifetimeMs, "out-of-range falls back to the default");
        assertTrue(bad.ignoredKeys.contains("storage.pool.maxLifetimeMs"), "invalid value reported as ignored key");
    }
}
