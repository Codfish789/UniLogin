package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * task-197 (sec-auditor task-194 ADDENDUM14 Forge MoveGuard B) for 1.16.5-Forge / 1.17.1-Forge:
 * the HEAD void-freeze guard ({@code ForgeLoginGuard.freezeVoidMovement}) used to schedule a
 * teleport for EVERY position packet, including unchanged PosRot packets the vanilla client
 * sends every ~20 ticks while standing still -> teleport <-> PosRot rubber-band loop. The guard
 * must gate on IsolationPolicy.movedBeyond(anchor, 1e-4) and let unchanged / look-only packets
 * reach vanilla (rotation preserved), while keeping the server.execute deferral (audit A).
 */
class MoveGuardPolicyTest {
    private static final Path GUARD = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeLoginGuard.java");
    private static final Path MIXIN = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin.java");

    @Test
    void movedBeyondUsesVoidEpsilonPerAxis() {
        double eps = IsolationPolicy.VOID_MOVE_EPSILON;
        assertEquals(1.0e-4, eps, 0.0, "void tick tolerance is 1e-4 in ForgeEvents.enforceLock");
        assertFalse(IsolationPolicy.movedBeyond(10.0, 64.0, -3.0, 10.0, 64.0, -3.0, eps), "exact anchor");
        assertFalse(IsolationPolicy.movedBeyond(10.0 + 0.9e-4, 64.0, -3.0, 10.0, 64.0, -3.0, eps),
                "sub-epsilon drift is not moved");
        assertFalse(IsolationPolicy.movedBeyond(10.0 + 1.0e-4, 64.0, -3.0, 10.0, 64.0, -3.0, eps),
                "equal to eps is not beyond (strict >)");
        assertTrue(IsolationPolicy.movedBeyond(10.0 + 1.1e-4, 64.0, -3.0, 10.0, 64.0, -3.0, eps), "x axis");
        assertTrue(IsolationPolicy.movedBeyond(10.0, 64.0 - 1.1e-4, -3.0, 10.0, 64.0, -3.0, eps), "y axis");
        assertTrue(IsolationPolicy.movedBeyond(10.0, 64.0, -3.0 + 1.1e-4, 10.0, 64.0, -3.0, eps), "z axis");
        assertTrue(IsolationPolicy.movedBeyond(11.0, 64.0, -3.0, 10.0, 64.0, -3.0, eps), "1 block drift");
    }

    @Test
    void onlyPositionPacketsThatMovedBeyondAnchorAreCancelledAndSnapped() {
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, false), "look-only (no position) passes to vanilla");
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, true), "look-only never snapped even with moved flag");
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(true, false),
                "unchanged PosRot passes to vanilla (keeps rotation, no teleport loop)");
        assertTrue(MoveGuardPolicy.shouldCancelAndSnap(true, true),
                "PosRot beyond anchor epsilon -> cancel + scheduled snap");
    }

    @Test
    void guardGatesTeleportOnMovedBeyondAndKeepsDeferredServerExecute() throws Exception {
        String src = new String(Files.readAllBytes(GUARD), StandardCharsets.UTF_8);
        int m = src.indexOf("public static boolean freezeVoidMovement");
        assertTrue(m >= 0, "freezeVoidMovement not found");
        int next = src.indexOf("\n    public static ", m + 20);
        int next2 = src.indexOf("\n    private static ", m + 20);
        int end = src.length();
        if (next > 0) end = Math.min(end, next);
        if (next2 > 0) end = Math.min(end, next2);
        String body = src.substring(m, end);
        int movedAt = body.indexOf("IsolationPolicy.movedBeyond(");
        int gateAt = body.indexOf("MoveGuardPolicy.shouldCancelAndSnap(true, moved)");
        int teleportAt = body.indexOf("player.connection.teleport(");
        assertTrue(movedAt > 0, "guard must call IsolationPolicy.movedBeyond");
        assertTrue(gateAt > movedAt, "guard must gate on MoveGuardPolicy.shouldCancelAndSnap(true, moved)");
        assertTrue(teleportAt > gateAt, "teleport() must only be scheduled after the moved gate");
        assertTrue(body.contains("server.execute("), "audit A: off-thread correction must stay deferred via server.execute");
        assertTrue(body.contains("if (!hasPosition)") || body.contains("if (!packet.hasPosition())"),
                "look-only packets must return false before any teleport");
        assertTrue(body.contains("return false;"), "unchanged position must return false (let vanilla apply rotation)");
    }

    @Test
    void mixinCancelsOnlyWhenGuardReportsHandledAndFailsClosed() throws Exception {
        String mixin = new String(Files.readAllBytes(MIXIN), StandardCharsets.UTF_8);
        assertTrue(mixin.contains("ForgeLoginGuard.freezeVoidMovement(player, packet)"),
                "mixin must call ForgeLoginGuard.freezeVoidMovement");
        int call = mixin.indexOf("ForgeLoginGuard.freezeVoidMovement(player, packet)");
        int cancel = mixin.indexOf("ci.cancel();", call);
        assertTrue(call > 0 && cancel > call, "cancel only inside the guard-true branch");
        assertTrue(mixin.indexOf("ci.cancel();", cancel + 5) > cancel, "fail-closed catch keeps ci.cancel()");
    }
}