package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Strong-premium signal detection: TrueUUID reflection, SPI providers and the opt-in heuristic.
 * All failures are treated as "no strong signal" (non-premium); no exception escapes.
 */
public final class PremiumProbe {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static volatile boolean trueUuidMissingLogged;

    private PremiumProbe() {
    }

    /**
     * TrueUUID soft integration (1.20.1, no compile dependency): {@code cn.alini.trueuuid.api.TrueuuidApi
     * .getStatus(player|uuid)} and {@code AccountStatus.isPremium()}. Any failure -> false.
     */
    public static boolean strongFromTrueUuid(Config cfg, Object serverPlayer, UUID playerId, String username) {
        if (!cfg.trueUuidEnabled) {
            return false;
        }
        Class<?> api;
        try {
            api = Class.forName("cn.alini.trueuuid.api.TrueuuidApi");
        } catch (Throwable t) {
            if (!trueUuidMissingLogged) {
                trueUuidMissingLogged = true;
                LOG.debug("UniLogin: TrueUUID API not present; using password flow unless other strong evidence exists");
            }
            return false;
        }
        Object status = null;
        try {
            Method m = null;
            try {
                m = api.getMethod("getStatus", Class.forName("net.minecraft.server.level.ServerPlayer"));
            } catch (Throwable ignored) {
                // try UUID overload below
            }
            if (m != null && serverPlayer != null) {
                status = m.invoke(null, serverPlayer);
            }
            if (status == null) {
                try {
                    Method mu = api.getMethod("getStatus", UUID.class);
                    status = mu.invoke(null, playerId);
                } catch (Throwable ignored) {
                    // no UUID overload either
                }
            }
            if (status == null) {
                return false;
            }
            Method isPremium = status.getClass().getMethod("isPremium");
            Object r = isPremium.invoke(status);
            boolean premium = r instanceof Boolean && (Boolean) r;
            if (!premium) {
                return false;
            }
            return true;
        } catch (Throwable t) {
            LOG.debug("UniLogin: TrueUUID reflection failed ({}); treating as non-premium", t.getClass().getSimpleName());
            return false;
        }
    }

    /** Registered SPI verifiers: any provider returning isPremium()==true is a strong signal. */
    public static boolean strongFromSpi(UUID playerId, String username) {
        if (!ApiBridge.hasPremiumVerifiers()) {
            return false;
        }
        for (PremiumVerifier verifier : ApiBridge.premiumVerifiers()) {
            try {
                PremiumStatus status = verifier.getStatus(playerId, username);
                if (status != null && status.isPremium()) {
                    return true;
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin: premium verifier {} failed ({}); treated as non-premium",
                        verifier.getClass().getName(), t.getClass().getSimpleName());
            }
        }
        return false;
    }

    /**
     * Opt-in heuristic: only when {@code premium.trustNonOfflineUuidAsPremium=true}; non-offline UUID,
     * version 4, and (when requireSignedTextures) a valid Mojang-signed textures property.
     * Signature verification is not implemented in this branch, so requireSignedTextures=true
     * always fails closed (heuristic not applied).
     */
    public static boolean heuristicStrong(Config cfg, UUID incomingUuid, boolean offlineArrival, boolean hasSignedTextures) {
        if (!cfg.trustNonOfflineUuidAsPremium || offlineArrival || incomingUuid == null) {
            return false;
        }
        if (incomingUuid.version() != 4) {
            return false;
        }
        if (cfg.requireSignedTextures && !hasSignedTextures) {
            return false;
        }
        return true;
    }

    /**
     * Combined strong-premium decision for non-offline UUID arrivals on a worker thread.
     * online-mode forced enable is handled by the caller (always strong).
     */
    public static boolean strongForArrival(Config cfg, Object serverPlayer, UUID uuid, String username,
                                           boolean offlineArrival, boolean hasSignedTextures) {
        if (offlineArrival) {
            return false; // offline arrivals are never premium; SPI/TrueUUID are ignored defensively
        }
        if (strongFromTrueUuid(cfg, serverPlayer, uuid, username)) {
            return true;
        }
        if (strongFromSpi(uuid, username)) {
            return true;
        }
        return heuristicStrong(cfg, uuid, false, hasSignedTextures);
    }

    /** Convenience for tests/commands. */
    public static AuthSource sourceForStrong(boolean strong) {
        return strong ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN;
    }
}
