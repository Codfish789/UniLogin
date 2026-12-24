package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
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
}
