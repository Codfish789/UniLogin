package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * P1 regression: clicking "Switch to chat" while a GUI LOGIN request is in flight used to clear
 * pendingId, so the server's matching AuthResult was rejected and a successful login left the
 * client stuck in CHAT_MODE with the local interaction lock held. Mode switches must wait for the
 * in-flight result and that result must still authenticate.
 */
class ModeSwitchInFlightTest {
    private static final long RID = 0x1234ABCDL;

    @TempDir
    Path tmp;
    private Path file;

    @BeforeEach
    void setUp() throws Exception {
        file = tmp.resolve("config/unilogin/client.json");
        Files.createDirectories(file.getParent());
        Files.write(file, ("{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\"}\n")
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.setFileForTesting(file);
        ClientConfig.load();
        ClientState.reset();
    }

    @AfterEach
    void tearDown() {
        ClientState.reset();
        ClientState.sendForTesting = null;
        ClientConfig.setFileForTesting(null);
    }

    private static Messages.Challenge challenge() {
        return new Messages.Challenge(new byte[16], new byte[32], Protocol.UI_MODE_GUI, 60, 60, 3, 6, 64,
                ".*", "Login", "Welcome");
    }

    private static void seedInFlightSubmit() {
        ClientState.phase = ClientState.Phase.SUBMITTING;
        ClientState.authPending = true;
        ClientState.helloSent = true;
        ClientState.serverMode = Protocol.UI_MODE_GUI;
        ClientState.challenge = challenge();
        ClientState.remainingAttempts = 2;
        ClientState.form = Protocol.FORM_LOGIN;
        ClientState.pendingId = RID;
        ClientState.pendingSince = System.currentTimeMillis();
        ClientState.errorKey = null;
    }

    @Test
    void switchToChatWhileSubmitInFlightIsIgnoredAndAuthResultStillAuthenticates() {
        seedInFlightSubmit();
        List<Integer> sent = new ArrayList<>();
        ClientState.sendForTesting = (type, frame) -> sent.add(type);
        ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
        assertTrue(sent.isEmpty(), "no ModeSwitch may be sent while a login request is in flight");
        assertEquals(RID, ClientState.pendingId, "in-flight request id must survive");
        assertEquals(ClientState.Phase.SUBMITTING, ClientState.phase, "must not switch to CHAT_MODE while pending");
        assertTrue(ClientState.isInteractionLocked(), "still locally locked while the request is pending");

        ClientState.sendForTesting = null;
        byte[] ok = ProtocolCodec.authResult(Protocol.ACTION_LOGIN, RID, 0, 0xFF, 0L, 0L,
                Protocol.AUTH_METHOD_PASSWORD);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, ok);
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase,
                "the matching AuthResult must still authenticate after a rejected mode switch");
        assertFalse(ClientState.isInteractionLocked(), "successful in-flight login must release the local lock");
        assertEquals(0L, ClientState.pendingId);
    }

    @Test
    void idleSwitchToChatStillWorksWhenNoRequestIsPending() {
        ClientState.phase = ClientState.Phase.GUI_OPEN;
        ClientState.helloSent = true;
        ClientState.challenge = challenge();
        ClientState.pendingId = 0L;
        List<Integer> sent = new ArrayList<>();
        ClientState.sendForTesting = (type, frame) -> sent.add(type);
        ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
        assertTrue(sent.contains(Protocol.C2S_MODE_SWITCH), "idle mode switch must still be sent");
        assertEquals(ClientState.Phase.CHAT_MODE, ClientState.phase);
        assertEquals("CHAT", ClientConfig.uiMode(), "the switch still persists the UI preference");
    }
}
