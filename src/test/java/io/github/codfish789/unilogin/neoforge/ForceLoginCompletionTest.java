package io.github.codfish789.unilogin.neoforge;

import io.github.codfish789.unilogin.api.AuthState;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForceLoginCompletionTest {
    private static AuthSession pending(UUID id) {
        AuthSession session = new AuthSession(id, "Player", id.toString(), true);
        session.attemptToken = 4L;
        session.inFlight = true;
        session.state = AuthState.AUTHENTICATING;
        return session;
    }

    @Test
    void reconnectOrNewAttemptInvalidatesEarlierCompletion() {
        UUID id = new UUID(1L, 2L);
        AuthSession original = pending(id);
        assertTrue(UniLoginServer.AuthAttempt.isPending(original, original, 4L));
        assertFalse(UniLoginServer.AuthAttempt.isPending(null, original, 4L));
        assertFalse(UniLoginServer.AuthAttempt.isPending(pending(id), original, 4L));
        original.attemptToken++;
        assertFalse(UniLoginServer.AuthAttempt.isPending(original, original, 4L));
        assertTrue(UniLoginServer.AuthAttempt.isPending(original, original, 5L));
        original.closed = true;
        assertFalse(UniLoginServer.AuthAttempt.isPending(original, original, 5L));
    }

    @Test
    void completionRequiresLiveAuthenticatingState() {
        AuthSession session = pending(new UUID(3L, 4L));
        session.inFlight = false;
        assertFalse(UniLoginServer.AuthAttempt.isPending(session, session, 4L));
        session.inFlight = true;
        for (AuthState state : AuthState.values()) {
            if (state != AuthState.AUTHENTICATING) {
                session.state = state;
                assertFalse(UniLoginServer.AuthAttempt.isPending(session, session, 4L));
            }
        }
    }

    private static String method(String file, String signature) throws Exception {
        byte[] bytes = Files.readAllBytes(Paths.get("src/main/java/io/github/codfish789/unilogin/neoforge",
                file + ".java"));
        String source = new String(bytes, StandardCharsets.UTF_8);
        int start = source.indexOf(signature);
        assertTrue(start >= 0, signature);
        return source.substring(start, source.indexOf("\n    }", start));
    }

    private static void ordered(String source, String... parts) {
        int cursor = 0;
        for (String part : parts) {
            int next = source.indexOf(part, cursor);
            assertTrue(next >= 0, part);
            cursor = next + part.length();
        }
    }

    @Test
    void metadataPrivacyIsIndependentOfVoidIsolation() throws Exception {
        String guard = method("UniLoginServer", "public boolean shouldFilterLockedInfo(");
        ordered(guard, "if (s == null)", "!isFakePlayer(player)", "!isLoginExempt(",
                "!s.closed", "AuthState.UNAUTHENTICATED", "AuthState.AUTHENTICATING");
        assertFalse(guard.contains("isVoidIsolationEnabled"));
        assertFalse(guard.contains("isolationVoidFailed"));
        for (String name : new String[]{"resyncPlayerListAfterAuth",
                "resyncScoreboardAndBossBarsAfterAuth",
                "hideOtherPlayersInList",
                "clearScoreboardTeamBossBarForLocked",
                "clearClientMetadataBeforeAuthRestore"}) {
            String body = method("UniLoginServer", "public void " + name + "(");
            assertFalse(body.contains("isVoidIsolationEnabled()"));
            assertFalse(body.contains("voidDimensionLoaded()"));
            assertFalse(body.contains("IsolationPolicy.VOID_DIMENSION"));
        }
    }

    @Test
    void pendingRestoreLeavesVoidBeforeApplyingDurableState() throws Exception {
        ordered(method("UniLoginServer", "private boolean applyExistingRestore("),
                "if (rl.row.inventoryBackup != null)", "clearOnlineInventory(player);");
        ordered(method("UniLoginServer", "private void beginRestoreBeforeAuth("),
                "s.isolationVoidActive && !ProtectionManager.restoreFromVoid(s, player, true)",
                "throw new IllegalStateException(", "s.anchored = false;", "if (invList != null)",
                "savePlayerDataStrict(player);", "db.consumePendingRestore(");
        ordered(method("UniLoginServer", "public boolean shouldFilterPreVoidOutbound("),
                "s.restoreArmed && !s.anchored && s.state == AuthState.AUTHENTICATING", "return false;");
    }

    @Test
    void restoreMustCompleteBeforeAdminSuccess() throws Exception {
        String cmd = method("NeoForgeCommands", "private static int adminForceLogin(");
        ordered(cmd, "fs.attemptToken != token", "if (facc == null)", "ApiRuntime.dispatch(pre)",
                "fs.attemptToken != token", "s.db.completeLogin(lp)", "AuthAttempt.isPending(",
                "s.completeForceLogin(", "() -> {", "unilogin.cmd.forcelogin.success", "},",
                "() -> {", "ERR_RESTORE_FAILED", "unilogin.error.restore_failed", "});");
        ordered(method("UniLoginServer", "void completeForceLogin("), "AuthAttempt.isPending(",
                "o.onSuccessCallback =", "o.onRestoreFailCallback =", "beginRestoreBeforeAuth(", "true, token);");
        ordered(method("UniLoginServer", "private void beginRestoreBeforeAuth("), "AuthAttempt.isPending(",
                "db.consumePendingRestore(", "afterRestoreConsumed(", "autoPath, token, fok)");
        ordered(method("UniLoginServer", "private void afterRestoreConsumed("), "AuthAttempt.isPending(",
                "if (!ok)", "restoreFailAfterAuth(", "return;", "s.restoreArmed = false;", "finalizeAuthSuccess(");
        String failed = method("UniLoginServer", "private void restoreFailAfterAuth(");
        assertTrue(failed.contains("o.onRestoreFailCallback.run()"));
        assertFalse(failed.contains("o.onSuccessCallback.run()"));
        ordered(method("UniLoginServer", "private void finalizeAuthSuccess("), "s.state = AuthState.AUTHENTICATED;",
                "resyncScoreboardAndBossBarsAfterAuth(player);", "o.onSuccessCallback.run()");
    }
}
