package io.github.codfish789.unilogin.db;

/**
 * Fail-closed storage failure. Messages carry classification metadata only; never SQL,
 * credentials or row contents.
 */
public final class StorageException extends RuntimeException {

    public enum Kind {
        /** Connection/schema/IO failure: authentication must fail closed. */
        UNAVAILABLE,
        /** Storage is shutting down / closed. */
        CLOSED,
        /** Username already exists (unique conflict). */
        DUPLICATE,
        /** Per-IP registration limit reached. */
        IP_LIMIT,
        NOT_FOUND,
        /** Stored row changed concurrently (hash/identity/binding conflict). */
        CREDENTIALS_CHANGED,
        /** Account is temporarily banned (see {@link #banUntil}). */
        BANNED,
        /** Target UUID already in use by another account. */
        UUID_IN_USE,
        /** Target account already bound to another UUID. */
        UUID_ALREADY_BOUND,
        GENERIC
    }

    public final Kind kind;
    public final long banUntil;

    public StorageException(Kind kind, String message) {
        this(kind, message, 0L, null);
    }

    public StorageException(Kind kind, String message, Throwable cause) {
        this(kind, message, 0L, cause);
    }

    public StorageException(Kind kind, String message, long banUntil, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.banUntil = banUntil;
    }
}
