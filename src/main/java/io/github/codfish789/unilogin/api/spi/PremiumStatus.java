package io.github.codfish789.unilogin.api.spi;

/**
 * Premium-verification result returned by a {@link PremiumVerifier} provider.
 *
 * @since 1.0.0
 */
public enum PremiumStatus {
    /** Strongly verified premium identity (e.g. TrueUUID {@code PREMIUM_VERIFIED}). */
    PREMIUM_VERIFIED,
    /** Authenticated by the server's online-mode session. */
    ONLINE_MODE,
    /** Verified to be an offline/fallback identity (must not be treated as premium). */
    OFFLINE_FALLBACK,
    /** No premium evidence. */
    UNKNOWN;

    /**
     * Whether this status is a strong trusted premium signal.
     *
     * @return true only for {@link #PREMIUM_VERIFIED} and {@link #ONLINE_MODE}
     * @since 1.0.0
     */
    public boolean isPremium() {
        return this == PREMIUM_VERIFIED || this == ONLINE_MODE;
    }

    /**
     * Whether this status explicitly identifies an offline fallback identity.
     *
     * @return true only for {@link #OFFLINE_FALLBACK}
     * @since 1.0.0
     */
    public boolean isOffline() {
        return this == OFFLINE_FALLBACK;
    }
}
