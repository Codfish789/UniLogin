package io.github.codfish789.unilogin.api;

/**
 * How a successful authentication was granted. Mirrors protocol {@code authMethod} values 1..4.
 *
 * @since 1.0.0
 */
public enum AuthMethod {
    /** Password verified (value 1). */
    PASSWORD(1),
    /** Strongly trusted premium (or explicitly enabled heuristic) auto-pass (value 2). */
    PREMIUM_AUTO(2),
    /** Server-side IP session for an OFFLINE account (value 3). */
    IP_SESSION(3),
    /** Administrator forced login (value 4). */
    FORCE_LOGIN(4);

    private final int protocolValue;

    AuthMethod(int protocolValue) {
        this.protocolValue = protocolValue;
    }

    /**
     * Returns the protocol {@code authMethod} value (1..4).
     *
     * @return protocol value
     * @since 1.0.0
     */
    public int getProtocolValue() {
        return protocolValue;
    }

    /**
     * Maps a protocol {@code authMethod} byte to an enum value.
     *
     * @param value protocol value 1..4
     * @return matching method, or {@code null} for 0/unknown
     * @since 1.0.0
     */
    public static AuthMethod fromProtocolValue(int value) {
        for (AuthMethod method : values()) {
            if (method.protocolValue == value) {
                return method;
            }
        }
        return null;
    }
}
