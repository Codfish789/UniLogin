package io.github.codfish789.unilogin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression pins for the group-8 static review fixes in the 1.21.11-NeoForge client:
 * guarded join reset, detached-tick reset, restored Challenge.welcome rendering, nonce-replay
 * re-arm, stale AuthResult attempt count isolation and pending cleanup after a send failure.
 */
class Group8ClientFixesTest {
    private static final String BOOT = "src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java";
    private static final String SCREEN = "src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java";

    private static String read(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    private static String squash(String s) {
        return s.replaceAll("\\s+", "");
    }

    @Test
    void joinResetIsGuardedAndDisconnectedTickResetsStaleState() throws Exception {
        String cb = read(BOOT);
        String sq = squash(cb);
        int login = sq.indexOf("onLoggingIn(ClientPlayerNetworkEvent.LoggingInevent)");
        assertTrue(login > 0, "onLoggingIn handler present");
        String after = sq.substring(login, Math.min(sq.length(), login + 320));
        assertTrue(after.contains("ClientResetPolicy.shouldResetOnJoin(authenticated,helloSent,challenge!=null)"),
                "JOIN must only defensively reset when no Challenge/hello state exists");
        assertTrue(after.contains("if(ClientResetPolicy.shouldResetOnJoin"), "guarded reset, not unconditional");
        assertTrue(sq.contains("if(helloSent||challenge!=null||authenticated||kickPending||pendingRequestId!=0){resetState();}"),
                "tick while disconnected must idempotently reset stale hello/challenge/auth state");
    }

    @Test
    void authScreenRendersChallengeWelcomeUnderTheHeading() throws Exception {
        String src = read(SCREEN);
        assertTrue(src.contains("private int welcomeY;"));
        assertTrue(src.contains("this.welcomeY = this.headingY + 14;"));
        assertTrue(src.contains("Messages.Challenge challenge = ClientBootstrap.challenge;"));
        assertTrue(src.contains("String welcome = challenge == null ? \"\" : challenge.welcome;"));
        assertTrue(src.contains("this.drawCenteredFit(g, welcome.replace('\\n', ' '), this.width / 2, this.welcomeY,"),
                "welcome uses the scaling helper so long announcements are not clipped");
    }

    @Test
    void nonceReplayFailureDoesNotWaitForANonRotatingChallenge() throws Exception {
        String cb = read(BOOT);
        int w = cb.indexOf("if (r.code == Protocol.ERR_RATE_LIMITED || r.code == Protocol.ERR_REQUEST_IN_FLIGHT");
        assertTrue(w > 0, "awaitingChallenge decision present");
        int e = cb.indexOf("awaitingChallenge = false;", w);
        String cond = cb.substring(w, e);
        assertTrue(cond.contains("r.code == Protocol.ERR_NONCE_REPLAYED"),
                "ERR_NONCE_REPLAYED keeps the current Challenge valid; do not await a rotation");
    }

    @Test
    void staleAuthResultDoesNotOverwriteRemainingAttempts() throws Exception {
        String cb = read(BOOT);
        int h = cb.indexOf("private static void handleAuthResult(Messages.AuthResult r) {");
        assertTrue(h > 0, "handleAuthResult anchor");
        int stale = cb.indexOf("if (r.requestId != 0 && r.requestId != pendingRequestId) {", h);
        int update = cb.indexOf("remainingAttempts = r.remainingAttempts;", h);
        int pending = cb.indexOf("boolean pendingLogin = isPendingGuiLoginResult(r);", stale);
        assertTrue(stale > 0 && update > stale, "remainingAttempts must only be updated after the stale/rid filters");
        assertTrue(pending > update, "update happens before remember/clear handling of the accepted result");
    }

    @Test
    void sendFailureClearsPendingRequestState() throws Exception {
        String src = read(SCREEN);
        String sq = squash(src);
        assertTrue(sq.contains("ClientBootstrap.pendingRequestId=0;ClientBootstrap.pendingAction=0;ClientBootstrap.pendingSince=0;setLocalError(\"unilogin.error.internal_error\",null);ClientBootstrap.clearPendingRemember();clearSecrets();"),
                "catch must clear pending request state so canSubmit() is not blocked by a phantom submit");
    }
}
