package cn.alini.trueuuid.api;

import java.util.UUID;

/**
 * Test-only stub of the upstream TrueUUID API used to exercise the reflection path in
 * {@code TrueUuidBridge}. It lives only on the test classpath and is never shaded into the jar.
 */
public final class TrueuuidApi {
    private static volatile AccountStatus status = AccountStatus.UNKNOWN;

    private TrueuuidApi() {
    }

    public static void setStatus(AccountStatus s) {
        status = s == null ? AccountStatus.UNKNOWN : s;
    }

    public static AccountStatus getStatus(UUID uuid) {
        return status;
    }
}
