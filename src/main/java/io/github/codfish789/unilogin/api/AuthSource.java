package io.github.codfish789.unilogin.api;

/** Account identity source (API.md 2.1; storage {@code auth_source}). */
public enum AuthSource {
    /** Password-created offline identity; may only use optional IP session. */
    OFFLINE,
    /** Strongly trusted premium identity; password policy decides free pass. */
    PREMIUM_VERIFIED,
    /** Non-offline UUID without strong premium evidence, or unknown/unresolvable. Always needs password. */
    UNKNOWN
}
