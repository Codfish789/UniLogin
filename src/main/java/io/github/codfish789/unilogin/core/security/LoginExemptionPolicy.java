package io.github.codfish789.unilogin.core.security;

/** H-03: online-mode dormancy applies only to dedicated servers. */
public final class LoginExemptionPolicy {
    private LoginExemptionPolicy() {}

    /** An integrated server also enables online mode, even for guests without a verified session. */
    public static boolean onlineModeVerifiesIdentity(boolean dedicated, boolean onlineMode, boolean enableInOnlineMode) {
        return dedicated && onlineMode && enableInOnlineMode;
    }

    public static boolean isExempt(boolean dedicated, boolean onlineMode, boolean enableInOnlineMode,
                                   boolean lanPublished, boolean lanAuthEnabled, boolean hostBypass,
                                   boolean isOwner) {
        if (dedicated) {
            return onlineMode && !enableInOnlineMode;
        }
        return !lanPublished || !lanAuthEnabled || (hostBypass && isOwner);
    }
}
