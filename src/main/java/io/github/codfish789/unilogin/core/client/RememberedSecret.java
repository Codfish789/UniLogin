package io.github.codfish789.unilogin.core.client;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

/**
 * REMEMBER_PASSWORD_SPEC §2: pure v1 obfuscation for the optional locally remembered password.
 *
 * <p><strong>This is obfuscation, not encryption</strong>: anyone who can read the client config
 * directory can recover the password. Do not tick "remember password" on a shared computer. The
 * server still stores only password hashes; the client never sends the remembered value anywhere.</p>
 *
 * <p>Format: {@code "v1:" + Base64(enc || check)} where {@code key = SHA-256("UniLogin.Remember.v1|"
 * + lower(server) + "|" + lower(username))}, {@code enc[i] = UTF8(password)[i] XOR key[i % 32]}
 * and {@code check = SHA-256(key || UTF8(password))[0..4]}.</p>
 */
public final class RememberedSecret {
    private RememberedSecret() {
    }

    public static final String PREFIX = "v1:";
    private static final int CHECK_BYTES = 4;

    /** Encodes the password for (server, username); empty input yields "" (meaning: remember nothing). */
    public static String encode(String server, String username, String password) {
        if (server == null || server.isEmpty() || username == null || username.isEmpty()
                || password == null || password.isEmpty()) {
            return "";
        }
        byte[] key = deriveKey(server, username);
        byte[] plain = password.getBytes(StandardCharsets.UTF_8);
        byte[] enc = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            enc[i] = (byte) (plain[i] ^ key[i % key.length]);
        }
        byte[] check = sha256(key, plain);
        byte[] out = new byte[enc.length + CHECK_BYTES];
        System.arraycopy(enc, 0, out, 0, enc.length);
        System.arraycopy(check, 0, out, enc.length, CHECK_BYTES);
        Arrays.fill(plain, (byte) 0);
        return PREFIX + Base64.getEncoder().encodeToString(out);
    }

    /**
     * Decodes a remembered password for (server, username); returns null for null/empty, a missing
     * {@code v1:} prefix, malformed Base64, a truncated payload, a bad check value, an empty
     * plaintext or invalid UTF-8. Never throws for malformed input.
     */
    public static String decode(String server, String username, String encoded) {
        if (server == null || server.isEmpty() || username == null || username.isEmpty()
                || encoded == null || encoded.isEmpty() || !encoded.startsWith(PREFIX)) {
            return null;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (raw.length < CHECK_BYTES) {
            return null;
        }
        int n = raw.length - CHECK_BYTES;
        byte[] key = deriveKey(server, username);
        byte[] plain = new byte[n];
        for (int i = 0; i < n; i++) {
            plain[i] = (byte) (raw[i] ^ key[i % key.length]);
        }
        byte[] check = sha256(key, plain);
        boolean ok = true;
        for (int i = 0; i < CHECK_BYTES; i++) {
            ok &= check[i] == raw[n + i];
        }
        if (!ok || n == 0) {
            Arrays.fill(plain, (byte) 0);
            return null;
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            String value = decoder.decode(ByteBuffer.wrap(plain)).toString();
            return value.isEmpty() ? null : value;
        } catch (CharacterCodingException e) {
            return null;
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    private static byte[] deriveKey(String server, String username) {
        String material = "UniLogin.Remember.v1|" + server.toLowerCase(Locale.ROOT) + "|"
                + username.toLowerCase(Locale.ROOT);
        return sha256(null, material.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] sha256(byte[] first, byte[] second) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            if (first != null && first.length > 0) {
                md.update(first);
            }
            if (second != null && second.length > 0) {
                md.update(second);
            }
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
