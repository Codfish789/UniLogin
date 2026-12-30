package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-169 source-wiring audit: the resume flag is passed ONLY from onUnlock (auth success incl.
 * admin force-login/auto-login); disconnect/onPreDisconnectRestore/onRelock/rescue keep the old
 * 2-arg call; the moved check, policy guard and reset-before-move ordering are present; logout
 * listeners defer off-thread cleanup to the server thread; Forge channel version precedes optional.
 */
class VoidReturnWiringTest {
    private static Path find(String name) throws Exception {
        Path root = Path.of("src/main/java/io/github/codfish789/unilogin");
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
        }
    }

    private static String read(String name) throws Exception {
        Path p = find(name);
        assertNotNull(p, "missing main source " + name);
        return Files.readString(p);
    }

    private static String readEither(String a, String b) throws Exception {
        Path pa = find(a);
        if (pa != null) {
            return Files.readString(pa);
        }
        return read(b);
    }

    private static int count(String s, String sub) {
        int n = 0, i = 0;
        while ((i = s.indexOf(sub, i)) >= 0) {
            n++;
            i += sub.length();
        }
        return n;
    }

    @Test
    void resumeFlagOnlyDuringUnlockOrDurableRestore() throws Exception {
        String pm = read("ProtectionManager.java");
        int onUnlock = pm.indexOf("public static void onUnlock(");
        int onRelock = pm.indexOf("public static void onRelock(", onUnlock);
        assertTrue(onUnlock >= 0 && onRelock > onUnlock, "onUnlock/onRelock present");
        String unlock = pm.substring(onUnlock, onRelock);
        assertTrue(unlock.contains("restoreFromVoid(s, player, true)"),
                "onUnlock (auth success + admin force-login/auto-login) must pass resume=true");
        String outside = pm.substring(0, onUnlock) + pm.substring(onRelock);
        assertFalse(outside.contains("restoreFromVoid(s, player, true)"),
                "resume=true must not be passed from any non-onUnlock path");

        String server = read("UniLoginServer.java");
        int start = server.indexOf("private void beginRestoreBeforeAuth(");
        int end = server.indexOf("private void afterRestoreConsumed(", start);
        assertTrue(start >= 0 && end > start);
        String restore = server.substring(start, end);
        int leave = restore.indexOf("restoreFromVoid(s, player, true)");
        assertTrue(leave >= 0 && leave < restore.indexOf("savePlayerDataStrict(player);"));
        String nonRestore = server.substring(0, start) + server.substring(end);
        assertFalse(nonRestore.contains("restoreFromVoid(s, player, true)"), "disconnect/pre-disconnect must not resume");
        assertFalse(server.contains("restoreFromVoid(existing, player, true)"), "disconnect/rescue must not resume");
        assertTrue(server.contains("ProtectionManager.restoreFromVoid(s, player);"), "old 2-arg call sites kept");
    }

    @Test
    void movedCheckResetBeforeMoveAndNoUnconditionalCandidateLeft() throws Exception {
        String pm = read("ProtectionManager.java");
        assertTrue(pm.contains("boolean moved = player.level() == back;"),
                "moved must be measured after teleport+fallback");
        int guard = pm.indexOf("VoidReturnPolicy.shouldResumeChunkTracking(resumeChunkTracking, moved,");
        assertTrue(guard > 0, "policy guard present");
        int reset = pm.indexOf("resetSuppressedChunkBatchFlow(player)", guard);
        int move = pm.indexOf("back.getChunkSource().move(player)", guard);
        assertTrue(reset > guard && move > reset, "reset must run before chunkSource.move");
        assertEquals(1, count(pm, "back.getChunkSource().move(player)"),
                "only the guarded auth-success move remains (old unconditional candidate removed)");
    }

    @Test
    void logoutListenerDefersToServerThread() throws Exception {
        String mod = readEither("UniLoginForge.java", "UniLoginNeoForge.java");
        int i = mod.indexOf("PlayerLoggedOutEvent");
        assertTrue(i >= 0, "logout listener present");
        String tail = mod.substring(i, Math.min(mod.length(), i + 1800));
        assertTrue(tail.contains("isSameThread"), "logout listener must check server thread");
        assertTrue(tail.contains("execute"), "logout listener must defer to server.execute");
    }

    @Test
    void forgeChannelVersionMustPrecedeOptional() throws Exception {
        Path p = find("ForgeNetwork.java");
        if (p == null) {
            return; // NeoForge uses PayloadRegistrar and is unaffected
        }
        String s = Files.readString(p);
        int opt = s.indexOf(".optional()");
        int ver = s.indexOf(".networkProtocolVersion(1)");
        assertTrue(opt > 0 && ver > 0, "channel builder calls present");
        assertTrue(ver < opt,
                "Forge optional() must come AFTER networkProtocolVersion(1), otherwise optional caches acceptedVersions at v0");
    }
}
