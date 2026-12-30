package io.github.codfish789.unilogin.fabric;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/** Metadata privacy on the first join, re-lock and repeated authentication. */
class MetadataRestoreOrderTest {
    private static String source() throws Exception {
        return source("fabric/FabricBridge");
    }

    private static String source(String name) throws Exception {
        String rel = "src/main/java/io/github/codfish789/unilogin/" + name + ".java";
        Path p = Paths.get(rel);
        if (!Files.isRegularFile(p)) {
            p = Paths.get("1.13.2-Fabric", rel);
        }
        assertTrue(Files.isRegularFile(p), name + " source must be locatable from the test working dir");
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
    void initialMetadataIsFilteredBeforeTheClientReceivesTheJoinSnapshot() throws Exception {
        String network = source("mixin/ServerPlayNetworkHandlerMixin");
        assertTrue(network.contains("method = \"method_21319\", at = @At(\"HEAD\"), cancellable = true"));
        assertTrue(network.contains("UniLoginChannelGuard.shouldDropBeforeJoin(player, packet)"));
        String join = source("mixin/PlayerManagerMixin");
        int install = join.indexOf("UniLoginChannelGuard.install(player)");
        int hide = join.indexOf("rm.bridge().onInitialInfoHide(uuid)");
        assertTrue(install >= 0 && hide > install && join.indexOf("rm.onPlayerJoin(") > hide);
        assertFalse(join.contains("rm.bridge().onRelockInfoHide(uuid)"));
        String initial = slice(source(), "public void onInitialInfoHide(", "private void clearClientMetadata(");
        assertTrue(initial.contains("clientMetadataCleared.add(playerId)"));
        assertTrue(initial.contains("PlayerListS2CPacket.Action.ADD_PLAYER, self"));
        assertFalse(initial.contains("REMOVE_PLAYER"));
    }

    @Test
    void scoreboardSyncUsesDistinctDisplayedObjectives() throws Exception {
        String src = source();
        assertFalse(src.contains("sb.getObjectives()"));
        assertTrue(count(src, "for (ScoreboardObjective obj : displayedObjectives(sb))") == 3);
        String displayed = slice(src, " displayedObjectives(ServerScoreboard sb)", "private void clearClientMetadata(");
        assertTrue(displayed.contains("LinkedHashSet<>"));
        assertTrue(displayed.contains("sb.getObjectiveForSlot(slot)"));
        assertTrue(displayed.contains("if (objective != null)"));
        assertTrue(displayed.contains("displayed.add(objective)"));
    }

    @Test
    void bossBarClearAndRestoreShareViewerScopeAndDiscardRevokedEntries() throws Exception {
        String src = source();
        String sync = slice(src, "private void syncBossBars(", "private void clearClientMetadata(");
        String scope = "bar.method_21247() && bar.method_12770().contains(p)";
        assertTrue(sync.contains(scope));
        assertTrue(sync.indexOf("managed.add(") >= 0 && sync.indexOf("managed.add(") < sync.indexOf(scope));
        assertTrue(sync.indexOf(scope) < sync.indexOf("sendMeta(p, packet)"));
        assertTrue(sync.contains("id == null || managed.contains(id)"));
        assertTrue(sync.contains("UniLoginChannelGuard.bossBarRemovePacket(bp)"));
        assertTrue(count(src, "syncBossBars(p, playerId, BossBarS2CPacket.Action.REMOVE)") == 2);
        assertTrue(count(src, "syncBossBars(p, playerId, BossBarS2CPacket.Action.ADD)") == 1);
        String guard = source("fabric/UniLoginChannelGuard");
        String capture = slice(guard, "private static void captureBossBar(", "public static List<BossBarS2CPacket> barsOf(");
        assertTrue(capture.contains("Action.REMOVE") && capture.contains("m.remove(barUuid)"));
        assertTrue(capture.contains("else if (action == BossBarS2CPacket.Action.ADD)"));
        String outbound = slice(guard, "boolean metaBypass = consumeMetaBypass(", "captureBossBar(uuid,");
        assertTrue(outbound.contains("isCurrent(uuid, ctx.channel())") && outbound.contains("!metaBypass"));
        assertFalse(outbound.contains("shouldFilterLockedInfo"));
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
        assertTrue(body.contains("syncBossBars(p, playerId, BossBarS2CPacket.Action.REMOVE)"), "clear viewer bossbars");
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
