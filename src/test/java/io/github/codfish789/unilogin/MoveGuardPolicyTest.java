package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy.Decision;

/**
 * task-251 P2: 1.21.11-NeoForge intermittent "Invalid move player packet received" after
 * /logout right after GUI_MOVE (task-246 main first run 43/1, rerun 52/0). Root cause class is
 * the 1.20.6-NeoForge task-167 P0: the handleMovePlayer HEAD inject runs on the Netty thread and
 * previously called onLockedMovePacket() -> ServerGamePacketListenerImpl.teleport() (+= awaitingTeleport)
 * in parallel with the server-thread relock teleport -> lost update / duplicate position ids ->
 * second accept_teleportation -> vanilla disconnect. Fix: MoveGuardPolicy thread gate in the
 * mixin (PASS unlocked / DEFER off-thread / HANDLE_NOW locked+server-thread); only HANDLE_NOW
 * calls onLockedMovePacket. task-178 only-moved snap (movedBeyond) is preserved.
 */
class MoveGuardPolicyTest {
    private static final Path MIXIN = Path.of(
            "src/main/java/io/github/codfish789/unilogin/mixin/server/ServerGamePacketListenerImplMixin.java");
    private static final Path AUTH = Path.of(
            "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");

    private static String read(Path p) throws Exception {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @Test
    void offThreadLockedMoveIsDeferredNeverHandledInPlace() {
        assertEquals(Decision.DEFER_TO_SERVER_THREAD, MoveGuardPolicy.decide(true, false),
                "Netty-thread locked move must not cancel/snap; vanilla re-dispatches to server thread");
    }

    @Test
    void serverThreadLockedMoveIsHandledNow() {
        assertEquals(Decision.HANDLE_NOW, MoveGuardPolicy.decide(true, true));
    }

    @Test
    void unlockedPlayersAlwaysPassThrough() {
        assertEquals(Decision.PASS, MoveGuardPolicy.decide(false, true));
        assertEquals(Decision.PASS, MoveGuardPolicy.decide(false, false));
    }

    @Test
    void decisionMatrixIsTotal() {
        for (boolean locked : new boolean[]{false, true}) {
            for (boolean serverThread : new boolean[]{false, true}) {
                Decision d = MoveGuardPolicy.decide(locked, serverThread);
                if (!locked) {
                    assertEquals(Decision.PASS, d);
                } else if (serverThread) {
                    assertEquals(Decision.HANDLE_NOW, d);
                } else {
                    assertEquals(Decision.DEFER_TO_SERVER_THREAD, d);
                }
            }
        }
    }

    @Test
    void mixinDefersOffThreadBeforeAnyMoveHandlingAndCancelsOnlyAfterServerThreadGate() throws Exception {
        String src = read(MIXIN);
        int i = src.indexOf("private void unilogin$lockedMove(");
        assertTrue(i >= 0, "unilogin$lockedMove hook missing");
        int end = src.indexOf("@Inject", i + 20);
        String body = end > i ? src.substring(i, end) : src.substring(i);
        int gate = body.indexOf("MoveGuardPolicy.decide(locked, auth.isServerThread())");
        assertTrue(gate >= 0, "mixin must gate on MoveGuardPolicy.decide(locked, auth.isServerThread())");
        int earlyReturn = body.indexOf("decision != MoveGuardPolicy.Decision.HANDLE_NOW", gate);
        assertTrue(earlyReturn > gate, "PASS/DEFER must return before any handling");
        int call = body.indexOf("auth.onLockedMovePacket(p, packet)", earlyReturn);
        assertTrue(call > earlyReturn, "onLockedMovePacket must only run after HANDLE_NOW gate");
        int cancel = body.indexOf("ci.cancel();", call);
        assertTrue(cancel > call, "cancel only when onLockedMovePacket handled the packet");
        assertFalse(body.contains("connection.teleport(") || body.contains("player.connection"), "the mixin must never teleport directly (server thread only)");
        assertFalse(body.contains("server.execute"), "off-thread is deferred to vanilla ensureRunningOnSameThread, not a manual task");
    }

    @Test
    void onlyMovedPositionsAreSnappedAfterThreadGateIsIntroduced() throws Exception {
        String src = read(AUTH);
        int i = src.indexOf("public boolean onLockedMovePacket(ServerPlayer player, ServerboundMovePlayerPacket packet)");
        assertTrue(i >= 0, "onLockedMovePacket missing");
        int end = src.indexOf("/** task-82", i);
        String body = end > i ? src.substring(i, end) : src.substring(i);
        int moved = body.indexOf("IsolationPolicy.movedBeyond(");
        int notMoved = body.indexOf("if (hasPosition && moved) {");
        int teleport = body.indexOf("player.connection.teleport(");
        assertTrue(moved > 0 && notMoved > moved, "task-178 movedBeyond gate must stay present (moved-only snap: if (hasPosition && moved))");
        assertTrue(teleport > notMoved, "teleport must be after the !moved early return (only moved snap)");
        assertFalse(body.contains("new Thread") || body.contains("Thread.currentThread"), "no ad-hoc threads in move handling");
    }
}