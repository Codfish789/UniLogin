package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.client.ClientResetPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-139/143: unit tests for the client connection-state reset policy. The P0 defect: the
 * join callback ran after a play-packet Challenge had already been accepted, and an unconditional
 * reset wiped the Challenge + sent ClientHello. A same-JVM kick/disconnect must reset stale
 * hello/challenge/auth state before the next connection's first Challenge.
 */
class ClientResetPolicyTest {
    @Test
    void defensiveJoinResetOnlyWhenNoChallengeOrHelloExistsYet() {
        assertTrue(ClientResetPolicy.shouldResetOnJoin(false, false, false));
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, true, false));
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, false, true));
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, true, true));
        // after /logout a Challenge may be a re-authentication episode while still "authenticated"
        assertFalse(ClientResetPolicy.shouldResetOnJoin(true, false, true));
        assertFalse(ClientResetPolicy.shouldResetOnJoin(true, true, false));
    }

    @Test
    void challengeDecisionAcceptsFreshAndReauthEpisodes() {
        assertEquals(ClientResetPolicy.ChallengeDecision.ACCEPT,
                ClientResetPolicy.decideChallenge(false, false, false));
        assertEquals(ClientResetPolicy.ChallengeDecision.ACCEPT_REAUTH,
                ClientResetPolicy.decideChallenge(true, false, false));
        assertEquals(ClientResetPolicy.ChallengeDecision.IGNORE,
                ClientResetPolicy.decideChallenge(false, true, false));
        assertEquals(ClientResetPolicy.ChallengeDecision.IGNORE,
                ClientResetPolicy.decideChallenge(false, false, true));
    }
}
