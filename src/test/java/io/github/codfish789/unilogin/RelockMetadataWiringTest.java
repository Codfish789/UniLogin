package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-100 static wiring tests for the stateful metadata clear/restore path (no Minecraft classes
 * are loaded; compiled main-output classes are inspected as bytes).
 *
 * <p>Raw stateful proof lives in the external probe ({@code meta-1211-neoforge.js}); these tests
 * pin the code paths so a future edit cannot silently drop a clear packet type or a resync step.
 */
class RelockMetadataWiringTest {
    private static String classBytes(String internalName) throws Exception {
        try (var in = RelockMetadataWiringTest.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            assertNotNull(in, "missing compiled class " + internalName);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void relockClearCoversTeamsScoresObjectivesDisplaySlotsBossbarsAndPlayers() throws Exception {
        String auth = classBytes("io/github/codfish789/unilogin/core/AuthManager");
        assertTrue(auth.contains("hideOtherInfoOnRelock"), "AuthManager must keep the active relock clear path");
        assertTrue(auth.contains("isolationListSyncBypass"), "clear packets must be sent under the bypass flag");
        // other players removed from the player list
        assertTrue(auth.contains("ClientboundPlayerInfoRemovePacket"));
        // teams removed
        assertTrue(auth.contains("ClientboundSetPlayerTeamPacket"));
        assertTrue(auth.contains("createRemovePacket"));
        // every known score entry reset explicitly (1.21.1 ClientboundResetScorePacket(owner, objective))
        assertTrue(auth.contains("listPlayerScores"));
        assertTrue(auth.contains("PlayerScoreEntry"));
        assertTrue(auth.contains("ClientboundResetScorePacket"));
        // objective removed
        assertTrue(auth.contains("ClientboundSetObjectivePacket"));
        // all display slots cleared: loops DisplaySlot.values() and sends (slot, null)
        assertTrue(auth.contains("DisplaySlot"));
        assertTrue(auth.contains("ClientboundSetDisplayObjectivePacket"));
        // only CommandBossBars this player is a viewer of are removed; server viewers stay
        assertTrue(auth.contains("getCustomBossEvents"));
        assertTrue(auth.contains("getEvents"));
        assertTrue(auth.contains("getPlayers"));
        assertTrue(auth.contains("ClientboundBossEventPacket"));
        // the three clear-packet types must also be allowed through under bypass while being dropped
        // from unsolicited server broadcasts for a locked player.
        List<String> lockedInfo = List.of("ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
                "ClientboundSetScorePacket", "ClientboundSetDisplayObjectivePacket", "ClientboundResetScorePacket",
                "ClientboundBossEventPacket", "ClientboundPlayerInfoUpdatePacket", "ClientboundPlayerInfoRemovePacket");
        for (String c : lockedInfo) {
            assertTrue(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.stream().anyMatch(n -> n.contains(c.replace("Clientbound", "")))
                            || c.contains("PlayerInfo"),
                    "locked-info policy should cover " + c);
        }
        assertTrue(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.contains("ClientboundResetScorePacket"));
        assertTrue(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.contains("ClientboundSetDisplayObjectivePacket"));
        assertTrue(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.contains("ClientboundBossEventPacket"));
    }

    @Test
    void authResyncRestoresFullPlayerListTeamScoreboardAndViewerBossbars() throws Exception {
        String auth = classBytes("io/github/codfish789/unilogin/core/AuthManager");
        assertTrue(auth.contains("resyncVisibilityAfterAuth"));
        // full player list restored (all actions, all online players)
        assertTrue(auth.contains("ClientboundPlayerInfoUpdatePacket"));
        assertTrue(auth.contains("getPlayers"));
        assertTrue(auth.contains("allOf"));
        // scoreboard objectives: vanilla start-tracking packets include objective + display slots +
        // every score; teams re-added with their player lists (createAddOrModifyPacket(team, true)).
        assertTrue(auth.contains("getStartTrackingPackets"));
        assertTrue(auth.contains("createAddOrModifyPacket"));
        assertTrue(auth.contains("getScoreboard"));
        // command boss bars re-added only for players in the server-side viewer set (getPlayers()
        // returns ServerPlayer objects on 1.21.1; matched by UUID).
        assertTrue(auth.contains("ClientboundBossEventPacket"));
        assertTrue(auth.contains("createAddPacket"));
        assertTrue(auth.contains("getCustomBossEvents"));
        assertTrue(auth.contains("getUUID"));
        // resync must run both on normal auth and non-submit success (force-login etc.)
        int first = auth.indexOf("resyncVisibilityAfterAuth");
        assertTrue(first > 0 && auth.indexOf("resyncVisibilityAfterAuth", first + 1) > first,
                "resyncVisibilityAfterAuth should be invoked from both auth completion paths");
    }
}
