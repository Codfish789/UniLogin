package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

import io.github.codfish789.unilogin.core.client.ClientResetPolicy;

/**
 * task-224 / task-230 P1 (real 1.16.5 Forge client): Forge fires ClientPlayerNetworkEvent.LoggedInEvent
 * AFTER the server's Challenge -> ClientHello -> ModeState/OpenGui packets were already processed.
 * ClientEvents.onLoggedIn used to call ClientState.reset() unconditionally, wiping challenge /
 * helloSent / phase to DISCONNECTED: the initial AuthScreen did not open (canOpenGui requires a
 * challenge) and interactionLocked()/movementLocked() became false (local freeze off). 1.17.1-Forge
 * has the same callback. Fix: the LoggedIn reset is gated by ClientResetPolicy.shouldResetOnJoin
 * (only when no challenge/hello/auth state exists yet); LoggedOut keeps its unconditional reset;
 * stale state between connections is reset only when there is NO play connection (not while a
 * connection is still being established with player==null).
 */
class ClientLoginResetOrderTest {
    private static final Path EVENTS = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java");
    private static final Path STATE = Paths.get(
            "src/main/java/io/github/codfish789/unilogin/client/ClientState.java");

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String segment(String src, String startNeedle, String endNeedle) {
        int s = src.indexOf(startNeedle);
        assertTrue(s >= 0, "missing " + startNeedle);
        int e = src.indexOf(endNeedle, s + startNeedle.length());
        return e > s ? src.substring(s, e) : src.substring(s);
    }

    @Test
    void acceptedChallengeOrHelloIsNotWipedByALateLoggedInCallback() {
        // state established before LoggedIn: Challenge and/or ClientHello already processed
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, true, true), "hello+challenge preserved");
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, false, true), "challenge preserved");
        assertFalse(ClientResetPolicy.shouldResetOnJoin(false, true, false), "hello preserved");
        assertFalse(ClientResetPolicy.shouldResetOnJoin(true, false, false), "authenticated preserved");
        // truly fresh connection with no state yet: defensive reset is harmless/fine
        assertTrue(ClientResetPolicy.shouldResetOnJoin(false, false, false));
    }

    @Test
    void loggedInCallbackResetsOnlyBehindShouldResetOnJoinGate() throws Exception {
        String src = read(EVENTS);
        int idx = src.indexOf("onLoggedIn(");
        if (idx < 0) idx = src.indexOf("onLoggingIn(");
        assertTrue(idx >= 0, "LoggedIn callback not found");
        String body = segment(src, idx < 0 ? "" : src.substring(Math.max(0, idx - 60)), "");
        int gate = body.indexOf("ClientResetPolicy.shouldResetOnJoin(ClientState.isAuthenticated(), ClientState.helloSent,");
        assertTrue(gate >= 0, "LoggedIn must gate reset via ClientResetPolicy.shouldResetOnJoin(...)");
        int reset = body.indexOf("ClientState.reset();");
        assertTrue(reset > gate, "ClientState.reset() must appear only after/inside the gate");
        assertTrue(body.contains("ClientConfig.load();"), "ClientConfig.load still runs on LoggedIn");
        assertTrue(body.indexOf("ClientConfig.load();") < body.indexOf("@SubscribeEvent", reset),
                "config load is part of the same callback");
    }

    @Test
    void logoutResetRemainsUnconditional() throws Exception {
        String src = read(EVENTS);
        int idx = src.indexOf("onLoggedOut(");
        if (idx < 0) idx = src.indexOf("onLoggingOut(");
        assertTrue(idx >= 0, "LoggedOut callback not found");
        String tail = src.substring(idx);
        int end = tail.indexOf("@SubscribeEvent");
        String body = end > 0 ? tail.substring(0, end) : tail;
        assertTrue(body.contains("ClientState.reset();"), "LoggedOut must still reset state");
        assertFalse(body.contains("shouldResetOnJoin"), "LoggedOut reset stays unconditional");
    }

    @Test
    void staleStateResetRequiresNoPlayConnectionNotMerelyMissingPlayer() throws Exception {
        String ev = read(EVENTS);
        String tick = segment(ev, "onClientTick(", "ClientState.tick();");
        assertTrue(tick.contains("getConnection() == null"),
                "pre-tick stale reset must be gated on getConnection() == null");
        String state = read(STATE);
        int t = state.indexOf("public static void tick()");
        assertTrue(t >= 0);
        String tb = state.substring(t, Math.min(state.length(), t + 900));
        int pnull = tb.indexOf("mc.player == null");
        assertTrue(pnull >= 0, "ClientState.tick player==null branch missing");
        String branch = tb.substring(pnull, Math.min(tb.length(), pnull + 800));
        assertTrue(branch.contains("getConnection() == null"),
                "ClientState.tick must not reset while a connection exists but player is not spawned yet");
    }
}