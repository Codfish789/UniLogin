package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * P1 task-159 regression for the real 1.13.2 client finding: the first connected client tick used
 * to see {@code lastClientPlayer == null} as "new session" and call {@code ClientState.reset()},
 * wiping the Challenge/ModeState that had just been processed:
 *
 * <pre>tick 171 CHAT_MODE (hello=true, challenge=..., deadline=..., attempts=3)
 * tick 172 DISCONNECTED (hello=false, challenge=null, locked=false)</pre>
 *
 * Effects: first-connect {@code /login gui} never opened (onOpenGui requires challenge != null),
 * chat login succeeded server-side but the local interaction lock stayed off. The fix is the pure
 * {@link ClientSessionResetTracker} policy: first observation only records identity; a handshake
 * already in progress is never reset; only a real disconnect (or a new connection before any
 * handshake) resets. Same-connection {@code /logout} is a reauth episode handled by
 * {@link ClientState#onChallenge}: helloSent stays true (connection-scoped) so no second
 * ClientHello is sent while the server delivers ModeState/OpenGui via pendingPostChallenge.
 */
class ClientSessionResetPolicyTest {
    private static final UUID UUID_A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID UUID_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final Object CONN_1 = new Object();
    private static final Object CONN_2 = new Object();

    private ClientSessionResetTracker tracker;

    @BeforeEach
    void setUp() {
        ClientState.reset();
        tracker = new ClientSessionResetTracker();
    }

    @AfterEach
    void tearDown() {
        ClientState.reset();
    }

    private static Messages.Challenge challenge() {
        return new Messages.Challenge(new byte[16], new byte[32], Protocol.UI_MODE_GUI, 60, 60, 3, 6, 64,
                ".*", "Login", "Welcome");
    }

    private static void invoke(String name, Class<?> param, Object arg) {
        try {
            Method m = ClientState.class.getDeclaredMethod(name, param);
            m.setAccessible(true);
            m.invoke(null, arg);
        } catch (InvocationTargetException e) {
            throw new AssertionError(name + " threw " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean handshakeStarted() {
        return ClientState.helloSent || ClientState.challenge != null
                || ClientState.phase != ClientState.Phase.DISCONNECTED;
    }

    /** State a fresh connection has right after Challenge+ModeState(CHAT) were processed. */
    private static void seedFreshChatMode() {
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_CHAT;
        ClientState.challenge = challenge();
        ClientState.deadline = System.currentTimeMillis() + 60_000L;
        ClientState.remainingAttempts = 3;
        ClientState.form = Protocol.FORM_LOGIN;
    }

    @Test
    void firstTickAfterChallengeAndModeStateDoesNotReset() {
        // tick 171 (before the first END tick): Challenge + ModeState(CHAT) were already handled.
        seedFreshChatMode();
        ClientSessionResetTracker.Action first = tracker.onTick(true, UUID_A, CONN_1, handshakeStarted());
        // Old code reset here because lastClientPlayer was null. New policy: remember only.
        assertEquals(ClientSessionResetTracker.Action.REMEMBER_ONLY, first,
                "first observation must only remember identity, never reset");
        if (first == ClientSessionResetTracker.Action.RESET) {
            ClientState.reset(); // would reproduce the P1 bug
        }
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase, "CHAT_MODE must survive the first tick");
        assertTrue(ClientState.helloSent, "helloSent must survive");
        assertNotNull(ClientState.challenge, "challenge must survive");
        assertEquals(3, ClientState.remainingAttempts, "attempts must survive");
        assertTrue(ClientState.deadline > 0L, "deadline must survive");
        assertTrue(ClientState.interactionLocked(), "local interaction lock must be active after first connect");

        // tick 172: same player/connection -> NONE, state still intact.
        ClientSessionResetTracker.Action second = tracker.onTick(true, UUID_A, CONN_1, handshakeStarted());
        assertEquals(ClientSessionResetTracker.Action.NONE, second);
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertNotNull(ClientState.challenge);
    }

    @Test
    void firstTickBeforeChallengeOnlyRemembersThenLaterChallengeSurvives() {
        // A first tick may also happen before the Challenge is processed.
        assertEquals(ClientSessionResetTracker.Action.REMEMBER_ONLY,
                tracker.onTick(true, UUID_A, CONN_1, handshakeStarted()));
        // Now Challenge + ModeState arrive (between ticks).
        seedFreshChatMode();
        // Next tick must NOT reset the newly arrived session (old code only reset on identity change,
        // but any per-tick reset-on-first-connection attempt would wipe it).
        assertEquals(ClientSessionResetTracker.Action.NONE, tracker.onTick(true, UUID_A, CONN_1, handshakeStarted()));
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertTrue(ClientState.helloSent);
        assertNotNull(ClientState.challenge);
    }

    @Test
    void disconnectTickResetsStateAndClearsIdentity() {
        // Track a connected session, then observe a real disconnect tick (player/world/connection null).
        tracker.onTick(true, UUID_A, CONN_1, false);
        seedFreshChatMode();
        assertEquals(ClientSessionResetTracker.Action.NONE, tracker.onTick(true, UUID_A, CONN_1, handshakeStarted()));
        ClientSessionResetTracker.Action disconnect = tracker.onTick(false, null, null, handshakeStarted());
        assertEquals(ClientSessionResetTracker.Action.RESET, disconnect, "real disconnect resets once");
        ClientState.reset(); // what ClientEvents does for Action.RESET
        assertEquals(ClientState.Phase.DISCONNECTED, ClientState.phase);
        assertFalse(ClientState.helloSent, "helloSent cleared on disconnect: next Challenge sends hello");
        assertNull(ClientState.challenge);
        assertFalse(ClientState.interactionLocked());
        assertNull(tracker.lastPlayer(), "tracked player cleared on disconnect");
        assertNull(tracker.lastConnection(), "tracked connection cleared on disconnect");

        // Idle menu ticks after the reset (no session, no handshake) do nothing / no repeated reset.
        assertEquals(ClientSessionResetTracker.Action.NONE, tracker.onTick(false, null, null, handshakeStarted()));
    }

    @Test
    void reconnectFirstTickKeepsFreshChallengeAfterDisconnectTick() {
        tracker.onTick(true, UUID_A, CONN_1, false);
        seedFreshChatMode();
        assertEquals(ClientSessionResetTracker.Action.RESET, tracker.onTick(false, null, null, true));
        ClientState.reset();

        // New connection: the fresh Challenge/ModeState were already processed before this tick.
        seedFreshChatMode();
        ClientSessionResetTracker.Action firstAfterReconnect = tracker.onTick(true, UUID_B, CONN_2, handshakeStarted());
        assertEquals(ClientSessionResetTracker.Action.REMEMBER_ONLY, firstAfterReconnect,
                "first tick of a reconnect must not wipe the new Challenge/ModeState/OpenGui");
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertTrue(ClientState.helloSent);
        assertNotNull(ClientState.challenge);
        assertEquals(3, ClientState.remainingAttempts);
        assertEquals(ClientSessionResetTracker.Action.NONE, tracker.onTick(true, UUID_B, CONN_2, handshakeStarted()));
    }

    @Test
    void reconnectWithoutNullTickButWithNewChallengeIsPreserved() {
        // Old session refs still tracked (no tick saw player==null), e.g. connection replaced quickly;
        // the new connection's Challenge was already handled before this tick -> handshakeStarted.
        tracker.onTick(true, UUID_A, CONN_1, false);
        seedFreshChatMode();
        ClientSessionResetTracker.Action a = tracker.onTick(true, UUID_B, CONN_2, handshakeStarted());
        assertEquals(ClientSessionResetTracker.Action.REMEMBER_ONLY, a,
                "new identity with handshake in progress must not reset the new Challenge");
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertNotNull(ClientState.challenge);
        assertTrue(ClientState.helloSent);
        assertEquals(UUID_B, tracker.lastPlayer());
    }

    @Test
    void newConnectionWithoutHandshakeResetsBeforeFirstChallenge() {
        tracker.onTick(true, UUID_A, CONN_1, false);
        // No connection-scoped state (e.g. a prior reset) but old refs remain: new identity arrives
        // before any handshake -> reset (helloSent=false etc. ready for the new first Challenge).
        ClientState.reset();
        ClientSessionResetTracker.Action a = tracker.onTick(true, UUID_B, CONN_2, handshakeStarted());
        assertEquals(ClientSessionResetTracker.Action.RESET, a);
        assertEquals(UUID_B, tracker.lastPlayer());
        assertEquals(CONN_2, tracker.lastConnection());
    }

    @Test
    void firstConnectGuiPreconditionSurvivesSoOpenGuiCanOpen() {
        seedFreshChatMode();
        tracker.onTick(true, UUID_A, CONN_1, handshakeStarted());
        // Old bug: reset wiped challenge -> onOpenGui saw challenge==null and silently returned.
        assertTrue(ClientState.canOpenGui(), "challenge present after first tick -> OpenGui accepted");
        invoke("onOpenGui", Messages.OpenGui.class, new Messages.OpenGui(Protocol.FORM_LOGIN, 60, Protocol.GUI_REASON_INITIAL));
        assertEquals(ClientState.Phase.GUI_OPEN, ClientState.phase,
                "first-connect /login gui reaches GUI_OPEN (UniLoginScreen scheduling attempted)");
        assertEquals(Protocol.FORM_LOGIN, ClientState.form);

        // Negative control: the wiped state produced by the old first-tick reset cannot open GUI.
        ClientState.reset();
        assertFalse(ClientState.canOpenGui(), "no challenge -> OpenGui is silently ignored (old bug)");
    }

    @Test
    void sameConnectionLogoutKeepsHelloAndDoesNotReset() {
        // Reach AUTHENTICATED exactly like a successful login: auth result OK, authMethod 1..4.
        ClientState.phase = ClientState.Phase.SUBMITTING;
        ClientState.challenge = challenge();
        ClientState.helloSent = true;
        ClientState.pendingId = 0L;
        invoke("onAuthResult", Messages.AuthResult.class,
                new Messages.AuthResult(0, 0L, 0, 0, 0L, 0L, 2));
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertTrue(ClientState.helloSent, "helloSent is connection-scoped: auth success keeps it true");
        assertNull(ClientState.challenge);
        assertFalse(ClientState.interactionLocked());

        // Same-connection /logout: same UUID + same NetHandlerPlayClient -> tick policy does NOT reset.
        tracker.onTick(true, UUID_A, CONN_1, false);
        assertEquals(ClientSessionResetTracker.Action.NONE,
                tracker.onTick(true, UUID_A, CONN_1, handshakeStarted()),
                "same-connection /logout must never trigger the connection reset");

        // Server sends the reauth Challenge on the same connection. helloSent stays true -> no
        // second ClientHello would be sent (send() only called inside `if (!helloSent)`).
        invoke("onChallenge", Messages.Challenge.class, challenge());
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase,
                "reauth Challenge while AUTHENTICATED must relock locally (old code stayed AUTHENTICATED)");
        assertTrue(ClientState.helloSent, "hello NOT re-sent on same-connection /logout");
        assertNotNull(ClientState.challenge);
        assertEquals(3, ClientState.remainingAttempts);
        assertTrue(ClientState.interactionLocked(), "local lock re-armed after /logout");
        assertTrue(ClientState.canOpenGui(), "GUI can reopen on reauth (pendingPostChallenge OpenGui)");

        // Server's reauth ModeState(GUI)+OpenGui: GUI_OPEN and screen opens.
        invoke("onModeState", Messages.ModeState.class,
                new Messages.ModeState(Protocol.UI_MODE_GUI, 1, Protocol.REASON_REAUTH, 60));
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
        invoke("onOpenGui", Messages.OpenGui.class,
                new Messages.OpenGui(Protocol.FORM_LOGIN, 60, Protocol.GUI_REASON_REAUTH));
        assertEquals(ClientState.Phase.GUI_OPEN, ClientState.phase, "/logout GUI reopens on same connection");
    }
}
