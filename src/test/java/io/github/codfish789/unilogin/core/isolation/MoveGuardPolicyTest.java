package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** task-196: MoveGuard thread matrix (Netty never cancels/snaps/mutates; server thread runs inline). */
class MoveGuardPolicyTest {
    @Test
    void nettyThreadNeverHandlesCancelsSnapsOrRunsResyncInline() {
        assertFalse(MoveGuardPolicy.mayHandleOnCurrentThread(false), "Netty thread must return without guard work");
        assertFalse(MoveGuardPolicy.shouldCancel(false, true), "Netty thread must never cancel even if guard says handled");
        assertFalse(MoveGuardPolicy.shouldSnap(false, true), "Netty thread must never teleport/snap even if moved");
        assertTrue(MoveGuardPolicy.shouldDeferResync(false), "off-thread resync must be handed to server.execute");
    }

    @Test
    void serverThreadRunsGuardSnapAndResyncInline() {
        assertTrue(MoveGuardPolicy.mayHandleOnCurrentThread(true), "server thread runs the guard");
        assertTrue(MoveGuardPolicy.shouldCancel(true, true), "server thread cancels handled locked movement");
        assertFalse(MoveGuardPolicy.shouldCancel(true, false), "server thread lets through when guard did not handle (unlocked/look)");
        assertTrue(MoveGuardPolicy.shouldSnap(true, true), "server thread snaps only when moved beyond epsilon");
        assertFalse(MoveGuardPolicy.shouldSnap(true, false), "unchanged PosRot/look-only must not teleport (no B regression)");
        assertFalse(MoveGuardPolicy.shouldDeferResync(true), "server-thread resync runs inline");
    }
}
