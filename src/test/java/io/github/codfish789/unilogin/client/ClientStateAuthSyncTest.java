package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.password.PasswordPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * task-173 real-client probe regressions (1.13.2-Fabric).
 *
 * <p>1. CHAT command auth ({@code /register <pw> <confirm>}, {@code /login <pw>}): per PROTOCOL
 * §6.8/§3.4 the server-initiated proactive OK notification is {@code action=0, requestId=0,
 * code=0, remainingAttempts=0xFF, retryAfterMs=0, banRemainingMs=0, authMethod=1..4}. The 1.13.2
 * {@code ProtocolCodec.parseAuthResult} used to reject {@code action=0} with {@code authMethod>=1}
 * ("OK with authMethod requires login/register action") — so a successful chat-command auth was
 * dropped by the client codec: the server authenticated (chat "Registration successful") while
 * {@code ClientState.phase} stayed CHALLENGE_READY and the local movement lock never released
 * (reproduced in the real 1.13.2 client). Fix: the codec accepts the proactive OK shape
 * ({@code requestId==0 && action==0}) alongside the AuthSubmit echo; the server wire shape stays
 * action=0/rid=0 (required for cross-loader chat-auth compatibility).</p>
 *
 * <p>2. After {@code /logout} the server re-locks and sends a fresh Challenge while the client is
 * still {@code AUTHENTICATED}. {@code onChallenge} kept the AUTHENTICATED phase (old
 * {@code if (phase != Phase.AUTHENTICATED)} guard), so the local lock and GUI never re-engaged.
 * A Challenge while AUTHENTICATED is exactly the REAUTH-after-logout episode -> CHALLENGE_READY.</p>
 */
class ClientStateAuthSyncTest {
    @BeforeEach
    void reset() {
        ClientState.reset();
    }

    private static void lockedAs(int form) {
        ClientState.reset();
        ClientState.phase = ClientState.Phase.CHALLENGE_READY;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_CHAT;
        ClientState.form = form;
        ClientState.challenge = challenge();
    }

    private static io.github.codfish789.unilogin.core.protocol.Messages.Challenge challenge() {
        try {
            return ProtocolCodec.parseChallenge(ProtocolCodec.challenge(new byte[16], rsaDer(),
                    Protocol.UI_MODE_GUI, 120, 60, 3, 6, 64, PasswordPolicy.DEFAULT_REGEX, "Register", "Welcome"));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] rsaDer() {
        try {
            java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            return g.generateKeyPair().getPublic().getEncoded();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void authResult(int action, long rid, int code, int authMethod) {
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT,
                ProtocolCodec.authResult(action, rid, code, 0xFF, 0L, 0L, authMethod));
    }

    private static void assertStillLocked() {
        assertFalse(ClientState.isAuthenticated(), "must not be authenticated");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
        assertTrue(ClientState.interactionLocked(), "local lock must stay engaged");
    }

    @Test
    void contractProactiveOkAfterChatRegisterAuthenticatesAndReleasesLock() {
        lockedAs(Protocol.FORM_REGISTER);
        assertTrue(ClientState.interactionLocked(), "precondition: locked before the AuthResult");

        // PROTOCOL §6.8 proactive OK: action=0, requestId=0, code=0, remaining=0xFF, authMethod=1
        authResult(0, 0L, 0, 1);

        assertTrue(ClientState.isAuthenticated(), "chat /register proactive OK -> AUTHENTICATED");
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertFalse(ClientState.helloSent, "helloSent reset for the next connection/episode");
        assertNull(ClientState.challenge, "challenge cleared");
        assertFalse(ClientState.interactionLocked(), "local interaction/movement lock released");
    }

    @Test
    void contractProactiveOkAfterChatLoginAuthenticatesAndReleasesLock() {
        lockedAs(Protocol.FORM_LOGIN);

        authResult(0, 0L, 0, 1);

        assertTrue(ClientState.isAuthenticated(), "chat /login (/l) proactive OK -> AUTHENTICATED");
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertFalse(ClientState.interactionLocked(), "local lock released after chat login");
        assertNull(ClientState.challenge);
    }

    @Test
    void codecAcceptsContractProactiveOkShape() throws Exception {
        // Must parse: action=0, requestId=0, code=0, remaining=0xFF, retry=0, ban=0, authMethod 1..4.
        io.github.codfish789.unilogin.core.protocol.Messages.AuthResult ar =
                ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, 1));
        assertEquals(0, ar.action);
        assertEquals(0L, ar.requestId);
        assertEquals(0, ar.code);
        assertEquals(1, ar.authMethod);
        // Other authMethod values 2..4 are also valid proactive OK shapes.
        ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, 4));
    }

    @Test
    void nonContractProactiveShapesRemainRejectedOrIgnored() {
        // action=1/2 with requestId=0 is NOT the proactive OK shape (§3.4: rid==0 => action==0);
        // the client ignores it (after the rework the server never sends this).
        lockedAs(Protocol.FORM_LOGIN);
        authResult(Protocol.ACTION_LOGIN, 0L, 0, 1);
        assertStillLocked();
        lockedAs(Protocol.FORM_REGISTER);
        authResult(Protocol.ACTION_REGISTER, 0L, 0, 1);
        assertStillLocked();

        // action=0 with a non-zero requestId is malformed (rid!=0 must echo the pending submit).
        lockedAs(Protocol.FORM_LOGIN);
        authResult(0, 77L, 0, 1);
        assertStillLocked();

        // unknown action -> malformed
        lockedAs(Protocol.FORM_LOGIN);
        authResult(3, 0L, 0, 1);
        assertStillLocked();

        // authMethod out of range -> malformed
        lockedAs(Protocol.FORM_LOGIN);
        authResult(0, 0L, 0, 9);
        assertStillLocked();

        // non-OK code with authMethod != 0 -> malformed
        lockedAs(Protocol.FORM_LOGIN);
        authResult(0, 0L, 1, 1);
        assertStillLocked();

        // mismatched non-zero rid -> ignored
        lockedAs(Protocol.FORM_LOGIN);
        authResult(Protocol.ACTION_LOGIN, 77L, 0, 1);
        assertStillLocked();
    }

    @Test
    void codecRejectsMalformedAuthResultShapes() {
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 5L, 0, 0xFF, 0L, 0L, 1)),
                "proactive OK with non-zero requestId must stay malformed");
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(3, 0L, 0, 0xFF, 0L, 0L, 1)),
                "unknown action must stay malformed");
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, 9)),
                "authMethod > 4 must stay malformed");
        assertThrows(ProtocolFormatException.class,
                () -> ProtocolCodec.parseAuthResult(ProtocolCodec.authResult(0, 0L, 0, 0xFE, 0L, 0L, 1)),
                "OK remainingAttempts must be 0xFF");
    }

    @Test
    void guiSubmitPendingRequestPathStillWorks() {
        lockedAs(Protocol.FORM_REGISTER);
        ClientState.pendingId = 42L;
        ClientState.pendingSince = System.currentTimeMillis();
        authResult(Protocol.ACTION_REGISTER, 42L, 0, 1);
        assertTrue(ClientState.isAuthenticated(), "GUI submit (pending rid, action echo) still authenticates");
        assertEquals(0L, ClientState.pendingId, "pending id cleared");
        assertFalse(ClientState.interactionLocked());

        // login echo path
        lockedAs(Protocol.FORM_LOGIN);
        ClientState.pendingId = 43L;
        authResult(Protocol.ACTION_LOGIN, 43L, 0, 1);
        assertTrue(ClientState.isAuthenticated(), "GUI submit LOGIN echo still authenticates");
    }

    @Test
    void registerOnlyAuthMethodZeroStillNotAuthenticated() {
        // §6.8 REGISTER-only success: action=2, requestId echo, code=0, authMethod=0 -> not logged in.
        lockedAs(Protocol.FORM_REGISTER);
        ClientState.pendingId = 55L;
        authResult(Protocol.ACTION_REGISTER, 55L, 0, 0);
        assertFalse(ClientState.isAuthenticated(), "authMethod=0 register-only success must not authenticate");
        assertEquals(Protocol.FORM_LOGIN, ClientState.form, "form switches to LOGIN for the next challenge");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
    }

    @Test
    void malformedWhitelistCannotTriggerRelock() {
        ClientState.phase = ClientState.Phase.AUTHENTICATED;
        byte[] invalid = ProtocolCodec.challenge(new byte[16], rsaDer(),
                Protocol.UI_MODE_GUI, 120, 60, 3, 6, 64, ".*", "Login", "Welcome");
        assertThrows(ProtocolFormatException.class, () -> ProtocolCodec.parseChallenge(invalid));
        ClientState.onServerFrame(Protocol.S2C_AUTH_CHALLENGE, invalid);
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertNull(ClientState.challenge);
        assertFalse(ClientState.interactionLocked());
    }

    @Test
    void relockChallengeWhileAuthenticatedReturnsToLocked() {
        ClientState.reset();
        ClientState.phase = ClientState.Phase.AUTHENTICATED;
        ClientState.helloSent = false;
        ClientState.serverMode = Protocol.UI_MODE_GUI;
        ClientState.challenge = null;
        assertFalse(ClientState.interactionLocked(), "precondition: authenticated => not locked");

        // server relock after /logout: fresh Challenge frame
        ClientState.onServerFrame(Protocol.S2C_AUTH_CHALLENGE, ProtocolCodec.challenge(new byte[16], rsaDer(),
                Protocol.UI_MODE_GUI, 120, 60, 3, 6, 64, PasswordPolicy.DEFAULT_REGEX, "Login", "Welcome"));

        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase,
                "/logout Challenge while AUTHENTICATED -> CHALLENGE_READY (fresh re-auth episode)");
        assertTrue(ClientState.interactionLocked(), "local lock re-engaged after /logout relock");
        assertTrue(ClientState.challenge != null, "new challenge stored");
        assertTrue(ClientState.deadline > 0L, "fresh auth deadline adopted for the re-auth episode");
    }
}
