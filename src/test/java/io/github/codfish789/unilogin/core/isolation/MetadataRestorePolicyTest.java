package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * task-213 (same defect as 1.21.1-Forge task-205 / legacy-client task-200 P1): team/objective/
 * score/display/bossbar metadata must never be replayed from the locked-info buffer AND the auth
 * resync must clear any existing client-side objects before sending the current state, otherwise
 * the real client throws "An objective with the name ... already exists!" / "Requested creation
 * of existing team" -> Network Protocol Error.
 */
final class MetadataRestorePolicyTest {
    private static final List<String> METADATA = List.of(
            "ClientboundBossEventPacket",
            "ClientboundSetDisplayObjectivePacket",
            "ClientboundSetObjectivePacket",
            "ClientboundSetScorePacket",
            "ClientboundResetScorePacket",
            "ClientboundSetPlayerTeamPacket");

    @Test
    void lockedChatNeverEntersTheReplayQueue() throws Exception {
        for (String name : List.of("ClientboundDisguisedChatPacket", "ClientboundPlayerChatPacket",
                "ClientboundSystemChatPacket", "ClientboundPlayerCombatKillPacket", "UnknownPacket")) {
            assertFalse(MetadataRestorePolicy.shouldBufferForReplay(name), name);
        }
        assertFalse(MetadataRestorePolicy.shouldBufferForReplay(null));
        String source = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeIsolationGuard.java"));
        int capture = source.indexOf("public static void captureInfo(");
        int guard = source.indexOf("if (!MetadataRestorePolicy.shouldBufferForReplay(", capture);
        int queue = source.indexOf("INFO_BUFFER.computeIfAbsent(", capture);
        assertTrue(capture > 0 && guard > capture && queue > guard);
    }

    @Test
    void metadataIsRecognizedAndNeverBufferedForReplay() {
        for (String name : METADATA) {
            assertTrue(MetadataRestorePolicy.isLockedMetadataPacket(name), "metadata: " + name);
            assertFalse(MetadataRestorePolicy.shouldBufferForReplay(name),
                    "metadata must NOT be buffered for replay: " + name);
        }
        for (String other : List.of("ClientboundPlayerInfoUpdatePacket", "ClientboundPlayerInfoRemovePacket",
                "ClientboundTabListPacket", "ClientboundCustomChatCompletionsPacket")) {
            assertFalse(MetadataRestorePolicy.isLockedMetadataPacket(other), "non-metadata: " + other);
            assertTrue(MetadataRestorePolicy.shouldBufferForReplay(other), "roster update may replay: " + other);
        }
        assertFalse(MetadataRestorePolicy.isLockedMetadataPacket(null));
    }

    @Test
    void restoreAlwaysClearsExistingClientModelBeforeSendingCurrentState() {
        assertTrue(MetadataRestorePolicy.requiresClearBeforeRestore(),
                "client may already hold team/objective/bossbar objects (join-time pre-set or buffered replay)");
        assertEquals(List.of("CLEAR_EXISTING", "SEND_CURRENT_STATE"), MetadataRestorePolicy.restoreSteps());
        List<String> steps = MetadataRestorePolicy.restoreSteps();
        assertTrue(steps.indexOf("CLEAR_EXISTING") < steps.indexOf("SEND_CURRENT_STATE"),
                "clear must precede current-state ADD/UPDATE");
    }

    @Test
    void sourcePinsClearBeforeCreateAndNoMetadataBuffering() throws Exception {
        String bridge = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java"));
        int resyncStart = bridge.indexOf("private void resyncMetadataAfterAuth(");
        assertTrue(resyncStart > 0, "resyncMetadataAfterAuth anchor");
        int resyncEnd = bridge.indexOf("private void clearMetadataForLocked(", resyncStart);
        assertTrue(resyncEnd > resyncStart, "resync end anchor");
        String resync = bridge.substring(resyncStart, resyncEnd);
        int clear = resync.indexOf("clearMetadataForLocked(p)");
        int teamCreate = resync.indexOf("createAddOrModifyPacket(");
        int objectiveAdd = resync.indexOf("getStartTrackingPackets(");
        int bossAdd = resync.indexOf("createAddPacket(");
        assertTrue(clear > 0, "resync must call clearMetadataForLocked before creating");
        assertTrue(teamCreate > clear, "clear before team create");
        assertTrue(objectiveAdd > clear, "clear before objective start-tracking ADD");
        assertTrue(bossAdd > clear, "clear before bossbar add");
        assertFalse(bridge.contains("sb.getObjectives()"), "never send or clear hidden objectives");
        assertTrue(bridge.contains("objective.getName(), score.getOwner(), 0"),
                "score removal constructor expects the objective before the score holder");
        assertTrue(resync.contains("sb.getDisplayObjective(slot)") || resync.contains("displayedObjectives(sb)"),
                "restore only objectives visible in display slots");
        int visibleToPlayer = resync.indexOf("bar.isVisible() && bar.getPlayers().contains(p)");
        assertTrue(visibleToPlayer > clear && visibleToPlayer < bossAdd,
                "resync only visible boss bars assigned to this player");
        assertEquals(1, count(resync, "createAddOrModifyPacket("), "exactly one team restore send");
        assertEquals(1, count(resync, "getStartTrackingPackets("), "exactly one objective restore path");
        assertEquals(1, count(resync, "createAddPacket("), "exactly one bossbar restore send");

        int authStart = bridge.indexOf("public void onAuthInfoResync(");
        int authEnd = bridge.indexOf("public void onRelockInfoHide(", authStart);
        assertTrue(authStart > 0 && authEnd > authStart, "onAuthInfoResync anchor");
        String auth = bridge.substring(authStart, authEnd);
        int skip = auth.indexOf("isLockedMetadataPacket(packet)");
        int send = auth.indexOf("p.connection.send(packet)");
        assertTrue(skip > 0 && skip < send, "buffered metadata replay must be skipped before send");

        String mixin = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin.java"));
        int branch = mixin.indexOf("if (ForgeLockedPacketFilter.shouldDropLockedInfo(packet))");
        assertTrue(branch > 0, "shouldDropLockedInfo branch anchor");
        int metaGuard = mixin.indexOf("isLockedMetadataPacket(packet)", branch);
        int capture = mixin.indexOf("captureInfo(self, packet)", branch);
        assertTrue(metaGuard > branch, "mixin must gate metadata before buffering");
        assertTrue(capture > metaGuard, "metadata returns before captureInfo; only non-metadata is buffered");

        String guard = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeIsolationGuard.java"));
        int captureStart = guard.indexOf("public static void captureInfo(");
        int captureEnd = guard.indexOf("public static List<Packet<?>> drainInfo(", captureStart);
        assertTrue(captureStart > 0 && captureEnd > captureStart, "captureInfo anchor");
        String captureBody = guard.substring(captureStart, captureEnd);
        int guardMeta = captureBody.indexOf("!MetadataRestorePolicy.shouldBufferForReplay(packet.getClass().getSimpleName())");
        int buffer = captureBody.indexOf("INFO_BUFFER.computeIfAbsent(");
        assertTrue(guardMeta > 0 && guardMeta < buffer,
                "captureInfo itself must reject metadata before touching INFO_BUFFER (defense in depth)");
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }
}
