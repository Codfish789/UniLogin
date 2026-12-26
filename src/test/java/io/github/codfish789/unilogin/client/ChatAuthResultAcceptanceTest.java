package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;
import io.github.codfish789.unilogin.core.protocol.ResultCode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 2026-12-26 P1 regression for the chat-command success path on Forge clients.
 *
 * <p>After a successful chat {@code /register}, {@code /login} or alias command the server sends the
 * PROACTIVE OK notification with {@code requestId == 0, action == 0, code == OK, authMethod in 1..4}
 * (PROTOCOL.md §3.4 / §6.8). {@code ProtocolCodec.parseAuthResult} used to require
 * {@code action == LOGIN|REGISTER} whenever {@code authMethod != 0}, threw on the proactive shape
 * and {@link ClientState#onServerFrame} silently dropped the frame: the client stayed in
 * CHAT_MODE / {@code authPending=true} (local lock still on, movement blocked) even though the
 * server had authenticated the player. These tests drive the real client frame path
 * ({@code parseAuthResult -> ClientState.onServerFrame -> onAuthResult}) and pin both the newly
 * accepted shape and the shapes that must stay invalid.</p>
 */
final class ChatAuthResultAcceptanceTest {
    @BeforeEach
    void resetBefore() {
        ClientState.reset();
    }

    @AfterEach
    void resetAfter() {
        ClientState.reset();
    }

    private static byte[] ok(int action, long requestId, int remainingAttempts, int authMethod) {
        return ProtocolCodec.authResult(action, requestId, ResultCode.OK, remainingAttempts, 0L, 0L, authMethod);
    }

    /** State after Chat Challenge accepted but before the chat command's proactive OK arrives. */
    private static void enterChatLocked() {
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.authPending = true;
        ClientState.helloSent = true;
        ClientState.remainingAttempts = 2;
        assertTrue(ClientState.isInteractionLocked(), "precondition: pending chat challenge must lock locally");
    }

    @Test
    void proactiveOkIsAcceptedForEveryAuthMethodAndReleasesLocalLock() throws Exception {
        for (int method = 1; method <= 4; method++) {
            ClientState.reset();
            enterChatLocked();
            byte[] frame = ok(0, 0L, 0xFF, method);

            Messages.AuthResult parsed = ProtocolCodec.parseAuthResult(frame);
            assertEquals(0, parsed.action, "proactive OK action");
            assertEquals(0L, parsed.requestId, "proactive OK requestId");
            assertEquals(ResultCode.OK, parsed.code);
            assertEquals(0xFF, parsed.remainingAttempts);
            assertEquals(method, parsed.authMethod);

            ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, frame);
            assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase,
                    "proactive OK must authenticate the client (authMethod=" + method + ")");
            assertTrue(ClientState.isAuthenticated());
            assertFalse(ClientState.isInteractionLocked(),
                    "local interaction lock must be released after proactive OK (authMethod=" + method + ")");
            assertFalse(ClientState.authPending);
            assertNull(ClientState.challenge);
        }
    }

    @Test
    void requestBasedGuiOkIsStillAccepted() {
        for (int action : new int[]{Protocol.ACTION_LOGIN, Protocol.ACTION_REGISTER}) {
            ClientState.reset();
            ClientState.phase = ClientState.Phase.GUI_OPEN;
            ClientState.authPending = true;
            long rid = 0x1122334455667788L;
            ClientState.pendingId = rid;
            assertTrue(ClientState.isInteractionLocked());

            ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, ok(action, rid, 0xFF, 1));
            assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase, "request-based GUI OK action=" + action);
            assertFalse(ClientState.isInteractionLocked());
            assertEquals(0L, ClientState.pendingId, "pending request is cleared on success");
        }
    }

    @Test
    void invalidAuthResultShapesAreStillRejected() {
        // action=0 + requestId!=0 + authMethod=1: NOT the proactive shape (rid must be 0) -> reject.
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(ok(0, 42L, 0xFF, 1)));
        // OK + authMethod=0 + action=0: registration-only shape requires action=REGISTER (2) -> reject.
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(ok(0, 0L, 0xFF, 0)));
        // OK must carry remainingAttempts=0xFF.
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(ok(0, 0L, 0xFE, 1)));
        // Non-OK results must not carry an authMethod.
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 0L, ResultCode.ERR_INVALID_PASSWORD, 2, 0L, 0L, 1)));
        // Register-only success (action=2, authMethod=0) remains valid.
        assertDoesNotThrow(() -> ProtocolCodec.parseAuthResult(ok(Protocol.ACTION_REGISTER, 0L, 0xFF, 0)));
        // Out-of-range authMethod is still rejected.
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(ok(0, 0L, 0xFF, 5)));
    }

    @Test
    void malformedShapeDoesNotAuthenticateOrReleaseTheClientLock() {
        enterChatLocked();
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, ok(0, 42L, 0xFF, 1));
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertTrue(ClientState.isInteractionLocked());
    }
}
