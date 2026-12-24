package io.github.codfish789.unilogin.core.client;

/**
 * Pure lifecycle policy for the optional client GUI state machine (no Minecraft types), split out
 * so the ordering rules that caused the real-client "Challenge wiped by JOIN reset" defect are
 * unit-testable independently of the game runtime.
 *
 * <p>Fix for the P0 defect: connection state reset is performed at {@code ClientPlayConnectionEvents.INIT}
 * (queued before any play packet task), NOT at {@code JOIN} ({@code JOIN} fires on the render thread
 * after the Challenge task was already queued, so a queued reset would wipe an accepted Challenge and
 * the sent ClientHello). A defensive {@code onConnectionJoin} reset only runs when no challenge/hello
 * state exists yet; a server-initiated Challenge received while authenticated is a REAUTH episode
 * (e.g. after {@code /logout}) and must be accepted instead of ignored.
 */
public final class ClientResetPolicy {
    private ClientResetPolicy() {
    }

    /** Defensive JOIN rule: only reset when this connection has not already accepted a Challenge. */
    public static boolean shouldResetOnJoin(boolean authenticated, boolean helloSent, boolean hasChallengeKey) {
        return !authenticated && !helloSent && !hasChallengeKey;
    }

    /** Challenge routing decision (PROTOCOL §6.8: a new Challenge after /logout starts a new episode). */
    public enum ChallengeDecision {
        /** Fresh Challenge for an unauthenticated connection. */
        ACCEPT,
        /** Server-initiated re-authentication while authenticated: drop old state and accept. */
        ACCEPT_REAUTH,
        /** Kick pending or protocol incompatible: ignore. */
        IGNORE
    }

    public static ChallengeDecision decideChallenge(boolean authenticated, boolean kickPending, boolean incompatible) {
        if (kickPending || incompatible) {
            return ChallengeDecision.IGNORE;
        }
        return authenticated ? ChallengeDecision.ACCEPT_REAUTH : ChallengeDecision.ACCEPT;
    }
}
