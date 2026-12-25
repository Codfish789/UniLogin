package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.DeadlinePolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression test for the NeoForge E2E bug where a Session put before its async arrival resolution
 * had authDeadline=0 and was timed out (KICK 26) on the next tick before any Challenge was sent.
 */
class DeadlinePolicyTest {
    @Test
    void unarmedDeadlineIsNeverExpired() {
        long now = 1_000_000L;
        assertFalse(DeadlinePolicy.isExpired(false, 0L, now), "default session: not armed, deadline 0");
        assertFalse(DeadlinePolicy.isExpired(true, 0L, now), "armed flag with zero deadline must not expire");
        assertFalse(DeadlinePolicy.isExpired(false, now - 1, now), "inactive deadline never expires");
    }

    @Test
    void armedDeadlineExpiresExactlyAtDeadline() {
        long now = 1_000_000L;
        long deadline = DeadlinePolicy.arm(now, 60);
        assertEquals(now + 60_000L, deadline);
        assertFalse(DeadlinePolicy.isExpired(true, deadline, now));
        assertFalse(DeadlinePolicy.isExpired(true, deadline, now + 59_999L));
        assertTrue(DeadlinePolicy.isExpired(true, deadline, deadline));
        assertTrue(DeadlinePolicy.isExpired(true, deadline, deadline + 1));
    }

    @Test
    void joinWindowHasAFullTimeoutBeforeChallenge() {
        long joinNow = 5_000_000L;
        long deadline = DeadlinePolicy.arm(joinNow, 60);
        // ticks during async resolution (a few ms .. a few seconds) must NOT time out
        for (long d = 0; d <= 5000; d += 50) {
            assertFalse(DeadlinePolicy.isExpired(true, deadline, joinNow + d), "async resolve window +" + d + "ms");
        }
        assertTrue(DeadlinePolicy.isExpired(true, deadline, joinNow + 60_000L), "real timeout still fires");
    }
}
