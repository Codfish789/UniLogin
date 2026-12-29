package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** task-169: the reflection reset must touch only the two flow counters and fail silently. */
class ChunkBatchFlowResetTest {
    static final class FakeConnection {
        @SuppressWarnings("unused")
        private final Object chunkSender;

        FakeConnection(Object chunkSender) {
            this.chunkSender = chunkSender;
        }
    }

    static final class FakeSender {
        @SuppressWarnings("unused")
        private int unacknowledgedBatches = 1;
        @SuppressWarnings("unused")
        private float batchQuota = 0.0f;
        @SuppressWarnings("unused")
        private int maxUnacknowledgedBatches = 1;
        private final Object pendingChunks = new Object();
    }

    private static int intField(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(o);
    }

    private static float floatField(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getFloat(o);
    }

    @Test
    void resetsUnacknowledgedBatchesAndBatchQuotaOnly() throws Exception {
        FakeSender sender = new FakeSender();
        Object pending = sender.pendingChunks;
        FakeConnection connection = new FakeConnection(sender);

        assertTrue(ChunkBatchFlowReset.resetByReflection(connection));
        assertEquals(0, intField(sender, "unacknowledgedBatches"), "unacknowledgedBatches 1 -> 0");
        assertEquals(1.0f, floatField(sender, "batchQuota"), "batchQuota -> 1.0f");
        assertEquals(1, intField(sender, "maxUnacknowledgedBatches"), "max must be left to the real ack path");
        Field pf = sender.getClass().getDeclaredField("pendingChunks");
        pf.setAccessible(true);
        assertSame(pending, pf.get(sender), "pendingChunks must NOT be cleared (queued overworld chunks remain valid)");
    }

    @Test
    void failuresAreSilentAndReturnFalse() {
        assertFalse(ChunkBatchFlowReset.resetByReflection(null));
        assertFalse(ChunkBatchFlowReset.resetByReflection(new Object()), "missing chunkSender field");
        assertFalse(ChunkBatchFlowReset.resetByReflection(new FakeConnection(null)), "null sender");
        assertFalse(ChunkBatchFlowReset.resetByReflection(new FakeConnection(new Object())), "missing counters");
    }
}
