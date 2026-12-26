package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * task-232 (sec-auditor task-222 RISK-B): join-time pre-existing metadata pre-clear.
 *
 * The post-auth metadata resync must synchronously clear any client-side team/objective/score/
 * display/bossbar objects BEFORE the restore sends its create packets, otherwise a join-time
 * pre-existing team/objective makes vanilla collide ("existing team" / "objective already exists"
 * -> Network Protocol Error). The pre-clear must stay metadata-only: no player-list/Tab removal,
 * no server-state mutation, no beginMetadataSync; and the /logout metadata clear is unchanged.
 */
final class MetadataRestoreOrderTest {
    private static final String AUTH = "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java";

    @Test
    void preClearRunsAtTheAuthResyncEntryBeforeAnyCreateRestore() throws Exception {
        String code = Files.readString(Path.of(AUTH));
        int clearCall = code.indexOf("clearClientMetadataBeforeRestore(p);");
        assertTrue(clearCall > 0, "pre-clear call at the auth resync entry");
        int resync = code.indexOf("public void resyncScoreboardAndBossBarsAfterAuth(ServerPlayer player)");
        assertTrue(resync > clearCall, "pre-clear call must precede the metadata restore implementation");
        // both auth resync call sites: clear -> player list -> scoreboard/bossbar
        assertEquals(2, count(code, "clearClientMetadataBeforeRestore(p);"), "both auth resync call sites clear first");
        assertEquals(2, count(code, "resyncPlayerListAfterAuth(p);"), "both player-list resync call sites kept");
        assertEquals(2, count(code, "resyncScoreboardAndBossBarsAfterAuth(p);"), "both metadata resync call sites kept");
        int first = code.indexOf("            clearClientMetadataBeforeRestore(p);");
        assertTrue(first > 0, "pre-clear call indentation");
        String site = code.substring(first, first + 500);
        int pl = site.indexOf("resyncPlayerListAfterAuth(p);");
        int sb = site.indexOf("resyncScoreboardAndBossBarsAfterAuth(p);");
        assertTrue(pl > 0 && sb > pl, "order at auth resync entry: clear -> player list -> scoreboard/bossbar");
        // player-list restore is after the clear; nothing in the clear removes Tab entries
        assertTrue(code.indexOf("createPlayerInitializing(") > clearCall, "player-list restore kept after pre-clear");

        String restore = code.substring(resync, code.indexOf("private void hideOtherPlayersInList(", resync));
        int teamCreate = restore.indexOf("createAddOrModifyPacket(");
        int objectiveAdd = restore.indexOf("getStartTrackingPackets(");
        int bossConnect = restore.indexOf("bbm.onPlayerConnect(");
        int bossAdd = restore.indexOf("createAddPacket(");
        assertTrue(teamCreate > 0, "team create path kept");
        assertTrue(objectiveAdd > 0, "objective start-tracking ADD kept");
        assertTrue(bossConnect > 0 && bossAdd > 0, "bossbar restore kept");
        assertTrue(clearCall < code.indexOf("createAddOrModifyPacket("), "pre-clear before team create");
        assertTrue(clearCall < code.indexOf("getStartTrackingPackets("), "pre-clear before objective ADD");
        assertTrue(clearCall < code.indexOf("createAddPacket("), "pre-clear before bossbar add");
        assertEquals(1, count(restore, "createAddOrModifyPacket("), "one team restore path");
        assertEquals(1, count(restore, "getStartTrackingPackets("), "one objective restore path");
        assertEquals(1, count(restore, "createAddPacket("), "one bossbar restore path");
        assertTrue(restore.indexOf("sendPlayerPermissionLevel(") < 0, "permission restore stays in player-list resync");
    }

    @Test
    void preClearIsMetadataOnlyAndLogoutClearBehaviourIsUnchanged() throws Exception {
        String code = Files.readString(Path.of(AUTH));
        int hs = code.indexOf("private void clearClientMetadataBeforeRestore(ServerPlayer player)");
        int he = code.indexOf("public void resyncPlayerListAfterAuth(ServerPlayer player)", hs);
        assertTrue(hs > 0 && he > hs, "clearClientMetadataBeforeRestore helper anchor");
        String helper = code.substring(hs, he);
        assertTrue(helper.contains("createRemovePacket(team)"), "clears existing teams");
        assertTrue(helper.contains("ClientboundSetObjectivePacket(objective, 1)"), "clears existing objectives");
        assertTrue(helper.contains("ClientboundResetScorePacket") || helper.contains("ClientboundSetScorePacket"),
                "clears existing scores");
        assertTrue(helper.contains("ClientboundSetDisplayObjectivePacket(slot, null)"), "clears display slots");
        assertTrue(helper.contains("createRemovePacket(bar.getId())"), "clears existing boss bars");
        assertFalse(helper.contains("ClientboundPlayerInfoUpdatePacket"), "must not touch player list");
        assertFalse(helper.contains("ClientboundPlayerInfoRemovePacket"), "must not remove players from Tab");
        assertFalse(helper.contains("ClientboundTabListPacket"), "must not touch Tab header/footer");
        assertFalse(helper.contains("beginMetadataSync"), "pre-clear runs on auth path, not relock");
        assertFalse(helper.contains("onPlayerConnect"), "must not mutate server bossbar viewer state");
        assertFalse(helper.contains("createAddOrModifyPacket("), "no create packets in the pre-clear helper");
        assertFalse(helper.contains("getStartTrackingPackets("), "no objective ADD in the pre-clear helper");
        assertFalse(helper.contains("createAddPacket("), "no bossbar ADD in the pre-clear helper");
        assertTrue(helper.contains("best-effort per team") || helper.contains("best-effort per bar"),
                "best-effort per object");

        int cs = code.indexOf("private void clearScoreboardTeamBossBarForLocked(ServerPlayer player)");
        assertTrue(cs > 0, "logout metadata clear kept");
        String logoutClear = code.substring(cs, Math.min(code.length(), cs + 4500));
        assertTrue(logoutClear.contains("createRemovePacket(team)"), "logout clear still removes teams");
        assertTrue(logoutClear.contains("ClientboundSetObjectivePacket(objective, 1)"), "logout clear removes objectives");
        assertTrue(logoutClear.contains("createRemovePacket(bar.getId())"), "logout clear removes boss bars");
        assertTrue(code.indexOf("clearScoreboardTeamBossBarForLocked(p);") > 0, "relock path still calls metadata clear");
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }
}
