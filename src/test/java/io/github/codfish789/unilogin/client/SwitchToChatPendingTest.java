package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Regression: clicking "Switch to chat" while a GUI login AuthSubmit is in flight must be
 * ignored. Clearing pendingRequestId / closing the GUI here made the client drop the later
 * successful AuthResult while the server still became authenticated, leaving the player
 * locally locked (challenge != null, authenticated == false, mode CHAT, no GUI/HUD).
 */
public class SwitchToChatPendingTest {

    private File configFile;

    @Before
    public void before() {
        File dir = new File("build/test-db");
        dir.mkdirs();
        configFile = new File(dir, "switch-to-chat-pending-" + System.nanoTime() + ".json");
        ClientRuntime.configFileOverride = configFile;
        ClientRuntime.resetForNewSession();
        ClientRuntime.pendingRequestId = 0L;
        ClientRuntime.pendingAction = 0;
        ClientRuntime.lastUiMode = null;
    }

    @After
    public void after() {
        ClientRuntime.pendingRequestId = 0L;
        ClientRuntime.pendingAction = 0;
        ClientRuntime.lastUiMode = null;
        ClientRuntime.resetForNewSession();
        ClientRuntime.configFileOverride = null;
        if (configFile != null) {
            configFile.delete();
        }
    }

    @Test
    public void switchToChatIsIgnoredWhileSubmitIsInFlight() {
        ClientRuntime.pendingRequestId = 42L;
        ClientRuntime.pendingAction = Frames.ACTION_LOGIN;
        ClientRuntime.mode = Frames.UI_GUI;
        ClientRuntime.guiOpen = true;
        ClientRuntime.guiShown = true;
        ClientRuntime.holding = true;
        ClientRuntime.lastUiMode = "GUI";

        ClientRuntime.switchToChat();

        assertEquals("in-flight request id must survive", 42L, ClientRuntime.pendingRequestId);
        assertEquals("pending action must survive", Frames.ACTION_LOGIN, ClientRuntime.pendingAction);
        assertEquals("mode must stay GUI", Frames.UI_GUI, ClientRuntime.mode);
        assertEquals("lastUiMode must not be switched to CHAT", "GUI", ClientRuntime.lastUiMode);
        assertTrue("GUI must stay open", ClientRuntime.guiOpen);
        assertTrue("guiShown must stay true", ClientRuntime.guiShown);
    }

    @Test
    public void switchToChatStillWorksWhenNoSubmitIsInFlight() {
        ClientRuntime.lastUiMode = "GUI";

        ClientRuntime.switchToChat();

        assertEquals("no pending request: switch proceeds", 0L, ClientRuntime.pendingRequestId);
        assertEquals("mode becomes CHAT", Frames.UI_CHAT, ClientRuntime.mode);
        assertEquals("persisted preference records CHAT", "CHAT", ClientRuntime.lastUiMode);
        assertFalse("guiOpen cleared", ClientRuntime.guiOpen);
    }
}
