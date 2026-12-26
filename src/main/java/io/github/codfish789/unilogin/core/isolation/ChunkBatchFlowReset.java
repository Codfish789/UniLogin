package io.github.codfish789.unilogin.core.isolation;

import java.lang.reflect.Field;

/**
 * task-160/task-169: reset the vanilla {@code PlayerChunkSender} flow-control counters that the
 * pre-void outbound filter deadlocked.
 *
 * <p>26.4.1 javap facts: {@code ServerGamePacketListenerImpl.chunkSender} is a public final
 * {@code net.minecraft.server.network.PlayerChunkSender}; that class has private fields
 * {@code int unacknowledgedBatches}, {@code float batchQuota}, {@code int maxUnacknowledgedBatches}
 * and a final {@code LongSet pendingChunks}. The constructor sets {@code maxUnacknowledgedBatches=1}
 * and {@code desiredChunksPerTick=9.0f}. {@code sendNextChunks} returns immediately while
 * {@code unacknowledgedBatches >= maxUnacknowledgedBatches}; only
 * {@code onChunkBatchReceivedByClient(float)} decrements the counter (and, at zero, restores
 * {@code batchQuota=1.0f}, {@code maxUnacknowledgedBatches=10}).</p>
 *
 * <p>This helper performs the exact Fabric e28a09b field reset: set {@code unacknowledgedBatches=0}
 * and {@code batchQuota=1.0f}, deliberately leaving {@code pendingChunks} (the overworld chunks
 * queued at join are still valid) and {@code desiredChunksPerTick}/{@code maxUnacknowledgedBatches}
 * untouched. It is best-effort: any failure (renamed field, module encapsulation) returns false
 * and the caller falls back to the public ack method / logs a warning.</p>
 */
public final class ChunkBatchFlowReset {
    private ChunkBatchFlowReset() {
    }

    /** @return true iff both counters were reset; never throws. */
    public static boolean resetByReflection(Object connection) {
        try {
            if (connection == null) {
                return false;
            }
            Field senderField = connection.getClass().getDeclaredField("chunkSender");
            senderField.setAccessible(true);
            Object sender = senderField.get(connection);
            if (sender == null) {
                return false;
            }
            Class<?> c = sender.getClass();
            Field ub = c.getDeclaredField("unacknowledgedBatches");
            ub.setAccessible(true);
            ub.setInt(sender, 0);
            Field bq = c.getDeclaredField("batchQuota");
            bq.setAccessible(true);
            bq.setFloat(sender, 1.0f);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * task-169 runtime self-check (no instance required): are all three reflection points
     * ({@code ServerGamePacketListenerImpl.chunkSender}, {@code PlayerChunkSender.unacknowledgedBatches},
     * {@code PlayerChunkSender.batchQuota}) accessible via setAccessible on this loader/module
     * layout? Used by the mod's server-started log to record whether the exact Fabric reset path
     * or the public-ack fallback will be taken (Forge/NeoForge run Minecraft on the module path).
     */
    public static boolean fieldsAccessible() {
        try {
            Class<?> conn = Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl");
            Field senderField = conn.getDeclaredField("chunkSender");
            senderField.setAccessible(true);
            Class<?> sender = Class.forName("net.minecraft.server.network.PlayerChunkSender");
            Field ub = sender.getDeclaredField("unacknowledgedBatches");
            ub.setAccessible(true);
            Field bq = sender.getDeclaredField("batchQuota");
            bq.setAccessible(true);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
