package io.github.codfish789.unilogin.core;

import net.minecraft.server.level.ServerPlayer;

/** Static holder for the per-server authentication core (server thread lifecycle). */
public final class UniLoginRuntime {
    private static volatile AuthManager auth;

    private UniLoginRuntime() {
    }

    public static void set(AuthManager manager) {
        auth = manager;
    }

    public static AuthManager auth() {
        return auth;
    }

    public static void clear(AuthManager manager) {
        if (auth == manager) {
            auth = null;
        }
    }

    /** Network handler entry point (server main thread). */
    public static void onClientFrame(ServerPlayer player, int type, byte[] appFrame, boolean oversized) {
        AuthManager a = auth;
        if (a != null) {
            a.onClientFrame(player, type, appFrame, oversized);
        }
    }
}
