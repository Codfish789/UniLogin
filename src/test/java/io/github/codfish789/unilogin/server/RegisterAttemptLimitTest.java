package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.protocol.Frames;
import io.github.codfish789.unilogin.protocol.ResultCode;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Hardening §1: registration failures consume the shared per-connection attempt budget
 * (auth.maxFailuresPerConnection, default 3); the 3rd counted registration failure kicks with
 * ERR_TOO_MANY_ATTEMPTS (25) after the normal error feedback. Both GUI AuthSubmit and chat
 * /register paths must behave identically; non-counted infrastructure/state codes do not
 * decrement. Login failures share the same AuthSession.remainingAttempts counter.
 */
public class RegisterAttemptLimitTest {

    private static final ResultCode[] COUNTED = {
            ResultCode.ERR_PASSWORD_TOO_SHORT, ResultCode.ERR_PASSWORD_TOO_LONG,
            ResultCode.ERR_PASSWORD_CHARSET, ResultCode.ERR_PASSWORD_EQUALS_USERNAME,
            ResultCode.ERR_PASSWORD_WEAK, ResultCode.ERR_CONFIRM_MISMATCH,
            ResultCode.ERR_USERNAME_MISMATCH, ResultCode.ERR_ALREADY_REGISTERED,
            ResultCode.ERR_REGISTER_DISABLED, ResultCode.ERR_REGISTER_IP_LIMIT
    };

    private static final ResultCode[] NOT_COUNTED = {
            ResultCode.ERR_RATE_LIMITED, ResultCode.ERR_REQUEST_IN_FLIGHT, ResultCode.ERR_SERVER_BUSY,
            ResultCode.ERR_PREAUTH_DENIED, ResultCode.ERR_IDENTITY_CONFLICT,
            ResultCode.ERR_STORAGE_UNAVAILABLE, ResultCode.ERR_INTERNAL,
            ResultCode.ERR_TOO_MANY_ATTEMPTS, ResultCode.ERR_IDLE_TIMEOUT,
            ResultCode.ERR_PROTOCOL_VERSION, ResultCode.ERR_BAD_REQUEST,
            ResultCode.ERR_UNSUPPORTED_ACTION, ResultCode.ERR_NOT_REGISTERED,
            ResultCode.ERR_ALREADY_AUTHENTICATED, ResultCode.ERR_INVALID_PASSWORD
    };

    private static String runtimeSource() throws Exception {
        return new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java")),
                StandardCharsets.UTF_8);
    }

    private static String block(String src, String startSig, String nextSig) {
        int a = src.indexOf(startSig);
        assertTrue("missing method " + startSig, a >= 0);
        int b = src.indexOf(nextSig, a + startSig.length());
        assertTrue("missing next method " + nextSig, b > a);
        return src.substring(a, b);
    }

    @Test
    public void countedRegistrationFailureCodesMatchSpec() {
        for (ResultCode code : COUNTED) {
            assertTrue(code + " must be counted for registration", UniLoginRuntime.registerFailureCounts(code));
        }
        for (ResultCode code : NOT_COUNTED) {
            assertFalse(code + " must NOT be counted for registration", UniLoginRuntime.registerFailureCounts(code));
        }
        assertFalse(UniLoginRuntime.registerFailureCounts(null));
    }

    @Test
    public void threeCountedPolicyFailuresReachZeroAndFourthFloorsAtZero() {
        int remaining = 3;
        remaining = UniLoginRuntime.registerFailureRemaining(remaining, Frames.ACTION_REGISTER,
                ResultCode.ERR_PASSWORD_TOO_SHORT);
        assertEquals(2, remaining);
        remaining = UniLoginRuntime.registerFailureRemaining(remaining, Frames.ACTION_REGISTER,
                ResultCode.ERR_PASSWORD_TOO_LONG);
        assertEquals(1, remaining);
        remaining = UniLoginRuntime.registerFailureRemaining(remaining, Frames.ACTION_REGISTER,
                ResultCode.ERR_PASSWORD_CHARSET);
        assertEquals("3rd counted registration failure reaches 0 -> kick", 0, remaining);
        remaining = UniLoginRuntime.registerFailureRemaining(remaining, Frames.ACTION_REGISTER,
                ResultCode.ERR_PASSWORD_WEAK);
        assertEquals("never below zero", 0, remaining);
    }

    @Test
    public void twoFailuresThenSuccessAndMixedLoginRegistrationShareCounter() {
        int remaining = 3;
        remaining = UniLoginRuntime.registerFailureRemaining(remaining, Frames.ACTION_REGISTER,
                ResultCode.ERR_CONFIRM_MISMATCH);
        remaining = UniLoginRuntime.registerFailureRemaining(remaining, Frames.ACTION_REGISTER,
                ResultCode.ERR_ALREADY_REGISTERED);
        assertEquals("2 registration failures leave 1 attempt for a valid register", 1, remaining);
        // after one login failure remainingAttempts is already 2 on the SAME field; two more
        // counted registration failures reach 0.
        int afterLoginFailure = 2;
        afterLoginFailure = UniLoginRuntime.registerFailureRemaining(afterLoginFailure, Frames.ACTION_REGISTER,
                ResultCode.ERR_REGISTER_IP_LIMIT);
        assertEquals(1, afterLoginFailure);
        afterLoginFailure = UniLoginRuntime.registerFailureRemaining(afterLoginFailure, Frames.ACTION_REGISTER,
                ResultCode.ERR_USERNAME_MISMATCH);
        assertEquals("login + 2 registration failures == 3 -> kick", 0, afterLoginFailure);
    }

    @Test
    public void nonCountedFailuresAndLoginActionNeverDecrementRegistrationBudget() {
        for (ResultCode code : NOT_COUNTED) {
            assertEquals(code + " must not decrement", 3,
                    UniLoginRuntime.registerFailureRemaining(3, Frames.ACTION_REGISTER, code));
        }
        // counted register code sent on a LOGIN action is not a registration failure
        assertEquals(3, UniLoginRuntime.registerFailureRemaining(3, Frames.ACTION_LOGIN,
                ResultCode.ERR_PASSWORD_TOO_SHORT));
        assertEquals(3, UniLoginRuntime.registerFailureRemaining(3, 0, ResultCode.ERR_ALREADY_REGISTERED));
    }

    @Test
    public void sourcePinsBothPathsCountOnlyRegistrationOutcomesAndKickAfterErrorFeedback() throws Exception {
        String src = runtimeSource();
        String applySubmit = block(src, "private void applySubmitOutcome(",
                "static String submitSuccessChatKey(");
        assertTrue("protocol path counts counted registration codes",
                applySubmit.contains("registerFailureCounts(out.code)"));
        assertTrue("protocol path applies shared registerFailureRemaining",
                applySubmit.contains("registerFailureRemaining(s.remainingAttempts, action, out.code)"));
        assertTrue("protocol path handles exhausted register outcome",
                applySubmit.contains("finishRegisterExhausted(s, action, rid, out.code)"));
        // login failure shares the same s.remainingAttempts field
        assertTrue("login invalid_password decrements same counter",
                applySubmit.contains("remaining = Math.max(0, remaining - 1);")
                        && applySubmit.contains("s.remainingAttempts = remaining;"));
        // success resets stay unchanged
        String finalize = block(src, "private void finalizeSuccess(", "private void timeoutKick(");
        assertTrue("login/register success resets remainingAttempts to 0xFF", finalize.contains("s.remainingAttempts = 0xFF;"));
        assertTrue("register without auto-login resets remainingAttempts to maxFailuresPerConnection",
                applySubmit.contains("s.remainingAttempts = config().auth.maxFailuresPerConnection;"));

        String exhausted = block(src, "private void finishRegisterExhausted(", "private void finishRetryable(");
        int authResult = exhausted.indexOf("sendAuthResult(s, action, rid, code, 0, 0, 0, 0);");
        int kickFrame = exhausted.indexOf("new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)");
        int disconnect = exhausted.indexOf("kick(s.uuid, \"ERR_TOO_MANY_ATTEMPTS\", \"unilogin.kick.tooManyAttempts\", 0);");
        assertTrue("protocol: normal error AuthResult (remaining 0) must come first", authResult >= 0);
        assertTrue("protocol: KICK(25) frame after AuthResult", kickFrame > authResult);
        assertTrue("protocol: localized disconnect after kick frame", disconnect > kickFrame);

        String chat = block(src, "private void applyCommandRegisterOutcome(", "private void cmdLogout(");
        assertTrue("chat register path counts counted registration codes",
                chat.contains("registerFailureCounts(out.code)"));
        assertTrue("chat register path applies shared registerFailureRemaining",
                chat.contains("registerFailureRemaining(s.remainingAttempts,"));
        assertTrue("chat register without auto-login resets remainingAttempts to maxFailuresPerConnection",
                chat.contains("s.remainingAttempts = config().auth.maxFailuresPerConnection;"));
        int chatReply = chat.indexOf("replyErrorForCode(cs, out.code, config());");
        int chatKick = chat.indexOf("new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)");
        int chatDisconnect = chat.indexOf("kick(s.uuid, \"ERR_TOO_MANY_ATTEMPTS\", \"unilogin.kick.tooManyAttempts\", 0);");
        assertTrue("chat: normal error chat line first", chatReply >= 0);
        assertTrue("chat: KICK(25) after error chat line", chatKick > chatReply);
        assertTrue("chat: localized disconnect after kick frame", chatDisconnect > chatKick);

        String cmdRegister = block(src, "private void cmdRegister(", "private void applyCommandRegisterOutcome(");
        assertFalse("chat /register must not pre-validate password policy (else policy failures would not count)",
                cmdRegister.contains("checkNewPassword"));
        assertFalse("chat /register must not pre-reject >128 passwords locally",
                cmdRegister.contains("unilogin.error.password_too_long"));
        assertTrue("chat-command confirm mismatch pre-validation stays non-counted",
                cmdRegister.contains("ERR_CONFIRM_MISMATCH"));
        assertTrue("chat-command usage pre-validation stays non-counted",
                cmdRegister.contains("unilogin.cmd.usage.register"));
    }
}
