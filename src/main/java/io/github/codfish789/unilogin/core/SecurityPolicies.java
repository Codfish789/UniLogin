package io.github.codfish789.unilogin.core;

/**
 * Pure, Minecraft-free security and network policy helpers shared between runtime hooks and
 * unit tests (C-01, C-12, H-03, H-04, H-05).
 */
public final class SecurityPolicies {
    /** Maximum Euclidean distance (blocks) from player to a resynced block (C-12). */
    public static final double MAX_RESYNC_DISTANCE = 16.0;
    public static final double MAX_RESYNC_DISTANCE_SQ = MAX_RESYNC_DISTANCE * MAX_RESYNC_DISTANCE;

    private SecurityPolicies() {
    }

    /** C-01: determines whether a command sender is authorized to invoke UniLogin admin subcommands. */
    public static boolean canExecuteAdmin(boolean isPlayer, boolean playerAuthenticated,
                                          boolean hasEntity, boolean isTrustedConsoleOrRcon,
                                          boolean hasRequiredPermission) {
        if (isPlayer) {
            return playerAuthenticated && hasRequiredPermission;
        }
        if (hasEntity) {
            return false;
        }
        return isTrustedConsoleOrRcon && hasRequiredPermission;
    }

    /** C-01: resolves audit actor name accurately without spoofing CONSOLE for non-server sources. */
    public static String resolveActorName(String playerName, String textName,
                                          boolean isMinecraftServer, boolean isRcon) {
        if (playerName != null && !playerName.isBlank()) {
            return playerName;
        }
        if (isMinecraftServer) {
            return "CONSOLE";
        }
        if (textName != null && !textName.isBlank()) {
            return textName;
        }
        return isRcon ? "RCON" : "UNKNOWN";
    }

    /** C-12: true iff block center (bx+0.5, by+0.5, bz+0.5) is within 16 blocks of player. */
    public static boolean withinBlockResyncReach(double px, double py, double pz, int bx, int by, int bz) {
        if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz)) {
            return false;
        }
        double dx = (bx + 0.5) - px;
        double dy = (by + 0.5) - py;
        double dz = (bz + 0.5) - pz;
        return (dx * dx + dy * dy + dz * dz) <= MAX_RESYNC_DISTANCE_SQ;
    }

    /** H-03: determines whether authentication is exempt/dormant for a login. */
    public static boolean isLoginExempt(boolean dedicatedServer, boolean onlineMode, boolean enableInOnlineMode,
                                        boolean lanPublished, boolean lanAuthEnabled, boolean lanHostBypass,
                                        boolean isSingleplayerOwner) {
        if (dedicatedServer) {
            return onlineMode && !enableInOnlineMode;
        }
        // Integrated server: plain singleplayer (not published to LAN) is always exempt.
        if (!lanPublished) {
            return true;
        }
        // Published to LAN: remote players require auth when lan.authEnabled=true; host bypassed iff lan.hostBypass=true.
        return !lanAuthEnabled || (lanHostBypass && isSingleplayerOwner);
    }

    /** H-04 & H-05: normalizes arrival IP and computes IP-feature eligibility fail-closed. */
    public static void populateArrivalIp(AuthLogic.Arrival a, String ipRaw, Config cfg, boolean viaTrustedProxy) {
        String normalized = IpUtil.normalize(ipRaw);
        boolean validIp = normalized != null;
        String effectiveIp = validIp ? normalized : (ipRaw == null || ipRaw.isBlank() ? "unknown" : ipRaw);
        boolean loopback = validIp && IpUtil.isLoopback(effectiveIp);
        boolean trustedPeer = validIp && !viaTrustedProxy
                && IpUtil.matchesAny(effectiveIp, IpUtil.parseList(cfg.trustedProxies));
        // H-05: non-IP addresses ("local", "<unknown>", unparseable) fail closed (ipConfirmed = false).
        // Until a forwarding protocol is verified, the peer address identifies the proxy only.
        boolean ipConfirmed = validIp && !loopback && !trustedPeer
                && !"0.0.0.0".equals(normalized) && !"::".equals(normalized)
                && (viaTrustedProxy || "NONE".equals(cfg.proxyMode));
        a.effectiveIp = effectiveIp;
        a.ipConfirmed = ipConfirmed;
        a.viaTrustedProxy = viaTrustedProxy;
        // H-04: proxy.allowIp* flags apply strictly when viaTrustedProxy == true; direct connections use ipConfirmed.
        if (viaTrustedProxy) {
            a.ipSessionAllowed = ipConfirmed && cfg.allowIpSession;
            a.ipBanAllowed = ipConfirmed && cfg.allowIpBan;
            a.ipRegLimitAllowed = ipConfirmed && cfg.allowIpRegistrationLimit;
        } else {
            a.ipSessionAllowed = ipConfirmed;
            a.ipBanAllowed = ipConfirmed;
            a.ipRegLimitAllowed = ipConfirmed;
        }
        a.ipWhitelisted = validIp && IpUtil.matchesAny(effectiveIp, IpUtil.parseList(cfg.ipWhitelist));
    }
}
