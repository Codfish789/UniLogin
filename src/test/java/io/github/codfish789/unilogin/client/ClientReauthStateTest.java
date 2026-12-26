package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Real 1.20.1-Forge client finding (client-e2e task-189): after chat/GUI login the client was
 * AUTHENTICATED; `/logout` made the server relock and send a new Challenge, but
 * {@code ClientState.onChallenge} kept {@code phase == AUTHENTICATED}. Consequences:
 * {@code interactionLocked()} stayed false and {@code onOpenGui} returned early, so `/login gui`
 * never opened the GUI until another login. Reauth (AUTHENTICATED + new Challenge/ModeState) must
 * enter CHALLENGE_READY and allow OpenGui / re-arm the local lock until re-authentication.
 */
class ClientReauthStateTest {
    @BeforeEach
    void setUp() {
        ClientState.reset();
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

    /** Bring ClientState to AUTHENTICATED through the same proactive chat AuthResult path. */
    private static void authenticateViaChatAuthResult() {
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.helloSent = true;
        ClientState.challenge = challenge();
        ClientState.remainingAttempts = 3;
        invoke("onAuthResult", Messages.AuthResult.class,
                new Messages.AuthResult(0, 0L, 0, 0xFF, 0L, 0L, Protocol.AUTH_METHOD_PASSWORD));
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertFalse(ClientState.interactionLocked());
        assertFalse(ClientState.helloSent, "1.20.1 auth success clears helloSent; reauth re-sends hello");
    }

    @Test
    void logoutReauthChallengeLeavesAuthenticatedAndRearmsLocalLock() {
        authenticateViaChatAuthResult();
        invoke("onChallenge", Messages.Challenge.class, challenge());
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase,
                "AUTHENTICATED + reauth Challenge must enter CHALLENGE_READY (old code stayed AUTHENTICATED)");
        assertNotNull(ClientState.challenge);
        assertTrue(ClientState.helloSent, "reauth re-sends ClientHello on the same connection");
        assertTrue(ClientState.interactionLocked(), "local lock re-armed while relocked");
        assertEquals(3, ClientState.remainingAttempts);
        assertTrue(ClientState.canOpenGui(), "OpenGui allowed while relocked");
    }

    @Test
    void logoutReauthGuiModeStateAndOpenGuiReopen() {
        authenticateViaChatAuthResult();
        invoke("onChallenge", Messages.Challenge.class, challenge());
        invoke("onModeState", Messages.ModeState.class,
                new Messages.ModeState(Protocol.UI_MODE_GUI, 1, Protocol.REASON_REAUTH, 60));
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
        assertTrue(ClientState.canOpenGui());
        invoke("onOpenGui", Messages.OpenGui.class,
                new Messages.OpenGui(Protocol.FORM_LOGIN, 60, Protocol.GUI_REASON_REAUTH));
        assertEquals(ClientState.Phase.GUI_OPEN, ClientState.phase,
                "/login gui after /logout must reopen UniLoginScreen (old bug: phase AUTHENTICATED -> early return)");
        assertEquals(Protocol.FORM_LOGIN, ClientState.form);
        assertTrue(ClientState.interactionLocked());
    }

    @Test
    void logoutReauthChatModeStateRelocksAndGuiStillAvailable() {
        authenticateViaChatAuthResult();
        invoke("onChallenge", Messages.Challenge.class, challenge());
        invoke("onModeState", Messages.ModeState.class,
                new Messages.ModeState(Protocol.UI_MODE_CHAT, 0, Protocol.REASON_REAUTH, 60));
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertTrue(ClientState.interactionLocked(), "CHAT_MODE reauth keeps local lock on");
        assertTrue(ClientState.canOpenGui(), "explicit /login gui can still open from relocked CHAT_MODE");
        invoke("onOpenGui", Messages.OpenGui.class,
                new Messages.OpenGui(Protocol.FORM_LOGIN, 60, Protocol.GUI_REASON_COMMAND));
        assertEquals(ClientState.Phase.GUI_OPEN, ClientState.phase);
    }
}
