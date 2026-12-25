package io.github.codfish789.unilogin.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.codfish789.unilogin.protocol.Frames;

import org.junit.Test;

/**
 * Regression guard for the same-JVM reconnect state leak (found by a real 1.8.9 client after
 * the third wrong password kick):
 *
 * <p>When the CHAT-mode client receives KICK(25) it is returned to the main menu; a reconnect in
 * the same JVM used to skip {@code resetForNewSession()} (its old condition required
 * {@code challenge!=null||authenticated}, which the kick had already cleared), leaving
 * {@code helloSent=true} and {@code kickPending=true}. The next Challenge was then ignored or
 * skipped ClientHello, so the server kept {@code s.hello=false}: {@code /login gui} unavailable
 * and the hello-carried locale not applied.</p>
 *
 * <p>1.9.4 fix: explicit FML connection events ({@code ClientConnectedToServerEvent} /
 * {@code ClientDisconnectionFromServerEvent} -> {@link ClientRuntime#onConnectionEstablished()}
 * / {@link ClientRuntime#onConnectionClosed()}), the kick handler clearing {@code helloSent},
 * and a broadened tick fallback ({@code !live} resets any dirty session state regardless of the
 * shown screen).</p>
 */
public class ClientRuntimeResetTest {

    private static Frames.Challenge dummyChallenge() {
        return new Frames.Challenge(new byte[16], new byte[]{0x30}, 2, 30, 120, 3, 6, 64,
                "^[A-Za-z0-9]+$", "UniLogin", "Welcome");
    }

    private static void makeDirty() {
        ClientRuntime.challenge = dummyChallenge();
        ClientRuntime.challengeAt = 123456L;
        ClientRuntime.helloSent = true;
        ClientRuntime.authenticated = false;
        ClientRuntime.kickPending = true;
        ClientRuntime.incompatible = true;
        ClientRuntime.mode = 2;
        ClientRuntime.guiOpen = true;
        ClientRuntime.guiShown = true;
        ClientRuntime.form = Frames.FORM_REGISTER;
        ClientRuntime.pendingRequestId = 77L;
        ClientRuntime.retryUntil = 999L;
        ClientRuntime.errorKey = "unilogin.error.generic";
        ClientRuntime.errorPh = java.util.Collections.singletonMap("x", "y");
        ClientRuntime.guiOpenedAt = 555L;
        ClientRuntime.lastLanguage = "zh_cn";
    }

    private static void assertClean(String context) {
        assertNull(context + ": challenge", ClientRuntime.challenge);
        assertEquals(context + ": challengeAt", 0L, ClientRuntime.challengeAt);
        assertFalse(context + ": helloSent must be cleared so the next Challenge sends ClientHello",
                ClientRuntime.helloSent);
        assertFalse(context + ": authenticated", ClientRuntime.authenticated);
        assertFalse(context + ": kickPending must be cleared so the next Challenge is processed",
                ClientRuntime.kickPending);
        assertFalse(context + ": incompatible", ClientRuntime.incompatible);
        assertEquals(context + ": mode", 0, ClientRuntime.mode);
        assertFalse(context + ": guiOpen", ClientRuntime.guiOpen);
        assertFalse(context + ": guiShown", ClientRuntime.guiShown);
        assertEquals(context + ": pendingRequestId", 0L, ClientRuntime.pendingRequestId);
        assertEquals(context + ": retryUntil", 0L, ClientRuntime.retryUntil);
        assertNull(context + ": errorKey", ClientRuntime.errorKey);
        assertEquals(context + ": errorPh", 0, ClientRuntime.errorPh.size());
        assertEquals(context + ": guiOpenedAt", 0L, ClientRuntime.guiOpenedAt);
    }

    @Test
    public void sameJvmReconnectAfterKickStartsClean() {
        makeDirty();
        // The real flow after a third wrong password kick: challenge was cleared and
        // kickPending set; helloSent was still true before the fix.
        ClientRuntime.onConnectionClosed();
        assertClean("after disconnect event");
        ClientRuntime.helloSent = true; // simulate the old leak state surviving until reconnect
        ClientRuntime.kickPending = true;
        ClientRuntime.onConnectionEstablished();
        assertClean("after new connection event");
        assertNull("locale cache must reset so the new connection sends its current locale",
                ClientRuntime.lastLanguage);
    }

    @Test
    public void resetForNewSessionClearsEveryProtocolField() {
        makeDirty();
        ClientRuntime.resetForNewSession();
        assertClean("resetForNewSession");
    }

    @Test
    public void connectionResetIsIdempotent() {
        makeDirty();
        ClientRuntime.onConnectionEstablished();
        ClientRuntime.onConnectionEstablished();
        ClientRuntime.onConnectionClosed();
        assertClean("idempotent connection reset");
        // A fresh session must not consider itself authenticated or hold a stale challenge.
        assertTrue("after reset no local auth lock can be active",
                !ClientRuntime.isLocallyLocked() && !ClientRuntime.authenticated);
    }
}
