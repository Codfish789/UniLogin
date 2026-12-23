package io.github.codfish789.unilogin.api.spi;

import java.util.UUID;

/**
 * Extension SPI that supplies a strong premium signal for a connecting player (for example a
 * TrueUUID compatibility bridge). Registered via {@link io.github.codfish789.unilogin.api.UniLoginAPI#registerPremiumVerifier(PremiumVerifier)}
 * or {@link java.util.ServiceLoader}; it is an explicit trust boundary.
 *
 * <p>Implementations must be thread-safe, fast (recommended &lt;= 50 ms), must not touch the world or
 * perform I/O, and must never receive or persist passwords/hashes.</p>
 *
 * @since 1.0.0
 */
public interface PremiumVerifier {
    /**
     * Stable, unique, readable provider id (lowercase letters/digits/._-, at most 64 characters);
     * used for replacement/unregistration and diagnostics only, never for trust decisions.
     *
     * @return provider id
     * @since 1.0.0
     */
    String id();

    /**
     * Reports whether this connection has a strong premium credential. Called only for non-offline
     * UUID arrivals on 1.7.10+. {@link PremiumStatus#isPremium()} decides the signal;
     * {@link PremiumStatus#OFFLINE_FALLBACK}, {@link PremiumStatus#UNKNOWN}, {@code null}, or any
     * exception is treated as "not strong premium".
     *
     * @param playerId final GameProfile UUID of the connection
     * @param username final GameProfile name of the connection
     * @return reported status (may be {@code null}, treated as unknown)
     * @since 1.0.0
     */
    PremiumStatus getStatus(UUID playerId, String username);
}
