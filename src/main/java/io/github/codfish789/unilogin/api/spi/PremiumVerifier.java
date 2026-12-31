package io.github.codfish789.unilogin.api.spi;

import java.util.UUID;

/**
 * Strong-trust premium verification SPI. Installing a provider is an explicit trust decision:
 * UniLogin adopts {@link PremiumStatus#isPremium()} as a strong premium signal.
 *
 * <p>Implementations must be thread-safe, fast (&lt;= 50ms), non-blocking, must not touch the world
 * or perform I/O, and must never return a premium status based only on a player name or a
 * client-reported UUID. They are called on an authentication worker/main-thread safe point for
 * non-offline-UUID arrivals only. They never see passwords or hashes.</p>
 *
 * @since 1.0.0
 */
public interface PremiumVerifier {
    /**
     * Stable unique readable provider id (lowercase letters/digits/._-, at most 64 characters).
     * Used for replacement/unregistration and diagnostics; never for trust decisions.
     *
     * @return provider id
     * @since 1.0.0
     */
    String id();

    /**
     * Returns whether this connection has strong premium credentials.
     * Only called for 1.7.10+ non-offline-UUID arrivals while strong trust is undetermined.
     * Return {@link PremiumStatus#OFFLINE_FALLBACK} or {@link PremiumStatus#UNKNOWN} (or throw)
     * when there is no evidence; exceptions are caught and treated as non-premium.
     *
     * @param playerId the final connected player UUID (never null)
     * @param username the canonical connected player name (never null)
     * @return verification status, never null (null is treated as UNKNOWN)
     * @since 1.0.0
     */
    PremiumStatus getStatus(UUID playerId, String username);
}
