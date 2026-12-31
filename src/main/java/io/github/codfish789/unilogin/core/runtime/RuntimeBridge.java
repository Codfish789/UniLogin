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

    // ---- task-93 locked-void other-player info resync/hide (default no-op for test bridges) ----

    /** After auth in void mode: replay buffered info, full player list, and current Team/Scoreboard/BossBar state. */
    default void onAuthInfoResync(UUID playerId) {
    }

    /** On /logout relock: hide other players, clear buffered info, and actively clear Team/Scoreboard/BossBar. */
    default void onRelockInfoHide(UUID playerId) {
    }

    /** Drop any per-player buffered info at disconnect. */
    default void onInfoDisconnect(UUID playerId) {
    }

    // ---- UX_STANDARD title reminders (default no-op for test bridges) ----

    /** Shows the persistent gradient title (localized plain word) + command-only subtitle. */
    default void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
    }

    /**
     * Forced-CHAT custom title: a legacy-formatted main title (no automatic brackets). The default
     * falls back to the plain reminder-title hook for non-Forge test bridges.
     */
    default void reminderTitleCustom(UUID playerId, String titleLegacy, String subtitleLegacy) {
        reminderTitle(playerId, titleLegacy, subtitleLegacy);
    }

    /** Legacy no-op hook kept for source compatibility; countdowns now live in the actionbar. */
    default void reminderSubtitle(UUID playerId, String subtitleLegacy) {
    }

    /** task-78: shows/refreshes the actionbar (overlay message, smallest title) above the hotbar. */
    default void reminderActionbar(UUID playerId, String actionbarLegacy) {
    }

    /** Clears the persistent reminder title/subtitle AND the actionbar (empty overlay). */
    default void clearReminderTitle(UUID playerId) {
    }

    /** True when the datapack dimension {@code unilogin:void} is loaded on this server. */
    default boolean voidDimensionLoaded() {
        return true;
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
