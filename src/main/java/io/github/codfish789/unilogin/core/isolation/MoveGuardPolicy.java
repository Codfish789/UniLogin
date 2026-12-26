package io.github.codfish789.unilogin.core.isolation;

/**
 * task-199 P0/P2 regression policy (same threading root cause as 1.20.1-NeoForge task-182 /
 * 1.20.6 task-167 / 1.21.1 task-178).
 *
 * <p><b>Threading:</b> the {@code ServerGamePacketListenerImplMixin} {@code @Inject(at=HEAD)}
 * handlers run on the Netty thread <em>before</em> vanilla's
 * {@code PacketUtils.ensureRunningOnSameThread(...)}. Calling the movement snap
 * ({@code connection.teleport(...)} + rotation/velocity/onGround writes) or the ghost resyncs
 * ({@code inventoryMenu.sendAllDataToRemote()} / block-change sends) from there races the server
 * thread's relock teleport on {@code ++awaitingTeleport} (lost update -&gt; two
 * {@code ClientboundPlayerPositionPacket} with the same id -&gt; the real client hits
 * {@code Invalid move player packet received} / duplicate position id). Rule: locked players may
 * be cancelled/snapped/resynced ONLY on the server thread. On any other thread the guard returns
 * without cancelling or mutating state; vanilla's {@code ensureRunningOnSameThread} re-dispatches
 * the handler onto the server thread, where the guard runs again and safely cancels + snaps /
 * resyncs. Unlocked players always PASS.</p>
 *
 * <p><b>Movement:</b> Forge 1.20.1 keeps its stricter hard freeze (every positioned locked
 * packet is cancelled; look-only packets pass to vanilla so yaw/pitch update normally), but only
 * a position that actually moved beyond the anchor epsilon is snapped. An unchanged PosRot or
 * look-only packet never triggers a teleport, avoiding a teleport&lt;-&gt;PosRot reset loop.</p>
 */
public final class MoveGuardPolicy {
    private MoveGuardPolicy() {
    }

    public enum Decision {
        /** Not locked: do nothing; vanilla handles the packet. */
        PASS,
        /** Locked but called off the server thread: return without cancelling/mutating; vanilla
         *  {@code ensureRunningOnSameThread} re-dispatches the handler onto the server thread. */
        DEFER_TO_SERVER_THREAD,
        /** Locked and on the server thread: may cancel and snap/resync safely. */
        HANDLE_NOW
    }

    public static Decision decide(boolean locked, boolean onServerThread) {
        if (!locked) {
            return Decision.PASS;
        }
        return onServerThread ? Decision.HANDLE_NOW : Decision.DEFER_TO_SERVER_THREAD;
    }

    /**
     * Forge 1.20.1 hard freeze: positioned locked move packets are cancelled (look-only passes to
     * vanilla). Returns false for a look-only packet.
     */
    public static boolean shouldCancelPosition(boolean hasPosition) {
        return hasPosition;
    }

    /**
     * true only when a positioned locked packet must be snapped back to the anchor: it carries a
     * position that is actually beyond the anchor epsilon. Unchanged PosRot (hasPosition=true,
     * movedBeyondAnchor=false) and look-only (hasPosition=false) never teleport.
     */
    public static boolean shouldSnap(boolean hasPosition, boolean movedBeyondAnchor) {
        return hasPosition && movedBeyondAnchor;
    }
}
