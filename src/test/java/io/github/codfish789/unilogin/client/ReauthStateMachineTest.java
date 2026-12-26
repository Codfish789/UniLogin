package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * P1 task-206: old Forge ClientState reauth state machine. A new Challenge while AUTHENTICATED is
 * a reauth episode (server /logout, /unregister). The old onChallenge guard kept phase=
 * AUTHENTICATED -> interactionLocked() stayed false and onOpenGui returned early; /login gui never
 * opened after /logout. Mirror of 1.13.2 task-159 / 1.20.1 task-189.
 */
class ReauthStateMachineTest {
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

    private static void invoke(String name, Class<?> type, Object arg) {
        try {
            Method m = ClientState.class.getDeclaredMethod(name, type);
            m.setAccessible(true);
            m.invoke(null, arg);
        } catch (InvocationTargetException e) {
            throw new AssertionError(name + " threw " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void onChallenge() {
        invoke("onChallenge", Messages.Challenge.class, challenge());
    }

    private static void onModeState(int mode, int guiOpen) {
        invoke("onModeState", Messages.ModeState.class, new Messages.ModeState(mode, guiOpen, 0, 60));
    }

    private static void onAuthResult(Messages.AuthResult ar) {
        invoke("onAuthResult", Messages.AuthResult.class, ar);
    }

    /** onOpenGui sets phase=GUI_OPEN before touching Minecraft; the client call may throw absent a client. */
    private static void onOpenGui() {
        try {
            Method m = ClientState.class.getDeclaredMethod("onOpenGui", Messages.OpenGui.class);
            m.setAccessible(true);
            m.invoke(null, new Messages.OpenGui(Protocol.FORM_LOGIN, 60, 0));
        } catch (InvocationTargetException e) {
            // unit test has no Minecraft client instance; phase was already set to GUI_OPEN
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void seedAuthenticated() {
        ClientState.reset();
        ClientState.phase = ClientState.Phase.AUTHENTICATED;
        ClientState.challenge = null;
        ClientState.helloSent = false;
        ClientState.remainingAttempts = 0xFF;
        ClientState.form = Protocol.FORM_LOGIN;
        ClientState.pendingId = 0;
        assertFalse(ClientState.interactionLocked(), "precondition: authenticated session is not interaction-locked");
    }

    @Test
    void reauthChallengeMovesAuthenticatedToChallengeReadyAndRelocks() {
        seedAuthenticated();
        onChallenge();
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase,
                "new Challenge while AUTHENTICATED (after /logout) must enter CHALLENGE_READY");
        assertNotNull(ClientState.challenge, "new reauth Challenge retained for OpenGui/AuthResult");
        assertTrue(ClientState.interactionLocked(), "local interaction lock must be re-armed after /logout");
        assertTrue(ClientState.canOpenGui(), "onOpenGui must be allowed after reauth Challenge");
        assertTrue(ClientState.helloSent, "helloSent=false after auth success -> onChallenge resends ClientHello");
        assertEquals(3, ClientState.remainingAttempts, "new Challenge restores real attempts");
    }

    @Test
    void reauthClearsPendingGuiSubmissionAndKeepsHelloFlagSemantics() {
        seedAuthenticated();
        ClientState.pendingId = 0x1234L;
        ClientState.helloSent = true;
        onChallenge();
        assertEquals(0L, ClientState.pendingId, "reauth Challenge invalidates any pending GUI submit token");
        assertTrue(ClientState.helloSent, "helloSent=true on an already-hellod connection stays true");
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase);
    }

    @Test
    void reauthModeStateReachesChatAndGuiModesAfterChallenge() {
        seedAuthenticated();
        onChallenge();
        onModeState(Protocol.UI_MODE_CHAT, 0);
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase,
                "after reauth Challenge, ModeState(CHAT) must move to CHAT_MODE");
        assertTrue(ClientState.interactionLocked());
        assertTrue(ClientState.canOpenGui(), "chat-mode reauth can still open GUI via /login gui");

        seedAuthenticated();
        onChallenge();
        onModeState(Protocol.UI_MODE_GUI, 1);
        assertEquals(ClientState.Phase.CHALLENGE_READY, ClientState.phase,
                "GUI mode keeps CHALLENGE_READY until OpenGui");
        assertTrue(ClientState.canOpenGui(), "GUI-mode reauth OpenGui is allowed");
    }

    @Test
    void incompatibleIsNeverDowngradedByModeState() {
        ClientState.reset();
        ClientState.phase = ClientState.Phase.INCOMPATIBLE;
        onModeState(Protocol.UI_MODE_CHAT, 1);
        assertEquals(ClientState.Phase.INCOMPATIBLE, ClientState.phase);
    }

    @Test
    void openGuiAfterReauthIsAcceptedAndSetsGuiOpen() {
        seedAuthenticated();
        assertFalse(ClientState.canOpenGui(), "authenticated + no challenge -> GUI suppressed");
        onChallenge();
        assertTrue(ClientState.canOpenGui(), "reauth Challenge allows OpenGui");
        onOpenGui();
        assertEquals(ClientState.Phase.GUI_OPEN, ClientState.phase,
                "onOpenGui after reauth must pass the old AUTHENTICATED early-return and set GUI_OPEN");
        assertTrue(ClientState.interactionLocked());
    }

    @Test
    void reauthChatLoginAndProactiveOkReauthenticates() throws Exception {
        seedAuthenticated();
        onChallenge();
        // chat /login or /l success sends the proactive OK (requestId=0, action=0, authMethod=1)
        Messages.AuthResult ar = ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(0, 0L, 0, 0xFF, 0L, 0L, Protocol.AUTH_METHOD_PASSWORD));
        onAuthResult(ar);
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase);
        assertNull(ClientState.challenge, "challenge cleared after successful reauth chat login");
        assertFalse(ClientState.interactionLocked(), "local lock released again after reauth success");
    }

    @Test
    void reauthGuiPendingRequestBasedAuthResultReauthenticates() throws Exception {
        seedAuthenticated();
        onChallenge();
        onModeState(Protocol.UI_MODE_GUI, 1);
        onOpenGui();
        ClientState.pendingId = 0x1234L;
        ClientState.phase = ClientState.Phase.SUBMITTING;
        Messages.AuthResult ar = ProtocolCodec.parseAuthResult(
                ProtocolCodec.authResult(Protocol.ACTION_LOGIN, 0x1234L, 0, 0xFF, 0L, 0L,
                        Protocol.AUTH_METHOD_PASSWORD));
        onAuthResult(ar);
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase,
                "request-based GUI AuthResult after reauth must authenticate");
        assertEquals(0L, ClientState.pendingId);
        assertNull(ClientState.challenge);
        assertFalse(ClientState.interactionLocked());
    }
}
