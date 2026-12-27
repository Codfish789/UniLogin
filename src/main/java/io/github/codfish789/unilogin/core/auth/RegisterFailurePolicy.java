package io.github.codfish789.unilogin.core.auth;

import io.github.codfish789.unilogin.core.protocol.ResultCode;

/**
 * HARDENING_SPEC §1 (2026-12-28): registration failures consume the same per-connection attempt
 * budget as login failures (auth.maxFailuresPerConnection, default 3). On the last failure the
 * caller sends the normal error feedback first and then kicks with ERR_TOO_MANY_ATTEMPTS (25).
 */
public final class RegisterFailurePolicy {
    private RegisterFailurePolicy() {
    }

    /** Outcome of applying one failed registration attempt to the shared remaining-attempts budget. */
    public static final class Decision {
        public final boolean counted;
        public final int remaining;
        public final boolean kick;

        Decision(boolean counted, int remaining, boolean kick) {
            this.counted = counted;
            this.remaining = remaining;
            this.kick = kick;
        }
    }

    /**
     * Counted registration failure codes: password policy rejections, confirm/username mismatch,
     * already registered, registration disabled and per-IP registration limit. Infrastructure/state
     * errors (rate limit, in-flight, busy, storage, internal, protocol/state, pre-auth/identity) are
     * not counted — see HARDENING_SPEC §1.
     */
    public static boolean counts(int code) {
        return code == ResultCode.ERR_PASSWORD_TOO_SHORT.code()
                || code == ResultCode.ERR_PASSWORD_TOO_LONG.code()
                || code == ResultCode.ERR_PASSWORD_CHARSET.code()
                || code == ResultCode.ERR_PASSWORD_EQUALS_USERNAME.code()
                || code == ResultCode.ERR_PASSWORD_WEAK.code()
                || code == ResultCode.ERR_CONFIRM_MISMATCH.code()
                || code == ResultCode.ERR_USERNAME_MISMATCH.code()
                || code == ResultCode.ERR_ALREADY_REGISTERED.code()
                || code == ResultCode.ERR_REGISTER_DISABLED.code()
                || code == ResultCode.ERR_REGISTER_IP_LIMIT.code();
    }

    /** Applies one failed registration outcome: counted failures decrement (floor 0) and kick at 0. */
    public static Decision onRegisterFailure(int remainingAttempts, int code) {
        if (!counts(code)) {
            return new Decision(false, Math.max(0, remainingAttempts), false);
        }
        int remaining = Math.max(0, remainingAttempts - 1);
        return new Decision(true, remaining, remaining == 0);
    }
}
