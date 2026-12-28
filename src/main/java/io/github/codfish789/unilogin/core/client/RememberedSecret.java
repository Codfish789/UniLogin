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
 * REMEMBER_PASSWORD_SPEC §2: pure obfuscation for the optional locally remembered password
 * (client.json {@code rememberedPassword}, format {@code v1:} + Base64(enc || check)).
 *
 * <p>This is obfuscation, not encryption: the key is derived only from the server and username
 * (both lower-cased), so anyone who can read the client config directory can recover the
 * password. A record is written only when the player ticks "Remember password" and the GUI login
 * succeeds; the server still stores only bcrypt hashes. No Minecraft types are used here.</p>
 */
public final class RememberedSecret {
    /** Format prefix; any value without it is rejected by {@link #decode}. */
    public static final String PREFIX = "v1:";
    private static final String KEY_CONTEXT = "UniLogin.Remember.v1|";
    private static final int KEY_LEN = 32;
    private static final int CHECK_LEN = 4;

    private RememberedSecret() {
    }

    private static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (byte[] part : parts) {
                md.update(part);
            }
            return md.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** key = SHA-256(UTF8("UniLogin.Remember.v1|" + lower(server) + "|" + lower(username))). */
    private static byte[] deriveKey(String server, String username) {
        String context = KEY_CONTEXT + server.toLowerCase(Locale.ROOT) + "|" + username.toLowerCase(Locale.ROOT);
        return sha256(context.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Encodes a password for the given server + username. Returns "" when password, server or
     * username is null/empty (callers treat "" as "no record / forget").
     */
    public static String encode(String server, String username, String password) {
        if (password == null || password.isEmpty() || server == null || server.isEmpty()
                || username == null || username.isEmpty()) {
            return "";
        }
        byte[] key = deriveKey(server, username);
        byte[] plain = password.getBytes(StandardCharsets.UTF_8);
        byte[] enc = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            enc[i] = (byte) (plain[i] ^ key[i % KEY_LEN]);
        }
        byte[] check = sha256(key, plain);
        byte[] out = new byte[enc.length + CHECK_LEN];
        System.arraycopy(enc, 0, out, 0, enc.length);
        System.arraycopy(check, 0, out, enc.length, CHECK_LEN);
        return PREFIX + Base64.getEncoder().encodeToString(out);
    }

    /**
     * Decodes and verifies a stored value for the given server + username. Returns null for a
     * missing/empty/other-prefix value, invalid Base64, a checksum mismatch, malformed UTF-8 or an
     * empty plaintext.
     */
    public static String decode(String server, String username, String encoded) {
        if (server == null || server.isEmpty() || username == null || username.isEmpty()
                || encoded == null || encoded.isEmpty() || !encoded.startsWith(PREFIX)) {
            return null;
        }
        byte[] data;
        try {
            data = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (data.length < CHECK_LEN) {
            return null;
        }
        int encLen = data.length - CHECK_LEN;
        if (encLen == 0) {
            return null; // empty plaintext is never a valid record
        }
        byte[] key = deriveKey(server, username);
        byte[] plain = new byte[encLen];
        for (int i = 0; i < encLen; i++) {
            plain[i] = (byte) (data[i] ^ key[i % KEY_LEN]);
        }
        byte[] check = sha256(key, plain);
        int diff = 0;
        for (int i = 0; i < CHECK_LEN; i++) {
            diff |= check[i] ^ data[encLen + i];
        }
        if (diff != 0) {
            return null;
        }
        try {
            String decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain))
                    .toString();
            return decoded.isEmpty() ? null : decoded;
        } catch (CharacterCodingException e) {
            return null;
        }
    }
}
