package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * P1 task-233 regression (1.15.2-Forge; same as 1.14.4 task-175): chat commands {@code /register}, {@code /login} and the {@code /l}
 * alias authenticate on the SERVER but the real 1.15.2 client stayed CHALLENGE_READY/CHAT_MODE
 * (locked=true, auth=false, attempts=3, challenge retained) while the green success line arrived
 * and zombies could damage the player.
 *
 * <p>Root cause: chat auth goes {@code submitCommandAuth -> submitBusiness(..., viaProtocol=false)
 * -> applyOutcome} and sends the PROTOCOL 3.4 unsolicited OK notification
 * {@code S2C_AUTH_RESULT(action=0, requestId=0, code=OK, remaining=0xFF, authMethod=1)}.
 * {@code ProtocolCodec.parseAuthResult} rejected any OK with authMethod 1..4 unless action was
 * LOGIN/REGISTER; the frame never reached {@code ClientState.onAuthResult}, so it was silently
 * dropped. The parser now accepts the contract-defined proactive form
 * {@code requestId == 0 && action == 0}. Request-based AuthResult (GUI submit with pendingId) and
 * out-of-band invalid frames remain unchanged.</p>
 */
class ChatAuthResultAcceptanceTest {
    @BeforeEach
    void setUp() {
        ClientState.reset();
    }

    @AfterEach
    void tearDown() {
        ClientState.reset();
    }

    private static Messages.Challenge challenge() {
        return new Messages.Challenge(new byte[16], new byte[32], Protocol.UI_MODE_CHAT, 60, 60, 3, 6, 64,
                ".*", "Login", "Welcome");
    }

    private static void invokeOnAuthResult(Messages.AuthResult ar) {
        try {
            Method m = ClientState.class.getDeclaredMethod("onAuthResult", Messages.AuthResult.class);
            m.setAccessible(true);
            m.invoke(null, ar);
        } catch (InvocationTargetException e) {
            throw new AssertionError("onAuthResult threw " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void seedChatModeLocked() {
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_CHAT;
        ClientState.challenge = challenge();
        ClientState.remainingAttempts = 3;
        ClientState.form = Protocol.FORM_LOGIN;
        ClientState.pendingId = 0L;
        ClientState.errorKey = null;
    }

    @Test
    void proactiveChatAuthResultParsesAndAuthenticatesClient() {
        // Frame the server sends for chat /register, /login or /l success (viaProtocol=false):
        // action=0, requestId=0, code=OK, remaining=0xFF, authMethod=PASSWORD(1).
        byte[] frame = ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, Protocol.AUTH_METHOD_PASSWORD);
        Messages.AuthResult ar;
        try {
            ar = ProtocolCodec.parseAuthResult(frame); // old parser threw here (frame dropped)
        } catch (ProtocolFormatException e) {
            throw new AssertionError("contract-compliant proactive OK AuthResult must parse: " + e.getMessage(), e);
        }
        assertEquals(0, ar.action);
        assertEquals(0L, ar.requestId);
        assertEquals(0, ar.code);
        assertEquals(0xFF, ar.remainingAttempts);
        assertEquals(Protocol.AUTH_METHOD_PASSWORD, ar.authMethod);

        seedChatModeLocked();
        assertTrue(ClientState.interactionLocked(), "precondition: chat-locked state before AuthResult");

        invokeOnAuthResult(ar);

        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase,
                "chat /register|/login|/l success must move ClientState to AUTHENTICATED");
        assertTrue(ClientState.isAuthenticated(), "isAuthenticated() true after chat success");
        assertNull(ClientState.challenge, "challenge cleared after chat success");
        assertFalse(ClientState.interactionLocked(), "local interaction lock released after chat success");
        assertEquals(0xFF, ClientState.remainingAttempts, "attempts sentinel after success");
    }

    @Test
    void proactiveAuthResultForAllAllowedMethodsParses() {
        for (int method = 1; method <= 4; method++) {
            byte[] frame = ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, method);
            try {
                Messages.AuthResult ar = ProtocolCodec.parseAuthResult(frame);
                assertEquals(method, ar.authMethod);
                assertEquals(0, ar.action);
            } catch (ProtocolFormatException e) {
                throw new AssertionError("proactive OK authMethod=" + method + " must parse", e);
            }
        }
    }

    @Test
    void requestBasedGuiAuthResultStillParsesAndAuthenticates() {
        // GUI submit: AuthSubmit has pending requestId -> AuthResult echoes action + requestId.
        seedChatModeLocked();
        ClientState.phase = ClientState.Phase.SUBMITTING;
        ClientState.pendingId = 0x1234L;
        byte[] frame = ProtocolCodec.authResult(Protocol.ACTION_LOGIN, 0x1234L, 0, 0xFF, 0L, 0L,
                Protocol.AUTH_METHOD_PASSWORD);
        try {
            Messages.AuthResult ar = ProtocolCodec.parseAuthResult(frame);
            invokeOnAuthResult(ar);
        } catch (ProtocolFormatException e) {
            throw new AssertionError("request-based OK AuthResult must parse", e);
        }
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertTrue(ClientState.isAuthenticated());
        assertNull(ClientState.challenge);
        assertFalse(ClientState.interactionLocked());
    }

    @Test
    void invalidOkAuthResultShapesAreStillRejected() {
        // action=0 with a NON-zero requestId is not a valid request echo nor the proactive form.
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 42L, 0, 0xFF, 0L, 0L, 1)),
                "action=0 + requestId!=0 + authMethod must stay malformed");
        // OK authMethod=0 is only allowed for register-only (action=2), not action=0.
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, 0)),
                "OK authMethod=0 action=0 must stay malformed");
        // OK remainingAttempts must stay 0xFF.
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 0, 3, 0L, 0L, 1)),
                "OK remainingAttempts!=0xFF must stay malformed");
        // Non-OK frames may not carry an authMethod.
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 1, 2, 0L, 0L, 1)),
                "non-OK authMethod must stay 0");
    }
}
