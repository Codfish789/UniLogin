package io.github.codfish789.unilogin.core.isolation;

/**
 * task-251 P2 regression policy (same class of defect as 1.20.6-NeoForge task-167 P0):
 * {@code ServerGamePacketListenerImplMixin.unilogin$lockedMove} is a HEAD inject on
 * {@code handleMovePlayer} and therefore runs on the Netty thread BEFORE vanilla's
 * {@code PacketUtils.ensureRunningOnSameThread(...)}. Calling {@code onLockedMovePacket()}
 * there would invoke {@code ServerGamePacketListenerImpl.teleport(...)} off the server thread:
 * two threads (Netty + the server thread's own relock teleport from /logout) can then race on
 * {@code ++awaitingTeleport} / {@code awaitingPositionFromClient}, sending two
 * {@code ClientboundPlayerPositionPacket}s with the same id. The real client accepts each, so
 * the second {@code ServerboundAcceptTeleportationPacket} matches {@code awaitingTeleport} while
 * {@code awaitingPositionFromClient} is already null -> vanilla {@code handleAcceptTeleportPacket}
 * disconnects with "Invalid move player packet received".
 *
 * <p>Rule: a locked player's move packet may be cancelled + snapped ONLY on the server thread.
 * On any other thread the guard must return without cancelling/mutating; vanilla
 * {@code ensureRunningOnSameThread} re-dispatches {@code handleMovePlayer} onto the server
 * thread, where the HEAD injection runs again and may cancel / teleport safely. Unlocked
 * players always pass through untouched.</p>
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
}