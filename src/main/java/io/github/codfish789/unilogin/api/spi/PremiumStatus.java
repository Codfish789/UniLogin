package io.github.codfish789.unilogin.api.spi;

/**
 * Premium verification result returned by a {@link PremiumVerifier}. Mirrors the TrueUUID
 * {@code AccountStatus} semantics without a compile-time dependency.
 *
 * @since 1.0.0
 */
public enum PremiumStatus {
    /** Strongly verified premium account. */
    PREMIUM_VERIFIED,
    /** Authenticated in online-mode; treated as strong premium. */
    ONLINE_MODE,
    /** Client fell back to offline mode; not trusted premium. */
    OFFLINE_FALLBACK,
    /** Unknown; not trusted premium. */
    UNKNOWN;

    /**
     * @return {@code true} only for {@link #PREMIUM_VERIFIED} and {@link #ONLINE_MODE}
     * @since 1.0.0
     */
    public boolean isPremium() {
        return this == PREMIUM_VERIFIED || this == ONLINE_MODE;
    }

    /**
     * @return {@code true} only for {@link #OFFLINE_FALLBACK}
     * @since 1.0.0
     */
    public boolean isOffline() {
        return this == OFFLINE_FALLBACK;
    }
}
