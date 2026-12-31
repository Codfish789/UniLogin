package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.api.UniLoginApiException;

/**
 * Process-wide holder of the installed {@link ApiBackend}. Internal.
 */
public final class ApiGateway {
    private static volatile ApiBackend backend;
    private static volatile boolean stopping;

    private ApiGateway() {
    }

    /**
     * Installs the backend (server startup). Internal.
     *
     * @param newBackend backend instance
     */
    public static void install(ApiBackend newBackend) {
        backend = newBackend;
        stopping = false;
    }

    /**
     * Uninstalls the backend on server stop. Internal.
     *
     * @param installed the backend being stopped
     */
    public static void uninstall(ApiBackend installed) {
        if (backend == installed) {
            stopping = true;
        }
    }

    /**
     * Full uninstall on world/server shutdown. Internal.
     */
    public static void clear() {
        backend = null;
        stopping = false;
    }

    /**
     * Whether a backend is currently installed.
     *
     * @return true when initialized
     */
    public static boolean isInstalled() {
        return backend != null && !stopping;
    }

    /**
     * Returns the backend or throws when the API is not initialized.
     *
     * @return backend
     */
    public static ApiBackend require() {
        ApiBackend b = backend;
        if (b == null || stopping) {
            throw new UniLoginApiException("UniLogin API is not initialized");
        }
        return b;
    }

    /**
     * Returns the backend, which is guaranteed non-null after {@link #require()}.
     *
     * @return backend
     */
    public static ApiBackend backend() {
        return backend;
    }
}
