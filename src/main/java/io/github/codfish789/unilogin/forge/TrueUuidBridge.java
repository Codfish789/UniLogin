package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Method;
import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional TrueUUID soft integration via reflection only (no compile dependency). Any missing class,
 * method or exception is treated as "not strong premium" and never blocks login.
 */
public final class TrueUuidBridge {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static volatile boolean warned;

    private TrueUuidBridge() {
    }

    public static boolean isStrongPremium(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        try {
            Class<?> api = Class.forName("cn.alini.trueuuid.api.TrueuuidApi");
            Object status = null;
            try {
                Method m = api.getMethod("getStatus", ServerPlayer.class);
                status = m.invoke(null, player);
            } catch (NoSuchMethodException e) {
                try {
                    Method m = api.getMethod("getStatus", UUID.class);
                    status = m.invoke(null, player.getUUID());
                } catch (NoSuchMethodException e2) {
                    return false;
                }
            }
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
        } catch (ClassNotFoundException e) {
            return false;
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.debug("UniLogin TrueUUID reflection unavailable: {}", t.getClass().getSimpleName());
            }
            return false;
        }
    }
}
