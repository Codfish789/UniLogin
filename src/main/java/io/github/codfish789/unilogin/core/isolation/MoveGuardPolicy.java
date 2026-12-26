package io.github.codfish789.unilogin.core.isolation;

/**
 * task-167 P0 regression policy: the {@code ServerGamePacketListenerImplMixin.unilogin$guardMovePlayer}
 * HEAD injection runs on the Netty thread <em>before</em> vanilla's
 * {@code PacketUtils.ensureRunningOnSameThread(...)}. Calling {@code onLockedMove()} there would call
 * {@code ServerGamePacketListenerImpl.teleport(...)} off the server thread: two threads (Netty +
 * the server thread's relock teleport) can then read/increment the same
 * {@code awaitingTeleport} value and send two {@code ClientboundPlayerPositionPacket}s with the
 * same id. A real client accepts each, so the second {@code ServerboundAcceptTeleportationPacket}
 * matches {@code awaitingTeleport} while {@code awaitingPositionFromClient} is already null ->
 * vanilla {@code handleAcceptTeleportPacket} disconnects with
 * "Invalid move player packet received".
 *
 * <p>Rule: a locked player's position-changing move packet must be handled (cancelled + snapped)
 * ONLY on the server thread. On any other thread the guard must simply return without cancelling;
 * vanilla's {@code ensureRunningOnSameThread} then reschedules the handler on the server thread,
 * where the guard is invoked again and can safely cancel / teleport. Unlocked players pass through
 * untouched on any thread.</p>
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
        /** Locked and on the server thread: cancel the packet and snap the player back. */
        HANDLE_NOW
    }

    public static Decision decide(boolean locked, boolean onServerThread) {
        if (!locked) {
            return Decision.PASS;
        }
        return onServerThread ? Decision.HANDLE_NOW : Decision.DEFER_TO_SERVER_THREAD;
    }
}
