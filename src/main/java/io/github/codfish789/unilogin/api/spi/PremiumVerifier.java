package io.github.codfish789.unilogin.api.spi;

import java.util.UUID;

/**
 * Pluggable strong-premium verifier (API.md section 8). An installed verifier is an
 * explicit trust boundary: return a premium status only from real session/signature
 * evidence, never from a player name or a client-supplied UUID. Called off the server
 * main thread; must be fast, thread-safe and must not access the world.
 */
public interface PremiumVerifier {

    /** Stable unique provider id (lower-case letters/digits/._-, at most 64 chars). */
    String id();

    /**
     * Decide whether this connection has strong premium evidence.
     *
     * @param playerId final GameProfile UUID (never the offline-derived UUID on this path)
     * @param username final GameProfile name
     * @return status; only {@link PremiumStatus#isPremium()} counts as strong evidence.
     * {@code OFFLINE_FALLBACK}, {@code UNKNOWN}, null and exceptions are non-premium.
     */
    PremiumStatus getStatus(UUID playerId, String username);
}
