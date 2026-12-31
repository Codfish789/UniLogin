package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.screen.Screen;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Client-side policy invariants for the Fabric 1.13.2 client layer:
 * <ul>
 *   <li>the local interaction/movement lock is only active while a Challenge is held and the
 *       session is neither authenticated nor incompatible/disconnected;</li>
 *   <li>GUI-mode popup prevention: the UniLogin screen is allowed, pause/inventory/other popups
 *       and ESC-closing are blocked; CHAT mode and authenticated sessions keep vanilla screens;</li>
 *   <li>disconnect/kick cleanup resets every connection-scoped field (helloSent!) so the next
 *       Challenge re-sends ClientHello with the new hello locale / /login gui capability.</li>
 * </ul>
 */
class ClientRuntimePolicyTest {
    /** Minimal Screen subclass standing in for a pause-menu / inventory / other popup. */
    static final class DummyScreen extends Screen {
    }

    private static Messages.Challenge challenge() {
        return new Messages.Challenge(new byte[16], new byte[8], Protocol.UI_MODE_GUI, 60, 60, 3, 6, 64,
                ".*", "Login", "Welcome");
    }

    @BeforeEach
    void clean() {
        ClientState.reset();
    }

    @AfterEach
    void cleanup() {
        ClientState.reset();
    }

    @Test
    void interactionLockedRequiresChallengeAndUnauthenticatedPhase() {
        assertFalse(ClientState.interactionLocked(), "no challenge => not locked");
        ClientState.challenge = challenge();
        ClientState.phase = ClientState.Phase.CHALLENGE_READY;
        assertTrue(ClientState.interactionLocked(), "pending challenge => local lock active");
        ClientState.phase = ClientState.Phase.GUI_OPEN;
        assertTrue(ClientState.interactionLocked());
        ClientState.phase = ClientState.Phase.SUBMITTING;
        assertTrue(ClientState.interactionLocked());
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        assertTrue(ClientState.interactionLocked());
        for (ClientState.Phase p : new ClientState.Phase[]{ClientState.Phase.AUTHENTICATED,
                ClientState.Phase.INCOMPATIBLE, ClientState.Phase.DISCONNECTED}) {
            ClientState.phase = p;
            assertFalse(ClientState.interactionLocked(), "lock must be released for " + p);
        }
    }

    @Test
    void lockedGuiModeBlocksPauseAndOtherPopupsButAllowsLoginScreen() {
        ClientState.challenge = challenge();
        ClientState.phase = ClientState.Phase.GUI_OPEN;
        ClientState.serverMode = Protocol.UI_MODE_GUI;

        assertTrue(ClientRuntime.shouldAllowScreen(new GuiUniLogin()), "UniLogin GUI is allowed");
        assertFalse(ClientRuntime.shouldAllowScreen(new DummyScreen()),
                "pause menu / inventory / other popups are blocked while locked in GUI mode");
        assertFalse(ClientRuntime.shouldAllowScreen(null),
                "ESC-close (setScreen(null)) is blocked in GUI mode; only CHAT/auth/disconnect may close");
    }

    @Test
    void chatModeAndAuthenticatedKeepVanillaScreens() {
        ClientState.challenge = challenge();
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.serverMode = Protocol.UI_MODE_CHAT;
        assertTrue(ClientRuntime.shouldAllowScreen(null), "CHAT mode may close the GUI");
        assertTrue(ClientRuntime.shouldAllowScreen(new DummyScreen()), "CHAT mode keeps vanilla screens");

        ClientState.phase = ClientState.Phase.AUTHENTICATED;
        ClientState.serverMode = Protocol.UI_MODE_GUI;
        assertTrue(ClientRuntime.shouldAllowScreen(new DummyScreen()), "authenticated session: all screens allowed");
        assertTrue(ClientRuntime.shouldAllowScreen(null));

        ClientState.reset();
        assertTrue(ClientRuntime.shouldAllowScreen(new DummyScreen()), "no challenge: vanilla behaviour");
    }

    @Test
    void disconnectCleanupResetsAllConnectionScopedState() {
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
        ClientState.challenge = challenge();

        ClientRuntime.onConnectionClosed();

        assertEquals(ClientState.Phase.DISCONNECTED, ClientState.phase);
        assertFalse(ClientState.helloSent, "helloSent cleared: the next Challenge re-sends ClientHello");
        assertNull(ClientState.challenge);
        assertEquals(Protocol.FORM_LOGIN, ClientState.form);
        assertEquals(0, ClientState.serverMode);
        assertEquals(0L, ClientState.deadline);
        assertEquals(0, ClientState.remainingAttempts);
        assertEquals(0L, ClientState.retryUntil);
        assertNull(ClientState.errorKey);
        assertNull(ClientState.noticeKey);
        assertEquals(0L, ClientState.pendingId);
        assertEquals(0L, ClientState.pendingSince);
        assertNull(ClientState.serverTitle);
        assertNull(ClientState.serverWelcome);
        assertFalse(ClientState.interactionLocked(), "lock released after disconnect");
    }
}
