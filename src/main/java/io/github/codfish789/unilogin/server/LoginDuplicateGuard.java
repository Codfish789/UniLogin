package io.github.codfish789.unilogin.server;

import com.mojang.authlib.GameProfile;

/**
 * Static hook called by the coremod-injected guard at the head of
 * {@code ServerConfigurationManager.allowUserToConnect}. Returns a localized refusal string
 * when a live session or online player already exists for the same name (case-insensitive) or
 * UUID, preserving the existing connection; returns {@code null} to let vanilla proceed.
 */
public final class LoginDuplicateGuard {

    private LoginDuplicateGuard() {
    }

    public static String deny(GameProfile profile) {
        try {
            if (profile == null) {
                return null;
            }
            return UniLoginRuntime.duplicateLoginReason(profile.getName(), profile.getId());
        } catch (Throwable t) {
            return null;
        }
    }
}
