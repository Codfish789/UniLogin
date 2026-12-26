package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy.Decision;

import org.junit.jupiter.api.Test;

/**
 * task-199 regression for 1.20.1-Forge (same root cause as 1.20.1-NeoForge task-182 / 1.20.6
 * task-167 / 1.21.1 task-178):
 *
 * <ol>
 *   <li><b>Threading (P0/P2):</b> the Mixin {@code @Inject(HEAD)} handlers run on the Netty thread
 *       before vanilla {@code PacketUtils.ensureRunningOnSameThread}. The movement guard's snap
 *       ({@code connection.teleport} + rotation/velocity/onGround writes) and the inventory/block
 *       ghost resyncs must NEVER run there: they race the server thread's relock teleport on
 *       {@code ++awaitingTeleport} (duplicate position id -&gt; real client "Invalid move player
 *       packet received" kick) or send/read world state off-thread. Off-thread locked calls defer
 *       to the vanilla re-dispatch; only the server thread may cancel + snap/resync.</li>
 *   <li><b>Movement epsilon (B, kept):</b> Forge 1.20.1's hard freeze cancels positioned locked
 *       move packets while look-only packets pass to vanilla; it only teleports back when the
 *       position actually moved beyond the anchor epsilon, so an unchanged PosRot never starts a
 *       teleport&lt;-&gt;PosRot loop.</li>
 * </ol>
 */
class MoveGuardPolicyTest {
    @Test
    void offThreadLockedMoveAndResyncAreDeferredNeverHandledInPlace() {
        assertEquals(Decision.DEFER_TO_SERVER_THREAD, MoveGuardPolicy.decide(true, false),
                "Netty-thread locked move/resync must defer (no cancel, no teleport, no resync)");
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
    void threadDecisionMatrixIsTotal() {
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
    void lookOnlyPacketIsNotCancelledAndNeverSnapped() {
        assertFalse(MoveGuardPolicy.shouldCancelPosition(false), "look-only passes to vanilla");
        assertFalse(MoveGuardPolicy.shouldSnap(false, false));
        assertFalse(MoveGuardPolicy.shouldSnap(false, true), "no position -> no snap even if flag says moved");
    }

    @Test
    void positionedLockedPacketIsCancelledButOnlyMovedBeyondIsSnapped() {
        assertTrue(MoveGuardPolicy.shouldCancelPosition(true), "Forge hard freeze cancels positioned locked packets");
        assertFalse(MoveGuardPolicy.shouldSnap(true, false),
                "unchanged PosRot (e.g. look while anchored) must not teleport");
        assertTrue(MoveGuardPolicy.shouldSnap(true, true), "moved beyond epsilon -> snap back");
    }

    @Test
    void movedBeyondExactAtTheAnchorEpsilon() {
        for (double eps : new double[]{IsolationPolicy.VOID_MOVE_EPSILON, 0.001}) {
            assertFalse(IsolationPolicy.movedBeyond(100.0, 100.0, 100.0, 100.0, 100.0, 100.0, eps),
                    "exactly at anchor is not moved for eps=" + eps);
            assertFalse(IsolationPolicy.movedBeyond(100.0 + eps * 0.5, 100.0, 100.0, 100.0, 100.0, 100.0, eps));
            assertFalse(IsolationPolicy.movedBeyond(100.0, 100.0 - eps * 0.5, 100.0, 100.0, 100.0, 100.0, eps));
            assertTrue(IsolationPolicy.movedBeyond(100.0 + eps + 1.0E-6, 100.0, 100.0, 100.0, 100.0, 100.0, eps));
            assertTrue(IsolationPolicy.movedBeyond(100.0, 100.0, 100.0 - eps - 1.0E-6, 100.0, 100.0, 100.0, eps));
        }
    }
}
