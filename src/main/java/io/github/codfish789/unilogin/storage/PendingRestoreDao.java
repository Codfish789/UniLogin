package io.github.codfish789.unilogin.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Parameterised SQL for {@code pending_restore} (SCHEMA.md §9). */
public final class PendingRestoreDao {
    private PendingRestoreDao() {
    }

    public static boolean exists(Connection c, String prefix, String playerKey) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM " + prefix + "pending_restore WHERE player_key = ?")) {
            ps.setString(1, playerKey);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static PendingRestore find(Connection c, String prefix, String playerKey) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT player_key, account_id, dimension, pos_x, pos_y, pos_z, yaw, pitch, inventory_backup, backup_format, "
                        + "backup_sha256, created_at, updated_at FROM " + prefix + "pending_restore WHERE player_key = ?")) {
            ps.setString(1, playerKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                PendingRestore r = new PendingRestore();
                r.playerKey = rs.getString(1);
                long acc = rs.getLong(2);
                r.accountId = rs.wasNull() ? null : acc;
                r.dimension = rs.getString(3);
                r.posX = rs.getDouble(4);
                r.posY = rs.getDouble(5);
                r.posZ = rs.getDouble(6);
                r.yaw = rs.getFloat(7);
                r.pitch = rs.getFloat(8);
                r.inventoryBackup = rs.getBytes(9);
                r.backupFormat = rs.getString(10);
                r.backupSha256 = rs.getString(11);
                r.createdAt = rs.getLong(12);
                r.updatedAt = rs.getLong(13);
                return r;
            }
        }
    }

    /**
     * Stores a new pending_restore row. If a row for the same player already exists it is NOT
     * overwritten (existing row is authoritative); only a NULL account_id may be backfilled.
     *
     * @return the authoritative row now in the table
     */
    public static PendingRestore saveIfAbsent(Connection c, String prefix, PendingRestore r, long now) throws SQLException {
        PendingRestore existing = find(c, prefix, r.playerKey);
        if (existing != null) {
            if (existing.accountId == null && r.accountId != null) {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE " + prefix + "pending_restore SET account_id = ?, updated_at = ? WHERE player_key = ? AND account_id IS NULL")) {
                    ps.setLong(1, r.accountId);
                    ps.setLong(2, now);
                    ps.setString(3, r.playerKey);
                    ps.executeUpdate();
                }
                existing.accountId = r.accountId;
                existing.updatedAt = now;
            }
            return existing;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO " + prefix + "pending_restore (player_key, account_id, dimension, pos_x, pos_y, pos_z, yaw, pitch, "
                        + "inventory_backup, backup_format, backup_sha256, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, r.playerKey);
            if (r.accountId == null) {
                ps.setNull(2, java.sql.Types.BIGINT);
            } else {
                ps.setLong(2, r.accountId);
            }
            ps.setString(3, r.dimension);
            ps.setDouble(4, r.posX);
            ps.setDouble(5, r.posY);
            ps.setDouble(6, r.posZ);
            ps.setFloat(7, r.yaw);
            ps.setFloat(8, r.pitch);
            if (r.inventoryBackup == null) {
                // PostgreSQL maps VARBINARY to bytea, while BLOB selects an OID.
                ps.setNull(9, java.sql.Types.VARBINARY);
                ps.setNull(10, java.sql.Types.VARCHAR);
                ps.setNull(11, java.sql.Types.VARCHAR);
            } else {
                ps.setBytes(9, r.inventoryBackup);
                ps.setString(10, r.backupFormat);
                ps.setString(11, r.backupSha256);
            }
            ps.setLong(12, r.createdAt);
            ps.setLong(13, now);
            ps.executeUpdate();
        }
        return find(c, prefix, r.playerKey);
    }

    public static boolean deleteIfUnchanged(Connection c, String prefix, String playerKey, long updatedAt)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM " + prefix + "pending_restore WHERE player_key = ? AND updated_at = ?")) {
            ps.setString(1, playerKey);
            ps.setLong(2, updatedAt);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean delete(Connection c, String prefix, String playerKey) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "pending_restore WHERE player_key = ?")) {
            ps.setString(1, playerKey);
            return ps.executeUpdate() > 0;
        }
    }

    public static void backfillAccount(Connection c, String prefix, String playerKey, long accountId, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE " + prefix + "pending_restore SET account_id = ?, updated_at = ? WHERE player_key = ?")) {
            ps.setLong(1, accountId);
            ps.setLong(2, now);
            ps.setString(3, playerKey);
            ps.executeUpdate();
        }
    }

    public static int deleteOlderThan(Connection c, String prefix, long cutoff) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "pending_restore WHERE updated_at < ?")) {
            ps.setLong(1, cutoff);
            return ps.executeUpdate();
        }
    }
}
