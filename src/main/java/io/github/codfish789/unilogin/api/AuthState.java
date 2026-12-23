package io.github.codfish789.unilogin.api;

/**
 * Authentication state of an online player. Unknown or offline players are reported as
 * {@link #UNAUTHENTICATED}.
 *
 * @since 1.0.0
 */
public enum AuthState {
    /** Online but not authenticated; the player is locked. */
    UNAUTHENTICATED,
    /** A verification/registration submission is being processed asynchronously. */
    AUTHENTICATING,
    /** Authenticated and unlocked. */
    AUTHENTICATED,
    /** This player does not need authentication (online-mode dormancy, singleplayer, LAN bypass, fake players). */
    EXEMPT
}
