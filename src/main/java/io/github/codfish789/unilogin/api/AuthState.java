package io.github.codfish789.unilogin.api;

/**
 * Authentication state of an online player as tracked by UniLogin.
 *
 * @since 1.0.0
 */
public enum AuthState {
    /** Online but not yet authenticated (waiting for challenge/hello/submit, retrying, registering or restoring). Locked. */
    UNAUTHENTICATED,
    /** A submitted attempt has been accepted and is being verified asynchronously. Never sufficient to allow play. */
    AUTHENTICATING,
    /** Authentication completed successfully; the player is unlocked. */
    AUTHENTICATED,
    /** Authentication is not applicable for this player (online-mode dormancy, singleplayer, LAN auth disabled, LAN host bypass). */
    EXEMPT
}
