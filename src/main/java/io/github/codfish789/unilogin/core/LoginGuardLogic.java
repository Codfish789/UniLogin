package io.github.codfish789.unilogin.core;

import java.util.Locale;
import java.util.UUID;

/**
 * Pure (Minecraft-free) anti-impersonation decision logic for NeoForge: decides whether an
 * incoming login identity collides with an online session before the player list is touched.
 * Unit-testable without a server; {@link AuthManager#preJoinReject} feeds it the live sessions.
 */
public final class LoginGuardLogic {
    private LoginGuardLogic() {
    }

    /** Snapshot of a session identity. {@code online} is false for CLOSED sessions. */
    public static final class Candidate {
        public final UUID uuid;
        public final String username;
        public final String usernameLower;
        public final boolean online;

        public Candidate(UUID uuid, String username, boolean online) {
            this.uuid = uuid;
            this.username = username == null ? "" : username;
            this.usernameLower = this.username.toLowerCase(Locale.ROOT);
            this.online = online;
        }
    }

    /**
     * UUID vanilla resolves for this login: a provided online-mode UUID is kept; a null UUID
     * (offline login seen before {@code createFakeProfile}) becomes the stable OfflinePlayer UUID.
     */
    public static UUID effectiveUuid(UUID incoming, String username) {
        return incoming != null ? incoming : ApiBridge.offlineUuid(username == null ? "" : username);
    }

    /**
     * Returns the online candidate colliding with the incoming identity (same UUID or same
     * case-insensitive username), or null when the login may proceed. Mirrors the established
     * PlayerLoggedInEvent fallback: a same-UUID hit wins over a same-username hit, and CLOSED
     * sessions never block a reconnect.
     */
    public static Candidate findConflict(Iterable<Candidate> onlineSessions, UUID incomingUuid,
                                         String incomingUsername) {
        if (onlineSessions == null || incomingUuid == null || incomingUsername == null || incomingUsername.isEmpty()) {
            return null;
        }
        String lower = incomingUsername.toLowerCase(Locale.ROOT);
        Candidate sameName = null;
        for (Candidate c : onlineSessions) {
            if (c == null || !c.online) {
                continue;
            }
            if (incomingUuid.equals(c.uuid)) {
                return c;
            }
            if (sameName == null && lower.equals(c.usernameLower)) {
                sameName = c;
            }
        }
        return sameName;
    }
}
