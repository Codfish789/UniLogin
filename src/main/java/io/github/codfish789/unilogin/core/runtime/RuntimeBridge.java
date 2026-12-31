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

    /**
     * task-139/143 (anchor landing): safe anchor Y at the player's current column (ground below an
     * airborne relock / join), never the void grid y. Default returns the raw current Y so pure
     * test bridges keep their behaviour; ForgeBridge performs the block scan.
     */
    default double groundedAnchorY(UUID playerId) {
        double[] pos = position(playerId);
        return pos != null && pos.length >= 5 ? pos[1] : Double.NaN;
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

    // ------------------------------------------------------------------ UX_STANDARD §3 reminders

    /**
     * Shows (or restarts) the persistent coloured title + countdown subtitle for a locked CHAT-mode
     * player: fadeIn/stay/fadeOut ticks, localized title word (e.g. Register/Login, rendered with
     * gradient brackets by the platform) and a legacy-formatted subtitle string. Default no-op so
     * headless test bridges stay valid; ForgeBridge sends vanilla title packets.
     */
    default void titleStart(UUID playerId, String titleWord, boolean register, String subtitleLegacy,
                            int fadeIn, int stay, int fadeOut) {
    }

    /**
     * Starts a persistent title whose main line is already rendered legacy text (custom
     * ui.chatLogin.titleText for forced CHAT). No automatic [ ] brackets or gold styling apply.
     */
    default void customTitleStart(UUID playerId, String titleLegacy, String subtitleLegacy,
                                  int fadeIn, int stay, int fadeOut) {
    }

    /** Legacy hook; countdowns now live in the actionbar, so this is normally unused. */
    default void titleSubtitle(UUID playerId, String subtitleLegacy) {
    }

    /** 2026-12-25: shows/refreshes the actionbar (overlay message, smallest title above hotbar). */
    default void titleActionbar(UUID playerId, String actionbarLegacy) {
    }

    /** Clears title + subtitle + actionbar (empty overlay) on the client. */
    default void titleClear(UUID playerId) {
    }

    /** True when the datapack dimension {@code unilogin:void} is loaded on this server. */
    default boolean voidDimensionLoaded() {
        return true;
    }

    // ------------------------------------------------------------------ 2026-12-25 locked metadata

    /**
     * Re-sends the complete server state after authentication in void mode: all online players
     * (player list), every team, every objective + score + display slot, command boss bars the
     * player is a viewer of (BossBar add packets), and the captured Tab header/footer.
     */
    default void metadataRestore(UUID playerId) {
    }

    /**
     * Actively clears the client's scoreboard/team/boss-bar/other-player-view state when an
     * authenticated player is re-locked (/logout): removes other online players from the player
     * list, removes every team/objective/score/display slot, removes every command boss bar the
     * player is a viewer of and clears Tab header/footer. Server-side state is untouched and is
     * re-sent by {@link #metadataRestore(UUID)} on the next successful authentication.
     */
    default void metadataClear(UUID playerId) {
    }

    // ------------------------------------------------------------------ UX_STANDARD §5 isolation

    /** Current game mode name (SURVIVAL/CREATIVE/ADVENTURE/SPECTATOR), or null when unknown. */
    default String gameMode(UUID playerId) {
        return null;
    }

    /** True when the online player is currently in the {@code unilogin:void} isolation dimension. */
    default boolean isolationInVoid(UUID playerId) {
        return false;
    }

    /**
     * Switches a locked player to SPECTATOR inside {@code unilogin:void} at the given per-player
     * spot. Returns false when the dimension is unavailable or the move failed.
     */
    default boolean isolationEnterVoid(UUID playerId, double spotX, double spotY, double spotZ) {
        return false;
    }

    /**
     * Restores the saved game mode and returns the player to the return anchor. Never returns the
     * player into the void dimension. Returns true when the player is back outside the void.
     */
    default boolean isolationLeaveVoid(UUID playerId, String returnDim, double x, double y, double z,
                                       float yaw, float pitch, String returnGameMode) {
        return false;
    }

    /**
     * Rescues a player whose saved playerdata left them inside {@code unilogin:void} (crash / kill
     * / missed restore): moves them to the overworld safe spawn with a non-spectator game mode and
     * returns the safe spawn {x, y, z}, or null when rescue is unsupported/failed.
     */
    default double[] isolationRescue(UUID playerId) {
        return null;
    }
}
