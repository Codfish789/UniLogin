package io.github.codfish789.unilogin.storage;

/** Row of {@code pending_restore} (SCHEMA.md §2.4). Holds player state data; never log its bytes. */
public final class PendingRestore {
    public String playerKey;
    public Long accountId;
    public String dimension;
    public double posX;
    public double posY;
    public double posZ;
    public float yaw;
    public float pitch;
    public byte[] inventoryBackup;
    public String backupFormat;
    public String backupSha256;
    public long createdAt;
    public long updatedAt;

    public boolean hasBackup() {
        return inventoryBackup != null;
    }

    @Override
    public String toString() {
        return "PendingRestore{playerKey=" + playerKey + ", hasBackup=" + (inventoryBackup != null) + "}";
    }
}
