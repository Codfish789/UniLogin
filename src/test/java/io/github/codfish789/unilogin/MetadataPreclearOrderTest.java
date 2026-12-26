package io.github.codfish789.unilogin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-236 static wiring/order tests for the metadata pre-clear before auth restore and the
 * join-time metadata clear (NeoForge 1.21.1 / 1.21.11; session is created via PlayerLoggedInEvent,
 * after vanilla already delivered join-time pre-existing Team/Scoreboard/BossBar state).
 *
 * <p>Minecraft classes are not on the test compile/runtime classpath, so these pin the source
 * order and the compiled class marker instead of instantiating AuthManager. Raw meta31 / real
 * client evidence lives in the scratch verification logs.</p>
 */
class MetadataPreclearOrderTest {
    private static final Path AUTH_SRC =
            Path.of("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");

    private static String source() throws Exception {
        return Files.readString(AUTH_SRC, StandardCharsets.UTF_8);
    }

    private static String slice(String text, String from, String to) {
        int a = text.indexOf(from);
        assertTrue(a >= 0, "missing marker: " + from);
        int b = text.indexOf(to, a + from.length());
        assertTrue(b > a, "missing end marker: " + to);
        return text.substring(a, b);
    }

    private static String classBytes(String internalName) throws Exception {
        try (var in = MetadataPreclearOrderTest.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            assertNotNull(in, "missing compiled class " + internalName);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void preclearRunsBeforeEveryResyncCreate() throws Exception {
        String resync = slice(source(),
                "public void resyncVisibilityAfterAuth(Session s, ServerPlayer p)",
                "public void clearClientMetadataBeforeAuthRestore(ServerPlayer p)");
        int pre = resync.indexOf("clearClientMetadataBeforeAuthRestore(p);");
        assertTrue(pre >= 0, "resync must call the metadata-only pre-clear");
        int firstInfo = resync.indexOf("ClientboundPlayerInfoUpdatePacket");
        int firstObj = resync.indexOf("getStartTrackingPackets");
        int firstTeam = resync.indexOf("createAddOrModifyPacket(team, true)");
        int firstBoss = resync.indexOf("createAddPacket(bar)");
        assertTrue(firstInfo > pre, "pre-clear must run before the player-list resync");
        assertTrue(firstObj > pre, "pre-clear must run before objective start-tracking create");
        assertTrue(firstTeam > pre, "pre-clear must run before team create/add");
        assertTrue(firstBoss > pre, "pre-clear must run before bossbar add");
        // restore itself is unchanged: full list + start-tracking + team add + bossbar add.
        assertTrue(resync.contains("allOf(ClientboundPlayerInfoUpdatePacket.Action.class)"));
        assertTrue(resync.contains("createAddOrModifyPacket(team, true)"));
        assertTrue(resync.contains("createAddPacket(bar)"));
    }

    @Test
    void preclearHelperIsMetadataOnly() throws Exception {
        String helperSrc = slice(source(),
                "public void clearClientMetadataBeforeAuthRestore(ServerPlayer p)",
                "    /**\n     * task-82/100: actively clear the client's locked-player metadata model on /logout relock.");
        // check executable body only (the javadoc deliberately mentions what the helper does NOT do).
        String helper = helperSrc.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
        for (String need : new String[]{
                "isVoidIsolationEnabled()",
                "ClientboundSetPlayerTeamPacket.createRemovePacket(team)",
                "listPlayerScores(obj)",
                "ClientboundResetScorePacket",
                "ClientboundSetObjectivePacket(obj, 1)",
                "DisplaySlot.values()",
                "ClientboundSetDisplayObjectivePacket(slot, null)",
                "getCustomBossEvents()",
                "getEvents()",
                "getPlayers()",
                "ClientboundBossEventPacket.createRemovePacket(bar.getId())"}) {
            assertTrue(helper.contains(need), "preclear helper must contain: " + need);
        }
        // metadata-only: never touches the player list/Tab, beginMetadataSync or server state.
        for (String bad : new String[]{
                "ClientboundPlayerInfoRemovePacket",
                "ClientboundPlayerInfoUpdatePacket",
                "beginMetadataSync",
                "ClientboundTabListPacket",
                "setDisplayObjective(",
                "removePlayerTeam(",
                "removeObjective(",
                "setPlayers("}) {
            assertFalse(helper.contains(bad), "preclear helper must stay metadata-only, found: " + bad);
        }
        assertTrue(classBytes("io/github/codfish789/unilogin/core/AuthManager")
                .contains("clearClientMetadataBeforeAuthRestore"));
    }

    @Test
    void joinTimeClearRunsAfterSessionRegistrationAndBeforeAuthWork() throws Exception {
        String join = slice(source(),
                "private void handleJoin(ServerPlayer player)",
                "private long lastLoopbackWarn;");
        int put = join.lastIndexOf("sessions.put(uuid, s);");
        int bypass = join.indexOf("s.isolationListSyncBypass = true;", put);
        int clear = join.indexOf("clearClientMetadataBeforeAuthRestore(player);", put);
        int submit = join.indexOf("submitAuth(", put);
        assertTrue(put >= 0, "normal (locked) session must still be registered");
        assertTrue(bypass > put, "join clear must run under isolationListSyncBypass after session put");
        assertTrue(clear > bypass, "join clear must call the metadata-only helper");
        assertTrue(submit > clear, "join clear must run before the auth worker is submitted");
        // the bypass flag is restored right after the clear and the clear is gated on void mode.
        assertTrue(join.contains("s.isolationListSyncBypass = prevBypass;"));
        assertTrue(join.contains("if (isVoidIsolationEnabled())"));
        // join clear itself must not remove other players from the list/Tab (metadata-only).
        String block = join.substring(bypass, join.indexOf("s.isolationListSyncBypass = prevBypass;", bypass));
        assertFalse(block.contains("ClientboundPlayerInfoRemovePacket"));
        assertFalse(block.contains("ClientboundPlayerInfoUpdatePacket"));
    }

    @Test
    void relockClearAndJoinRegistrationStayUnchanged() throws Exception {
        String src = source();
        String relock = src.substring(src.indexOf("public void hideOtherInfoOnRelock(Session s, ServerPlayer p)"));
        // /logout relock clear is unchanged: still removes other players from the list + metadata.
        assertTrue(relock.contains("ClientboundPlayerInfoRemovePacket"));
        assertTrue(relock.contains("ClientboundSetPlayerTeamPacket.createRemovePacket(team)"));
        assertTrue(relock.contains("ClientboundResetScorePacket"));
        assertTrue(relock.contains("ClientboundSetObjectivePacket(obj, 1)"));
        assertTrue(relock.contains("ClientboundBossEventPacket.createRemovePacket(bar.getId())"));
        // the exempt path still registers an EXEMPT session and returns before the locked path.
        String join = slice(src,
                "private void handleJoin(ServerPlayer player)",
                "private long lastLoopbackWarn;");
        int exemptPut = join.indexOf("s.state = State.EXEMPT;");
        int lockedPut = join.indexOf("s.state = State.UNAUTHENTICATED;");
        assertTrue(exemptPut > 0 && lockedPut > exemptPut, "exempt and locked join paths must stay distinct");
        // the metadata-only helper is a separate method and the relock clear keeps its own player-list removal.
        assertTrue(src.contains("public void clearClientMetadataBeforeAuthRestore(ServerPlayer p)"));
    }
}
