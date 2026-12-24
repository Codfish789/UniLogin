package io.github.codfish789.unilogin.api;

/**
 * Why a player was logged out.
 *
 * @since 1.0.0
 */
public enum LogoutReason {
    /** Player executed {@code /logout}. */
    COMMAND_LOGOUT,
    /** Player deleted their own account with {@code /unregister}. */
    SELF_UNREGISTER,
    /** Administrator unregistered/reset the online target. */
    ADMIN_RESET,
    /** Administrator forced a password change and the authenticated target was kicked. */
    ADMIN_PASSWORD_CHANGE
}
