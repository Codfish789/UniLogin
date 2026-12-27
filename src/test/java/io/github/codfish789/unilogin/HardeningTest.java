package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.AuthLogic;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.protocol.Protocol;

import org.junit.jupiter.api.Test;

/**
 * Hardening/unification regression tests (2026-12-28 spec):
 *  - registration failures share the login attempt budget and kick at 3,
 *  - void restore is server-thread only and reentrancy-guarded,
 *  - storage.pool.maxLifetimeMs upper bound is 86,400,000 ms.
 */
class HardeningTest {
    private static final String AUTH = "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java";
    private static final String PROTECTION = "src/main/java/io/github/codfish789/unilogin/core/Protection.java";

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }

    private static Config parse(String json, List<String> invalid) {
        return ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid,
                org.slf4j.LoggerFactory.getLogger("UniLoginHardeningTest"));
    }

    @Test
    void registerFailuresShareLoginBudgetAndKickAtZero() {
        int[] counted = {
                Protocol.ERR_PASSWORD_TOO_SHORT, Protocol.ERR_PASSWORD_TOO_LONG,
                Protocol.ERR_PASSWORD_CHARSET, Protocol.ERR_PASSWORD_EQUALS_USERNAME,
                Protocol.ERR_PASSWORD_WEAK, Protocol.ERR_CONFIRM_MISMATCH,
                Protocol.ERR_USERNAME_MISMATCH, Protocol.ERR_ALREADY_REGISTERED,
                Protocol.ERR_REGISTER_DISABLED, Protocol.ERR_REGISTER_IP_LIMIT };
        for (int code : counted) {
            assertTrue(AuthLogic.registerFailureCounts(code), "counted register failure: " + code);
            int remaining = 3;
            remaining = AuthLogic.registerFailureRemaining(remaining, code);
            assertEquals(2, remaining, "1st counted failure: " + code);
            remaining = AuthLogic.registerFailureRemaining(remaining, code);
            assertEquals(1, remaining, "2nd counted failure: " + code);
            remaining = AuthLogic.registerFailureRemaining(remaining, code);
            assertEquals(0, remaining, "3rd counted failure exhausts the shared budget: " + code);
            assertEquals(0, AuthLogic.registerFailureRemaining(remaining, code), "budget floors at 0");
        }
        int[] nonCounted = {
                Protocol.ERR_RATE_LIMITED, Protocol.ERR_REQUEST_IN_FLIGHT, Protocol.ERR_SERVER_BUSY,
                Protocol.ERR_PREAUTH_DENIED, Protocol.ERR_IDENTITY_CONFLICT, Protocol.ERR_STORAGE_UNAVAILABLE,
                Protocol.ERR_INTERNAL, Protocol.ERR_TOO_MANY_ATTEMPTS, Protocol.ERR_IDLE_TIMEOUT,
                Protocol.ERR_PROTOCOL_VERSION, Protocol.ERR_PROTOCOL_VIOLATION, Protocol.ERR_BAD_REQUEST,
                Protocol.ERR_UNSUPPORTED_ACTION, Protocol.ERR_UNSUPPORTED_MESSAGE, Protocol.ERR_INVALID_STATE,
                Protocol.ERR_ALREADY_AUTHENTICATED, Protocol.ERR_NOT_REGISTERED,
                Protocol.ERR_NONCE_EXPIRED, Protocol.ERR_NONCE_INVALID, Protocol.ERR_NONCE_REPLAYED,
                Protocol.ERR_DECRYPT_FAILED, Protocol.ERR_SHUTTING_DOWN, Protocol.ERR_ADMIN_DISCONNECT,
                Protocol.ERR_RESTORE_FAILED, Protocol.ERR_ACCOUNT_TEMP_BANNED, Protocol.ERR_IP_TEMP_BANNED };
        for (int code : nonCounted) {
            assertFalse(AuthLogic.registerFailureCounts(code), "not counted: " + code);
            assertEquals(3, AuthLogic.registerFailureRemaining(3, code), "non-counted must not decrement: " + code);
        }
        // Mixed login + register share one counter: login failure already moved 3 -> 2; register moves 2 -> 1 -> 0.
        assertEquals(1, AuthLogic.registerFailureRemaining(2, Protocol.ERR_PASSWORD_TOO_SHORT));
        assertEquals(0, AuthLogic.registerFailureRemaining(1, Protocol.ERR_ALREADY_REGISTERED));
        // 2 register failures leave budget 1 for a successful register (success paths reset to 255 / maxFailures).
        int afterTwo = AuthLogic.registerFailureRemaining(
                AuthLogic.registerFailureRemaining(3, Protocol.ERR_ALREADY_REGISTERED), Protocol.ERR_PASSWORD_WEAK);
        assertEquals(1, afterTwo, "2 failures + valid register still has 1 attempt left");
    }

    @Test
    void authManagerAppliesRegisterBudgetForProtocolAndChatBeforeKick() throws Exception {
        String am = read(AUTH);
        assertTrue(am.contains("private void applyRegisterFailureBudget(Session s, AuthLogic.SubmitResult result)"),
                "register failure helper present");
        int helper = am.indexOf("private void applyRegisterFailureBudget(");
        int hEnd = am.indexOf("private void applyCommandResult(", helper);
        assertTrue(helper > 0 && hEnd > helper, "helper anchor");
        String helperSrc = am.substring(helper, hEnd);
        assertTrue(helperSrc.contains("result.action != Protocol.ACTION_REGISTER")
                        && helperSrc.contains("!AuthLogic.registerFailureCounts(result.code)"),
                "only ACTION_REGISTER + counted codes consume the budget");
        assertTrue(helperSrc.contains("AuthLogic.registerFailureRemaining(s.remainingAttempts, result.code)")
                        && helperSrc.contains("result.remainingAttemptsAfter = remaining;"),
                "helper decrements the shared s.remainingAttempts and reports remaining");
        assertTrue(helperSrc.contains("result.kick = true;") && helperSrc.contains("result.kickTooMany = true;"),
                "helper arms kick + kickTooMany at 0");

        int chatStart = am.indexOf("private void applyCommandResult(");
        int protoStart = am.indexOf("private void onSubmitResult(", chatStart);
        assertTrue(chatStart > 0 && protoStart > chatStart, "apply anchors");
        String chat = am.substring(chatStart, protoStart);
        String proto = am.substring(protoStart);
        assertTrue(chat.contains("applyRegisterFailureBudget(s, result);"), "chat /register path calls helper");
        assertTrue(proto.contains("applyRegisterFailureBudget(s, result);"), "protocol GUI path calls helper");
        int cHelp = chat.indexOf("applyRegisterFailureBudget(s, result);");
        int cErr = chat.indexOf("replyCode(s, code,", cHelp);
        int cKick = chat.indexOf("sendKickPacket(s, kickReason", cHelp);
        assertTrue(cHelp > 0 && cErr > cHelp && cKick > cErr,
                "chat: normal error line is sent before KICK");
        int pHelp = proto.indexOf("applyRegisterFailureBudget(s, result);");
        int pErr = proto.indexOf("sendAuthResult(s, result.action, clearRequestId, code,", pHelp);
        int pKick = proto.indexOf("sendKickPacket(s, kickReason", pHelp);
        assertTrue(pHelp > 0 && pErr > pHelp && pKick > pErr,
                "protocol: AuthResult error (remaining 0) is sent before KICK");
        assertTrue(chat.contains("result.kickTooMany ? Protocol.ERR_TOO_MANY_ATTEMPTS : code")
                        && proto.contains("if (result.kickTooMany)"),
                "exhausted register budget maps to ERR_TOO_MANY_ATTEMPTS (25)");
        assertTrue(chat.contains("unilogin.kick.tooManyAttempts") && proto.contains("unilogin.kick.tooManyAttempts"),
                "localized tooManyAttempts kick message reused");
        assertTrue(chat.contains("cleanupSession(s, true);") && proto.contains("cleanupSession(s, true);"),
                "session closes after KICK");
        // direct protocol username-mismatch branch (counted code) also decrements/kicks for register action
        assertTrue(am.contains("if (p.action == Protocol.ACTION_REGISTER)")
                        && am.contains("AuthLogic.registerFailureRemaining(s.remainingAttempts, Protocol.ERR_USERNAME_MISMATCH)"),
                "protocol register username-mismatch counted");
    }

    @Test
    void voidRestoreIsServerThreadOnlyAndReentrancyGuarded() throws Exception {
        String prot = read(PROTECTION);
        int r = prot.indexOf("public boolean restoreFromVoid(");
        assertTrue(r > 0, "restoreFromVoid anchor");
        String restore = prot.substring(r, Math.min(prot.length(), r + 4200));
        assertTrue(restore.contains("isSameThread()") && restore.contains("return false;"),
                "off-server-thread restore returns false without mutating world state");
        assertTrue(restore.contains("isolationRestoring") && restore.contains("synchronized (s)")
                        && restore.contains("finally"),
                "reentrancy guard set/cleared under synchronized(s) with finally");
        int lo = prot.indexOf("public void onLogout(");
        assertTrue(lo > 0, "onLogout anchor");
        String logout = prot.substring(lo, Math.min(prot.length(), lo + 700));
        assertTrue(logout.contains("srv.execute(() -> auth.onPlayerLogout(p))")
                        || (logout.contains("srv.execute(() -> {") && logout.contains("auth.onPlayerLogout(p);")),
                "PlayerLoggedOutEvent hops to the server thread if fired off-thread");
        String am = read(AUTH);
        assertTrue(am.contains("boolean isolationRestoring;"), "Session carries the restore reentrancy flag");
    }

    @Test
    void maxLifetimeMsAccepts86400000AndRejectsAbove() {
        String json = Config.DEFAULT_JSON;
        assertTrue(json.contains("\"maxLifetimeMs\": 1800000"), "default maxLifetimeMs present");
        List<String> invalid = new ArrayList<>();
        Config def = parse(json, invalid);
        assertTrue(invalid.isEmpty(), "default config invalid: " + invalid);
        assertEquals(1800000, def.poolMaxLifetimeMs);

        List<String> invHi = new ArrayList<>();
        Config hi = parse(json.replace("\"maxLifetimeMs\": 1800000", "\"maxLifetimeMs\": 86400000"), invHi);
        assertTrue(invHi.isEmpty(), "86400000 must be accepted: " + invHi);
        assertEquals(86400000, hi.poolMaxLifetimeMs, "upper bound 86,400,000 ms accepted");

        List<String> invOld = new ArrayList<>();
        Config old = parse(json.replace("\"maxLifetimeMs\": 1800000", "\"maxLifetimeMs\": 3600000"), invOld);
        assertTrue(invOld.isEmpty(), "3,600,000 still accepted: " + invOld);
        assertEquals(3600000, old.poolMaxLifetimeMs);

        List<String> invOver = new ArrayList<>();
        Config over = parse(json.replace("\"maxLifetimeMs\": 1800000", "\"maxLifetimeMs\": 86400001"), invOver);
        assertEquals(1800000, over.poolMaxLifetimeMs, "86400001 falls back to the default");
        assertTrue(invOver.contains("storage.pool.maxLifetimeMs"), "over-limit key reported: " + invOver);

        List<String> invMin = new ArrayList<>();
        Config min = parse(json.replace("\"maxLifetimeMs\": 1800000", "\"maxLifetimeMs\": 600000"), invMin);
        assertTrue(invMin.isEmpty(), "600000 (== idleTimeoutMs) accepted: " + invMin);
        assertEquals(600000, min.poolMaxLifetimeMs);
    }
}
