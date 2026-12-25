package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;

import java.util.Collections;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * task-88: when the server kicks a locked CHAT player on the 3rd wrong password (or on
 * timeout/ban), Frames.Kick races the vanilla disconnect packet and may never be processed
 * before the channel closes. The GuiDisconnected/network-disconnect cleanup must leave no
 * stale HUD/lock state (hudEnabled=false, challenge=null, kickPending=true,
 * isLocallyLocked()=false), and a later connect must start clean.
 */
public class ClientDisconnectStateTest {

    @Test
    public void disconnectScreenClearsHudAndLocalLockState() {
        ClientRuntime.hudEnabled = true;
        ClientRuntime.kickPending = false;
        ClientRuntime.holding = true;
        ClientRuntime.guiOpen = true;
        ClientRuntime.guiShown = true;
        ClientRuntime.authenticated = false;
        ClientRuntime.incompatible = true;
        ClientRuntime.mode = Frames.UI_CHAT;
        ClientRuntime.form = Frames.FORM_LOGIN;
        ClientRuntime.pendingRequestId = 7;
        ClientRuntime.retryUntil = 1234;
        ClientRuntime.errorKey = "unilogin.error.invalid_password";
        assertTrue(ClientRuntime.isLocallyLocked() == false); // challenge is null in this pure test

        ClientRuntime.onDisconnectedScreen();

        assertFalse("hudEnabled must be cleared on disconnect", ClientRuntime.hudEnabled);
        assertNull("challenge must be cleared on disconnect", ClientRuntime.challenge);
        assertTrue("kickPending must be set on disconnect", ClientRuntime.kickPending);
        assertFalse("holding must be cleared", ClientRuntime.holding);
        assertFalse("guiOpen must be cleared", ClientRuntime.guiOpen);
        assertFalse("guiShown must be cleared", ClientRuntime.guiShown);
        assertFalse("incompatible must be cleared", ClientRuntime.incompatible);
        assertEquals(0, ClientRuntime.mode);
        assertEquals(0, ClientRuntime.pendingRequestId);
        assertEquals(0L, ClientRuntime.retryUntil);
        assertNull(ClientRuntime.errorKey);
        assertFalse("no local lock remains after disconnect", ClientRuntime.isLocallyLocked());
        // shouldShowHud only needs hudEnabled true; it must stay false even without a screen.
        assertFalse(ClientRuntime.hudEnabled);

        // A later connection start (FML ClientConnectedToServerEvent) resets the stale
        // kickPending flag so normal frames/Challenge handling works again.
        ClientRuntime.onNetworkConnected();
        assertFalse("new connection must not stay kickPending", ClientRuntime.kickPending);
        assertNull(ClientRuntime.challenge);
        assertFalse(ClientRuntime.hudEnabled);
        assertTrue("next join arms holding as before", ClientRuntime.holding);
    }

    @Test
    public void kickThenMainMenuReconnectResetsHelloSentAndAllUiState() {
        // task-123 supplemental (1.8.9 same-origin bug): after a kick, returning to the main
        // menu and reconnecting in the SAME JVM must reset helloSent so the new session sends
        // ClientHello again (otherwise /login gui is rejected and the hello locale is never
        // applied). Simulate an authenticated-era CHAT session state left by the server kick,
        // then the FML reconnect event.
        ClientRuntime.helloSent = true;
        ClientRuntime.mode = Frames.UI_CHAT;
        ClientRuntime.hudEnabled = true;
        ClientRuntime.holding = true;
        ClientRuntime.guiOpen = true;
        ClientRuntime.guiShown = true;
        ClientRuntime.authenticated = false;
        ClientRuntime.kickPending = false;
        ClientRuntime.incompatible = true;
        ClientRuntime.form = Frames.FORM_REGISTER;
        ClientRuntime.pendingRequestId = 9;
        ClientRuntime.retryUntil = 555;
        ClientRuntime.errorKey = "unilogin.error.invalid_password";
        ClientRuntime.errorPh = Collections.singletonMap("minutes", "1");

        // Kick / disconnect cleanup + main-menu reset + new connection start (FML event).
        ClientRuntime.onDisconnectedScreen();
        ClientRuntime.onNetworkConnected();

        assertFalse("helloSent must be reset so the new session sends ClientHello", ClientRuntime.helloSent);
        assertFalse("kickPending must be cleared on the new connection", ClientRuntime.kickPending);
        assertFalse("HUD must be off before the new session's server hint", ClientRuntime.hudEnabled);
        assertNull("old Challenge must be gone", ClientRuntime.challenge);
        assertEquals("mode must start UNKNOWN", 0, ClientRuntime.mode);
        assertFalse("authenticated must not leak across sessions", ClientRuntime.authenticated);
        assertFalse("incompatible must not leak across sessions", ClientRuntime.incompatible);
        assertFalse("guiOpen must be false", ClientRuntime.guiOpen);
        assertFalse("guiShown must be false", ClientRuntime.guiShown);
        assertEquals("pendingRequestId must be reset", 0, ClientRuntime.pendingRequestId);
        assertEquals("retryUntil must be reset", 0L, ClientRuntime.retryUntil);
        assertNull("errorKey must be reset", ClientRuntime.errorKey);
        assertTrue("errorPh must be cleared", ClientRuntime.errorPh.isEmpty());
        assertEquals("form must start at LOGIN until the server hint says otherwise",
                Frames.FORM_LOGIN, ClientRuntime.form);
        assertTrue("holding is armed for the next join as before", ClientRuntime.holding);
        assertFalse("no local lock before Challenge", ClientRuntime.isLocallyLocked());
        assertFalse("no HUD before server hint", ClientRuntime.hudEnabled);
    }
}
