package io.github.codfish789.unilogin.core.isolation;

/**
 * task-182 P0 regression policy (same root cause as 1.20.6 task-167 / 1.21.1 task-178).
 *
 * <p><b>Threading:</b> the {@code ServerGamePacketListenerImplMixin} HEAD injections run on the
 * Netty thread <em>before</em> vanilla's {@code PacketUtils.ensureRunningOnSameThread(...)}.
 * Calling {@code onLockedMove()} / {@code connection.teleport(...)} there races the server thread's
 * relock teleport on {@code ++awaitingTeleport} (lost update -> two
 * {@code ClientboundPlayerPositionPacket} with the same id -> the real client's second
 * {@code accept_teleportation} hits vanilla {@code handleAcceptTeleportPacket} with
 * {@code awaitingPositionFromClient == null} -> "Invalid move player packet received").
 * Rule: a locked player's move packet may be handled (cancelled + snapped) ONLY on the server
 * thread. On any other thread the guard returns without cancelling; vanilla's
 * {@code ensureRunningOnSameThread} re-dispatches the handler onto the server thread, where the
 * guard runs again and can safely cancel / teleport. Unlocked players always PASS.</p>
 *
 * <p><b>Movement:</b> only cancel + snap when the packet carries a position AND that position is
 * actually beyond the anchor epsilon. An unchanged PosRot / look-only packet must reach vanilla so
 * the rotation is applied (a teleport&lt;-&gt;PosRot feedback loop resets yaw/pitch and locks
 * real-mouse look; real-client defect task-178 on 1.21.11-NeoForge).</p>
 */
public final class MoveGuardPolicy {
    private MoveGuardPolicy() {
    }

    public enum Decision {
        /** Not locked: do nothing; vanilla handles the packet. */
        PASS,
        /** Locked but called off the server thread: return without cancelling and let vanilla
         *  {@code ensureRunningOnSameThread} re-dispatch the handler onto the server thread. */
        DEFER_TO_SERVER_THREAD,
        /** Locked and on the server thread: may cancel the packet and snap the player back. */
        HANDLE_NOW
    }

    public static Decision decide(boolean locked, boolean onServerThread) {
        if (!locked) {
            return Decision.PASS;
        }
        return onServerThread ? Decision.HANDLE_NOW : Decision.DEFER_TO_SERVER_THREAD;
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
     * follow-up H (port of 1.17.1 follow-up G): a cross-dimension relock (/logout -> unilogin:void)
     * can make the client briefly send a respawn/stale PosRot at the target dimension spawn
     * (observed (8.5, 65.0, 8.5) with default yaw -180, hasRot=true) before the anchor teleport is
     * processed. That packet is far from the anchor and NOT a mouse-look; adopting its yaw/pitch
     * flips the locked look 0 -> -180. Only trust the packet's rotation for a plausible
     * near-anchor movement; a far/stale teleport artifact is snapped with the server's current
     * (anchor) look, ignoring its yaw/pitch. NaN/Inf never adopt.
     */
    public static final double STALE_TELEPORT_DISTANCE = 64.0;

    public static boolean shouldAdoptPacketLook(double movedDistanceFromAnchor) {
        return movedDistanceFromAnchor <= STALE_TELEPORT_DISTANCE;
    }
}
