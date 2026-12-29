package io.github.codfish789.unilogin.coremod;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.server.UniLoginRuntime;
import net.minecraft.server.network.NetHandlerLoginServer;
import net.minecraft.util.text.TextComponentString;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Pre-login duplicate-login guard for Forge 1.12.2 (H-12: clean boolean early return instead
 * of exception-driven control flow).
 *
 * <p>Injected at the HEAD of {@code NetHandlerLoginServer.tryAcceptPlayer}: if a live session
 * or online player already uses the same name (case-insensitive) or UUID, disconnects the NEW
 * connection with {@code unilogin.kick.alreadyOnline} and returns {@code true} so the patched
 * method executes a normal {@code RETURN} without disturbing the existing session.</p>
 */
public final class LoginDuplicateGuard {

    private LoginDuplicateGuard() {
    }

    /** Injected hook: returns true when the duplicate login was disconnected and tryAcceptPlayer must return. */
    public static boolean shouldAbort(Object handlerObj) {
        try {
            if (!(handlerObj instanceof NetHandlerLoginServer)) {
                return false;
            }
            NetHandlerLoginServer handler = (NetHandlerLoginServer) handlerObj;
            GameProfile profile = readProfile(handler);
            if (profile == null || profile.getName() == null || profile.getName().isEmpty()) {
                return false;
            }
            UniLoginRuntime rt = UniLoginRuntime.get();
            if (rt == null) {
                return false;
            }
            String name = profile.getName();
            if (rt.isJoinExemptName(name)) {
                return false;
            }
            UUID id = profile.getId();
            if (id == null) {
                id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
            }
            if (!rt.hasActiveDuplicate(name, id)) {
                return false;
            }
            UniLoginMod.LOGGER.info(
                    "UniLogin: refused duplicate login for {} before vanilla duplicate-kick; existing session preserved",
                    name);
            rt.auditDuplicateLoginReject(name);
            try {
                handler.disconnect(new TextComponentString(rt.duplicateLoginMessage()));
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: duplicate-login disconnect failed ({})",
                        t.getClass().getSimpleName());
            }
            return true;
        } catch (Throwable t) {
            UniLoginMod.LOGGER.warn("UniLogin duplicate-login guard error ({})", t.getClass().getSimpleName());
            return false;
        }
    }

    private static GameProfile readProfile(Object handler) {
        try {
            for (Field f : handler.getClass().getDeclaredFields()) {
                if (GameProfile.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object v = f.get(handler);
                    if (v instanceof GameProfile) {
                        return (GameProfile) v;
                    }
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return null;
    }
}
