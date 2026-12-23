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

    /** Gzip-compressed vanilla inventory NBT, or null when capture is unsupported/failed. */
    byte[] captureInventoryGzip(UUID playerId);

    /** Replaces the player's inventory from gzip NBT; returns false when invalid/failed. */
    boolean restoreInventoryGzip(UUID playerId, byte[] gzip);

    boolean teleport(UUID playerId, String dimension, double x, double y, double z, float yaw, float pitch);
}
