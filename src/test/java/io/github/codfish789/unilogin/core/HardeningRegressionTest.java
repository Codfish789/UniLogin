package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HARDENING_SPEC (2026-12-28) regression pins: void-restore thread safety (A), registration failure
 * limit wiring (B), canonical SQLite DDL (C), pool maxLifetimeMs upper bound 86,400,000 (D) and the
 * RT-06 P2 unsupported-action action=0 fix.
 */
class HardeningRegressionTest {
    private static final String[] CANON_SQLITE = {
            "CREATE TABLE IF NOT EXISTS {p}meta ( meta_key VARCHAR(64) NOT NULL, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (meta_key) );",
            "CREATE TABLE IF NOT EXISTS {p}accounts ( id INTEGER PRIMARY KEY AUTOINCREMENT, username_lower VARCHAR(32) NOT NULL COLLATE BINARY, username_canonical VARCHAR(32) NOT NULL, uuid VARCHAR(36) NULL COLLATE BINARY, offline_uuid VARCHAR(36) NULL COLLATE BINARY, auth_source VARCHAR(16) NOT NULL, password_hash VARCHAR(100) NULL, register_ip VARCHAR(45) NOT NULL COLLATE BINARY, last_login_ip VARCHAR(45) NULL COLLATE BINARY, register_time BIGINT NOT NULL, last_login_time BIGINT NOT NULL DEFAULT 0, password_updated_at BIGINT NOT NULL DEFAULT 0, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, session_ip VARCHAR(45) NULL COLLATE BINARY, session_expire_time BIGINT NOT NULL DEFAULT 0, session_epoch BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, CONSTRAINT ck_{p}accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT ck_{p}accounts_source CHECK ( (auth_source = 'OFFLINE' AND uuid IS NULL AND password_hash IS NOT NULL) OR (auth_source = 'UNKNOWN' AND uuid IS NOT NULL AND password_hash IS NOT NULL) OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL) ) );",
            "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_username_lower ON {p}accounts (username_lower);",
            "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_uuid ON {p}accounts (uuid);",
            "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_offline_uuid ON {p}accounts (offline_uuid);",
            "CREATE INDEX IF NOT EXISTS idx_{p}accounts_register_ip ON {p}accounts (register_ip);",
            "CREATE INDEX IF NOT EXISTS idx_{p}accounts_ban_until ON {p}accounts (ban_until);",
            "CREATE TABLE IF NOT EXISTS {p}ip_bans ( ip_address VARCHAR(45) NOT NULL COLLATE BINARY, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, PRIMARY KEY (ip_address) );",
            "CREATE INDEX IF NOT EXISTS idx_{p}ip_bans_ban_until ON {p}ip_bans (ban_until);",
            "CREATE TABLE IF NOT EXISTS {p}pending_restore ( player_key VARCHAR(64) NOT NULL COLLATE BINARY, account_id BIGINT NULL, dimension VARCHAR(128) NOT NULL, pos_x DOUBLE NOT NULL, pos_y DOUBLE NOT NULL, pos_z DOUBLE NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, inventory_backup BLOB NULL, backup_format VARCHAR(32) NULL, backup_sha256 VARCHAR(64) NULL COLLATE BINARY, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (player_key), CONSTRAINT ck_{p}pending_restore_backup CHECK ( (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL) OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL) ) );",
            "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_account ON {p}pending_restore (account_id);",
            "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_updated_at ON {p}pending_restore (updated_at);"
    };

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Path.of(rel)), StandardCharsets.UTF_8);
    }

    @Test
    void onDisconnectHopsOffThreadCleanupToTheServerThread() throws Exception {
        String us = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(us.contains("public void onDisconnect(ServerPlayerEntity player) {"), "onDisconnect present");
        assertTrue(us.contains("if (server != null && !server.isOnThread()) {"), "onDisconnect server-thread guard");
        assertTrue(us.contains("server.execute(() -> onDisconnect(player));"), "off-thread cleanup re-dispatched on server thread");
        int guard = us.indexOf("if (server != null && !server.isOnThread()) {");
        int restore = us.indexOf("ProtectionManager.restoreFromVoid(existing, player);", guard);
        assertTrue(guard > 0 && restore > guard, "thread hop precedes the void restore in onDisconnect");
    }

    @Test
    void restoreFromVoidRefusesOffThreadAndSerializesReentrancy() throws Exception {
        String pm = src("src/main/java/io/github/codfish789/unilogin/fabric/ProtectionManager.java");
        assertTrue(pm.contains("public static boolean restoreFromVoid(AuthSession s, ServerPlayerEntity player) {"), "restoreFromVoid present");
        assertTrue(pm.contains("if (srv != null && !srv.isOnThread()) {"), "defense-in-depth: off-thread restore refused");
        assertTrue(pm.contains("synchronized (s) {") && pm.contains("if (!s.isolationVoidActive) {"), "reentrancy/serialization guard on the session");
        assertTrue(pm.contains("private static boolean restoreFromVoidLocked(AuthSession s, ServerPlayerEntity player) {"), "single locked implementation");
        int notThread = pm.indexOf("if (srv != null && !srv.isOnThread()) {");
        int sync = pm.indexOf("synchronized (s) {");
        int locked = pm.indexOf("return restoreFromVoidLocked(s, player);");
        assertTrue(notThread > 0 && sync > notThread && locked > sync, "thread check -> synchronized -> locked body");
    }

    @Test
    void protectionTickIsIsolatedFromTheTimeoutLoop() throws Exception {
        String us = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(us.contains("try {\n            ProtectionManager.tick(ms, this);\n        } catch (Throwable t) {"),
                "ProtectionManager.tick wrapped in try/catch so the timeout/kick loop still runs");
    }

    @Test
    void applyOutcomeCountsRegistrationFailuresAndKicksAtZero() throws Exception {
        String us = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(us.contains("if (action == ProtocolConstants.ACTION_REGISTER) {"), "register action branch in applyOutcome");
        assertTrue(us.contains("RegisterFailurePolicy.onRegisterFailure(s.remainingAttempts, o.code)"), "shared-budget policy call");
        assertTrue(us.contains("o.kickReason = ResultCode.ERR_TOO_MANY_ATTEMPTS.code();"), "ERR_TOO_MANY_ATTEMPTS kick reason");
        assertTrue(us.contains("o.kickKey = \"unilogin.kick.tooManyAttempts\";"), "localized too-many-attempts kick message");
        int fail = us.indexOf("// ---- failure path");
        int policy = us.indexOf("RegisterFailurePolicy.onRegisterFailure(s.remainingAttempts, o.code)");
        int result = us.indexOf("send(s, new Messages.AuthResult(action, requestId, o.code", policy);
        int terminal = us.indexOf("if (o.terminal) {", fail);
        int kick = us.indexOf("send(s, new Messages.Kick(kickReason, o.banRemainingMs));", terminal);
        assertTrue(fail > 0 && policy > fail && result > policy && terminal > result && kick > terminal,
                "order: error AuthResult/chat line first, then KICK + disconnect + closeSession");
    }

    @Test
    void unsupportedActionResetsActionToZero() throws Exception {
        String us = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        String block = "if (pt.action() != ProtocolConstants.ACTION_LOGIN && pt.action() != ProtocolConstants.ACTION_REGISTER) {\n"
                + "            r.errorCode = ResultCode.ERR_UNSUPPORTED_ACTION.code();\n"
                + "            r.action = 0;\n"
                + "            r.rotate = true;\n"
                + "            return r;\n"
                + "        }";
        assertTrue(us.contains(block), "RT-06 P2: unsupported action must reset r.action=0 so AuthResult action stays in 0..2");
    }

    @Test
    void sqliteDdlEqualsCanonicalStatements() throws Exception {
        Field f = Class.forName("io.github.codfish789.unilogin.core.db.Database").getDeclaredField("SQLITE_SCHEMA");
        f.setAccessible(true);
        String ddl = (String) f.get(null);
        assertNotNull(ddl);
        assertEquals(String.join("\n", CANON_SQLITE), ddl, "SQLITE_SCHEMA must be the 12 canonical single-line statements with {p}");
        String[] stmts = ddl.split(";\\s*\\n");
        assertEquals(12, stmts.length, "12 SQLite statements");
        for (String s : CANON_SQLITE) {
            assertTrue(s.endsWith(";"), "each canonical statement ends with ';': " + s.substring(0, Math.min(40, s.length())));
        }
        assertFalse(ddl.contains("unilogin_"), "embedded SQLite DDL uses the {p} prefix placeholder");
    }

    @Test
    void maxLifetimeMsUpperBoundIs86400000() throws Exception {
        String json = UniLoginConfig.defaults().toPrettyJson();
        Path ok = Files.createTempFile("unilogin-hardening-ok-", ".json");
        Path over = Files.createTempFile("unilogin-hardening-over-", ".json");
        try {
            Files.writeString(ok, json.replaceFirst("\"maxLifetimeMs\":\\s*1800000", "\"maxLifetimeMs\": 86400000"), StandardCharsets.UTF_8);
            UniLoginConfig.LoadResult r = UniLoginConfig.load(ok, null, false);
            assertEquals(86400000, r.config.storage.poolMaxLifetimeMs, "86400000 must be accepted");

            Files.writeString(over, json.replaceFirst("\"maxLifetimeMs\":\\s*1800000", "\"maxLifetimeMs\": 86400001"), StandardCharsets.UTF_8);
            UniLoginConfig.LoadResult r2 = UniLoginConfig.load(over, null, false);
            assertEquals(1800000, r2.config.storage.poolMaxLifetimeMs, "above 86400000 falls back to default");
            assertTrue(r2.ignoredKeys.contains("storage.pool.maxLifetimeMs")
                            || r2.warnings.stream().anyMatch(w -> w.contains("storage.pool.maxLifetimeMs")),
                    "out-of-range value is ignored/warned: ignored=" + r2.ignoredKeys + " warnings=" + r2.warnings);
        } finally {
            Files.deleteIfExists(ok);
            Files.deleteIfExists(over);
        }
    }

    @Test
    void alreadyRegisteredRegisterFailureSwitchesTheServerFormBackToLogin() throws Exception {
        String us = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        String block = "if (o.code == ResultCode.ERR_ALREADY_REGISTERED.code() && o.action == ProtocolConstants.ACTION_REGISTER) {";
        int at = us.indexOf(block);
        assertTrue(at > 0, "g5 F5: applyOutcome handles already-registered Register failures");
        int nextForm = us.indexOf("if (o.nextForm != 0) {", at);
        assertTrue(nextForm > at && us.substring(at, nextForm).contains("o.nextForm = ProtocolConstants.FORM_LOGIN;"),
                "g5 F5: already-registered Register failure sets nextForm=LOGIN before currentForm/OpenGui");
    }
}
