package io.github.codfish789.unilogin.neoforge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * task-231 (task-222 RISK-B): join-time pre-existing Team/Objective/Display/BossBar metadata must
 * be cleared before auth restore (no duplicate ADD "already exists"/Network Protocol Error), the
 * locked join view must not leak pre-existing metadata, and the pre-clear must be metadata-only.
 */
class MetadataRestoreOrderTest {
    private static String source() throws Exception {
        return Files.readString(Path.of("src/main/java/io/github/codfish789/unilogin/neoforge/UniLoginServer.java"));
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    @Test
    void authRestorePreClearsMetadataBeforePlayerListAndCreatePackets() throws Exception {
        String s = source();
        int auth = s.indexOf("private void finalizeAuthSuccess(");
        assertTrue(auth > 0, "finalizeAuthSuccess anchor");
        int authEnd = s.indexOf("private void failClosedKick(", auth);
        assertTrue(authEnd > auth, "auth end anchor");
        String a = s.substring(auth, authEnd);
        int clear = a.indexOf("clearClientMetadataBeforeAuthRestore(player)");
        int list = a.indexOf("resyncPlayerListAfterAuth(player)");
        int score = a.indexOf("resyncScoreboardAndBossBarsAfterAuth(player)");
        assertTrue(clear > 0, "finalizeAuthSuccess must call the metadata-only pre-clear");
        assertTrue(list > clear, "player-list/Tab resync must come AFTER the metadata pre-clear");
        assertTrue(score > clear, "scoreboard/bossbar restore must come AFTER the metadata pre-clear");

        int rs = s.indexOf("public void resyncScoreboardAndBossBarsAfterAuth(");
        assertTrue(rs > 0, "resyncScoreboardAndBossBarsAfterAuth anchor");
        int rsEnd = s.indexOf("public void hideOtherPlayersInList(", rs);
        String restore = s.substring(rs, rsEnd);
        int team = restore.indexOf("createAddOrModifyPacket(");
        int objective = restore.indexOf("getStartTrackingPackets(");
        int bar = restore.indexOf("createAddPacket(");
        assertTrue(team > 0 && objective > team && bar > objective, "restore shapes");
        assertTrue(clear < rs + team, "pre-clear before team create");
        assertTrue(clear < rs + objective, "pre-clear before objective start-tracking ADD");
        assertTrue(clear < rs + bar, "pre-clear before bossbar add");
        assertEquals(1, count(restore, "createAddOrModifyPacket("), "one team restore send");
        assertEquals(1, count(restore, "getStartTrackingPackets("), "one objective restore path");
        assertEquals(1, count(restore, "createAddPacket("), "one bossbar restore send");
    }

    @Test
    void preClearHelperIsMetadataOnlyAndDoesNotTouchPlayerListTabOrServerState() throws Exception {
        String s = source();
        int start = s.indexOf("public void clearClientMetadataBeforeAuthRestore(");
        assertTrue(start > 0, "metadata-only pre-clear helper");
        int end = s.indexOf("     * task-82: /logout relock removes all other online players", start);
        if (end < 0) end = s.indexOf("public void clearScoreboardTeamBossBarForLocked(", start);
        assertTrue(end > start, "helper end anchor");
        String h = s.substring(start, end);
        assertTrue(h.contains("ClientboundSetPlayerTeamPacket.createRemovePacket("), "team remove");
        assertTrue(h.contains("ClientboundResetScorePacket("), "score reset before objective remove");
        assertTrue(h.contains("ClientboundSetObjectivePacket.METHOD_REMOVE"), "objective METHOD_REMOVE");
        assertTrue(h.contains("DisplaySlot.values()"), "all display slots");
        assertTrue(h.contains("ClientboundSetDisplayObjectivePacket(slot, null)"), "display slot null");
        assertTrue(h.contains("ClientboundBossEventPacket.createRemovePacket(bar.getId())"), "viewer bossbar remove");
        assertFalse(h.contains("ClientboundPlayerInfoRemovePacket"), "pre-clear must not remove player-list entries");
        assertFalse(h.contains("ClientboundPlayerInfoUpdatePacket"), "pre-clear must not resync Tab/player list");
        assertFalse(h.contains("beginMetadataSync"), "pre-clear must not call beginMetadataSync");
        assertFalse(h.contains("setDisplayObjective("), "pre-clear must not mutate server display state");
        assertFalse(h.contains("removeObjective("), "pre-clear must not remove server objectives");
        assertFalse(h.contains("removePlayerTeam("), "pre-clear must not remove server teams");
        assertFalse(h.contains("bar.removePlayer("), "pre-clear must not change bossbar viewers");
    }

    @Test
    void filterInitialMetadataWithoutSendingPrivateRemovalPackets() throws Exception {
        String s = source();
        int join = s.indexOf("public void onJoin(ServerPlayer player)");
        assertTrue(join > 0, "onJoin anchor");
        int joinEnd = s.indexOf("private void onPrepared(", join);
        if (joinEnd < 0) joinEnd = s.indexOf("void onPrepared(", join);
        assertTrue(joinEnd > join, "onJoin end anchor");
        String j = s.substring(join, joinEnd);
        int lock = j.indexOf("ProtectionManager.onLock(session, player)");
        int clear = j.indexOf("clearScoreboardTeamBossBarForLocked(player)");
        int async = j.indexOf("authPool.execute(");
        assertTrue(lock > 0, "onJoin locks the session first");
        assertEquals(-1, clear, "a fresh join cannot receive named removals");
        assertTrue(async > lock, "guard the initial sync before asynchronous preparation");
        int logout = s.indexOf("private void relockAfterLogout(");
        assertTrue(logout > 0);
        String relock = s.substring(logout, s.indexOf("\n    }", logout));
        assertEquals(1, count(relock, "clearScoreboardTeamBossBarForLocked(player)"),
                "clear the previous authenticated view on logout");
    }

    @Test
    void restoreShowsOnlyVisibleBossBarsAssignedToThisPlayer() throws Exception {
        String text = source();
        int send = text.indexOf("ClientboundBossEventPacket.createAddPacket(bar)");
        assertTrue(send > 0);
        int guard = text.lastIndexOf("bar != null && bar.isVisible() && bar.getPlayers()", send);
        assertTrue(guard > 0 && send - guard < 500);
    }

    @Test
    void metadataCleanupNeverPublishesUndisplayedObjectives() throws Exception {
        String code = source();
        int method = code.indexOf("private static java.util.Set<Objective> displayedObjectives(");
        assertTrue(method > 0);
        String scope = code.substring(method, code.indexOf("\n    }", method));
        assertTrue(scope.contains("sb.getDisplayObjective(slot)"));
        assertTrue(scope.contains("visible.add(current)"));
        assertTrue(code.contains("displayedObjectives(sb)"));
        assertTrue(!code.contains("sb.getObjectives()"));
    }
}
