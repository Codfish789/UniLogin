package io.github.codfish789.unilogin.core.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for the real-client JOIN/Challenge ordering defect and the /logout REAUTH
 * Challenge decision. Uses a tiny FIFO task queue model of the client main-thread executor.
 */
class ClientResetPolicyTest {
    /** Minimal model of the fields involved in connection reset. */
    private static final class State {
        boolean authenticated;
        boolean helloSent;
        boolean hasKey;
        int resets;

        void reset() {
            authenticated = false;
            helloSent = false;
            hasKey = false;
            resets++;
        }

        void acceptChallenge() {
            hasKey = true;
        }

        void sendHello() {
            helloSent = true;
        }
    }

    @Test
    void joinResetOnlyWhenNoChallengeStateExists() {
        assertTrue(ClientResetPolicy.shouldResetOnJoin(false, false, false), "clean connection resets");
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, true, true), "hello already sent: do not wipe");
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, false, true), "challenge key present: do not wipe");
        assertFalse(ClientResetPolicy.shouldResetOnJoin(true, true, false), "authenticated: never reset on join");
    }

    @Test
    void initResetQueuedBeforeChallengePreservesAcceptedChallengeAndHello() {
        // New ordering: INIT reset task is queued before any play packet task; JOIN's defensive
        // reset runs synchronously inside the GameJoin task before the queued Challenge task.
        State st = new State();
        st.authenticated = true;
        st.helloSent = true;
        st.hasKey = true;
        Deque<Runnable> mainThreadQueue = new ArrayDeque<>();
        // netty: connection INIT -> queue reset
        mainThreadQueue.add(st::reset);
        // netty: GameJoin packet task -> onGameJoin -> JOIN event -> synchronous defensive check
        mainThreadQueue.add(() -> {
            if (ClientResetPolicy.shouldResetOnJoin(st.authenticated, st.helloSent, st.hasKey)) {
                st.reset();
            }
        });
        // netty: Challenge receiver -> queue handleWire task (after GameJoin task)
        mainThreadQueue.add(() -> {
            st.acceptChallenge();
            st.sendHello();
        });
        while (!mainThreadQueue.isEmpty()) {
            mainThreadQueue.poll().run();
        }
        assertTrue(st.hasKey, "Challenge must survive the connection lifecycle");
        assertTrue(st.helloSent, "ClientHello state must survive the JOIN event");
        assertTrue(st.resets >= 1 && st.resets <= 2,
                "INIT reset (plus an optional harmless pre-Challenge defensive JOIN reset) only");
    }

    @Test
    void oldBuggyOrderingIsReproducedWhenResetQueuesAfterChallenge() {
        // Documents the pre-fix failure: Challenge task was queued by the Netty receiver before
        // JOIN's client.execute(reset) task, so the reset wiped the accepted Challenge/hello.
        State st = new State();
        Deque<Runnable> mainThreadQueue = new ArrayDeque<>();
        // Netty: GameJoin arrives first (task queued), then Challenge receiver queues handleWire.
        mainThreadQueue.add(() -> {
            // JOIN event on render thread would enqueue reset here in the old code.
            mainThreadQueue.add(st::reset);
        });
        mainThreadQueue.add(() -> {
            st.acceptChallenge();
            st.sendHello();
        });
        while (!mainThreadQueue.isEmpty()) {
            mainThreadQueue.poll().run();
        }
        assertFalse(st.hasKey, "old ordering wipes the Challenge key");
        assertFalse(st.helloSent, "old ordering wipes helloSent (OPEN_GUI ignored: bug symptom)");
        assertEquals(1, st.resets);
    }

    @Test
    void challengeDecisionCoversInitialAndReauthEpisodes() {
        assertEquals(ClientResetPolicy.ChallengeDecision.ACCEPT,
                ClientResetPolicy.decideChallenge(false, false, false), "initial challenge");
        assertEquals(ClientResetPolicy.ChallengeDecision.ACCEPT_REAUTH,
                ClientResetPolicy.decideChallenge(true, false, false), "new Challenge after /logout (REAUTH)");
        assertEquals(ClientResetPolicy.ChallengeDecision.IGNORE,
                ClientResetPolicy.decideChallenge(false, true, false), "kick pending");
        assertEquals(ClientResetPolicy.ChallengeDecision.IGNORE,
                ClientResetPolicy.decideChallenge(true, false, true), "incompatible");
    }
}
