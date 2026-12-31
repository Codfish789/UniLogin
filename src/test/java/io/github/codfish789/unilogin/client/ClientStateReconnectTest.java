package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.testutil.J8;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * reconnect client-state audit. A kick/disconnect must clear hello/challenge/
 * authentication/GUI/mode/error state so the same JVM's next connection sends a fresh
 * ClientHello (with fresh locale) on its first Challenge; a stale {@code helloSent} would make
 * the new session treat the client as a no-mod/vanilla client (no ModeState/OpenGui, "/login gui"
 * unavailable). Pure state tests + source assertions against the real Forge 1.15.2 handlers
 * (a real 1.15.2 client is not available in this environment; see VERIFICATION UNVERIFIED).
 */
class ClientStateReconnectTest {
    @BeforeEach
    void cleanBefore() {
        ClientState.reset();
    }

    @AfterEach
    void cleanAfter() {
        ClientState.reset();
    }

    private static Messages.Challenge challenge() {
        return new Messages.Challenge(new byte[16], new byte[8], Protocol.UI_MODE_GUI, 30, 60, 3,
                6, 64, "[\\x21-\\x7e]+", "UniLogin", "");
    }

    private static void invokeOnChallenge(Messages.Challenge c) throws Exception {
        Method m = ClientState.class.getDeclaredMethod("onChallenge", Messages.Challenge.class);
        m.setAccessible(true);
        m.invoke(null, c);
    }

    private static void invokeOnKick(Messages.Kick k) throws Exception {
        Method m = ClientState.class.getDeclaredMethod("onKick", Messages.Kick.class);
        m.setAccessible(true);
        m.invoke(null, k);
    }

    @Test
    void resetClearsHelloChallengeAuthGuiModeErrorsAndPendingState() {
        Messages.Challenge c = challenge();
        ClientState.phase = ClientState.Phase.AUTHENTICATED;
        ClientState.challenge = c;
        ClientState.form = Protocol.FORM_REGISTER;
        ClientState.serverMode = Protocol.UI_MODE_GUI;
        ClientState.helloSent = true;
        ClientState.deadline = 123456789L;
        ClientState.remainingAttempts = 2;
        ClientState.retryUntil = 987654321L;
        ClientState.errorKey = "unilogin.error.invalid_password";
        ClientState.noticeKey = "unilogin.chat.login.success";
        ClientState.pendingId = 42L;
        ClientState.pendingSince = 41L;
        ClientState.serverTitle = "UniLogin";
        ClientState.serverWelcome = "welcome";
        assertTrue(ClientState.isPending());
        assertTrue(ClientState.isAuthenticated());

        ClientState.reset();

        assertEquals(ClientState.Phase.DISCONNECTED, ClientState.phase, "phase reset");
        assertNull(ClientState.challenge, "challenge cleared");
        assertEquals(Protocol.FORM_LOGIN, ClientState.form, "form back to Login");
        assertEquals(0, ClientState.serverMode, "server mode cleared");
        assertFalse(ClientState.helloSent, "helloSent cleared (new connection must re-hello)");
        assertEquals(0L, ClientState.deadline, "auth deadline cleared");
        assertEquals(0, ClientState.remainingAttempts, "attempts cleared");
        assertEquals(0L, ClientState.retryUntil, "retry backoff cleared");
        assertNull(ClientState.errorKey, "inline error cleared");
        assertNull(ClientState.noticeKey, "notice cleared");
        assertEquals(0L, ClientState.pendingId, "pending request cleared");
        assertEquals(0L, ClientState.pendingSince, "pending timestamp cleared");
        assertNull(ClientState.serverTitle, "server title cleared");
        assertNull(ClientState.serverWelcome, "welcome cleared");
        assertFalse(ClientState.isPending(), "no pending request after reset");
        assertFalse(ClientState.isAuthenticated(), "not authenticated after reset");
        assertFalse(ClientState.isCompatible(), "DISCONNECTED is not a compatible session");
    }

    @Test
    void kickClearsHelloAndChallengeThenFirstChallengeOfReconnectSendsFreshHello() throws Exception {
        // Connection 1: first Challenge -> ClientHello sent, phase CHALLENGE_READY.
        invokeOnChallenge(challenge());
        assertTrue(ClientState.helloSent, "first Challenge of a connection sends ClientHello");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
        assertNotNull(ClientState.challenge);

        // Server kicks (e.g. third wrong /login KICK25 or timeout): onKick clears hello/challenge.
        invokeOnKick(new Messages.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
        assertEquals(ClientState.Phase.INCOMPATIBLE, ClientState.phase, "kick enters INCOMPATIBLE/GUI-close state");
        assertFalse(ClientState.helloSent, "kick clears helloSent");
        assertNull(ClientState.challenge, "kick clears the old challenge");

        // Back at the main menu the LoggedOut handler (ClientEvents.onLoggedOut) calls reset().
        ClientState.reset();
        assertEquals(ClientState.Phase.DISCONNECTED, ClientState.phase);
        assertFalse(ClientState.helloSent);
        assertNull(ClientState.challenge);

        // Reconnect in the same JVM: the first Challenge of the NEW connection must send a new
        // ClientHello (helloSent false -> send(hello) -> helloSent true).
        Messages.Challenge fresh = challenge();
        invokeOnChallenge(fresh);
        assertTrue(ClientState.helloSent, "first Challenge after reconnect re-sends ClientHello");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase, "compatible again (ModeState/OpenGui possible)");
        assertEquals(fresh, ClientState.challenge, "fresh challenge adopted");
        assertEquals(3, ClientState.remainingAttempts, "fresh remainingAttempts from the new Challenge");

        // A rotated/extra Challenge on the SAME connection must not re-send hello or reset
        // helloSent; the state machine stays compatible for ModeState/GUI follow-ups.
        Messages.Challenge rotated = new Messages.Challenge(new byte[16], new byte[8], Protocol.UI_MODE_CHAT, 30, 60,
                2, 6, 64, "[\\x21-\\x7e]+", "UniLogin", "");
        invokeOnChallenge(rotated);
        assertTrue(ClientState.helloSent, "hello stays sent for later Challenges on the same connection");
        assertEquals(rotated, ClientState.challenge);
        assertEquals(2, ClientState.remainingAttempts);
    }

    @Test
    void reconnectResetHandlersAndFreshHelloLocaleAreWiredInSource() throws Exception {
        String cs = J8.readString(J8.path("src/main/java/io/github/codfish789/unilogin/client/ClientState.java"));
        String ce = J8.readString(J8.path("src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java"));
        // ClientPlayerNetworkEvent handlers reset before a new connection's Challenge arrives.
        String loggedIn = methodBody(ce, "public void onLoggedIn(ClientPlayerNetworkEvent.LoggedInEvent event)");
        assertTrue(loggedIn.contains("ClientState.reset()"), "LoggedIn resets stale state");
        assertTrue(loggedIn.contains("ClientConfig.load()"), "client config reloaded for the new connection");
        String loggedOut = methodBody(ce, "public void onLoggedOut(ClientPlayerNetworkEvent.LoggedOutEvent event)");
        assertTrue(loggedOut.contains("ClientState.reset()"), "LoggedOut (kick/disconnect/timeout) resets");
        // Tick fallback: if the player is gone (e.g. a kick that bypassed events), reset the state.
        String tick = methodBody(cs, "public static void tick()");
        assertTrue(tick.contains("Minecraft mc = Minecraft.getInstance();"), "tick reads the client");
        assertTrue(tick.contains("if (mc.player == null)"), "tick checks for a disconnected player");
        assertTrue(tick.contains("if (mc.getConnection() == null && phase != Phase.DISCONNECTED)") && tick.contains("reset();"),
                "tick resets a stale session once fully disconnected (no connection); a late JOIN must not wipe an accepted Challenge/hello");
        // onKick: clears helloSent/challenge/pending and closes the GUI.
        String onKick = methodBody(cs, "private static void onKick(Messages.Kick kick)");
        assertTrue(onKick.contains("helloSent = false") && onKick.contains("phase = Phase.INCOMPATIBLE")
                && onKick.contains("challenge = null") && onKick.contains("pendingId = 0")
                && onKick.contains("closeScreen()"), "kick clears handshake/pending state and closes GUI");
        // A reconnect clears every field associated with the previous session.
        String reset = methodBody(cs, "public static void reset()");
        for (String token : new String[]{"phase = Phase.DISCONNECTED", "challenge = null", "helloSent = false",
                "errorKey = null", "noticeKey = null", "pendingId = 0", "serverMode = 0", "form = Protocol.FORM_LOGIN"}) {
            assertTrue(reset.contains(token), "reset clears " + token);
        }
        // First Challenge builds a FRESH ClientHello with the CURRENT locale (no cached locale).
        String onChallenge = methodBody(cs, "private static void onChallenge(Messages.Challenge c)");
        assertTrue(onChallenge.contains("if (!helloSent)"), "hello only sent when the connection has not sent it");
        assertTrue(onChallenge.contains("String loc = locale();"), "locale read fresh on every hello");
        assertTrue(onChallenge.contains("ProtocolCodec.clientHello(loc, ClientConfig.preferredUiMode(), UniLoginMod.MOD_VERSION)"),
                "fresh ClientHello(locale, preferredUiMode, modVersion)");
        assertTrue(onChallenge.contains("helloSent = true"), "helloSent set after sending hello");
        // ClientState has no cached locale field that could leak across connections.
        assertFalse(cs.matches("(?s).*\\bstatic volatile String (locale|lastLocale|clientLocale)\\b.*"),
                "no cached locale field on the client state");
    }

    private static String methodBody(String src, String signature) {
        int sig = src.indexOf(signature);
        assertTrue(sig >= 0, "missing method signature: " + signature);
        int start = src.indexOf('{', sig);
        assertTrue(start >= 0, "missing method body for: " + signature);
        int depth = 0;
        for (int p = start; p < src.length(); p++) {
            char c = src.charAt(p);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(start, p + 1);
                }
            }
        }
        throw new AssertionError("unbalanced method body for " + signature);
    }
}
