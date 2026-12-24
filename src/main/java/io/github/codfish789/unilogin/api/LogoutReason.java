package io.github.codfish789.unilogin.api;

/**
 * Reasons an authenticated player was logged out / reset.
 *
 * @since 1.0.0
 */
public enum LogoutReason {
    /** Player executed {@code /logout}. */
    COMMAND_LOGOUT,
    /** Player deleted their own account with {@code /unregister}. */
    SELF_UNREGISTER,
    /** An administrator deleted/reset the account ({@code /unilogin unregister}). */
    ADMIN_RESET,
    /** An administrator changed the password and kicked the authenticated player. */
    ADMIN_PASSWORD_CHANGE
}
