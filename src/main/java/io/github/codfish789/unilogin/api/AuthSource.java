package io.github.codfish789.unilogin.api;

/**
 * Account identity source ({@code accounts.auth_source}).
 *
 * @since 1.0.0
 */
public enum AuthSource {
    /** Password-created offline identity ({@code uuid} is NULL; main identity is {@code username_lower}). */
    OFFLINE,
    /** Strongly trusted premium identity (TrueUUID premium signal, online-mode session, SPI, admin bind); {@code uuid} is non-null. */
    PREMIUM_VERIFIED,
    /** Non-offline UUID arrival without strong premium evidence, or legacy password migration binding; always requires a password. */
    UNKNOWN
}
