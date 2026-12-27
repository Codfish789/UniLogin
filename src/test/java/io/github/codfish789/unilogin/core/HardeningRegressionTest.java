package io.github.codfish789.unilogin.core;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HARDENING_SPEC (2026-12-28) regression pins for 1.13.2-Fabric: registration failure limit wiring (B),
 * canonical SQLite DDL resource (C) and the RT-06 P2 unsupported-action action=0 fix. 1.13.2-Fabric is
 * lockdown-only (no void isolation / restoreFromVoid), so the 1.21.1 void-restore fix is N/A here.
 */
class HardeningRegressionTest {
    private static final String[] CANON_SQLITE = {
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
            "CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);"
    };

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8);
    }

    @Test
    void applyOutcomeCountsRegisterFailuresForProtocolAndChatAndKicksAtZero() throws Exception {
        String am = src("src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java");
        assertTrue(am.contains("boolean registerCounted = action == Protocol.ACTION_REGISTER && registerFailureCounts(o.code);"),
                "register failure counted in shared applyOutcome (protocol + chat)");
        assertTrue(am.contains("boolean registerExhausted = registerCounted && s.remainingAttempts == 0;"),
                "3rd counted failure detected at remaining == 0");
        assertTrue(am.contains("private static boolean registerFailureCounts(int code) {"), "counted-code helper present");
        for (String c : new String[]{"ERR_PASSWORD_TOO_SHORT", "ERR_PASSWORD_TOO_LONG", "ERR_PASSWORD_CHARSET",
                "ERR_PASSWORD_EQUALS_USERNAME", "ERR_PASSWORD_WEAK", "ERR_CONFIRM_MISMATCH", "ERR_USERNAME_MISMATCH",
                "ERR_ALREADY_REGISTERED", "ERR_REGISTER_DISABLED", "ERR_REGISTER_IP_LIMIT"}) {
            assertTrue(am.contains("code == ResultCode." + c), "counted code in helper: " + c);
        }
        int p1 = am.indexOf("if (registerExhausted) {");
        int p2 = am.indexOf("if (registerExhausted) {", p1 + 1);
        assertTrue(p1 > 0 && p2 > p1, "both protocol and chat paths handle registerExhausted");
        String protocolBlock = am.substring(p1, am.indexOf("sendAuthResult(s, arAction", p1));
        assertTrue(protocolBlock.contains("sendAuthResult(s, action, rid, o.code, 0, o.retryAfterMs, o.banRemainingMs, 0);"),
                "protocol: normal error AuthResult (remaining 0) sent first");
        assertTrue(protocolBlock.indexOf("sendAuthResult(s, action, rid, o.code, 0") < protocolBlock.indexOf("ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L)"),
                "protocol: error result precedes KICK(25)");
        assertTrue(protocolBlock.contains("unilogin.kick.tooManyAttempts") && protocolBlock.contains("closeSession(s);"),
                "protocol: localized kick message + closeSession");
        String chatBlock = am.substring(p2, am.indexOf("if (terminal) {", p2));
        assertTrue(chatBlock.contains("ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L)"),
                "chat: KICK(ERR_TOO_MANY_ATTEMPTS=25)");
        assertTrue(chatBlock.contains("unilogin.kick.tooManyAttempts") && chatBlock.contains("closeSession(s);"),
                "chat: localized kick message + closeSession");
        int chatErr = am.indexOf("chat(s, errKey(o.code)", p1);
        assertTrue(chatErr > 0 && chatErr < p2, "chat: error line is sent before the register-exhausted kick block");
        assertTrue(am.contains("bridge.runOnMain(() -> {") && am.contains("applyOutcome(s, token, rid, action, out, false, false);"),
                "chat /register reaches applyOutcome via main-thread dispatch (viaProtocol=false)");
    }

    @Test
    void handleOpenedUsernameMismatchCountsForRegisterAndKicksAtZero() throws Exception {
        String am = src("src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java");
        int h = am.indexOf("private void handleOpened(Session s, long token, long rid, AuthSubmitCrypto.Opened op) {");
        assertTrue(h > 0, "handleOpened present");
        String block = am.substring(h, am.indexOf("private AuthSource expectedSource", h));
        assertTrue(block.contains("action == Protocol.ACTION_REGISTER && registerFailureCounts(ResultCode.ERR_USERNAME_MISMATCH)"),
                "handleOpened counts ERR_USERNAME_MISMATCH for register actions (direct path, bypasses applyOutcome)");
        int policy = block.indexOf("int regRemaining = Math.max(0, s.remainingAttempts - 1);");
        int err = block.indexOf("sendAuthResult(s, action, rid, ResultCode.ERR_USERNAME_MISMATCH, 0, 0, 0, 0);", policy);
        int kick = block.indexOf("ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L)", err);
        assertTrue(policy > 0 && err > policy && kick > err, "mismatch error AuthResult first, then KICK(25)");
        assertTrue(block.contains("unilogin.kick.tooManyAttempts") && block.contains("closeSession(s);"),
                "localized too-many-attempts kick + closeSession on 3rd failure");
    }

    @Test
    void unsupportedActionAuthResultUsesActionZero() throws Exception {
        String am = src("src/main/java/io/github/codfish789/unilogin/core/runtime/AuthManager.java");
        assertTrue(am.contains("sendAuthResult(s, 0, rid, ResultCode.ERR_UNSUPPORTED_ACTION, s.remainingAttempts, 0, 0, 0);"),
                "RT-06 P2: AuthResult action must be 0 (valid 0..2) on unsupported action");
        assertFalse(am.contains("sendAuthResult(s, action, rid, ResultCode.ERR_UNSUPPORTED_ACTION"),
                "unsupported action must not echo the invalid action in AuthResult");
    }

    @Test
    void sqliteDdlResourceEqualsCanonicalStatements() throws Exception {
        String ddl = src("src/main/resources/assets/unilogin/ddl/sqlite.sql");
        String expected = String.join("\n", CANON_SQLITE) + "\n";
        assertEquals(expected, ddl, "sqlite.sql must be the 12 canonical single-line statements (3106 chars + newline)");
        assertFalse(ddl.contains("```"), "trailing markdown fence removed");
        assertFalse(ddl.contains("{p}"), "resource keeps literal unilogin_ table names (prefix substituted by the loader)");
        assertEquals(12, ddl.trim().split("\\n").length, "12 statements");
        for (String s : CANON_SQLITE) {
            assertTrue(s.endsWith(";"), "each canonical statement ends with ';'");
        }
    }
}
