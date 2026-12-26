package io.github.codfish789.unilogin.core.isolation;

/**
 * task-160/task-169 pure policy for the 26.4.1 void -> overworld return.
 *
 * <p>26.4.1 {@code ServerPlayer.teleport(TeleportTransition)} does not call
 * {@code ServerChunkCache.move}; the client is still on LevelLoadingScreen and sends no movement
 * packets. Combined with the pre-void outbound filter having dropped the join-time chunk batch
 * (so {@code PlayerChunkSender.unacknowledgedBatches} stays 1 == max 1 and no ack ever arrives),
 * no dimension ever sends chunks again. Chunk tracking may only be resumed on the auth-success
 * return (onUnlock, including admin force-login), never for disconnect/kick/logout/rescue.</p>
 */
public final class VoidReturnPolicy {
    private VoidReturnPolicy() {
    }

    /**
     * @param resumeChunkTracking      true only for the auth-success path ({@code onUnlock})
     * @param moved                    true only if the teleport actually left the player in the
     *                                 target level ({@code player.level() == back})
     * @param isolationVoidDisconnecting true while a disconnect/kick restore is in flight
     */
    public static boolean shouldResumeChunkTracking(boolean resumeChunkTracking, boolean moved,
                                                    boolean isolationVoidDisconnecting) {
        return resumeChunkTracking && moved && !isolationVoidDisconnecting;
    }
}
