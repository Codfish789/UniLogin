package io.github.codfish789.unilogin.core.isolation;

/**
 * task-197 (sec-auditor task-194 ADDENDUM14 Forge MoveGuard B): pure decision policy for the
 * void movement lock. Mirrors 1.20.4-Forge MoveGuardPolicy and NeoForge 1.21.11 task-178:
 * only a position packet whose position actually differs from the void anchor beyond
 * {@link IsolationPolicy#VOID_MOVE_EPSILON} is cancelled and snapped back. Unchanged PosRot
 * (the client sends one every ~20 ticks even while standing still) and look-only packets
 * must pass through to vanilla so the rotation is applied and there is no teleport <-> PosRot
 * rubber-band loop. Threading (audit A) stays in ForgeLoginGuard: the correction is scheduled
 * with server.execute when the HEAD hook runs on a netty thread.
 */
public final class MoveGuardPolicy {
    private MoveGuardPolicy() {
    }

    /**
     * true only when the locked move packet must be cancelled and snapped back: it carries a
     * position that is actually beyond the anchor epsilon. Unchanged PosRot (hasPosition=true,
     * movedBeyondAnchor=false) and look-only (hasPosition=false) must return false and pass to
     * vanilla so the camera turn is applied.
     */
    public static boolean shouldCancelAndSnap(boolean hasPosition, boolean movedBeyondAnchor) {
        return hasPosition && movedBeyondAnchor;
    }
}