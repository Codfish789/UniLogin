package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.api.spi.PremiumStatus;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Reflection-only soft integration with the TrueUUID 1.20.1+ API shape (no compile dependency).
 * TrueUUID has no upstream 1.18.2 build; when the classes are absent this bridge resolves to
 * "no signal", which is the conservative non-premium path (password auth required). It never
 * touches the login handshake or the GameProfile; it only asks TrueUUID for the status of the
 * final Play-phase player. Any failure is treated as "no signal" (never as premium).
 */
final class TrueUuidBridge {
    private TrueUuidBridge() {
    }

    private static volatile boolean resolved;
    private static volatile Method getStatusByPlayer;
    private static volatile Method getStatusByUuid;
    private static volatile Method isPremium;
    private static volatile Object premiumEnum;
    private static volatile Object onlineEnum;
    private static volatile boolean unavailable;

    private static synchronized void resolve() {
        if (resolved || unavailable) {
            return;
        }
        resolved = true;
        try {
            Class<?> api = Class.forName("cn.alini.trueuuid.api.TrueuuidApi");
            for (Method m : api.getMethods()) {
                if (!"getStatus".equals(m.getName()) || m.getParameterCount() != 1) {
                    continue;
                }
                Class<?> p = m.getParameterTypes()[0];
                if (p.isAssignableFrom(net.minecraft.server.network.ServerPlayerEntity.class)
                        || net.minecraft.server.network.ServerPlayerEntity.class.isAssignableFrom(p)) {
                    getStatusByPlayer = m;
                } else if (p == UUID.class) {
                    getStatusByUuid = m;
                }
            }
            Class<?> status = Class.forName("cn.alini.trueuuid.api.AccountStatus");
            for (Object constant : status.getEnumConstants()) {
                String name = ((Enum<?>) constant).name();
                if ("PREMIUM_VERIFIED".equals(name)) {
                    premiumEnum = constant;
                } else if ("ONLINE_MODE".equals(name)) {
                    onlineEnum = constant;
                }
            }
            isPremium = status.getMethod("isPremium");
            if ((getStatusByPlayer == null && getStatusByUuid == null) || isPremium == null
                    || premiumEnum == null || onlineEnum == null) {
                unavailable = true;
                UniLoginFabric.LOGGER.debug("[UniLogin] TrueUUID present but API shape not recognized; soft integration disabled");
            } else {
                UniLoginFabric.LOGGER.info("[UniLogin] TrueUUID detected; using reflection soft integration for premium signal");
            }
        } catch (ClassNotFoundException e) {
            unavailable = true;
            UniLoginFabric.LOGGER.debug("[UniLogin] TrueUUID not installed; premium signals come from SPI/online-mode only");
        } catch (Throwable t) {
            unavailable = true;
            UniLoginFabric.LOGGER.warn("[UniLogin] TrueUUID reflection probe failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Returns a strong-premium signal from TrueUUID when present; otherwise UNKNOWN. */
    static PremiumStatus status(Object player, UUID uuid, String username) {
        if (unavailable) {
            return PremiumStatus.UNKNOWN;
        }
        resolve();
        if (unavailable) {
            return PremiumStatus.UNKNOWN;
        }
        try {
            Object result = null;
            if (getStatusByPlayer != null && player != null && getStatusByPlayer.getParameterTypes()[0].isInstance(player)) {
                result = getStatusByPlayer.invoke(null, player);
            } else if (getStatusByUuid != null && uuid != null) {
                result = getStatusByUuid.invoke(null, uuid);
            }
            if (result == null) {
                return PremiumStatus.UNKNOWN;
            }
            Boolean prem = (Boolean) isPremium.invoke(result);
            if (Boolean.TRUE.equals(prem)) {
                return result == onlineEnum ? PremiumStatus.ONLINE_MODE : PremiumStatus.PREMIUM_VERIFIED;
            }
            return PremiumStatus.OFFLINE_FALLBACK;
        } catch (Throwable t) {
            return PremiumStatus.UNKNOWN;
        }
    }
}
