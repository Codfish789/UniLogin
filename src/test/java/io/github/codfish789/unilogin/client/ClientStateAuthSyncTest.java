package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * task-173 real-client probe regressions (1.13.2-Fabric):
 *
 * <p>1. CHAT command auth ({@code /register <pw> <confirm>}, {@code /login <pw>}) is submitted with
 * {@code requestId=0} and {@code action=ACTION_LOGIN(1)} / {@code ACTION_REGISTER(2)}
 * ({@code AuthManager.submitCommandAuth -> submitBusiness(..., 0L, action, ...)}). The old
 * proactive branch in {@code onAuthResult} only accepted {@code action==0}, so the AuthResult OK
 * of a successful chat-command auth was ignored: the server authenticated (chat
 * "Registration successful") while {@code ClientState.phase} stayed {@code CHALLENGE_READY} and
 * the local movement lock never released (real 1.13.2 client probe reproduced this).</p>
 *
 * <p>2. After {@code /logout} the server re-locks and sends a fresh Challenge while the client is
 * still {@code AUTHENTICATED} ({@code freshEpisode=true}). {@code onChallenge} kept the
 * AUTHENTICATED phase (old {@code if (phase != Phase.AUTHENTICATED)} guard), so the local lock and
 * GUI never re-engaged (server locked, client locally still "authenticated"). A Challenge while
 * AUTHENTICATED is exactly the REAUTH-after-logout episode -> CHALLENGE_READY.</p>
 */
class ClientStateAuthSyncTest {
    @BeforeEach
    void reset() {
        ClientState.reset();
    }

    private static void lockedInChatForRegister() {
        ClientState.reset();
        ClientState.phase = ClientState.Phase.CHALLENGE_READY;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_CHAT;
        ClientState.form = Protocol.FORM_REGISTER;
        ClientState.challenge = challenge();
    }

    private static io.github.codfish789.unilogin.core.protocol.Messages.Challenge challenge() {
        try {
            return ProtocolCodec.parseChallenge(ProtocolCodec.challenge(new byte[16], rsaDer(),
                    Protocol.UI_MODE_GUI, 120, 60, 3, 6, 64, ".*", "Register", "Welcome"));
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

    @Test
    void chatRegisterAuthResultRid0ActionRegisterAuthenticatesAndReleasesLock() {
        ClientState.phase = ClientState.Phase.CHALLENGE_READY;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_CHAT;
        ClientState.form = Protocol.FORM_REGISTER;
        ClientState.challenge = challenge();
        assertTrue(ClientState.interactionLocked(), "precondition: locked before the AuthResult");

        authResult(Protocol.ACTION_REGISTER, 0L, 0, 1);

        assertTrue(ClientState.isAuthenticated(), "chat /register AuthResult OK (rid=0, action=2) -> AUTHENTICATED");
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertFalse(ClientState.helloSent, "helloSent reset for the next connection/episode");
        assertNull(ClientState.challenge, "challenge cleared");
        assertFalse(ClientState.interactionLocked(), "local interaction/movement lock released");
    }

    @Test
    void chatLoginAuthResultRid0ActionLoginAuthenticatesAndReleasesLock() {
        lockedInChatForRegister();
        ClientState.form = Protocol.FORM_LOGIN;
        assertTrue(ClientState.interactionLocked());

        authResult(Protocol.ACTION_LOGIN, 0L, 0, 1);

        assertTrue(ClientState.isAuthenticated(), "chat /login (/l) AuthResult OK (rid=0, action=1) -> AUTHENTICATED");
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertFalse(ClientState.interactionLocked(), "local lock released after chat login");
        assertNull(ClientState.challenge);
    }

    @Test
    void invalidProactiveShapesRemainRejected() {
        // rid=0, unknown action (3) -> ignored
        lockedInChatForRegister();
        authResult(3, 0L, 0, 1);
        assertFalse(ClientState.isAuthenticated(), "rid=0 action=3 stays rejected");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
        assertTrue(ClientState.interactionLocked());

        // rid=0, wrong authMethod -> ignored
        lockedInChatForRegister();
        authResult(Protocol.ACTION_LOGIN, 0L, 0, 9);
        assertFalse(ClientState.isAuthenticated(), "rid=0 authMethod=9 stays rejected");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);

        // rid=0, non-zero result code -> ignored (must not authenticate)
        lockedInChatForRegister();
        authResult(Protocol.ACTION_LOGIN, 0L, 1, 1);
        assertFalse(ClientState.isAuthenticated(), "rid=0 code=1 stays rejected");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
        assertTrue(ClientState.interactionLocked());

        // non-zero rid that does not match pendingId -> ignored
        lockedInChatForRegister();
        authResult(Protocol.ACTION_LOGIN, 77L, 0, 1);
        assertFalse(ClientState.isAuthenticated(), "mismatched rid stays rejected");
    }

    @Test
    void guiSubmitPendingRequestPathStillWorks() {
        lockedInChatForRegister();
        ClientState.pendingId = 42L;
        ClientState.pendingSince = System.currentTimeMillis();
        authResult(Protocol.ACTION_REGISTER, 42L, 0, 1);
        assertTrue(ClientState.isAuthenticated(), "GUI submit (pending rid) still authenticates");
        assertEquals(0L, ClientState.pendingId, "pending id cleared");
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
                Protocol.UI_MODE_GUI, 120, 60, 3, 6, 64, ".*", "Login", "Welcome"));

        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase,
                "/logout Challenge while AUTHENTICATED -> CHALLENGE_READY (fresh re-auth episode)");
        assertTrue(ClientState.interactionLocked(), "local lock re-engaged after /logout relock");
        assertTrue(ClientState.challenge != null, "new challenge stored");
        assertTrue(ClientState.deadline > 0L, "fresh auth deadline adopted for the re-auth episode");
    }
}
