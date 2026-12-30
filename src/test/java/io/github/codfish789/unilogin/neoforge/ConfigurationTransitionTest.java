package io.github.codfish789.unilogin.neoforge;

import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ConfigurationTransitionTest {
    @Test
    void registrationSeesTheCompletedPipelineUpdate() throws Exception {
        try (var loop = Executors.newSingleThreadExecutor()) {
            loop.submit(() -> {}).get();
            AtomicInteger phase = new AtomicInteger();
            for (int i = 1; i <= 16; i++) {
                int expected = i;
                loop.execute(() -> phase.set(expected));
                assertTrue(ConfigurationTransition.awaitOutboundSetup(loop));
                assertEquals(expected, phase.get());
            }
        }
    }

    @Test
    void closedOrStalledLoopCannotAdvanceTheHandshake() {
        assertFalse(ConfigurationTransition.awaitOutboundSetup(command -> {
            throw new RejectedExecutionException();
        }));
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(3),
                () -> assertFalse(ConfigurationTransition.awaitOutboundSetup(command -> {})));
    }

    @Test
    void interruptionIsPreservedForTheCallingThread() {
        try {
            Thread.currentThread().interrupt();
            assertFalse(ConfigurationTransition.awaitOutboundSetup(command -> {}));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
