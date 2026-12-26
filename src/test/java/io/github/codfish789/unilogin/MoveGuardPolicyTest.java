package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy.Decision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-182 regression (1.20.6 task-167 + 1.21.11 task-178 root causes):
 * (1) the move guard must NEVER call onLockedMove()/teleport() from the Netty thread (HEAD injects
 *     run before vanilla ensureRunningOnSameThread): off-thread calls defer to the server-thread
 *     re-dispatch; only the server thread may cancel + snap;
 * (2) a locked move packet may only be cancelled + snapped when its position actually moved beyond
 *     the anchor epsilon: an unchanged PosRot or look-only packet must pass to vanilla so the
 *     camera rotation is applied (a teleport<->PosRot loop would reset yaw/pitch and lock look).
 */
class MoveGuardPolicyTest {
    @Test
    void offThreadLockedMoveIsDeferredNeverHandledInPlace() {
        assertEquals(Decision.DEFER_TO_SERVER_THREAD, MoveGuardPolicy.decide(true, false));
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
    void unchangedPosRotIsNotCancelled() {
        // same anchor position (e.g. PosRot emitted while only looking): must reach vanilla
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(true, false));
    }

    @Test
    void lookOnlyPacketIsNotCancelled() {
        assertFalse(MoveGuardPolicy.shouldCancelAndSnap(false, false));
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
}
