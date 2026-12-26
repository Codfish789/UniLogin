package io.github.codfish789.unilogin.fabric;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * task-237 (sec-auditor task-222 RISK-B): metadata pre-clear order pin for 1.13.2-Fabric.
 *
 * <p>Vanilla 1.13.2 {@code PlayerManager.method_12827} calls {@code sendScoreboard(...)} BEFORE our
 * join TAIL hook installs the channel guards and runs the join-time hide; and auto-auth-at-join
 * paths ({@code AuthManager.beginPremiumProvision}) call {@code onAuthInfoResync} from inside
 * {@code onPlayerJoin}, i.e. before {@code onRelockInfoHide}. A plain re-send (TeamS2CPacket
 * mode 0 / ScoreboardObjectiveUpdateS2CPacket mode 0 / bossbar ADD) on top of objects the client
 * already holds triggers "Requested creation of existing team" / "objective already exists".
 * Therefore {@code onAuthInfoResync} must call the metadata-only {@code clearClientMetadata(...)}
 * pre-clear FIRST, before the player-list/Tab snapshot and before any create packet.</p>
 *
 * <p>This test pins the source order (a seam-level check; the runtime behaviour is covered by the
 * raw meta E2E and the real-client metapre probe).</p>
 */
class MetadataRestoreOrderTest {
    private static String source() throws Exception {
        String rel = "src/main/java/io/github/codfish789/unilogin/fabric/FabricBridge.java";
        Path p = Paths.get(rel);
        if (!Files.isRegularFile(p)) {
            p = Paths.get("1.13.2-Fabric", rel);
        }
        assertTrue(Files.isRegularFile(p), "FabricBridge.java source must be locatable from the test working dir");
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String slice(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, "missing marker: " + from);
        int b = s.indexOf(to, a + from.length());
        assertTrue(b > a, "missing end marker: " + to);
        return s.substring(a, b);
    }

    private static String methodBody(String src, String signature, String nextMarker) {
        int a = src.indexOf(signature);
        assertTrue(a >= 0, "missing method: " + signature);
        int b = src.indexOf(nextMarker, a + signature.length());
        assertTrue(b > a, "missing end marker after " + signature + ": " + nextMarker);
        return src.substring(a, b);
    }

    @Test
    void authResyncRunsMetadataPreClearBeforeAnyRestorePacket() throws Exception {
        String src = source();
        String resync = slice(src, "public void onAuthInfoResync(UUID playerId) {", "public void onRelockInfoHide(UUID playerId) {");

        int pre = resync.indexOf("clearClientMetadata(p, playerId);");
        assertTrue(pre >= 0, "onAuthInfoResync must call clearClientMetadata(p, playerId)");
        int playerList = resync.indexOf("new PlayerListS2CPacket(");
        int headerFooter = resync.indexOf("headerFooterPacket(");
        int teamCreate = resync.indexOf("new TeamS2CPacket(team, 0)");
        int objectiveCreate = resync.indexOf("new ScoreboardObjectiveUpdateS2CPacket(obj, 0)");
        int bossAdd = resync.indexOf("BossBarS2CPacket.Action.ADD");
        int display = resync.indexOf("new ScoreboardDisplayS2CPacket(");
        assertTrue(playerList > pre, "pre-clear must run BEFORE PlayerListS2CPacket (restore snapshot)");
        assertTrue(headerFooter > pre, "pre-clear must run BEFORE the Tab header/footer resend");
        assertTrue(teamCreate > pre, "pre-clear must run BEFORE TeamS2CPacket(team, 0) create");
        assertTrue(objectiveCreate > pre, "pre-clear must run BEFORE ScoreboardObjectiveUpdateS2CPacket(obj, 0) create");
        assertTrue(bossAdd > pre, "pre-clear must run BEFORE bossbar ADD");
        assertTrue(display > pre, "pre-clear must run BEFORE display-slot resend");
    }

    @Test
    void preClearIsMetadataOnlyAndClearsEveryObjectKind() throws Exception {
        String src = source();
        String body = methodBody(src, "private void clearClientMetadata(ServerPlayerEntity p, UUID playerId) {", "public void onAuthInfoResync(UUID playerId) {");

        // Clears every metadata object kind (best-effort).
        assertTrue(body.contains("new TeamS2CPacket(team, 1)"), "team remove (mode 1)");
        assertTrue(body.contains("new ScoreboardPlayerUpdateS2CPacket(") && body.contains("ServerScoreboard.class_4401.REMOVE"),
                "objective score remove");
        assertTrue(body.contains("new ScoreboardObjectiveUpdateS2CPacket(obj, 1)"), "objective remove (mode 1)");
        assertTrue(body.contains("new ScoreboardDisplayS2CPacket(i, null)"), "all display slots -> null");
        assertTrue(body.contains("new BossBarS2CPacket(BossBarS2CPacket.Action.REMOVE, bar)"), "viewer bossbar remove (manager)");
        assertTrue(body.contains("UniLoginChannelGuard.bossBarRemovePacket(bp)"), "captured bossbar remove fallback");
        assertTrue(body.contains("for (int i = 0; i < DISPLAY_SLOTS; i++)"), "all display slots covered");

        // Metadata-only: must NOT touch the player list / Tab header-footer / bypass window / server state.
        assertFalse(body.contains("PlayerListS2CPacket"), "pre-clear must not touch the player list");
        assertFalse(body.contains("headerFooterPacket"), "pre-clear must not touch Tab header/footer");
        assertFalse(body.contains("setListSyncBypass"), "pre-clear must not open/close the metadata-bypass window");
        assertFalse(body.contains("removePlayer"), "pre-clear must not remove player-list entries");
        assertFalse(body.contains("sendToAll"), "pre-clear must not broadcast server state");
        assertFalse(body.contains("audit("), "pre-clear must not mutate server state");
        assertFalse(body.contains("onRelockInfoHide"), "pre-clear must not call the hide flow");
    }

    @Test
    void preClearIsOnlyCalledFromAuthResyncAndRelockHideStillClears() throws Exception {
        String src = source();
        int first = src.indexOf("clearClientMetadata(p, playerId)");
        int resyncAt = src.indexOf("public void onAuthInfoResync(UUID playerId) {");
        assertTrue(first > resyncAt && first < src.indexOf("public void onRelockInfoHide(UUID playerId) {"),
                "the only call site of clearClientMetadata is the start of onAuthInfoResync");
        assertTrue(count(src, "clearClientMetadata(p, playerId)") == 1, "exactly one call site for the pre-clear");

        // The relock hide path (locked-phase clear) stays untouched and still removes everything.
        String hide = slice(src, "public void onRelockInfoHide(UUID playerId) {", "public void onInfoDisconnect(UUID playerId) {");
        assertTrue(hide.contains("new TeamS2CPacket(team, 1)"), "relock hide: team remove");
        assertTrue(hide.contains("new ScoreboardObjectiveUpdateS2CPacket(obj, 1)"), "relock hide: objective remove");
        assertTrue(hide.contains("new ScoreboardDisplayS2CPacket(i, null)"), "relock hide: display null");
        assertTrue(hide.contains("BossBarS2CPacket.Action.REMOVE"), "relock hide: bossbar remove");
    }

    @Test
    void preClearOnlyRunsWhenClientNotKnownCleared() throws Exception {
        String src = source();
        String resync = slice(src, "public void onAuthInfoResync(UUID playerId) {", "public void onRelockInfoHide(UUID playerId) {");
        int gate = resync.indexOf("if (!clientMetadataCleared.contains(playerId))");
        int call = resync.indexOf("clearClientMetadata(p, playerId);");
        assertTrue(gate >= 0 && call > gate, "pre-clear must be gated: only when the client is not known-cleared");
        assertTrue(resync.indexOf("clientMetadataCleared.remove(playerId);") > call,
                "after the snapshot resend the client holds metadata again (marker cleared)");
        String hide = slice(src, "public void onRelockInfoHide(UUID playerId) {", "public void onInfoDisconnect(UUID playerId) {");
        assertTrue(hide.contains("clientMetadataCleared.add(playerId)"), "locked hide marks the client known-cleared");
        String disc = slice(src, "public void onInfoDisconnect(UUID playerId) {", "int gameMode(UUID playerId) {");
        assertTrue(disc.contains("clientMetadataCleared.remove(playerId)"), "disconnect forgets the per-connection marker");
        assertTrue(src.contains("private final java.util.Set<UUID> clientMetadataCleared"), "per-connection cleared marker field exists");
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
}
