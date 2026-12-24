package io.github.codfish789.unilogin.api;

/** How a player was granted access; wire values match PROTOCOL authMethod 1..4. */
public enum AuthMethod {
    PASSWORD(1),
    PREMIUM_AUTO(2),
    IP_SESSION(3),
    FORCE_LOGIN(4);

    private final int wireValue;

    AuthMethod(int wireValue) {
        this.wireValue = wireValue;
    }

    public int wireValue() {
        return wireValue;
    }
}
