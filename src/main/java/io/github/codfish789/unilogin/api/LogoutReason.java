package io.github.codfish789.unilogin.api;

/**
 * Reason a player was logged out (event {@code UniLoginLogoutEvent}).
 *
 * @since 1.0.0
 */
public enum LogoutReason {
    /** Player executed {@code /logout}. */
    COMMAND_LOGOUT,
    /** Player successfully executed {@code /unregister <password>}. */
    SELF_UNREGISTER,
    /** An administrator removed the account or reset the authenticated state. */
    ADMIN_RESET,
    /** An administrator forced a password change and kicked the authenticated target. */
    ADMIN_PASSWORD_CHANGE
}
