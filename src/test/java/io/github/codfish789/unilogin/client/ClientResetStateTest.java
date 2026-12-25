package io.github.codfish789.unilogin.client;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Regression (2026-12-26): after a CHAT 3-wrong-password kick the server cleared
 * challenge/authenticated but left kickPending=true and helloSent=true. The old
 * "!live && (challenge != null || authenticated)" reset condition therefore skipped
 * resetForNewSession() on leaving the world, so the next connection in the same JVM sent no
 * ClientHello (server s.hello=false -> /login gui unavailable, hello locale ignored).
 */
public class ClientResetStateTest {

    @Test
    public void kickedChatSessionIsDetectedAsDirtyAndResetForNextConnection() {
        ClientRuntime.resetForNewSession();
        assertFalse("clean state needs no reset", ClientRuntime.needsResetWhenLeavingWorld());

        // State left behind by Frames.Kick in CHAT mode (challenge=null, authenticated=false).
        ClientRuntime.helloSent = true;
        ClientRuntime.kickPending = true;
        assertTrue("kicked CHAT session must reset on leaving the world", ClientRuntime.needsResetWhenLeavingWorld());

        ClientRuntime.resetForNewSession();
        assertFalse(ClientRuntime.helloSent);      // next Challenge sends ClientHello again
        assertFalse(ClientRuntime.kickPending);
        assertFalse(ClientRuntime.authenticated);
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());
    }

    @Test
    public void anyPerConnectionFlagTriggersResetOnLeave() {
        ClientRuntime.resetForNewSession();
        ClientRuntime.helloSent = true;
        assertTrue(ClientRuntime.needsResetWhenLeavingWorld());
        ClientRuntime.resetForNewSession();
        ClientRuntime.kickPending = true;
        assertTrue(ClientRuntime.needsResetWhenLeavingWorld());
        ClientRuntime.resetForNewSession();
        ClientRuntime.mode = 2;
        assertTrue(ClientRuntime.needsResetWhenLeavingWorld());
        ClientRuntime.resetForNewSession();
        ClientRuntime.guiShown = true;
        assertTrue(ClientRuntime.needsResetWhenLeavingWorld());
        ClientRuntime.resetForNewSession();
        ClientRuntime.incompatible = true;
        assertTrue(ClientRuntime.needsResetWhenLeavingWorld());
        ClientRuntime.resetForNewSession();
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());
    }
}
