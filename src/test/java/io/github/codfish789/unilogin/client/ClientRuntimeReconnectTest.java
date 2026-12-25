package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * task-141 P1 regression: same-JVM reconnect after a CHAT 3-wrong-password kick / GUI
 * Disconnect / MainMenu leave must reset per-connection ClientRuntime state so the next
 * connection's first Challenge sends ClientHello again (server s.hello=true -> GUI/hello
 * locale/local lock work), while a same-connection /logout keeps helloSent=true and must NOT
 * resend ClientHello.
 *
 * <p>Uses the package-private helloWireSink test seam in ClientRuntime.sendHello so no live
 * Minecraft client/network is required; ClientEvents' FML connection hooks are invoked
 * directly with null events (their bodies only reset state).</p>
 */
public class ClientRuntimeReconnectTest {

    private final List<byte[]> hellos = new ArrayList<byte[]>();

    @Before
    public void setUp() {
        hellos.clear();
        ClientRuntime.helloWireSink = new Consumer<byte[]>() {
            @Override
            public void accept(byte[] wire) {
                hellos.add(wire.clone());
            }
        };
        ClientRuntime.lastUiMode = null;
        ClientRuntime.resetForNewSession();
    }

    @After
    public void tearDown() {
        ClientRuntime.helloWireSink = null;
        ClientRuntime.lastUiMode = null;
        ClientRuntime.resetForNewSession();
    }

    private static Frames.Challenge challenge() {
        return new Frames.Challenge(new byte[16], new byte[256], Frames.UI_GUI, 30, 60, 3, 6, 64,
                "^[A-Za-z0-9]+$", "title", "welcome");
    }

    /** Mirrors the state Frames.Kick leaves behind in CHAT mode: challenge=null, hello still sent. */
    private static void markKickedChatSession() {
        ClientRuntime.resetForNewSession();
        ClientRuntime.helloSent = true;
        ClientRuntime.kickPending = true;
        ClientRuntime.challenge = null;
        ClientRuntime.authenticated = false;
        ClientRuntime.mode = Frames.UI_CHAT;
        ClientRuntime.holding = false;
        ClientRuntime.guiShown = false;
    }

    private Frames.ClientHello decodeOnlyHello() throws Exception {
        assertEquals("exactly one ClientHello must be sent", 1, hellos.size());
        Frames.FrameMessage msg = Frames.decodeWire(hellos.get(0), Frames.MAX_INBOUND_BYTES);
        assertTrue("captured frame must be ClientHello", msg instanceof Frames.ClientHello);
        return (Frames.ClientHello) msg;
    }

    @Test
    public void kickedChatThenLeaveResetsAndFirstChallengeResendsHello() throws Exception {
        markKickedChatSession();
        assertTrue("kicked CHAT state must be detected on leaving the world",
                ClientRuntime.needsResetWhenLeavingWorld());

        // Same path as onClientTick()'s !live branch.
        if (ClientRuntime.needsResetWhenLeavingWorld()) {
            ClientRuntime.resetForNewSession();
        }
        assertFalse(ClientRuntime.helloSent);
        assertFalse(ClientRuntime.kickPending);
        assertFalse(ClientRuntime.authenticated);
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());
        assertEquals("no ClientHello before the new Challenge", 0, hellos.size());

        ClientRuntime.lastUiMode = "CHAT";
        ClientRuntime.handleChallenge(challenge());
        assertEquals("first Challenge of the reconnected session must resend ClientHello", 1, hellos.size());
        assertTrue(ClientRuntime.helloSent);
        Frames.ClientHello hello = decodeOnlyHello();
        assertNotNull(hello.locale);
        assertEquals("preferred GUI mode from lastUiMode is carried into ClientHello",
                Frames.UI_CHAT, hello.preferredUiMode);
        assertNotNull(hello.clientModVersion);

        // Challenge rotation within that same episode must NOT spam another ClientHello.
        ClientRuntime.handleChallenge(challenge());
        assertEquals("rotation in the same connection keeps helloSent=true", 1, hellos.size());
    }

    @Test
    public void fmlClientConnectedEventResetsWithoutWaitingForTick() throws Exception {
        markKickedChatSession();
        assertTrue(ClientRuntime.needsResetWhenLeavingWorld());

        new ClientEvents().onClientConnected(null);
        assertFalse("ClientConnectedToServerEvent must clear kickPending", ClientRuntime.kickPending);
        assertFalse("ClientConnectedToServerEvent must clear helloSent", ClientRuntime.helloSent);
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());

        ClientRuntime.handleChallenge(challenge());
        assertEquals("reconnect after kick must send ClientHello on the first Challenge", 1, hellos.size());
        decodeOnlyHello();
    }

    @Test
    public void sameConnectionLogoutKeepsHelloAndDoesNotResendClientHello() {
        ClientRuntime.resetForNewSession();
        ClientRuntime.helloSent = true;
        ClientRuntime.authenticated = true;
        ClientRuntime.mode = Frames.UI_CHAT;
        ClientRuntime.challenge = challenge();

        // Server re-locks this same connection after /logout: a fresh Challenge, wasAuthenticated=true.
        ClientRuntime.handleChallenge(challenge());
        assertFalse("wasAuthenticated branch clears authenticated", ClientRuntime.authenticated);
        assertTrue("helloSent must be preserved for same-connection /logout", ClientRuntime.helloSent);
        assertEquals("same-connection /logout must NOT resend ClientHello", 0, hellos.size());
        assertNotNull("new login Challenge is adopted", ClientRuntime.challenge);

        // Rotation during that re-auth episode still does not resend.
        ClientRuntime.handleChallenge(challenge());
        assertEquals(0, hellos.size());

        // Only a real leave/reconnect resets, and then the first Challenge sends hello again.
        ClientRuntime.resetForNewSession();
        assertFalse(ClientRuntime.helloSent);
        ClientRuntime.handleChallenge(challenge());
        assertEquals(1, hellos.size());
    }

    @Test
    public void guiDisconnectThenReconnectResetsAndResendsHello() throws Exception {
        ClientRuntime.resetForNewSession();
        ClientRuntime.helloSent = true;
        ClientRuntime.challenge = challenge();
        ClientRuntime.mode = Frames.UI_GUI;
        ClientRuntime.guiOpen = true;
        ClientRuntime.guiShown = true;
        ClientRuntime.holding = true;
        ClientRuntime.pendingRequestId = 77L;

        // Exact state transition of the GUI Disconnect button (minus Minecraft screen/network).
        ClientRuntime.beginLocalDisconnect();
        assertTrue(ClientRuntime.kickPending);
        assertNull(ClientRuntime.challenge);
        assertFalse(ClientRuntime.holding);
        assertTrue("helloSent stays true until the connection lifecycle resets it", ClientRuntime.helloSent);
        assertTrue("GUI Disconnect state must trigger leave reset", ClientRuntime.needsResetWhenLeavingWorld());

        new ClientEvents().onClientDisconnected(null);
        assertFalse(ClientRuntime.kickPending);
        assertFalse(ClientRuntime.helloSent);
        assertFalse(ClientRuntime.guiShown);
        assertFalse(ClientRuntime.guiOpen);
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());

        ClientRuntime.helloSent = true; // simulate previous session's hello (dirty protection check)
        ClientRuntime.kickPending = true;
        new ClientEvents().onClientConnected(null); // event alone must reset even without tick
        assertFalse(ClientRuntime.helloSent);
        assertFalse(ClientRuntime.kickPending);

        ClientRuntime.lastUiMode = "GUI";
        ClientRuntime.handleChallenge(challenge());
        assertEquals("GUI Disconnect -> reconnect must send ClientHello", 1, hellos.size());
        assertEquals(Frames.UI_GUI, decodeOnlyHello().preferredUiMode);
    }

    @Test
    public void resetClearsEveryPerConnectionFieldAndNeedsResetDetectsEach() {
        // Clean baseline after reset.
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());
        assertTrue(ClientRuntime.holding);
        assertEquals(Frames.FORM_LOGIN, ClientRuntime.form);
        assertEquals(0xFF, ClientRuntime.remainingAttempts);

        // Fields that must each trigger the tick-leave reset by themselves.
        Runnable[] dirty = new Runnable[] {
            new Runnable() { public void run() { ClientRuntime.challenge = challenge(); } },
            new Runnable() { public void run() { ClientRuntime.authDeadlineAt = 123L; } },
            new Runnable() { public void run() { ClientRuntime.helloSent = true; } },
            new Runnable() { public void run() { ClientRuntime.authenticated = true; } },
            new Runnable() { public void run() { ClientRuntime.kickPending = true; } },
            new Runnable() { public void run() { ClientRuntime.incompatible = true; } },
            new Runnable() { public void run() { ClientRuntime.mode = Frames.UI_CHAT; } },
            new Runnable() { public void run() { ClientRuntime.guiOpen = true; } },
            new Runnable() { public void run() { ClientRuntime.guiShown = true; } },
            new Runnable() { public void run() { ClientRuntime.form = Frames.FORM_REGISTER; } },
            new Runnable() { public void run() { ClientRuntime.pendingRequestId = 9L; } },
            new Runnable() { public void run() { ClientRuntime.pendingAction = Frames.ACTION_LOGIN; } },
            new Runnable() { public void run() { ClientRuntime.retryUntil = 456L; } },
            new Runnable() { public void run() { ClientRuntime.guiOpenedAt = 789L; } },
            new Runnable() { public void run() { ClientRuntime.errorKey = "unilogin.error.generic"; } },
            new Runnable() { public void run() { ClientRuntime.errorPh = Collections.singletonMap("min", "6"); } },
            new Runnable() { public void run() { ClientRuntime.remainingAttempts = 2; } },
            new Runnable() { public void run() { ClientRuntime.holding = false; } }
        };
        for (Runnable set : dirty) {
            set.run();
            assertTrue("dirty field must be detected by needsResetWhenLeavingWorld", ClientRuntime.needsResetWhenLeavingWorld());
            ClientRuntime.resetForNewSession();
            assertFalse("resetForNewSession must clear all per-connection state", ClientRuntime.needsResetWhenLeavingWorld());
        }

        // Explicit value assertions for the fields named by the hotfix.
        ClientRuntime.challenge = challenge();
        ClientRuntime.helloSent = true;
        ClientRuntime.authenticated = true;
        ClientRuntime.kickPending = true;
        ClientRuntime.mode = Frames.UI_GUI;
        ClientRuntime.guiOpen = true;
        ClientRuntime.guiShown = true;
        ClientRuntime.form = Frames.FORM_REGISTER;
        ClientRuntime.pendingRequestId = 4L;
        ClientRuntime.pendingAction = Frames.ACTION_REGISTER;
        ClientRuntime.retryUntil = 11L;
        ClientRuntime.guiOpenedAt = 12L;
        ClientRuntime.authDeadlineAt = 13L;
        ClientRuntime.remainingAttempts = 1;
        ClientRuntime.errorKey = "unilogin.gui.error.emptyPassword";
        ClientRuntime.errorPh = Collections.singletonMap("min", "6");
        ClientRuntime.holding = false;

        ClientRuntime.resetForNewSession();
        assertNull(ClientRuntime.challenge);
        assertFalse(ClientRuntime.helloSent);
        assertFalse(ClientRuntime.authenticated);
        assertFalse(ClientRuntime.kickPending);
        assertFalse(ClientRuntime.incompatible);
        assertEquals(0, ClientRuntime.mode);
        assertFalse(ClientRuntime.guiOpen);
        assertFalse(ClientRuntime.guiShown);
        assertEquals(Frames.FORM_LOGIN, ClientRuntime.form);
        assertEquals(0L, ClientRuntime.pendingRequestId);
        assertEquals(0, ClientRuntime.pendingAction);
        assertEquals(0L, ClientRuntime.retryUntil);
        assertEquals(0L, ClientRuntime.guiOpenedAt);
        assertEquals(0L, ClientRuntime.authDeadlineAt);
        assertEquals(0xFF, ClientRuntime.remainingAttempts);
        assertNull(ClientRuntime.errorKey);
        assertTrue(ClientRuntime.errorPh == null || ClientRuntime.errorPh.isEmpty());
        assertTrue(ClientRuntime.holding);
        assertFalse(ClientRuntime.needsResetWhenLeavingWorld());
    }
}
