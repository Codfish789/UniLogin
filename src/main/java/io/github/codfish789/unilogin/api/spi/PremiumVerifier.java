package io.github.codfish789.unilogin.api.spi;

import java.util.UUID;

/**
 * Service-provider interface for strong premium signals. Register implementations via
 * {@code META-INF/services/io.github.codfish789.unilogin.api.spi.PremiumVerifier} or
 * {@code UniLoginAPI.registerPremiumVerifier}. Implementations must be thread-safe, fast
 * (suggested &lt;= 50 ms), non-blocking and must never persist credentials.
 *
 * @since 1.0.0
 */
public interface PremiumVerifier {
    /**
     * Stable unique provider id (lowercase letters/digits/._-, at most 64 characters).
     *
     * @return provider id
     * @since 1.0.0
     */
    String id();

    /**
     * Verifies whether the connecting player has a strongly trusted premium session. Only invoked
     * for non-offline UUID arrivals before strong premium trust is determined. Return values are
     * interpreted through {@link PremiumStatus#isPremium()}; exceptions and {@code null} mean "not
     * trusted".
     *
     * @param playerId player's incoming UUID
     * @param username canonical username
     * @return verification status (never {@code null} in normal operation)
     * @since 1.0.0
     */
    PremiumStatus getStatus(UUID playerId, String username);
}
