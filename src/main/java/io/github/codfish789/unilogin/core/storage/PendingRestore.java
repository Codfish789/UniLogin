package io.github.codfish789.unilogin.core.storage;

/** Crash-recovery snapshot row (SCHEMA.md §2.4). */
public final class PendingRestore {
    public final String playerKey;
    public final Long accountId;
    public final String dimension;
    public final double posX;
    public final double posY;
    public final double posZ;
    public final float yaw;
    public final float pitch;
    public final byte[] inventoryBackup;
    public final String backupFormat;
    public final String backupSha256;
    public final long createdAt;
    public final long updatedAt;

    public PendingRestore(String playerKey, Long accountId, String dimension, double posX, double posY, double posZ,
                          float yaw, float pitch, byte[] inventoryBackup, String backupFormat, String backupSha256,
                          long createdAt, long updatedAt) {
        this.playerKey = playerKey;
        this.accountId = accountId;
        this.dimension = dimension;
        this.posX = posX;
        this.posY = posY;
        this.posZ = posZ;
        this.yaw = yaw;
        this.pitch = pitch;
        this.inventoryBackup = inventoryBackup;
        this.backupFormat = backupFormat;
        this.backupSha256 = backupSha256;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** Registration may backfill the account ID and updatedAt without changing the escrowed data. */
    public boolean sameSnapshot(PendingRestore other) {
        return other != null && playerKey.equals(other.playerKey) && createdAt == other.createdAt
                && java.util.Objects.equals(dimension, other.dimension)
                && posX == other.posX && posY == other.posY && posZ == other.posZ
                && yaw == other.yaw && pitch == other.pitch
                && java.util.Objects.equals(backupFormat, other.backupFormat)
                && java.util.Objects.equals(backupSha256, other.backupSha256)
                && java.util.Arrays.equals(inventoryBackup, other.inventoryBackup);
    }
}
