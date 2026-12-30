package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * task-230 (sec-auditor task-222 ADDENDUM22 RISK-B) for 1.17.1-Forge:
 * ForgeBridge.restoreScoreboardAndBossBars used to send only create/add packets (team, objective,
 * bossbar). If the client already had a team/objective/bossbar before join (pre-existing server
 * metadata), the post-auth creates could hit "Requested creation of existing team" / "objective
 * already exists" -> Network Protocol Error. Fix: a metadata-only synchronous pre-clear runs
 * BEFORE the create/add packets, and it must not touch player list / Tab / server state nor open
 * a metadata-bypass window (logout clear semantics unchanged).
 */
class MetadataRestoreOrderTest {
    private static final Path BRIDGE = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java");

    private static String read() throws Exception {
        return new String(Files.readAllBytes(BRIDGE), StandardCharsets.UTF_8);
    }

    private static String body(String src, String sig) {
        int m = src.indexOf(sig);
        assertTrue(m >= 0, "missing " + sig);
        int end = src.indexOf("\n    @Override", m + sig.length());
        int docEnd = src.indexOf("\n    /**", m + sig.length());
        int limit = src.length();
        if (end > 0) limit = Math.min(limit, end);
        if (docEnd > 0) limit = Math.min(limit, docEnd);
        return src.substring(m, limit);
    }

    private static int count(String s, String needle) {
        int n = 0;
        int i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    @Test
    void restorePreClearsBeforeEveryTeamObjectiveAndBossBarCreate() throws Exception {
        String src = read();
        String restore = body(src, "public void restoreScoreboardAndBossBars(UUID playerId)");
        int clear = restore.indexOf("clearClientMetadata(p);");
        assertTrue(clear >= 0, "restore must call clearClientMetadata(p)");
        assertEquals(1, count(restore, "clearClientMetadata(p);"), "pre-clear is called exactly once");
        int team = restore.indexOf("createAddOrModifyPacket(team, true)");
        int obj = restore.indexOf("ClientboundSetObjectivePacket(");
        int bar = restore.indexOf("createAddPacket(bar)");
        assertTrue(team > clear, "team create must be after pre-clear");
        assertTrue(obj > clear, "objective ADD must be after pre-clear");
        assertTrue(bar > clear, "bossbar add must be after pre-clear");
        assertFalse(src.contains("sb.getObjectives()"), "never send or clear hidden objectives");
        assertTrue(restore.contains("sb.getDisplayObjective(slot)") || restore.contains("displayedObjectives(sb)"),
                "restore only objectives visible in display slots");
        int visibleToPlayer = restore.indexOf("bar.isVisible() && bar.getPlayers().contains(p)");
        assertTrue(visibleToPlayer > clear && visibleToPlayer < bar,
                "resync only visible boss bars assigned to this player");
        assertEquals(1, count(restore, "createAddOrModifyPacket(team, true)"), "one team create loop");
        assertEquals(1, count(restore, "createAddOrModifyPacket(team, true)"), "one team create loop");
        assertEquals(1, count(restore, "createAddPacket(bar)"), "one bossbar add loop");
        assertFalse(restore.contains("beginMetaBypass"), "pre-clear must not open a bypass window");
        assertFalse(restore.contains("beginMetadataSync"), "1.17.1-Forge has no capture/replay metadata buffer");
        assertFalse(restore.contains("ClientboundPlayerInfoPacket"), "restore must not resend player list (metadata-only)");
        assertFalse(restore.contains("ClientboundTabListPacket"), "restore must not touch Tab header/footer");
        assertFalse(restore.contains("getPlayerList().getPlayers()"), "restore must not touch the player list");
        assertFalse(restore.contains("sendPlayerPermissionLevel"), "restore must not send permission level");
    }

    @Test
    void helperIsMetadataOnlySynchronousBestEffortPreClear() throws Exception {
        String src = read();
        String helper = body(src, "private void clearClientMetadata(");
        assertTrue(helper.contains("createRemovePacket(team)"), "pre-clear removes server teams");
        assertTrue(helper.contains("ClientboundSetObjectivePacket("), "pre-clear removes objectives with METHOD_REMOVE");
        assertTrue(helper.contains("ServerScoreboard.Method.REMOVE"), "pre-clear removes/reset objective scores");
        assertTrue(helper.contains("ClientboundSetDisplayObjectivePacket("), "pre-clear sets every display slot to null");
        assertTrue(helper.contains("createRemovePacket(bar.getId())"), "pre-clear removes bossbars this player views");
        assertTrue(helper.contains("try {") && helper.contains("catch (Throwable"), "best-effort per packet");
        assertFalse(helper.contains("runOnMain"), "pre-clear is synchronous (already on server thread)");
        assertFalse(helper.contains("beginMetaBypass") || helper.contains("endMetaBypass"),
                "pre-clear must not open a metadata-bypass window");
        assertFalse(helper.contains("beginMetadataSync") || helper.contains("endMetadataSync"),
                "1.17.1-Forge has no capture/replay buffer; pre-clear must not beginMetadataSync");
        assertFalse(helper.contains("ClientboundPlayerInfoPacket") || helper.contains("ClientboundTabListPacket"),
                "pre-clear must not touch player list / Tab header-footer (metadata-only)");
        assertFalse(helper.contains("getPlayerList().getPlayers()"), "pre-clear must not touch player list state");
        assertFalse(helper.contains("blankTabListPacket") || helper.contains("ClientboundTabListPacket")
                || helper.contains("new net.minecraft.network.play.server.SPlayerListItemPacket")
                || helper.contains("new net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket"),
                "pre-clear must not remove other players from Tab");
    }

    @Test
    void logoutLockHideMetadataStillClearsPlayerListAndTabItself() throws Exception {
        String src = read();
        String lock = body(src, "public void lockHideMetadata(UUID playerId)");
        assertTrue(lock.contains("ClientboundPlayerInfoPacket"), "logout clear still removes other players from Tab");
        assertTrue(lock.contains("ClientboundTabListPacket"), "logout clear still blanks Tab header/footer");
        assertTrue(lock.contains("beginMetaBypass") && lock.contains("endMetaBypass"),
                "logout clear keeps its META_BYPASS window");
        assertTrue(lock.contains("createRemovePacket(team)") && lock.contains("ClientboundSetObjectivePacket(")
                && lock.contains("createRemovePacket(bar.getId())"), "logout clear still removes team/objective/bossbar");
        assertFalse(lock.contains("clearClientMetadata("),
                "logout path unchanged: must not call the metadata-only restore pre-clear helper");
    }
}