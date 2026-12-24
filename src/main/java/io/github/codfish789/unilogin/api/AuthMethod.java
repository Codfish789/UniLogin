package io.github.codfish789.unilogin.api;

/**
 * Authentication methods. Wire values match the protocol {@code authMethod u8} field.
 *
 * @since 1.0.0
 */
public enum AuthMethod {
    /** Password verification (command, GUI, migration, self-registration auto-login, first password). */
    PASSWORD(1),
    /** Passwordless strong-premium auto pass ({@code premium.policy}). */
    PREMIUM_AUTO(2),
    /** Server-side IP session (only {@code OFFLINE} accounts that previously authenticated with PASSWORD). */
    IP_SESSION(3),
    /** Administrator {@code /unilogin forcelogin}. */
    FORCE_LOGIN(4);

    private final int protocolValue;

    AuthMethod(int protocolValue) {
        this.protocolValue = protocolValue;
    }

    /**
     * Wire value used by {@code S2C_AUTH_RESULT.authMethod}.
     *
     * @return protocol value 1..4
     * @since 1.0.0
     */
    public int getProtocolValue() {
        return protocolValue;
    }

    /**
     * Maps a protocol value to a method, or {@code null} for 0/unknown values.
     *
     * @param value protocol value
     * @return matching method or {@code null}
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
