package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy.Decision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * task-167 P0 regression: the movement guard must NEVER call onLockedMove()/teleport() from the
 * Netty thread (HEAD injects run before vanilla ensureRunningOnSameThread). Off-thread calls must
 * defer to the server-thread re-dispatch; only the server thread may cancel + snap.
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
}
