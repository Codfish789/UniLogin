package io.github.codfish789.unilogin.api;

/**
 * Identity source of an account.
 *
 * @since 1.0.0
 */
public enum AuthSource {
    /** Password-established offline identity (offline arrival; all 1.6.4 accounts). Never auto-login except optional IP session. */
    OFFLINE,
    /** Strongly-trusted premium identity (TrueUUID strong signal, online-mode session, SPI, or administrator binding). */
    PREMIUM_VERIFIED,
    /** Non-offline UUID without strong premium evidence, or migrated-by-password binding. Always requires a password. */
    UNKNOWN
}
