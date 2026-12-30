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

    /**
     * P1 (1.7.10 same-source audit): feet Y of a safe grounded relock anchor at (x, z) near y,
     * scanning downward for solid ground with two passable blocks above. Used by
     * relockAfterLogout so an authenticated player knocked into mid-air who runs /logout does not
     * get anchored floating (which causes vanilla "floating too long" kicks). Default keeps y for
     * test/headless bridges.
     */
    default double safeAnchorY(UUID playerId, double x, double y, double z) {
        return y;
    }

    // ---- locked-player metadata privacy / restore / logout clear (default no-op for test bridges) ----

    /**
     * After authentication in lockdown: re-send the current server metadata to this player
     * (PlayerList self+others, Team/Scoreboard/objectives/scores/display slots, BossBars, Tab
     * header/footer) so metadata hidden or cleared while locked is restored from real state.
     */
    default void onAuthInfoResync(UUID playerId) {
    }

    /**
     * On /logout or /unregister relock: hide other players and actively CLEAR the client-side
     * metadata model already shown in the authenticated phase (remove others from Tab, remove
     * every Team, remove every Objective + scores + display-slot booking, remove viewer BossBars,
     * clear Tab header/footer). Server state is not modified.
     */
    default void onRelockInfoHide(UUID playerId) {
    }

    /** Deliver just the new player's own Tab entry before the first authentication decision. */
    default void onInitialInfoHide(UUID playerId) {
    }

    /** Drop per-player metadata filter state at disconnect. */
    default void onInfoDisconnect(UUID playerId) {
    }

    // ---- UX_STANDARD title / actionbar reminders (default no-op for test bridges) ----

    /**
     * Shows the persistent gradient title (localized plain word, e.g. Register/Login) and the
     * command-only subtitle. The actionbar is delivered separately via {@link #reminderActionbar}.
     */
    default void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
    }

    /** LOGIN_MODE §3.2: custom titleText (legacy & codes, no automatic [ ] / gradient) + built-in subtitle. */
    default void reminderCustomTitle(UUID playerId, String legacyTitle, String subtitleLegacy) {
        reminderTitle(playerId, legacyTitle, subtitleLegacy);
    }

    /**
     * Shows/refreshes the actionbar (overlay message above the hotbar): remaining time and
     * remaining attempts. Sent for both client and vanilla/no-ClientHello chat paths.
     */
    default void reminderActionbar(UUID playerId, String actionbarLegacy) {
    }

    /** Clears the persistent reminder title, subtitle and actionbar (empty overlay). */
    default void clearReminderTitle(UUID playerId) {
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

    /**
     * Whether this platform can host the data-driven {@code unilogin:void} dimension. 1.13.2 has
     * no data-pack dimensions (they only exist from 1.16.2), so the Forge bridge returns
     * false; configured {@code void} then falls back to lockdown with a WARN instead of faking it
     * with a Java-registered dimension. See docs/VERIFICATION.md.
     */
    default boolean supportsVoidIsolation() {
        return false;
    }
}
