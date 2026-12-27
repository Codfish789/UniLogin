package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.protocol.Messages;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * task-wave2: Login GUI inline error formatting needs the real remaining attempts argument.
 * AUTH_RESULT invalid_password carries remainingAttempts; onResult must expose it as the
 * "{attempts}" placeholder (1.17.1-Fabric found the literal placeholder in the real client).
 */
class ClientAuthStateErrorArgsTest {

    private static void deliver(Messages.AuthResult result) throws Exception {
        ClientAuthState.pendingRequestId = result.requestId();
        ClientAuthState.pendingAction = result.action();
        Method onResult = ClientAuthState.class.getDeclaredMethod("onResult", Messages.AuthResult.class);
        onResult.setAccessible(true);
        onResult.invoke(null, result);
    }

    @Test
    void invalidPasswordErrorArgsCarryRemainingAttemptsForInlineMessage() throws Exception {
        deliver(new Messages.AuthResult(1, 0x5A5A5A5AL, 1, 2, 0, 0L, 0));

        assertEquals("unilogin.error.invalid_password", ClientAuthState.errorKey);
        assertEquals(2, ((Number) ClientAuthState.errorArgs.get("attempts")).intValue(),
                "errorArgs must contain real remainingAttempts for the {attempts} placeholder");
    }

    @Test
    void attemptsArgumentClampsAtZero() throws Exception {
        deliver(new Messages.AuthResult(1, 0x5A5A5A5BL, 1, 0, 0, 0L, 0));

        assertEquals(0, ((Number) ClientAuthState.errorArgs.get("attempts")).intValue());
    }
}
