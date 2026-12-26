package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * task-198 / sec-auditor task-194 MoveGuard A (Forge): the handleMovePlayer HEAD mixin runs on
 * the Netty thread BEFORE vanilla PacketUtils.ensureRunningOnSameThread(). It must only defer
 * (return without cancelling / teleporting / touching rotation or movement state) off-thread so
 * vanilla re-dispatches the packet onto the server thread, where the locked move guard may
 * cancel and snap. Only a position-carrying packet beyond the anchor epsilon is cancel+snap;
 * look-only / unchanged packets pass through to vanilla so the camera turn is applied.
 */
final class MoveGuardPolicyTest {
    @Test
    void nettyThreadDefersAndNeverCancelsOrTeleports() {
        assertEquals(MoveGuardPolicy.Decision.DEFER_TO_SERVER_THREAD,
                MoveGuardPolicy.decide(true, false), "locked + netty thread must defer");
        assertEquals(MoveGuardPolicy.Decision.HANDLE_NOW,
                MoveGuardPolicy.decide(true, true), "locked + server thread may cancel/snap");
        assertEquals(MoveGuardPolicy.Decision.PASS,
                MoveGuardPolicy.decide(false, false), "unlocked + netty thread passes to vanilla");
        assertEquals(MoveGuardPolicy.Decision.PASS,
                MoveGuardPolicy.decide(false, true), "unlocked + server thread passes to vanilla");
        for (int locked = 0; locked <= 1; locked++) {
            for (int onServer = 0; onServer <= 1; onServer++) {
                MoveGuardPolicy.Decision d = MoveGuardPolicy.decide(locked == 1, onServer == 1);
                if (locked == 1 && onServer == 0) {
                    assertEquals(MoveGuardPolicy.Decision.DEFER_TO_SERVER_THREAD, d);
                    assertNotEquals(MoveGuardPolicy.Decision.HANDLE_NOW, d,
                            "off-thread must never reach the cancel/snap path");
                }
            }
        }
    }

    @Test
    void onlyMovedPositionPacketsAreCancelAndSnapped() {
        assertTrue(MoveGuardPolicy.shouldCancelAndSnap(true, true), "moved position -> cancel + snap");
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(true, false),
                "unchanged position (within eps) passes to vanilla");
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, true),
                "look-only packet has no position -> passes to vanilla");
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, false));
        // server thread + locked + moved position is the only cancel/snap path
        assertEquals(MoveGuardPolicy.Decision.HANDLE_NOW, MoveGuardPolicy.decide(true, true));
        assertTrue(MoveGuardPolicy.shouldCancelAndSnap(true,
                IsolationPolicy.movedBeyond(12.0, 20.0, 30.0, 10.0, 20.0, 30.0,
                        IsolationPolicy.VOID_MOVE_EPSILON)));
        // off-thread decision returns before cancel/snap even for a moved position
        assertEquals(MoveGuardPolicy.Decision.DEFER_TO_SERVER_THREAD, MoveGuardPolicy.decide(true, false));
        // unlocked on server thread: PASS, even for a moved coordinate
        assertEquals(MoveGuardPolicy.Decision.PASS, MoveGuardPolicy.decide(false, true));
    }

    @Test
    void movedBeyondUsesVoidEpsilonPerAxis() {
        double eps = IsolationPolicy.VOID_MOVE_EPSILON;
        assertTrue(eps > 0.0 && eps < 1.0, "void epsilon sane: " + eps);
        assertFalse(IsolationPolicy.movedBeyond(10.0, 20.0, 30.0, 10.0, 20.0, 30.0, eps), "same pos");
        assertFalse(IsolationPolicy.movedBeyond(10.0 + eps * 0.5, 20.0, 30.0, 10.0, 20.0, 30.0, eps),
                "sub-epsilon x stays frozen without snap");
        assertTrue(IsolationPolicy.movedBeyond(10.0 + eps * 2.0, 20.0, 30.0, 10.0, 20.0, 30.0, eps), "x beyond");
        assertTrue(IsolationPolicy.movedBeyond(10.0, 20.0 + eps * 2.0, 30.0, 10.0, 20.0, 30.0, eps), "y beyond");
        assertTrue(IsolationPolicy.movedBeyond(10.0, 20.0, 30.0 + eps * 2.0, 10.0, 20.0, 30.0, eps), "z beyond");
        assertFalse(IsolationPolicy.movedBeyond(10.0, 20.0 + eps * 0.5, 30.0, 10.0, 20.0, 30.0, eps));
        // lockdown epsilon 0.001 (larger than void 1e-4): 0.0004 ok, 0.002 moved
        assertFalse(IsolationPolicy.movedBeyond(10.0004, 20.0, 30.0, 10.0, 20.0, 30.0, 0.001));
        assertTrue(IsolationPolicy.movedBeyond(10.002, 20.0, 30.0, 10.0, 20.0, 30.0, 0.001));
    }
}
