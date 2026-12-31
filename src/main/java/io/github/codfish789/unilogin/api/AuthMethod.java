package io.github.codfish789.unilogin.api;

/**
 * How an authentication succeeded. Protocol values match {@code S2C_AUTH_RESULT.authMethod}.
 *
 * @since 1.0.0
 */
public enum AuthMethod {
    /** Password verification (protocol value 1). */
    PASSWORD(1),
    /** Strong/trusted premium auto-login (protocol value 2). */
    PREMIUM_AUTO(2),
    /** Server-side IP session (protocol value 3). */
    IP_SESSION(3),
    /** Administrator {@code forcelogin} (protocol value 4). */
    FORCE_LOGIN(4);

    private final int protocolValue;

    AuthMethod(int protocolValue) {
        this.protocolValue = protocolValue;
    }

    /**
     * Returns the protocol {@code authMethod} byte value.
     *
     * @return 1..4
     * @since 1.0.0
     */
    public int getProtocolValue() {
        return protocolValue;
    }
}
