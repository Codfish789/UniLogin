package io.github.codfish789.unilogin.core.client;

/**
 * Pure lifecycle policy for the optional client GUI state machine (no Minecraft types), split out
 * so the ordering rules that caused the real-client "Challenge wiped by JOIN reset" defect are
 * unit-testable independently of the game runtime.
 *
 * <p>task-139/143: connection state reset must not wipe a Challenge that the server's play-packet
 * task already delivered before the join callback runs on the client. The defensive join reset
 * therefore only runs when no Challenge / ClientHello state exists yet; stale state from a
 * previous connection (kick/disconnect in the same JVM) is reset on LoggingOut and from the client
 * tick while no play connection/player exists, before the next connection's first Challenge, so
 * the first Challenge triggers ClientHello again.</p>
 *
 * <p>Fix for the P0 defect: connection state reset is performed close to connection teardown /
 * while disconnected, NOT unconditionally at JOIN (which fires after the Challenge task was already
 * queued, so it would wipe an accepted Challenge and the sent ClientHello). A server-initiated
 * Challenge received while authenticated is a REAUTH episode (e.g. after {@code /logout}) and
 * must be accepted instead of ignored.</p>
 *
 * <p>1.21.1-NeoForge: ported from the 1.20.6-NeoForge guard (same NeoForge play-payload +
 * {@code ClientPlayerNetworkEvent.LoggingIn} architecture) so the JOIN reset no longer depends on
 * the event/payload ordering; the disconnected client tick performs the idempotent stale-state
 * reset instead.</p>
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
