package io.github.codfish789.unilogin.storage;

/**
 * Storage failure (connection, SQL, schema, queue saturation). Always treated as fail-closed by the
 * auth layer: unauthenticated players are never released because of it. Messages never include
 * connection strings, credentials, hashes or player data.
 */
public class StorageException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
