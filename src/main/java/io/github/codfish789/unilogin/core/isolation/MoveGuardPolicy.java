package io.github.codfish789.unilogin.core.isolation;

/**
 * task-198 / sec-auditor task-194 P0 regression policy (Forge; same root cause as Neo 1.20.6 task-167 / 1.21.1 task-178 / 20.1 task-182).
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
}
