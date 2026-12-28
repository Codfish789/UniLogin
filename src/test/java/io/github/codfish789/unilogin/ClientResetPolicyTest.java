package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.client.ClientResetPolicy;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-139/143: unit tests for the client connection-state reset policy. The P0 defect: the
 * join callback ran after a play-packet Challenge had already been accepted, and an unconditional
 * reset wiped the Challenge + sent ClientHello. A same-JVM kick/disconnect must reset stale
 * hello/challenge/auth state before the next connection's first Challenge.
 *
 * <p>1.21.1-NeoForge: the same guard as 1.20.6 is now used by {@code ClientBootstrap}; the source
 * pins below keep the JOIN reset from regressing to an unconditional {@code resetState()} and keep
 * the disconnected idle-tick reset in place.
 */
class ClientResetPolicyTest {
    private static final String BOOTSTRAP =
            "src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java";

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

    @Test
    void clientBootstrapJoinResetIsGuardedAndDisconnectedTickResetsStaleState() throws Exception {
        String src = Files.readString(Path.of(BOOTSTRAP), StandardCharsets.UTF_8).replace("\r\n", "\n");
        int join = src.indexOf("public void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event)");
        assertTrue(join >= 0, "ClientBootstrap.onLoggingIn must exist");
        int joinEnd = src.indexOf("private static void tickClient()", join);
        assertTrue(joinEnd > join, "tickClient must follow the Events class");
        String eventsTail = src.substring(join, joinEnd);
        assertTrue(eventsTail.contains("ClientResetPolicy.shouldResetOnJoin("),
                "JOIN reset must be guarded by ClientResetPolicy.shouldResetOnJoin(authenticated, helloSent, challenge != null)");
        assertFalse(eventsTail.contains("onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {\n            resetState();"),
                "JOIN must NOT reset state unconditionally");
        int tick = src.indexOf("private static void tickClient()");
        int tickNoPlayer = src.indexOf("if (mc.player == null || mc.getConnection() == null)", tick);
        assertTrue(tickNoPlayer > tick, "tickClient must handle the no-player/disconnected state");
        int nextReturn = src.indexOf("return;", tickNoPlayer);
        String disconnected = src.substring(tickNoPlayer, nextReturn);
        assertTrue(disconnected.contains("resetState()"),
                "disconnected idle tick must reset stale helloSent/challenge/auth state before the next connection");
        assertTrue(disconnected.contains("helloSent") && disconnected.contains("challenge")
                        && disconnected.contains("authenticated") && disconnected.contains("kickPending")
                        && disconnected.contains("pendingRequestId"),
                "idle reset must be gated by the stale-state condition (idempotent)");
    }
}
