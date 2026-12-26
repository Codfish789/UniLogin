package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-169: class-file contract of the 26.4.1 chunk sender flow-control fields/reset path (same
 * contract as 26.4.1-Fabric task-160 javap evidence). Guards the reflection reset and the public
 * ack fallback against a field rename in future 26.x builds.
 *
 * <p>Both classes are inspected from their class-file bytes without class loading: loading them
 * requires the full game runtime (logging/Brigadier/NeoForge extension interfaces), which is not
 * part of the plain unit-test classpath. Public visibility of {@code chunkSender} and of
 * {@code onChunkBatchReceivedByClient(float)} is compile-checked by ProtectionManager's direct
 * fallback path.</p>
 */
class ChunkSender2641ContractTest {
    private static String readClass(String internalName) throws Exception {
        ClassLoader cl = ChunkSender2641ContractTest.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream(internalName)) {
            assertNotNull(in, "26.4.1 class resource present: " + internalName);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void playerChunkSenderDeclaresTheFlowControlFieldsAndAckMethod() throws Exception {
        String cp = readClass("net/minecraft/server/network/PlayerChunkSender.class");
        for (String field : new String[]{
                "pendingChunks", "desiredChunksPerTick", "batchQuota",
                "unacknowledgedBatches", "maxUnacknowledgedBatches", "memoryConnection"}) {
            assertTrue(cp.contains(field), "PlayerChunkSender field present: " + field);
        }
        assertTrue(cp.contains("onChunkBatchReceivedByClient"), "public ack method present");
        assertTrue(cp.contains("(F)V"), "onChunkBatchReceivedByClient(float) descriptor present");
    }

    @Test
    void serverConnectionDeclaresChunkSenderFieldOfPlayerChunkSenderType() throws Exception {
        String cp = readClass("net/minecraft/server/network/ServerGamePacketListenerImpl.class");
        assertTrue(cp.contains("chunkSender"), "ServerGamePacketListenerImpl declares chunkSender");
        assertTrue(cp.contains("Lnet/minecraft/server/network/PlayerChunkSender;"),
                "chunkSender field type is net.minecraft.server.network.PlayerChunkSender");
    }
}
