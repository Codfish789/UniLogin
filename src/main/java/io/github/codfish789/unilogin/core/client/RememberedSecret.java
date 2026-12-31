package io.github.codfish789.unilogin.core.client;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;

/**
 * Client-only obfuscation for the optional remember-password record (ui.client.json).
 *
 * <p>This is NOT encryption: anyone who can read the client directory can recover the
 * password. It exists only to avoid writing the plaintext password to disk. The server still
 * stores only a bcrypt hash. Never enable "remember password" on a shared computer.</p>
 *
 * <p>Algorithm v1: key = SHA-256(UTF8("UniLogin.Remember.v1|" + lower(server) + "|" +
 * lower(username))); ciphertext = UTF8(password) XOR key[i % 32]; tag = first 4 bytes of
 * SHA-256(key || UTF8(password)); record = "v1:" + Base64(ciphertext || tag).</p>
 */
public final class RememberedSecret {

    private static final String PREFIX = "v1:";
    private static final String DOMAIN = "UniLogin.Remember.v1|";

    private RememberedSecret() {
    }

    /** Encodes a password for storage; returns "" when any required input is missing/empty. */
    public static String encode(String server, String username, String password) {
        if (password == null || password.isEmpty() || server == null || server.isEmpty()
                || username == null || username.isEmpty()) {
            return "";
        }
        byte[] key = deriveKey(server, username);
        byte[] plain = password.getBytes(StandardCharsets.UTF_8);
        byte[] enc = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            enc[i] = (byte) (plain[i] ^ key[i % 32]);
        }
        byte[] check = sha256(concat(key, plain));
        byte[] all = new byte[enc.length + 4];
        System.arraycopy(enc, 0, all, 0, enc.length);
        System.arraycopy(check, 0, all, enc.length, 4);
        return PREFIX + Base64.getEncoder().encodeToString(all);
    }

    /** Decodes a stored password; any malformed/mismatched/tampered input returns null. */
    public static String decode(String server, String username, String encoded) {
        if (encoded == null || encoded.isEmpty() || !encoded.startsWith(PREFIX)
                || server == null || server.isEmpty() || username == null || username.isEmpty()) {
            return null;
        }
        byte[] all;
        try {
            all = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (all == null || all.length < 4) {
            return null;
        }
        int plainLen = all.length - 4;
        byte[] key = deriveKey(server, username);
        byte[] plain = new byte[plainLen];
        for (int i = 0; i < plainLen; i++) {
            plain[i] = (byte) (all[i] ^ key[i % 32]);
        }
        byte[] expected = sha256(concat(key, plain));
        for (int i = 0; i < 4; i++) {
            if (expected[i] != all[plainLen + i]) {
                return null;
            }
        }
        if (plainLen == 0) {
            return null;
        }
        try {
            String out = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain)).toString();
            return out.isEmpty() ? null : out;
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static byte[] deriveKey(String server, String username) {
        String material = DOMAIN + server.toLowerCase(Locale.ROOT) + "|" + username.toLowerCase(Locale.ROOT);
        return sha256(material.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
