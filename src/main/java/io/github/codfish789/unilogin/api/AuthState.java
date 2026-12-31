package io.github.codfish789.unilogin.api;

/**
 * Authentication state of an online player.
 *
 * @since 1.0.0
 */
public enum AuthState {
    /** Online but not yet authenticated (waiting for challenge/hello/submission/retry/registration/restore); still locked. */
    UNAUTHENTICATED,
    /** A credential submission was accepted and is being verified asynchronously. Never treat this as trusted. */
    AUTHENTICATING,
    /** Fully authenticated; protection lifted. */
    AUTHENTICATED,
    /** Authentication not applicable: dormant online-mode, singleplayer, LAN auth disabled, LAN host bypass, fake players. */
    EXEMPT
}
