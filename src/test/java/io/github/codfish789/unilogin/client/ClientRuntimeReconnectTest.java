package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * P1/task-128 regression: after a kick the same-JVM reconnect must not reuse the previous
 * connection's {@code helloSent=true}. The FML ClientConnectedToServerEvent handler and the
 * tick safety net must reset helloSent/holding/kickPending/mode/HUD/challenge/error state so
 * the first Challenge of the new connection sends ClientHello again (/login gui + hello locale).
 */
public class ClientRuntimeReconnectTest {

    @Before
    public void before() {
        ClientRuntime.resetForNewSession();
    }

    @After
    public void after() {
        ClientRuntime.resetForNewSession();
    }

    private static void set(String name, Object value) throws Exception {
        Field f = ClientRuntime.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, value);
    }

    private static void kickState() throws Exception {
        // Exact end state of handleKick/handleWire(Kick): challenge+authenticated cleared,
        // kickPending set, helloSent STILL TRUE (the bug root cause), HUD/mode left over.
        ClientRuntime.resetForNewSession();
        set("challenge", null);
        set("challengeAt", 0L);
        set("authenticated", false);
        set("helloSent", true);
        set("kickPending", true);
        set("holding", false);
        set("mode", Frames.UI_CHAT);
        set("guiOpen", false);
        set("guiShown", false);
        set("pendingRequestId", 0L);
        set("retryUntil", 0L);
        set("errorKey", "unilogin.error.invalid_password");
        set("errorPh", java.util.Collections.singletonMap("x", "y"));
    }

    private static Frames.Challenge newChallenge() {
        return new Frames.Challenge(new byte[16], new byte[294], 0, 30, 120, 3, 6, 64,
                ".*", "[ Register ]", "welcome");
    }

    @Test
    public void staleKickStateIsDetectableByTickResetGuard() throws Exception {
        kickState();
        assertTrue("old reset condition (challenge!=null||authenticated) would miss this",
                ClientRuntime.challenge == null && !ClientRuntime.authenticated);
        assertTrue("helloSent/kickPending/mode/error state must be seen by the tick reset guard",
                ClientRuntime.hasSessionState());
    }

    @Test
    public void clientConnectedEventClearsKickStateAndHelloFlag() throws Exception {
        kickState();
        new ClientEvents().onNetworkConnected(null);

        assertFalse("helloSent must be cleared for the new connection", ClientRuntime.helloSent);
        assertFalse("kickPending must be cleared", ClientRuntime.kickPending);
        assertFalse("authenticated must be cleared", ClientRuntime.authenticated);
        assertFalse("holding must be cleared", ClientRuntime.holding);
        assertEquals(0, ClientRuntime.mode);
        assertEquals(0L, ClientRuntime.challengeAt);
        assertTrue(ClientRuntime.challenge == null);
        assertEquals("errorPh must be cleared", 0, ClientRuntime.errorPh.size());
        assertTrue("errorKey must be cleared", ClientRuntime.errorKey == null);
        assertFalse("reset state must not keep the tick guard armed", ClientRuntime.hasSessionState());
    }

    @Test
    public void tickSafetyNetResetsWhenOnlyStaleHelloOrHoldingRemain() throws Exception {
        // every individual leftover flag must arm hasSessionState()
        String[] boolFields = {"helloSent", "authenticated", "kickPending", "incompatible", "guiOpen", "guiShown", "holding"};
        for (String name : boolFields) {
            ClientRuntime.resetForNewSession();
            set(name, true);
            assertTrue(name + " must arm the tick reset guard", ClientRuntime.hasSessionState());
            ClientRuntime.resetForNewSession();
            assertFalse(name + " left over after reset", ClientRuntime.hasSessionState());
        }
        ClientRuntime.resetForNewSession();
        set("mode", Frames.UI_CHAT);
        assertTrue("mode != 0 must arm the tick reset guard", ClientRuntime.hasSessionState());
        ClientRuntime.resetForNewSession();
        assertFalse(ClientRuntime.hasSessionState());
        assertEquals("new session starts idle (holding only after Challenge)", false, ClientRuntime.holding);
    }

    @Test
    public void firstChallengeAfterResetSendsClientHelloAgain() throws Exception {
        kickState();
        new ClientEvents().onNetworkConnected(null);
        assertFalse("precondition: hello flag cleared", ClientRuntime.helloSent);

        Frames.Challenge ch = newChallenge();
        Method handle = ClientRuntime.class.getDeclaredMethod("handleChallenge", Frames.Challenge.class);
        handle.setAccessible(true);
        handle.invoke(null, ch);

        assertNotNull(ClientRuntime.challenge);
        assertSame(ch, ClientRuntime.challenge);
        assertTrue("handleChallenge must call sendHello() again on the reset connection", ClientRuntime.helloSent);
        assertEquals("fresh first Challenge is an unauthenticated episode", false, ClientRuntime.authenticated);
        assertTrue("modal hold is armed for the new challenge", ClientRuntime.holding);
    }

    @Test
    public void logoutOnSameConnectionStillDoesNotResendHello() throws Exception {
        // /logout does not leave the server: after auth the server sends a fresh Challenge on
        // the SAME connection where hello was already sent. handleChallenge must keep helloSent.
        ClientRuntime.resetForNewSession();
        Frames.Challenge first = newChallenge();
        Method handle = ClientRuntime.class.getDeclaredMethod("handleChallenge", Frames.Challenge.class);
        handle.setAccessible(true);
        handle.invoke(null, first);
        assertTrue(ClientRuntime.helloSent);
        set("authenticated", true);
        set("challenge", null);
        set("holding", false);
        Frames.Challenge relock = newChallenge();
        handle.invoke(null, relock);
        assertTrue("same connection /logout keeps hello state (no duplicate ClientHello)", ClientRuntime.helloSent);
        assertFalse("wasAuthenticated branch resets to unauthenticated", ClientRuntime.authenticated);
        assertSame(relock, ClientRuntime.challenge);
    }
}
