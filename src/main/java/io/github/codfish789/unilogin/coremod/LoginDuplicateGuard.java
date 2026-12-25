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
 * Pre-login duplicate-login guard for Forge 1.12.2.
 *
 * <p>Injected at the HEAD of {@code NetHandlerLoginServer.tryAcceptPlayer}, which runs before
 * {@code PlayerList.createPlayerForUser} would kick every existing player sharing the incoming
 * UUID ({@code multiplayer.disconnect.duplicate_login}). If a live session or online player
 * already uses the same name (case-insensitive) or UUID, the NEW login is disconnected with the
 * localized {@code unilogin.kick.alreadyOnline} text and the method is aborted by exception;
 * the old session, its connection and its player-list entry are never disturbed.</p>
 *
 * <p>The incoming profile is read reflectively by field type, so the hook is independent of
 * MCP/SRG field names. Exempt joins (auth dormant: online-mode with enableInOnlineMode=false,
 * LAN auth disabled, host bypass) keep vanilla behaviour.</p>
 */
public final class LoginDuplicateGuard {

    private LoginDuplicateGuard() {
    }

    /** Injected hook. Never throws a normal exception; only DuplicateLoginAbort for refusal. */
    public static void check(Object handlerObj) {
        try {
            if (!(handlerObj instanceof NetHandlerLoginServer)) {
                return;
            }
            NetHandlerLoginServer handler = (NetHandlerLoginServer) handlerObj;
            GameProfile profile = readProfile(handler);
            if (profile == null || profile.getName() == null || profile.getName().isEmpty()) {
                return;
            }
            UniLoginRuntime rt = UniLoginRuntime.get();
            if (rt == null) {
                return;
            }
            String name = profile.getName();
            if (rt.isJoinExemptName(name)) {
                return; // authentication dormant for this join class: keep vanilla duplicate behaviour
            }
            UUID id = profile.getId();
            if (id == null) {
                id = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
            }
            if (!rt.hasActiveDuplicate(name, id)) {
                return;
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
            throw DuplicateLoginAbort.INSTANCE;
        } catch (DuplicateLoginAbort abort) {
            throw abort;
        } catch (Throwable t) {
            // Never break the login pipeline because of the guard itself.
            UniLoginMod.LOGGER.warn("UniLogin duplicate-login guard error ({})", t.getClass().getSimpleName());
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
