package io.github.codfish789.unilogin.client;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Regression: lastUiMode is the persisted client.json preference that feeds
 * ClientHello.preferredUiMode. resetForNewSession() runs on every connection / on the first
 * main-menu tick; it must keep the preference so AUTO mode still learns the player's last
 * choice (1.10.2/1.11.2 previously cleared it, so ClientHello always sent "no preference").
 */
public class LastUiModePreferenceTest {

    @After
    public void after() {
        ClientRuntime.lastUiMode = null;
        ClientRuntime.resetForNewSession();
    }

    @Test
    public void resetForNewSessionKeepsPersistedLastUiModePreference() {
        ClientRuntime.lastUiMode = "CHAT";
        ClientRuntime.resetForNewSession();
        assertEquals("lastUiMode is a persisted client.json preference, not per-connection state",
                "CHAT", ClientRuntime.lastUiMode);
        assertFalse("a persisted preference alone must not be treated as dirty per-connection state",
                ClientRuntime.needsResetWhenLeavingWorld());
    }
}
