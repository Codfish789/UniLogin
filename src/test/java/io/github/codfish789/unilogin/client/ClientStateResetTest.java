package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.Test;

/**
 * Regression for the legacy-client 1.8.9 finding: after the third wrong password the server kicks,
 * and on a same-JVM reconnect the client must not keep helloSent=true (that skipped ClientHello,
 * leaving server s.hello=false so hello locale / /login gui did not work).
 *
 * <p>ClientEvents now resets whenever the local player/connection disappears or changes (kick to
 * main menu, new NetHandlerPlayClient, new UUID). {@link ClientState#reset()} must clear every
 * connection-scoped field, in particular {@code helloSent}, mode, form, attempts, pending/error and
 * title/welcome caches. Real 1.13.2 client reconnect is UNVERIFIED (no 1.13.2 client launched);
 * this unit test proves the state-reset invariant and the raw server probes prove the server-side
 * challenge/hello/GUI flow for a fresh connection.</p>
 */
class ClientStateResetTest {
    @Test
    void resetClearsHelloAndAllConnectionScopedState() {
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_GUI;
        ClientState.form = Protocol.FORM_REGISTER;
        ClientState.deadline = 123456L;
        ClientState.remainingAttempts = 2;
        ClientState.retryUntil = 999L;
        ClientState.errorKey = "unilogin.error.invalidPassword";
        ClientState.noticeKey = "unilogin.notice.registered";
        ClientState.pendingId = 77L;
        ClientState.pendingSince = 88L;
        ClientState.serverTitle = "Register";
        ClientState.serverWelcome = "Welcome";
        long tokenBefore = pendingToken();

        ClientState.reset();

        assertEquals(ClientState.Phase.DISCONNECTED, ClientState.phase, "phase reset to DISCONNECTED");
        assertFalse(ClientState.helloSent, "helloSent MUST be false so the next Challenge re-sends ClientHello");
        assertNull(ClientState.challenge, "challenge cleared");
        assertEquals(Protocol.FORM_LOGIN, ClientState.form, "form reset");
        assertEquals(0, ClientState.serverMode, "server mode reset");
        assertEquals(0L, ClientState.deadline, "deadline reset");
        assertEquals(0, ClientState.remainingAttempts, "attempts reset");
        assertEquals(0L, ClientState.retryUntil, "retry reset");
        assertNull(ClientState.errorKey, "error cleared");
        assertNull(ClientState.noticeKey, "notice cleared");
        assertEquals(0L, ClientState.pendingId, "pending id cleared");
        assertEquals(0L, ClientState.pendingSince, "pending time cleared");
        assertNull(ClientState.serverTitle, "title cache cleared");
        assertNull(ClientState.serverWelcome, "welcome cache cleared");
        assertTrue(pendingToken() > tokenBefore, "pending token advanced to cancel stale callbacks");
    }

    private static long pendingToken() {
        try {
            java.lang.reflect.Field f = ClientState.class.getDeclaredField("pendingToken");
            f.setAccessible(true);
            return f.getLong(null);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }
}
