package io.github.codfish789.unilogin.api.spi;

/**
 * Strong premium verification status reported by a {@link PremiumVerifier}. Mirrors the TrueUUID
 * {@code AccountStatus} semantics without any compile-time dependency on TrueUUID.
 *
 * @since 1.0.0
 */
public enum PremiumStatus {
    /** Strongly verified premium session. */
    PREMIUM_VERIFIED,
    /** Online-mode authenticated session. */
    ONLINE_MODE,
    /** Verified offline fallback; never treated as premium. */
    OFFLINE_FALLBACK,
    /** No reliable signal; never treated as premium. */
    UNKNOWN;

    /**
     * Whether this status is strong enough to be treated as a trusted premium signal.
     *
     * @return {@code true} only for {@link #PREMIUM_VERIFIED} and {@link #ONLINE_MODE}
     * @since 1.0.0
     */
    public boolean isPremium() {
        return this == PREMIUM_VERIFIED || this == ONLINE_MODE;
    }

    /**
     * Whether this status indicates an offline fallback (not premium).
     *
     * @return {@code true} only for {@link #OFFLINE_FALLBACK}
     * @since 1.0.0
     */
    public boolean isOffline() {
        return this == OFFLINE_FALLBACK;
    }
}
