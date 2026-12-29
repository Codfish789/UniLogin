package io.github.codfish789.unilogin.core.isolation;

/**
 * task-196 (Forge MoveGuard audit, task-194 ADDENDUM14): pure thread matrix for the locked-move
 * guard and the inventory/block resync helpers.
 *
 * <p>Forge's {@code @Inject(at = HEAD)} on {@code handleMovePlayer} runs on the Netty thread,
 * BEFORE vanilla's {@code PacketUtils.ensureRunningOnSameThread(...)}. The guard mutates the
 * player (rotation/anchor look), calls {@code connection.teleport(...)} (which increments
 * {@code awaitingTeleport} and sends a position id) and may cancel the packet. Doing that off the
 * server thread races with server-thread relock teleports: duplicate position ids make a real
 * client report "Invalid move player packet received" and disconnect. The same applies to
 * {@code inventoryMenu.sendAllDataToRemote()} / block-update {@code connection.send(...)} from
 * other packet HEAD injections.</p>
 *
 * <p>Rule: on the Netty thread the HEAD hook returns WITHOUT cancelling, teleporting or changing
 * any state. Vanilla's own {@code ensureRunningOnSameThread} then re-dispatches the packet on the
 * server thread, where the hook runs again and performs the guarded cancel/snap/resync inline.
 * All helpers here are deterministic and dependency-free so the thread matrix can be unit-tested
 * without a Netty or Minecraft runtime.</p>
 */
public final class MoveGuardPolicy {
    private MoveGuardPolicy() {
    }

    /**
     * Whether the guard may run on the current thread. Returns false on the Netty thread so the
     * caller must simply return (no cancel, no teleport, no state change) and let vanilla defer.
     */
    public static boolean mayHandleOnCurrentThread(boolean isServerThread) {
        return isServerThread;
    }

    /** Cancel the movement packet only on the server thread and only when the guard handled it. */
    public static boolean shouldCancel(boolean isServerThread, boolean guardHandled) {
        return isServerThread && guardHandled;
    }

    /** Snap/teleport only on the server thread and only when the position actually moved beyond epsilon. */
    public static boolean shouldSnap(boolean isServerThread, boolean movedBeyond) {
        return isServerThread && movedBeyond;
    }

    /** Off-thread resync work must be handed to {@code server.execute(...)} instead of run inline. */
    public static boolean shouldDeferResync(boolean isServerThread) {
        return !isServerThread;
    }
}
