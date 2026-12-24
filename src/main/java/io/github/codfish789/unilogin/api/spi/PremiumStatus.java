package io.github.codfish789.unilogin.api.spi;

/** Strong-premium signal vocabulary (API.md section 8). */
public enum PremiumStatus {
    PREMIUM_VERIFIED,
    ONLINE_MODE,
    OFFLINE_FALLBACK,
    UNKNOWN;

    /** True only for {@link #PREMIUM_VERIFIED} and {@link #ONLINE_MODE}. */
    public boolean isPremium() {
        return this == PREMIUM_VERIFIED || this == ONLINE_MODE;
    }

    /** True only for {@link #OFFLINE_FALLBACK}. */
    public boolean isOffline() {
        return this == OFFLINE_FALLBACK;
    }
}
