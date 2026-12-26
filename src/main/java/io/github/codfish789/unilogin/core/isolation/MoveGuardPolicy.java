package io.github.codfish789.unilogin.core.isolation;

/**
 * task-195 (sec-auditor task-194 ADDENDUM14 Forge MoveGuard) policy, same root cause as
 * NeoForge 1.20.6 task-167 / 1.20.4-Neo task-182.
 *
 * <p><b>Threading (audit A):</b> the {@code ServerGamePacketListenerImplMixin.handleMovePlayer}
 * HEAD injection runs on the Netty thread <em>before</em> vanilla's
 * {@code PacketUtils.ensureRunningOnSameThread(...)}. Calling
 * {@code ForgeIsolationGuard.handleLockedMove(...)} -&gt; {@code snap(...)} -&gt;
 * {@code player.connection.teleport(...)} (plus setYRot/setXRot/setDeltaMovement/setOnGround)
 * there races the server thread's relock teleport on {@code ++awaitingTeleport}: a lost update
 * yields two {@code ClientboundPlayerPositionPacket}s with the same id, and the real client's
 * second {@code accept_teleportation} reaches vanilla
 * {@code handleAcceptTeleportPacket(awaitingTeleport == id && awaitingPositionFromClient == null)}
 * -&gt; "Invalid move player packet received" kick.
 * Rule: a locked player's move packet may be cancelled + snapped ONLY on the server thread. On
 * any other thread the guard returns without cancelling and without mutating state; vanilla's
 * {@code ensureRunningOnSameThread} (verified in 1.20.4 bytecode: {@code executeIfPossible(
 * () -&gt; { if (shouldHandleMessage(packet)) packet.handle(listener); })} then throws
 * {@code RunningOnDifferentThreadException}) re-dispatches {@code handleMovePlayer} onto the
 * server thread, where the HEAD injection runs again and may cancel/snap safely. Unlocked
 * players always PASS.</p>
 *
 * <p><b>Movement (audit B, already OK):</b> only cancel + snap when the packet carries a
 * position AND that position is actually beyond the anchor epsilon. Unchanged PosRot and
 * look-only packets must reach vanilla so the camera rotation is applied (no teleport &lt;-&gt;
 * PosRot feedback loop).</p>
 */
public final class MoveGuardPolicy {
    private MoveGuardPolicy() {
    }

    public enum Decision {
        /** Not locked: do nothing; vanilla handles the packet. */
        PASS,
        /** Locked but called off the server thread: return without cancelling or mutating state;
         *  vanilla {@code ensureRunningOnSameThread} re-dispatches the handler onto the server
         *  thread. */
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
