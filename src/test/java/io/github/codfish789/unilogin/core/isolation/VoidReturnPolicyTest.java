package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** task-169: pure resume decision matrix for the 26.4.1 void -> overworld return. */
class VoidReturnPolicyTest {
    @Test
    void resumeOnlyWhenAuthSuccessMovedAndNotDisconnecting() {
        assertTrue(VoidReturnPolicy.shouldResumeChunkTracking(true, true, false),
                "auth-success return that actually moved to the target level resumes chunk tracking");
        assertFalse(VoidReturnPolicy.shouldResumeChunkTracking(false, true, false),
                "disconnect/logout/rescue (resume flag false) must never resume chunk tracking");
        assertFalse(VoidReturnPolicy.shouldResumeChunkTracking(true, false, false),
                "failed teleport (player still not in the target level) must not move/reset");
        assertFalse(VoidReturnPolicy.shouldResumeChunkTracking(true, true, true),
                "disconnect in flight must not resume chunk tracking");
        assertFalse(VoidReturnPolicy.shouldResumeChunkTracking(false, false, true));
    }
}
