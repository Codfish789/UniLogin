package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Method;
import java.util.UUID;

import net.minecraft.entity.player.ServerPlayerEntity;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * Optional TrueUUID soft integration via reflection only (no compile dependency). Any missing class,
 * method or exception is treated as "not strong premium" and never blocks login.
 *
 * <p>Upstream API (TrueUUID, newer Forge versions): {@code cn.alini.trueuuid.api.TrueuuidApi.getStatus(ServerPlayer)} (or
 * {@code getStatus(UUID)}) returning an {@code AccountStatus} whose {@code isPremium()} is true for
 * {@code PREMIUM_VERIFIED}/{@code ONLINE_MODE} and false for {@code OFFLINE_FALLBACK}/{@code UNKNOWN}.</p>
 */
public final class TrueUuidBridge {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static volatile boolean warned;

    private TrueUuidBridge() {
    }

    public static boolean isStrongPremium(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        try {
            Class<?> api = Class.forName("cn.alini.trueuuid.api.TrueuuidApi");
            Object status;
            try {
                Method m = api.getMethod("getStatus", ServerPlayerEntity.class);
                status = m.invoke(null, player);
            } catch (NoSuchMethodException e) {
                return evaluate(api, api.getMethod("getStatus", UUID.class).invoke(null, player.getUniqueID()));
            }
            return evaluate(api, status);
        } catch (ClassNotFoundException e) {
            return false;
        } catch (Throwable t) {
            warnOnce(t);
            return false;
        }
    }

    /**
     * UUID-only reflection path (used when no ServerPlayer instance is available and by unit tests
     * against an upstream-API stub). Returns false when TrueUUID is absent or any step fails.
     */
    public static boolean isStrongPremium(UUID incomingUuid) {
        if (incomingUuid == null) {
            return false;
        }
        try {
            Class<?> api = Class.forName("cn.alini.trueuuid.api.TrueuuidApi");
            return evaluate(api, api.getMethod("getStatus", UUID.class).invoke(null, incomingUuid));
        } catch (ClassNotFoundException e) {
            return false;
        } catch (Throwable t) {
            warnOnce(t);
            return false;
        }
    }

    private static boolean evaluate(Class<?> api, Object status) throws Exception {
        if (status == null) {
            return false;
        }
        try {
            Method premium = status.getClass().getMethod("isPremium");
            return Boolean.TRUE.equals(premium.invoke(status));
        } catch (NoSuchMethodException e) {
            Method premium = api.getMethod("isPremium", status.getClass());
            return Boolean.TRUE.equals(premium.invoke(null, status));
        }
    }

    private static void warnOnce(Throwable t) {
        if (!warned) {
            warned = true;
            LOG.debug("UniLogin TrueUUID reflection unavailable: {}", t.getClass().getSimpleName());
        }
    }
}
