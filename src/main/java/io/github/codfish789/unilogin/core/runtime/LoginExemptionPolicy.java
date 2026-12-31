package io.github.codfish789.unilogin.core.runtime;

/** Login policy for dedicated servers, private worlds and published integrated servers. */
public final class LoginExemptionPolicy {
    private LoginExemptionPolicy() {}

    public static boolean isLoginExempt(boolean dedicated, boolean onlineMode, boolean enableInOnlineMode,
                                        boolean published, boolean lanAuthEnabled, boolean hostBypass,
                                        boolean owner) {
        if (dedicated) {
            return onlineMode && !enableInOnlineMode;
        }
        return !published || !lanAuthEnabled || (hostBypass && owner);
    }

    /** Integrated servers can report online mode even for LAN connections. */
    public static boolean verifiedByOnlineMode(boolean dedicated, boolean onlineMode, boolean enableInOnlineMode) {
        return dedicated && onlineMode && enableInOnlineMode;
    }
}
