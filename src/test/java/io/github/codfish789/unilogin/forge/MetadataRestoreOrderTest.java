package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * task-219 (same-source as 1.20.2/1.20.6-Forge task-216, 1.21.1 task-200): join-time pre-existing
 * metadata fallback.
 *
 * <p>The post-auth metadata restore must first clear any team/objective/score/display/bossbar
 * objects that may already be on the client (join-time pre-existing metadata or any earlier send)
 * and only then send the current server state — idempotent, never a second ADD onto an existing
 * object ({@code Requested creation of existing team}/{@code objective already exists}/Network
 * Protocol Error). The pre-clear helper must stay metadata-only so the player-list/Tab restore and
 * the /logout metadataClear behaviour are unchanged.</p>
 */
final class MetadataRestoreOrderTest {
    private static final String BRIDGE = "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java";

    @Test
    void restoreClearsExistingClientMetadataBeforeAnyCreate() throws Exception {
        String code = Files.readString(Path.of(BRIDGE));
        int start = code.indexOf("public void metadataRestore(UUID playerId)");
        int end = code.indexOf("public void metadataClear(UUID playerId)", start);
        assertTrue(start > 0 && end > start, "metadataRestore/metadataClear anchors");
        String restore = code.substring(start, end);
        int clear = restore.indexOf("clearClientMetadata(p)");
        assertTrue(clear > 0, "metadataRestore must call clearClientMetadata(p)");
        int teamCreate = restore.indexOf("createAddOrModifyPacket(");
        int objectiveAdd = restore.indexOf("getStartTrackingPackets(");
        int bossAdd = restore.indexOf("createAddPacket(");
        assertTrue(teamCreate > clear, "pre-clear before team create");
        assertTrue(objectiveAdd > clear, "pre-clear before objective start-tracking ADD");
        assertTrue(bossAdd > clear, "pre-clear before bossbar add");
        assertFalse(code.contains("sb.getObjectives()"), "never send or clear hidden objectives");
        assertTrue(restore.contains("sb.getDisplayObjective(slot)") || restore.contains("displayedObjectives(sb)"),
                "restore only objectives visible in display slots");
        int visibleToPlayer = restore.indexOf("bar.isVisible() && bar.getPlayers().contains(p)");
        assertTrue(visibleToPlayer > clear && visibleToPlayer < bossAdd,
                "resync only visible boss bars assigned to this player");
        assertEquals(1, count(restore, "createAddOrModifyPacket("), "one team restore path");
        assertEquals(1, count(restore, "getStartTrackingPackets("), "one objective restore path");
        assertEquals(1, count(restore, "createAddPacket("), "one bossbar restore path");
        // existing post-auth pieces are preserved after the clear
        assertTrue(restore.indexOf("createPlayerInitializing(") > clear, "player-list restore kept after clear");
        assertTrue(restore.indexOf("sendPlayerPermissionLevel(") > clear, "permission restore kept after clear");
        assertTrue(restore.indexOf("ClientboundTabListPacket(") > clear, "Tab header/footer restore kept after clear");

        int helperStart = code.indexOf("private void clearClientMetadata(ServerPlayer p)");
        int helperEnd = code.indexOf("public void metadataClear(UUID playerId)", helperStart);
        assertTrue(helperStart > 0 && helperEnd > helperStart, "clearClientMetadata helper anchor");
        String helper = code.substring(helperStart, helperEnd);
        assertTrue(helper.contains("createRemovePacket(team)"), "clears existing teams");
        assertTrue(helper.contains("METHOD_REMOVE"), "clears existing objectives");
        assertTrue(helper.contains("ClientboundResetScorePacket"), "clears existing scores (1.20.4 ResetScorePacket)");
        assertTrue(helper.contains("ClientboundSetDisplayObjectivePacket(slot, null)"), "clears display slots");
        assertTrue(helper.contains("createRemovePacket(bar.getId())"), "clears existing boss bars");
    }

    @Test
    void preclearIsMetadataOnlyAndLogoutClearBehaviourIsUnchanged() throws Exception {
        String code = Files.readString(Path.of(BRIDGE));
        int helperStart = code.indexOf("private void clearClientMetadata(ServerPlayer p)");
        int helperEnd = code.indexOf("public void metadataClear(UUID playerId)", helperStart);
        String helper = code.substring(helperStart, helperEnd);
        assertFalse(helper.contains("ClientboundPlayerInfoRemovePacket"),
                "pre-clear must not remove players from the Tab list");
        assertFalse(helper.contains("ClientboundTabListPacket"),
                "pre-clear must not touch Tab header/footer");
        assertFalse(helper.contains("beginMetadataSync"),
                "pre-clear runs on the auth path, not the relock path");
        assertFalse(helper.contains("metadataClear("),
                "pre-clear must not call the /logout metadataClear (it would remove player list/Tab too)");
        // pre-clear must never change server-side state / viewer membership
        assertFalse(helper.contains("setDisplayObjective("), "pre-clear must not modify server display slots");
        assertFalse(helper.contains("addPlayer(") || helper.contains("removePlayer("),
                "pre-clear must not change bossbar viewer membership on the server");
        assertFalse(helper.contains("removePlayerTeam(") || helper.contains("removeObjective("),
                "pre-clear must not change server scoreboard state");

        int clearStart = code.indexOf("public void metadataClear(UUID playerId)");
        int clearEnd = code.indexOf("public String gameMode(UUID playerId)", clearStart);
        assertTrue(clearStart > 0 && clearEnd > clearStart, "metadataClear anchor");
        String clear = code.substring(clearStart, clearEnd);
        // /logout clear behaviour preserved: player list + teams + objectives + scores + bossbars + Tab
        assertTrue(clear.contains("ClientboundPlayerInfoRemovePacket"), "logout removes other players");
        assertTrue(clear.contains("createRemovePacket(team)"), "logout removes teams");
        assertTrue(clear.contains("METHOD_REMOVE"), "logout removes objectives");
        assertTrue(clear.contains("ClientboundResetScorePacket"), "logout clears scores");
        assertTrue(clear.contains("ClientboundSetDisplayObjectivePacket"), "logout clears display slots");
        assertTrue(clear.contains("createRemovePacket(bar.getId())"), "logout removes boss bars");
        assertTrue(clear.contains("ClientboundTabListPacket"), "logout clears Tab header/footer");
        assertTrue(clear.contains("beginMetadataSync"), "logout clear still uses the metadataBypass");
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }
}
