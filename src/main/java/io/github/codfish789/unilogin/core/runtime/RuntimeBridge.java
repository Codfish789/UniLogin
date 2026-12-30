package io.github.codfish789.unilogin.core.runtime;

import java.util.UUID;

/**
 * Server-platform bridge implemented by the Forge layer. All methods are safe to call from any
 * thread; implementations schedule player work onto the server main thread.
 */
public interface RuntimeBridge {
    long now();

    void runOnMain(Runnable task);

    /** Sends [discriminator][appFrame] to the player; no-op if offline. */
    void sendFrame(UUID playerId, int messageType, byte[] appFrame);

    /** Sends a legacy-formatted system chat message. */
    void chat(UUID playerId, String legacyText);

    /** Restore player information after successful login, or hide it when re-locking. */
    default void syncPlayerView(UUID playerId, boolean locked) {
    }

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

    /**
     * Ground-safe lockdown anchor Y at the given column (P1 task-138): standing on full ground
     * keeps the current Y; airborne players snap down to the top of the highest full solid
     * non-liquid block with two passable blocks above; no safe column falls back to {@code y}.
     * Default keeps {@code y} (test bridges).
     */
    default double safeLockAnchorY(UUID playerId, double x, double y, double z) {
        return y;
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

    // ---- UX_STANDARD title/actionbar reminders (default no-op for test bridges) ----

    /**
     * Shows the persistent gradient title (localized plain word, e.g. Register/Login) plus the
     * static command-hint subtitle (no countdown in the subtitle after the 2026-12-25 clarification).
     */
    default void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
    }

    /**
     * Forced-CHAT custom title: a legacy-formatted main title (no automatic brackets). The default
     * falls back to the plain reminder-title hook for non-Forge test bridges.
     */
    default void reminderTitleCustom(UUID playerId, String titleLegacy, String subtitleLegacy) {
        reminderTitle(playerId, titleLegacy, subtitleLegacy);
    }

    /** Refreshes the static command-hint subtitle of an already displayed title (no countdown). */
    default void reminderSubtitle(UUID playerId, String subtitleLegacy) {
    }

    /**
     * Shows/updates the actionbar overlay (the "smallest title"): localized
     * {@code Time left: Ns · Attempts left: N} with the server's real remaining attempts.
     */
    default void reminderActionbar(UUID playerId, String legacyText) {
    }

    /** Clears the actionbar overlay by sending an empty overlay message. */
    default void clearReminderActionbar(UUID playerId) {
    }

    /** Clears the persistent reminder title/subtitle. */
    default void clearReminderTitle(UUID playerId) {
    }

    // ---- UX_STANDARD void isolation (default no-op for test bridges) ----

    /**
     * Whether this platform can actually enter the {@code unilogin:void} isolation dimension.
     * 1.15.2 has no data-driven custom dimensions, so the Forge bridge reports false unless a
     * {@code unilogin:void} DimensionType is explicitly registered; callers then stay in the
     * lockdown mode instead of retrying a teleport every tick.
     */
    default boolean supportsVoidIsolation() {
        return true;
    }

    /** Vanilla game mode id: 0 survival, 1 creative, 2 adventure, 3 spectator. */
    default int gameMode(UUID playerId) {
        return 0;
    }

    default boolean setGameMode(UUID playerId, int gameMode) {
        return false;
    }

    /** Raw spawn coordinates for display only. Recovery must use teleportToSafeSpawn. */
    default double[] overworldSpawn(UUID playerId) {
        return new double[]{0.5, 64.0, 0.5, 0.0, 0.0};
    }
}
