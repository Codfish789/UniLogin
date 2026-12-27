package io.github.codfish789.unilogin.core.auth;

import io.github.codfish789.unilogin.core.protocol.ResultCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HARDENING §1: registration failures consume the shared attempt budget; 3rd failure -> kick. */
class RegisterFailurePolicyTest {
    private static final String[] COUNTED = {
            "ERR_PASSWORD_TOO_SHORT", "ERR_PASSWORD_TOO_LONG", "ERR_PASSWORD_CHARSET",
            "ERR_PASSWORD_EQUALS_USERNAME", "ERR_PASSWORD_WEAK", "ERR_CONFIRM_MISMATCH",
            "ERR_USERNAME_MISMATCH", "ERR_ALREADY_REGISTERED", "ERR_REGISTER_DISABLED",
            "ERR_REGISTER_IP_LIMIT"
    };
    private static final String[] NOT_COUNTED = {
            "ERR_RATE_LIMITED", "ERR_REQUEST_IN_FLIGHT", "ERR_SERVER_BUSY", "ERR_PREAUTH_DENIED",
            "ERR_IDENTITY_CONFLICT", "ERR_STORAGE_UNAVAILABLE", "ERR_INTERNAL", "ERR_TOO_MANY_ATTEMPTS",
            "ERR_IDLE_TIMEOUT", "ERR_PROTOCOL_VIOLATION", "ERR_BAD_REQUEST", "ERR_UNSUPPORTED_ACTION",
            "ERR_NOT_AUTHENTICATED", "ERR_ALREADY_AUTHENTICATED", "ERR_NO_PERMISSION",
            "ERR_COMMAND_NOT_ALLOWED", "ERR_NOT_REGISTERED"
    };

    private static int code(String name) {
        try {
            return ResultCode.class.getField(name).getInt(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("ResultCode constant missing: " + name, e);
        }
    }

    private static boolean has(String name) {
        try {
            ResultCode.class.getField(name);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }

    @Test
    void everyCountedRegisterCodeDecrementsTheSharedBudget() {
        for (String n : COUNTED) {
            int c = code(n);
            assertTrue(RegisterFailurePolicy.counts(c), n + " must be counted");
            RegisterFailurePolicy.Decision d = RegisterFailurePolicy.onRegisterFailure(3, c);
            assertTrue(d.counted && !d.kick, n);
            assertEquals(2, d.remaining, n + " first failure -> 2 left");
            RegisterFailurePolicy.Decision d2 = RegisterFailurePolicy.onRegisterFailure(d.remaining, c);
            assertEquals(1, d2.remaining, n + " second failure -> 1 left");
            assertFalse(d2.kick, n);
            RegisterFailurePolicy.Decision d3 = RegisterFailurePolicy.onRegisterFailure(d2.remaining, c);
            assertEquals(0, d3.remaining, n + " third failure -> 0 left");
            assertTrue(d3.kick, n + " third counted failure must kick");
            assertTrue(RegisterFailurePolicy.onRegisterFailure(0, c).kick, n + " floor at 0 still kicks");
        }
    }

    @Test
    void nonCountedInfrastructureAndStateErrorsDoNotDecrement() {
        for (String n : NOT_COUNTED) {
            if (!has(n)) {
                continue; // code absent in this branch's ResultCode: nothing to check
            }
            int c = code(n);
            assertFalse(RegisterFailurePolicy.counts(c), n + " must NOT be counted");
            RegisterFailurePolicy.Decision d = RegisterFailurePolicy.onRegisterFailure(3, c);
            assertFalse(d.counted, n);
            assertEquals(3, d.remaining, n + " non-counted keeps the budget");
            assertFalse(d.kick, n);
        }
        assertFalse(RegisterFailurePolicy.counts(0));
        assertFalse(RegisterFailurePolicy.counts(9999));
        assertFalse(RegisterFailurePolicy.onRegisterFailure(1, 0).counted);
        assertFalse(RegisterFailurePolicy.onRegisterFailure(1, 9999).counted);
    }

    @Test
    void oneFailedLoginPlusTwoFailedRegistrationsKicksOnTheThirdSharedFailure() {
        int remaining = 2; // login failure already consumed one slot
        RegisterFailurePolicy.Decision r1 = RegisterFailurePolicy.onRegisterFailure(remaining, code("ERR_PASSWORD_TOO_SHORT"));
        assertTrue(r1.counted && !r1.kick);
        RegisterFailurePolicy.Decision r2 = RegisterFailurePolicy.onRegisterFailure(r1.remaining, code("ERR_ALREADY_REGISTERED"));
        assertTrue(r2.counted);
        assertEquals(0, r2.remaining);
        assertTrue(r2.kick, "1 failed login + 2 failed registrations -> kick");
    }

    @Test
    void twoFailedRegistrationsThenSuccessIsNotAKick() {
        RegisterFailurePolicy.Decision r1 = RegisterFailurePolicy.onRegisterFailure(3, code("ERR_PASSWORD_TOO_SHORT"));
        RegisterFailurePolicy.Decision r2 = RegisterFailurePolicy.onRegisterFailure(r1.remaining, code("ERR_CONFIRM_MISMATCH"));
        assertEquals(1, r2.remaining);
        assertFalse(r2.kick);
        // Success path unchanged: server sets 0xFF (auto-login) or maxFailures (register-only), never a kick.
        assertFalse(RegisterFailurePolicy.onRegisterFailure(1, 0).kick);
    }
}
