package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.Test;

/**
 * P1 reconnect-state audit (same source as the 1.8.9 legacy-client finding): after the third wrong
 * password kick, the same-JVM reconnect must not keep helloSent=true (otherwise the first Challenge
 * does not re-send ClientHello -> server s.hello=false -> /login gui and hello locale do not work).
 *
 * <p>1.14.4 ClientEvents registers ClientPlayerNetworkEvent.LoggedIn/LoggedOut listeners that call
 * ClientState.reset(); this test proves reset clears every connection-scoped field (helloSent,
 * mode, form, attempts, pending/error, title/welcome) and advances pendingToken to cancel stale
 * callbacks. Real 1.14.4 client reconnect is UNVERIFIED (no client here); server-side reconnect
 * Challenge/ClientHello/OpenGui flow is covered by the raw reconnect probe.</p>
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
