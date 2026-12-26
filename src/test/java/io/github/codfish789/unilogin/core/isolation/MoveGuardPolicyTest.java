package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * task-195 regression (sec-auditor task-194 ADDENDUM14 Forge MoveGuard; same root cause as
 * NeoForge 1.20.6 task-167 / 1.20.4-Neo task-182):
 *
 * <p>(1) the move guard must NEVER call {@code ForgeIsolationGuard.handleLockedMove()} /
 * {@code connection.teleport()} from the Netty thread: HEAD injects run before vanilla
 * {@code PacketUtils.ensureRunningOnSameThread}. Off the server thread the guard defers
 * (returns without cancelling and without mutating state); vanilla re-dispatches the handler on
 * the server thread, where cancel + snap is safe. Only the server thread may cancel + snap.</p>
 *
 * <p>(2) a locked move packet may only be cancelled + snapped when its position actually moved
 * beyond the anchor epsilon; unchanged PosRot and look-only packets pass to vanilla so the
 * camera rotation is applied.</p>
 *
 * <p>(3) all HEAD resync paths in this branch go through {@code ForgeIsolationGuard.schedule()}
 * which calls {@code player.getServer().execute(task)} (server thread), unlike 1.20.1/1.18.2
 * (P2 finding); the source-order assertions pin both the mixin gate and the guard's defence in
 * depth against a refactor that reintroduces the race.</p>
 */
class MoveGuardPolicyTest {
    private static final String MIXIN_SRC =
            "src/main/java/io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin.java";
    private static final String GUARD_SRC =
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeIsolationGuard.java";

    @Test
    void offThreadLockedMoveIsDeferredNeverHandledInPlace() {
        assertEquals(MoveGuardPolicy.Decision.DEFER_TO_SERVER_THREAD, MoveGuardPolicy.decide(true, false));
    }

    @Test
    void serverThreadLockedMoveIsHandledNow() {
        assertEquals(MoveGuardPolicy.Decision.HANDLE_NOW, MoveGuardPolicy.decide(true, true));
    }

    @Test
    void unlockedPlayersAlwaysPassThrough() {
        assertEquals(MoveGuardPolicy.Decision.PASS, MoveGuardPolicy.decide(false, true));
        assertEquals(MoveGuardPolicy.Decision.PASS, MoveGuardPolicy.decide(false, false));
    }

    @Test
    void decisionMatrixIsTotal() {
        for (boolean locked : new boolean[]{false, true}) {
            for (boolean serverThread : new boolean[]{false, true}) {
                MoveGuardPolicy.Decision d = MoveGuardPolicy.decide(locked, serverThread);
                if (!locked) {
                    assertEquals(MoveGuardPolicy.Decision.PASS, d);
                } else if (serverThread) {
                    assertEquals(MoveGuardPolicy.Decision.HANDLE_NOW, d);
                } else {
                    assertEquals(MoveGuardPolicy.Decision.DEFER_TO_SERVER_THREAD, d);
                }
            }
        }
    }

    @Test
    void unchangedPosRotIsNotCancelled() {
        // same anchor position (e.g. PosRot emitted while only looking): must reach vanilla
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(true, false));
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(true, false));
    }

    @Test
    void lookOnlyPacketIsNotCancelled() {
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, false));
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, true));
    }

    @Test
    void movedPositionIsCancelledAndSnapped() {
        assertTrue(MoveGuardPolicy.shouldCancelAndSnap(true, true));
    }

    @Test
    void movedBeyondExactAtTheAnchorEpsilon() {
        double eps = IsolationPolicy.VOID_MOVE_EPSILON;
        assertFalse(IsolationPolicy.movedBeyond(100.0, 100.0, 100.0, 100.0, 100.0, 100.0, eps));
        assertFalse(IsolationPolicy.movedBeyond(100.0 + eps * 0.5, 100.0, 100.0, 100.0, 100.0, 100.0, eps));
        assertFalse(IsolationPolicy.movedBeyond(100.0, 100.0 - eps * 0.5, 100.0, 100.0, 100.0, 100.0, eps));
        assertTrue(IsolationPolicy.movedBeyond(100.0 + 0.5, 100.0, 100.0, 100.0, 100.0, 100.0, eps));
        assertTrue(IsolationPolicy.movedBeyond(100.0, 100.0, 100.0 + 0.5, 100.0, 100.0, 100.0, eps));
    }

    @Test
    void mixinDefersOffServerThreadBeforeAnyCancelOrGuardCall() throws Exception {
        String mixin = Files.readString(Path.of(MIXIN_SRC), StandardCharsets.UTF_8);
        int method = mixin.indexOf("private void unilogin$handleLockedMove(");
        assertTrue(method >= 0, "move guard mixin method not found");
        int decideAt = mixin.indexOf("MoveGuardPolicy.decide(true, onServerThread)", method);
        int handleAt = mixin.indexOf("ForgeIsolationGuard.handleLockedMove(player, packet)", method);
        int cancelAt = mixin.indexOf("ci.cancel();", method);
        assertTrue(decideAt > method, "mixin must call MoveGuardPolicy.decide before handling");
        assertTrue(handleAt > decideAt, "mixin must decide/defer BEFORE calling handleLockedMove");
        assertTrue(cancelAt > handleAt, "mixin must only ci.cancel() after the guard returned true");
        String gate = mixin.substring(decideAt, handleAt);
        assertTrue(gate.contains("!= MoveGuardPolicy.Decision.HANDLE_NOW"),
                "off-thread DEFER_TO_SERVER_THREAD must return without cancel/teleport/state mutation");
        int gateReturn = gate.indexOf("return;");
        assertTrue(gateReturn >= 0, "defer branch must return (no cancel, no teleport, no state mutation)");
        // The thread check must be based on the server thread, using the login's server.
        assertTrue(mixin.substring(method, decideAt).contains("player.getServer().isSameThread()"),
                "mixin must derive onServerThread from player.getServer().isSameThread()");
    }

    @Test
    void guardRefusesToMutateOrTeleportOffServerThread() throws Exception {
        String guard = Files.readString(Path.of(GUARD_SRC), StandardCharsets.UTF_8);
        int method = guard.indexOf("public static boolean handleLockedMove(");
        int sameThread = guard.indexOf("!player.getServer().isSameThread()", method);
        int firstYawRead = guard.indexOf("float yaw = packet.getYRot(player.getYRot());", method);
        int firstSnapCall = guard.indexOf("snap(player, a, safeYaw, safePitch);", method);
        assertTrue(sameThread > method, "handleLockedMove must have a same-thread defence in depth");
        assertTrue(firstYawRead > sameThread,
                "off-thread must return before reading packet rotation / mutating player state");
        assertTrue(firstSnapCall > sameThread,
                "snap()/connection.teleport() may only be reachable after the same-thread check");
        String prefix = guard.substring(method, firstYawRead);
        assertTrue(prefix.contains("return false;"), "off-thread call must return false (no cancel/no snap)");
    }

    @Test
    void blockedInteractionResyncIsScheduledOntoTheServerThread() throws Exception {
        String guard = Files.readString(Path.of(GUARD_SRC), StandardCharsets.UTF_8);
        int onDenied = guard.indexOf("public static void onDeniedPacket(");
        int scheduleDef = guard.indexOf("private static void schedule(", onDenied);
        assertTrue(onDenied >= 0 && scheduleDef > onDenied);
        String body = guard.substring(onDenied, scheduleDef);
        // All three interaction resync branches must go through schedule(...) (no direct
        // ForgeEvents.resync* / connection.send calls on the Netty thread).
        assertEquals(3, count(body, "schedule(player,"), "all onDeniedPacket branches must use schedule()");
        assertTrue(body.contains("schedule(player, () -> ForgeEvents.resyncBlock(player, action.getPos()))"),
                "player-action branch must schedule the block resync");
        assertTrue(body.contains("schedule(player, () -> ForgeEvents.resyncInventory(player))"),
                "use/interact branch must schedule the inventory resync");
        String scheduleBody = guard.substring(scheduleDef, Math.min(guard.length(), scheduleDef + 400));
        assertTrue(scheduleBody.contains("player.getServer().execute(task)"),
                "schedule() must dispatch the resync with server.execute(...)");
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int at = 0;
        while ((at = haystack.indexOf(needle, at)) >= 0) {
            n++;
            at += needle.length();
        }
        return n;
    }
}
