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

    /**
     * follow-up G: a cross-dimension relock (/logout -> unilogin:void) can make the client briefly
     * send a respawn/stale PosRot at the target dimension spawn (observed (8.5, 65.0, 8.5) with the
     * default yaw -180, hasRot=true) before the follow-up anchor teleport is processed. That packet
     * is far from the anchor (hundreds of thousands of blocks) and is NOT a mouse-look. If the snap
     * adopts its yaw, the locked look flips 0 -> -180 (real client: relock r1/r2 lookStableDiff=180,
     * intermittent because it races the harness baseline). Only trust the packet's rotation for a
     * plausible near-anchor movement; a far/stale teleport artifact must be snapped with the server's
     * current (anchor) look and its yaw/pitch ignored. NaN/Infinity distances never adopt.
     */
    public static final double STALE_TELEPORT_DISTANCE = 64.0;

    public static boolean shouldAdoptPacketLook(double movedDistanceFromAnchor) {
        return movedDistanceFromAnchor <= STALE_TELEPORT_DISTANCE;
    }
}
