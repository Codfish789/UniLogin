package io.github.codfish789.unilogin.api;

/**
 * Identity source of an account, as persisted in {@code unilogin_accounts.auth_source}.
 *
 * @since 1.0.0
 */
public enum AuthSource {
    /** Password-created offline identity (all accounts on the 1.6.4 branch). */
    OFFLINE,
    /** Strongly trusted premium identity (TrueUUID, online-mode, SPI, administrator binding). */
    PREMIUM_VERIFIED,
    /** Non-offline UUID arriving without strong premium evidence; always requires a password. */
    UNKNOWN
}
