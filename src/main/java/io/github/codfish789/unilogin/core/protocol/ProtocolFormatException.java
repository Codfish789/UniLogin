package io.github.codfish789.unilogin.core.protocol;

/**
 * Structural protocol error with a classification. Messages never contain payload bytes.
 */
public final class ProtocolFormatException extends Exception {
    private static final long serialVersionUID = 1L;

    public enum Kind {
        /** Malformed / truncated / trailing bytes / invalid field values; counts as a violation. */
        MALFORMED,
        /** Recognisable common header but protocolVersion != 1: downgrade, not a violation. */
        VERSION_MISMATCH
    }

    private final Kind kind;

    public ProtocolFormatException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }
}
