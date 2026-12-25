package io.github.codfish789.unilogin.server;

import com.mojang.authlib.GameProfile;

/**
 * Static hook called by the coremod-injected code at the head of
 * {@code ServerConfigurationManager.allowUserToConnect} (Forge 1.8.9 has no login-stage event
 * before vanilla's same-name kick). Returns a refusal message (vanilla closes the NEW
 * connection with it) when a live old session for the same name (case-insensitive) or UUID
 * exists; null lets the login proceed.
 *
 * <p>Fail-open on hook failure: a missing runtime (e.g. mod disabled / shutdown) keeps
 * vanilla behaviour; it never throws into vanilla login handling.</p>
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
