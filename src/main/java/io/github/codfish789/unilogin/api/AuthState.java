package io.github.codfish789.unilogin.api;

/** Per-player authentication state (API.md 2.2). */
public enum AuthState {
    /** Online but not yet authenticated (also returned for unknown/offline UUIDs). */
    UNAUTHENTICATED,
    /** A verification is in progress; not a grant. */
    AUTHENTICATING,
    /** Authenticated and unlocked. */
    AUTHENTICATED,
    /** No authentication required (online-mode sleep, singleplayer, LAN bypass, non-player). */
    EXEMPT
}
