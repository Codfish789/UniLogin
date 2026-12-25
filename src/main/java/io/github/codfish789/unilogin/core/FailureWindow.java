package io.github.codfish789.unilogin.core;

/**
 * Pure failure-window / temporary-ban algorithm shared by account and IP dimensions
 * (SCHEMA.md section 5.4). Inputs/outputs are plain longs so it is easy to test.
 */
public final class FailureWindow {

    private FailureWindow() {
    }

    public static final class Result {
        public final int failedAttempts;
        public final long firstFailTime;
        public final long banUntil;

        public Result(int failedAttempts, long firstFailTime, long banUntil) {
            this.failedAttempts = failedAttempts;
            this.firstFailTime = firstFailTime;
            this.banUntil = banUntil;
        }
    }

    /**
     * Apply one password failure.
     *
     * @param failed       current failed attempts in the window
     * @param firstFail    window start (0 = none)
     * @param banUntil     current ban expiry (0 = none)
     * @param now          server epoch millis
     * @param windowMs     sliding window in ms
     * @param threshold    failures needed to trigger a ban
     * @param banMs        ban duration in ms
     */
    public static Result nextFailure(int failed, long firstFail, long banUntil, long now,
                                     long windowMs, int threshold, long banMs) {
        if (banUntil > now) {
            return new Result(failed, firstFail, banUntil); // already banned: unchanged
        }
        if (banUntil > 0) { // expired: lazily reset
            failed = 0;
            firstFail = 0;
            banUntil = 0;
        }
        if (failed == 0 || firstFail == 0 || now - firstFail > windowMs) {
            failed = 1;
            firstFail = now;
        } else {
            failed = failed + 1;
        }
        if (threshold > 0 && failed >= threshold) {
            banUntil = now + banMs;
        }
        return new Result(failed, firstFail, banUntil);
    }
}
