package io.github.codfish789.unilogin.core.restore;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class RestoreCodecTest {
    @Test
    void gzipRoundTripAndSha256() throws Exception {
        String s = io.github.codfish789.unilogin.core.util.J8.repeat("inventory-nbt-payload-", 200);
        byte[] raw = s.getBytes(StandardCharsets.UTF_8);
        byte[] gz = RestoreCodec.gzip(raw);
        assertTrue(gz.length > 0 && gz.length < raw.length, "gzip should compress a repetitive payload");
        assertArrayEquals(raw, RestoreCodec.gunzip(gz, RestoreCodec.MAX_RAW_BYTES));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                RestoreCodec.sha256Hex("abc".getBytes(StandardCharsets.US_ASCII)), "SHA-256 known vector");
        assertEquals(64, RestoreCodec.sha256Hex(raw).length());
        assertTrue(RestoreCodec.sha256Hex(raw).matches("[0-9a-f]{64}"), "lowercase hex");
        // empty payload allowed (empty inventory)
        byte[] emptyGz = RestoreCodec.gzip(new byte[0]);
        assertEquals(0, RestoreCodec.gunzip(emptyGz, 100).length);
    }

    @Test
    void corruptOrOversizedBackupsAreRejected() throws Exception {
        byte[] raw = new byte[4096];
        Arrays.fill(raw, (byte) 7);
        byte[] gz = RestoreCodec.gzip(raw);
        byte[] bad = gz.clone();
        bad[bad.length / 2] ^= 0x5A;
        assertThrows(Exception.class, () -> RestoreCodec.gunzip(bad, RestoreCodec.MAX_RAW_BYTES), "bit-flipped gzip must fail");
        assertThrows(Exception.class, () -> RestoreCodec.gunzip(gz, 100), "decompression bound must be enforced");
        assertThrows(Exception.class, () -> RestoreCodec.gunzip(new byte[0], 100));
        assertThrows(Exception.class, () -> RestoreCodec.gunzip(new byte[]{1, 2, 3}, 100));
        assertThrows(Exception.class, () -> RestoreCodec.gunzip(new byte[RestoreCodec.MAX_GZIP_BYTES + 1], 100));
        assertThrows(Exception.class, () -> RestoreCodec.gzip(new byte[RestoreCodec.MAX_RAW_BYTES + 1]));
    }

    @Test
    void pendingRestoreBackupValidationCategories() throws Exception {
        byte[] raw = "some-inventory-nbt".getBytes(StandardCharsets.UTF_8);
        byte[] gz = RestoreCodec.gzip(raw);
        String sha = RestoreCodec.sha256Hex(gz);
        assertNull(RestoreCodec.validate(RestoreCodec.FORMAT, gz, sha), "valid backup");
        assertNull(RestoreCodec.validate(null, null, null), "position-only row is valid");
        assertEquals("backup_fields_inconsistent", RestoreCodec.validate(RestoreCodec.FORMAT, null, null));
        assertEquals("unknown_format", RestoreCodec.validate(null, gz, null));
        assertEquals("unknown_format", RestoreCodec.validate("unilogin:nbt-gzip-v0", gz, sha));
        assertEquals("unknown_format", RestoreCodec.validate(null, gz, sha));
        assertEquals("sha256_mismatch", RestoreCodec.validate(RestoreCodec.FORMAT, gz, RestoreCodec.sha256Hex(raw)));
        assertEquals("sha256_mismatch", RestoreCodec.validate(RestoreCodec.FORMAT, gz, sha.toUpperCase()));
        assertEquals("sha256_missing", RestoreCodec.validate(RestoreCodec.FORMAT, gz, null));
        assertEquals("sha256_missing", RestoreCodec.validate(RestoreCodec.FORMAT, gz, ""));
        assertEquals("backup_size_invalid", RestoreCodec.validate(RestoreCodec.FORMAT, new byte[0], sha));
        assertEquals("backup_size_invalid", RestoreCodec.validate(RestoreCodec.FORMAT, new byte[RestoreCodec.MAX_GZIP_BYTES + 1], sha));
        // any single bit flip in the stored bytes invalidates the sha check
        byte[] flipped = gz.clone();
        flipped[0] ^= 1;
        assertEquals("sha256_mismatch", RestoreCodec.validate(RestoreCodec.FORMAT, flipped, sha));
    }
}
