package io.github.codfish789.unilogin.core.runtime;

import java.util.UUID;

/**
 * Server-platform bridge implemented by the Forge layer. All methods are safe to call from any
 * thread; implementations schedule player work onto the server main thread.
 */
public interface RuntimeBridge {
    long now();

    void runOnMain(Runnable task);

    /**
     * True when the calling thread may mutate world/player state (the server thread). Forge
     * returns false for Netty/other threads so void restore can defer instead of racing the
     * server tick. Test/back-end bridges default to true.
     */
    default boolean isServerThread() {
        return true;
    }

    /** Sends [discriminator][appFrame] to the player; no-op if offline. */
    void sendFrame(UUID playerId, int messageType, byte[] appFrame);

    /** Sends a legacy-formatted system chat message. */
    void chat(UUID playerId, String legacyText);

    /** Vanilla disconnect with a legacy-formatted message. */
    void disconnect(UUID playerId, String legacyText);

    boolean isOnline(UUID playerId);

    /** Online player's UUID by lower-case username, or null. */
    UUID findOnlineUuid(String usernameLower);

    int opLevel(UUID playerId);

    /** Effective normalised IP (never null for a real connection). */
    String playerIp(UUID playerId);

    /** True when the effective IP is trustworthy for IP bans/sessions (non-loopback, confirmed). */
    boolean isIpConfirmed(UUID playerId);

    /** Dimension registry key, e.g. minecraft:overworld. */
    String dimension(UUID playerId);

    /** {x, y, z, yaw, pitch}. */
    double[] position(UUID playerId);

    /** Called on the server thread. Return null while the player entity is not yet available. */
    default LockedVitals createLockedVitals(UUID playerId) {
        return null;
    }

    /** Gzip-compressed vanilla inventory NBT, or null when capture is unsupported/failed. */
    byte[] captureInventoryGzip(UUID playerId);

    /** Replaces the player's inventory from gzip NBT; returns false when invalid/failed. */
    boolean restoreInventoryGzip(UUID playerId, byte[] gzip);

    /** Check the complete platform inventory before touching a player's live slots. */
    default boolean validateInventoryGzip(UUID playerId, byte[] gzip) {
        return false;
    }

    /** Empty the backed-up slots without dropping items, and resynchronize the client. */
    default boolean clearInventory(UUID playerId) {
        return false;
    }

    /** Save the restored player synchronously and verify that the save succeeded. */
    default boolean savePlayerData(UUID playerId) {
        return false;
    }

    /** Move to a standable, safe point in the overworld. */
    default boolean teleportToSafeSpawn(UUID playerId) {
        return false;
    }

    boolean teleport(UUID playerId, String dimension, double x, double y, double z, float yaw, float pitch);

    // ---- UX_STANDARD title reminders (default no-op for test bridges) ----

    /** Shows the persistent gradient title (localized plain word, e.g. Register/Login) + subtitle. */
    default void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
    }

    /**
     * Forced-CHAT custom title: a legacy-formatted main title (no automatic brackets). The default
     * falls back to the plain reminder-title hook for non-Forge test bridges.
     */
    default void reminderTitleCustom(UUID playerId, String titleLegacy, String subtitleLegacy) {
        reminderTitle(playerId, titleLegacy, subtitleLegacy);
    }

    /** Refreshes only the (static, command-only) subtitle of an already displayed title. */
    default void reminderSubtitle(UUID playerId, String subtitleLegacy) {
    }

    /**
     * Shows/refreshes the actionbar (overlay message above the hotbar) with the per-second
     * countdown + remaining attempts. Sent on every reminder tick including the vanilla/no-hello
     * path (never gated on ClientHello).
     */
    default void reminderActionbar(UUID playerId, String legacyText) {
    }

    /** Clears the persistent reminder: title, subtitle and the actionbar (empty overlay). */
    default void clearReminderTitle(UUID playerId) {
    }

    /**
     * task-76: re-sends the full player-info / Tab list to a player after authentication. While a
     * player is locked (and during the pre-void join window) player-info packets are stripped to
     * the player's own entry so no other player names/UUIDs/skins leak.
     */
    default void restorePlayerList(UUID playerId) {
    }

    /**
     * task-96: called on every /logout (or /unregister) relock: actively hides other online players
     * from the locked player's Tab and clears Team / Scoreboard (sidebar) / BossBar metadata already
     * present on the client from the authenticated phase, without mutating server-side state or
     * removing viewers. No-op unless effective void isolation is active.
     */
    default void lockHideMetadata(UUID playerId) {
    }

    /**
     * task-96: called after a successful authentication in void mode: re-sends Teams, displayed
     * objectives + scores + display slots, and BossBar add packets for every command boss bar the
     * player is a viewer of (the client model was cleared on the previous relock).
     */
    default void restoreScoreboardAndBossBars(UUID playerId) {
    }

    // ---- UX_STANDARD void isolation (default no-op for test bridges) ----

    /** Vanilla game mode id: 0 survival, 1 creative, 2 adventure, 3 spectator. */
    default int gameMode(UUID playerId) {
        return 0;
    }

    default boolean setGameMode(UUID playerId, int gameMode) {
        return false;
    }

    /** Overworld shared spawn position {x,y,z,yaw,pitch} for stale-void rescue. */
    default double[] overworldSpawn(UUID playerId) {
        return new double[]{0.5, 64.0, 0.5, 0.0, 0.0};
    }
}
