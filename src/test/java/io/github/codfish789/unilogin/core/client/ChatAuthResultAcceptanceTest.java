package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;
import io.github.codfish789.unilogin.core.protocol.ResultCode;

/**
 * task-157 / task-175: a chat-command / auto-login success is a server-initiated proactive
 * AuthResult {action=0, requestId=0, code=OK, remaining=0xFF, authMethod=1..4} (contract §3.4).
 * The Java client parser used to reject that shape ("OK with authMethod requires login/register
 * action") so onAuthResult was never reached → ClientState stuck in CHAT_MODE / authPending=true /
 * local interaction lock held even after the server authenticated the player. Raw tests used a
 * Node parser, so only a real Forge client exposed it.
 */
final class ChatAuthResultAcceptanceTest {
    @Test
    void proactiveChatAuthOkParsesAndUnlocksForAllAuthMethods() throws Exception {
        for (int method = 1; method <= 4; method++) {
            byte[] frame = ProtocolCodec.authResult(0, 0L, ResultCode.OK, 0xFF, 0L, 0L, method);
            Messages.AuthResult ar = ProtocolCodec.parseAuthResult(frame);
            assertEquals(0, ar.action, "proactive OK action=0");
            assertEquals(0L, ar.requestId, "proactive OK requestId=0");
            assertEquals(ResultCode.OK, ar.code);
            assertEquals(0xFF, ar.remainingAttempts);
            assertEquals(method, ar.authMethod);
            assertTrue(ClientViewPolicy.authResultAccepted(ar.action, ar.requestId, ar.code, ar.authMethod, 0L),
                    "proactive OK accepted for authMethod=" + method);
            // onAuthResult sets phase=AUTHENTICATED, authPending=false for code=OK + authMethod 1..4.
            assertFalse(ClientViewPolicy.interactionLocked(false, true, false, false),
                    "local interaction lock (and MovementInputUpdateEvent freeze) must be released after proactive OK");
        }
    }

    @Test
    void requestBasedGuiAuthStillParsesAndRequiresMatchingPendingId() throws Exception {
        long rid = 0x1122334455667788L;
        for (int method = 1; method <= 4; method++) {
            Messages.AuthResult ar = ProtocolCodec.parseAuthResult(
                    ProtocolCodec.authResult(Protocol.ACTION_LOGIN, rid, ResultCode.OK, 0xFF, 0L, 0L, method));
            assertEquals(Protocol.ACTION_LOGIN, ar.action);
            assertEquals(rid, ar.requestId);
            assertTrue(ClientViewPolicy.authResultAccepted(ar.action, ar.requestId, ar.code, ar.authMethod, rid),
                    "request-based GUI auth matches pending request id");
            assertFalse(ClientViewPolicy.authResultAccepted(ar.action, ar.requestId, ar.code, ar.authMethod, rid + 1),
                    "a response for another request id must not authenticate this pending request");
            assertFalse(ClientViewPolicy.authResultAccepted(ar.action, ar.requestId, ar.code, ar.authMethod, 0L),
                    "request-based auth is not a proactive OK");
        }
        Messages.AuthResult reg = ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(Protocol.ACTION_REGISTER, rid, ResultCode.OK, 0xFF, 0L, 0L, 1));
        assertEquals(Protocol.ACTION_REGISTER, reg.action);
        assertTrue(ClientViewPolicy.authResultAccepted(reg.action, reg.requestId, reg.code, reg.authMethod, rid));
    }

    @Test
    void malformedAuthResultShapesAreStillRejected() {
        // action=0 + non-zero requestId + authMethod=1 is not a proactive OK and not a valid request echo
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 7L, ResultCode.OK, 0xFF, 0L, 0L, 1)));
        // OK authMethod=0 is only the register-without-auto-login response (action=REGISTER)
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 0L, ResultCode.OK, 0xFF, 0L, 0L, 0)));
        // OK must keep remainingAttempts=0xFF
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 0L, ResultCode.OK, 3, 0L, 0L, 1)));
        // non-OK must have authMethod=0
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 0L, ResultCode.ERR_INVALID_PASSWORD, 2, 0L, 0L, 1)));
        // unknown action / authMethod outside 1..4 remain rejected
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(3, 0L, ResultCode.OK, 0xFF, 0L, 0L, 1)));
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 0L, ResultCode.OK, 0xFF, 0L, 0L, 5)));
    }
}
