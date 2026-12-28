package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * P1: switching to chat while an AuthSubmit is in flight must not clear pendingId / the pending
 * remember data (the server is still authenticating; the request-bound success AuthResult would be
 * ignored and the client would stay on the wrong screen). The guard is checked before pendingId is
 * cleared, and the GUI "Switch to chat" button must also not close the screen while pending.
 */
class ClientSwitchRaceTest {
    private static final Path STATE = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/client/ClientState.java");
    private static final Path SCREEN = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java");

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void switchToChatDoesNotCancelInFlightSubmit() throws Exception {
        String src = read(STATE);
        int m = src.indexOf("public static void sendModeSwitch(int requestedMode)");
        assertTrue(m >= 0, "sendModeSwitch missing");
        int end = src.indexOf("public static void requestGuiByKey", m);
        String body = end > m ? src.substring(m, end) : src.substring(m);
        int guard = body.indexOf("requestedMode == Protocol.UI_MODE_CHAT && (pendingId != 0 || phase == Phase.SUBMITTING)");
        assertTrue(guard >= 0, "switch-to-chat must be refused while pendingId != 0 or SUBMITTING");
        int clear = body.indexOf("pendingId = 0;");
        assertTrue(clear > guard, "pending must not be cleared before the in-flight guard");
        assertTrue(guard > body.indexOf("if (!helloSent || challenge == null"), "guard stays after basic state check");
    }

    @Test
    void switchButtonDoesNotCloseScreenWhilePending() throws Exception {
        String src = read(SCREEN);
        int call = src.indexOf("ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT)");
        assertTrue(call >= 0, "switch-to-chat call missing");
        String around = src.substring(Math.max(0, call - 260), call);
        assertTrue(around.contains("ClientState.isPending() || ClientState.phase == ClientState.Phase.SUBMITTING"),
                "button handler must return before sendModeSwitch/onClose while pending");
        assertTrue(src.substring(call, Math.min(src.length(), call + 160)).contains("this.onClose()"),
                "onClose stays only after the pending guard");
    }
}
