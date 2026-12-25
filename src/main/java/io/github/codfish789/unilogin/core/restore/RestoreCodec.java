package io.github.codfish789.unilogin.core.restore;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Pure helper for {@code unilogin_pending_restore}: backup format identifier, gzip (de)compression
 * with hard size bounds, SHA-256 hex, and validation of the stored format/sha pair (SCHEMA §9).
 * Used by the Fabric runtime to serialize/restore inventory snapshots; no Minecraft types here.
 */
public final class RestoreCodec {
    private RestoreCodec() {
    }

    /** backup_format value for gzip-compressed NBT inventory snapshots. */
    public static final String FORMAT = "unilogin:nbt-gzip-v1";
    /** Maximum uncompressed NBT payload accepted when restoring (zip-bomb guard). */
    public static final int MAX_RAW_BYTES = 2 * 1024 * 1024;
    /** Maximum compressed BLOB size accepted/stored. */
    public static final int MAX_GZIP_BYTES = 1024 * 1024;

    public static byte[] gzip(byte[] raw) throws IOException {
        if (raw == null) {
            throw new IOException("null payload");
        }
        if (raw.length > MAX_RAW_BYTES) {
            throw new IOException("payload too large");
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(64, raw.length / 4));
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(raw);
        }
        byte[] out = bos.toByteArray();
        if (out.length > MAX_GZIP_BYTES) {
            throw new IOException("compressed payload too large");
        }
        return out;
    }

    /**
     * Decompresses a gzip payload, refusing inputs larger than {@link #MAX_GZIP_BYTES} and outputs
     * larger than {@code maxRawBytes} (or {@link #MAX_RAW_BYTES}).
     */
    public static byte[] gunzip(byte[] gz, int maxRawBytes) throws IOException {
        if (gz == null || gz.length == 0 || gz.length > MAX_GZIP_BYTES) {
            throw new IOException("compressed payload length invalid");
        }
        int limit = Math.max(1, Math.min(maxRawBytes, MAX_RAW_BYTES));
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(8192, limit));
        byte[] buf = new byte[4096];
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > limit) {
                    throw new IOException("decompressed payload too large");
                }
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    /** Lowercase hex SHA-256 of raw bytes. */
    public static String sha256Hex(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data == null ? new byte[0] : data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >>> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Validates the stored backup columns of a pending_restore row.
     *
     * @return {@code null} when valid (including a position-only row with no backup), otherwise a
     *         stable, non-sensitive reason category for logs/audit
     */
    public static String validate(String format, byte[] backup, String sha256Hex) {
        if (backup == null) {
            if (format == null && sha256Hex == null) {
                return null; // position-only row
            }
            return "backup_fields_inconsistent";
        }
        if (backup.length == 0 || backup.length > MAX_GZIP_BYTES) {
            return "backup_size_invalid";
        }
        if (!FORMAT.equals(format)) {
            return "unknown_format";
        }
        if (sha256Hex == null || sha256Hex.isEmpty()) {
            return "sha256_missing";
        }
        String actual = sha256Hex(backup);
        if (!actual.equals(sha256Hex)) {
            return "sha256_mismatch";
        }
        return null;
    }
}
