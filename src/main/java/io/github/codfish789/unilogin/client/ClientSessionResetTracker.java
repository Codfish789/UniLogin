package io.github.codfish789.unilogin.client;

import java.util.UUID;

/**
 * Pure lifecycle policy for the 1.13.2 Forge client (no Minecraft classes) separating the
 * connection/local-player identity tracking from {@link ClientEvents#onClientTick}. This is the
 * regression fix for the real-client P1 finding (task-155/task-159):
 *
 * <pre>
 * tick 171: PHASE_CHANGE 0 -> 4 (CHAT_MODE)  (Challenge + ModeState processed, helloSent=true)
 * tick 172: ClientEvents saw "lastClientPlayer == null" as a change -&gt; ClientState.reset()
 *           -&gt; PHASE_CHANGE 4 -> 0 (DISCONNECTED), hello/challenge/deadline all wiped
 * </pre>
 *
 * The old code reset on the first connected tick because {@code !playerUuid.equals(null)} is true.
 * That first tick may run AFTER the netty/main-thread Challenge handler has already set
 * {@code CHAT_MODE}/{@code helloSent}/{@code challenge}; the reset erased the freshly accepted
 * session (first-connect {@code /login gui} never opened: {@code onOpenGui} returns when
 * {@code challenge == null}; chat login worked server-side but local interaction lock stayed off).
 *
 * <p>Rules (all unit-testable through {@link #onTick(boolean, UUID, Object, boolean)}):</p>
 * <ul>
 *   <li><b>First observation</b> (no previous tracked session): never reset; only record the
 *       identity (the caller also loads ClientConfig). Works whether or not the Challenge arrived
 *       before this tick.</li>
 *   <li><b>Same player + same connection</b>: never reset (same-connection {@code /logout}
 *       reauth keeps local state; {@code ClientState.onChallenge} handles the new Challenge and
 *       does not re-send ClientHello because helloSent stays true on this connection).</li>
 *   <li><b>New player/connection with handshake already started</b> ({@code helloSent ||
 *       challenge != null || phase != DISCONNECTED}): never reset; only update identity, because
 *       the new connection's Challenge/ModeState/OpenGui may already have been processed before
 *       this tick.</li>
 *   <li><b>New player/connection without handshake</b>: reset before the first Challenge arrives,
 *       then remember the new identity.</li>
 *   <li><b>Disconnected tick</b> (player/world/connection null): reset once and clear refs so a
 *       same-JVM reconnect starts with helloSent=false and answers its first Challenge with
 *       ClientHello. Repeated idle (menu) ticks with no session do nothing.</li>
 * </ul>
 */
public final class ClientSessionResetTracker {
    public enum Action {
        /** Nothing to do this tick. */
        NONE,
        /** First observation of a new connection or handshake already began: record identity only. */
        REMEMBER_ONLY,
        /** Reset ClientState (and reload ClientConfig), then record/clear identity per connected. */
        RESET
    }

    private UUID lastPlayer;
    private Object lastConnection;

    /**
     * Advance the tracker one client tick.
     *
     * @param connected        mc != null &amp;&amp; mc.player != null &amp;&amp; mc.world != null &amp;&amp; connection != null
     * @param playerId         mc.player.getUniqueID() when connected, else null
     * @param connection       mc.getConnection() when connected, else null (identity comparison only)
     * @param handshakeStarted ClientState.helloSent || ClientState.challenge != null
     *                         || ClientState.phase != DISCONNECTED, captured BEFORE any reset
     */
    public Action onTick(boolean connected, UUID playerId, Object connection, boolean handshakeStarted) {
        if (!connected) {
            boolean hadTracked = lastPlayer != null || lastConnection != null;
            lastPlayer = null;
            lastConnection = null;
            // A real disconnect resets once (even if the connection dropped before the first tick
            // observed it but a Challenge had already been accepted). Idle menu ticks do nothing.
            return (hadTracked || handshakeStarted) ? Action.RESET : Action.NONE;
        }
        boolean hadTracked = lastPlayer != null || lastConnection != null;
        boolean sameIdentity = hadTracked && lastPlayer != null && lastPlayer.equals(playerId)
                && lastConnection == connection;
        if (!hadTracked) {
            // First observation after startup or after a disconnect tick: only remember. Never
            // reset here - the first Challenge/ModeState may already be in ClientState.
            lastPlayer = playerId;
            lastConnection = connection;
            return Action.REMEMBER_ONLY;
        }
        if (sameIdentity) {
            return Action.NONE;
        }
        // Identity/connection changed while previous refs exist (no tick saw the null gap).
        lastPlayer = playerId;
        lastConnection = connection;
        if (handshakeStarted) {
            // The new connection's Challenge/ModeState/OpenGui may already have been handled on
            // the network thread before this tick: preserve it; only the identity is updated.
            return Action.REMEMBER_ONLY;
        }
        return Action.RESET;
    }

    /** Tracked local player UUID, or null when no session is tracked (package-visible for tests). */
    UUID lastPlayer() {
        return lastPlayer;
    }

    /** Tracked connection identity, or null when no session is tracked (package-visible for tests). */
    Object lastConnection() {
        return lastConnection;
    }

    /** Forget the tracked identity without touching ClientState (used only by tests). */
    void clearForTest() {
        lastPlayer = null;
        lastConnection = null;
    }
}
