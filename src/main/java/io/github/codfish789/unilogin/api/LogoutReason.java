package io.github.codfish789.unilogin.api;

/** Reasons for {@code UniLoginLogoutEvent} (API.md 2.5). */
public enum LogoutReason {
    COMMAND_LOGOUT,
    SELF_UNREGISTER,
    ADMIN_RESET,
    ADMIN_PASSWORD_CHANGE
}
