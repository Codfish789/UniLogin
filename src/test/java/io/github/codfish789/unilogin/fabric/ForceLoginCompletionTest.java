package io.github.codfish789.unilogin.fabric;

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
        byte[] bytes = Files.readAllBytes(Paths.get("src/main/java/io/github/codfish789/unilogin/fabric",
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
    void resetPacketUsesObjectiveBeforePlayerName() throws Exception {
        String clear = method("UniLoginServer", "public void clearScoreboardTeamBossBarForLocked(");
        ordered(clear, "new ScoreboardPlayerUpdateS2CPacket(", "ServerScoreboard.UpdateMode.REMOVE,",
                "objective.getName(),", "score.getPlayerName(), 0");
    }

    @Test
    void scoreboardSyncUsesDistinctDisplayedObjectives() throws Exception {
        String displayed = method("UniLoginServer", " displayedObjectives(ServerScoreboard sb)");
        ordered(displayed, "LinkedHashSet<>", "sb.getObjectiveForSlot(slot)", "if (objective != null)",
                "displayed.add(objective)", "return displayed");
        for (String name : new String[]{"resyncScoreboardAndBossBarsAfterAuth",
                "clearScoreboardTeamBossBarForLocked"}) {
            String body = method("UniLoginServer", "public void " + name + "(");
            assertFalse(body.contains("sb.getObjectives()"));
            assertTrue(body.contains("for (ScoreboardObjective objective : displayedObjectives(sb))"));
        }
    }

    @Test
    void bossBarsAreReplayedOnlyToVisibleMembers() throws Exception {
        String restore = method("UniLoginServer", "public void resyncScoreboardAndBossBarsAfterAuth(");
        String clear = method("UniLoginServer", "public void clearScoreboardTeamBossBarForLocked(");
        String viewer = "bar.isVisible() && bar.getPlayers().contains(player)";
        assertTrue(restore.contains(viewer));
        assertTrue(clear.contains(viewer));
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
                "clearScoreboardTeamBossBarForLocked"}) {
            String body = method("UniLoginServer", "public void " + name + "(");
            assertFalse(body.contains("isVoidIsolationEnabled()"));
            assertFalse(body.contains("voidDimensionLoaded()"));
            assertFalse(body.contains("IsolationPolicy.VOID_DIMENSION"));
        }
        String world = method("UniLoginServer", "public boolean shouldDropLockedWorldPacket(");
        assertTrue(world.contains("!isVoidIsolationEnabled() || !voidDimensionLoaded()"));
    }

    @Test
    void pendingRestoreLeavesVoidBeforeApplyingDurableState() throws Exception {
        ordered(method("UniLoginServer", "private boolean applyExistingRestore("),
                "if (rl.row.inventoryBackup != null)", "clearOnlineInventory(player);");
        ordered(method("UniLoginServer", "private void beginRestoreBeforeAuth("),
                "s.anchored = false;", "s.isolationVoidActive && !ProtectionManager.restoreFromVoid(s, player)",
                "throw new IllegalStateException(", "if (invList != null)",
                "savePlayerDataStrict(player);", "db.consumePendingRestore(");
        ordered(method("UniLoginServer", "public boolean shouldDropLockedWorldPacket("),
                "s.restoreArmed && !s.anchored && s.state == AuthState.AUTHENTICATING", "return false;");
    }

    @Test
    void restoreMustCompleteBeforeAdminSuccess() throws Exception {
        String cmd = method("FabricCommands", "private static int adminForceLogin(");
        ordered(cmd, "fs.attemptToken != token", "if (facc == null)", "ApiRuntime.dispatch(pre)",
                "fs.attemptToken != token", "s.db.completeLogin(lp)", "AuthAttempt.isPending(",
                "s.completeForceLogin(", "() -> {", "unilogin.cmd.forcelogin.success", "},",
                "() -> {", "ERR_RESTORE_FAILED", "unilogin.error.restore_failed", "});");
        ordered(method("UniLoginServer", "void completeForceLogin("), "AuthAttempt.isPending(",
                "o.onFinalized =", "o.onFailed =", "beginRestoreBeforeAuth(", "true, token);");
        ordered(method("UniLoginServer", "private void beginRestoreBeforeAuth("), "AuthAttempt.isPending(",
                "db.consumePendingRestore(", "afterRestoreConsumed(", "autoPath, token, fok)");
        ordered(method("UniLoginServer", "private void afterRestoreConsumed("), "AuthAttempt.isPending(",
                "if (!ok)", "restoreFailAfterAuth(", "return;", "s.restoreArmed = false;", "finalizeAuthSuccess(");
        String failed = method("UniLoginServer", "private void restoreFailAfterAuth(");
        assertTrue(failed.contains("o.onFailed.run()"));
        assertFalse(failed.contains("o.onFinalized.run()"));
        ordered(method("UniLoginServer", "private void finalizeAuthSuccess("), "s.state = AuthState.AUTHENTICATED;",
                "resyncScoreboardAndBossBarsAfterAuth(player);", "o.onFinalized.run()");
    }
}
