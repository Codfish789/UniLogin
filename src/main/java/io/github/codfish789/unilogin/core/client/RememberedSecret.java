package io.github.codfish789.unilogin.core.client;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

/**
 * Version-1 local obfuscation for an optionally remembered GUI password. This is NOT encryption:
 * anyone who can read the client config directory can recover the password. Server-side storage
 * remains bcrypt/SHA-256 only. Pure Java, no Minecraft types.
 */
public final class RememberedSecret {
    private static final String PREFIX = "v1:";

    private RememberedSecret() {
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static byte[] key(String server, String username) {
        String seed = "UniLogin.Remember.v1|" + norm(server) + "|" + norm(username);
        return sha256(seed.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Returns "v1:" + Base64(enc || check), or "" when any required input is empty. */
    public static String encode(String server, String username, String password) {
        if (password == null || password.isEmpty()
                || server == null || server.trim().isEmpty()
                || username == null || username.trim().isEmpty()) {
            return "";
        }
        byte[] key = key(server, username);
        byte[] plain = password.getBytes(StandardCharsets.UTF_8);
        byte[] enc = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            enc[i] = (byte) (plain[i] ^ key[i % key.length]);
        }
        byte[] keyAndPlain = new byte[key.length + plain.length];
        System.arraycopy(key, 0, keyAndPlain, 0, key.length);
        System.arraycopy(plain, 0, keyAndPlain, key.length, plain.length);
        byte[] check = Arrays.copyOf(sha256(keyAndPlain), 4);
        byte[] out = new byte[enc.length + check.length];
        System.arraycopy(enc, 0, out, 0, enc.length);
        System.arraycopy(check, 0, out, enc.length, check.length);
        Arrays.fill(plain, (byte) 0);
        Arrays.fill(keyAndPlain, (byte) 0);
        return PREFIX + Base64.getEncoder().encodeToString(out);
    }

    /** Returns the recovered password, or null for missing/legacy/mismatched/corrupt input. */
    public static String decode(String server, String username, String encoded) {
        if (encoded == null || encoded.isEmpty() || !encoded.startsWith(PREFIX)
                || server == null || server.trim().isEmpty()
                || username == null || username.trim().isEmpty()) {
            return null;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (raw.length < 4) {
            return null;
        }
        byte[] enc = Arrays.copyOf(raw, raw.length - 4);
        byte[] check = Arrays.copyOfRange(raw, raw.length - 4, raw.length);
        byte[] key = key(server, username);
        byte[] plain = new byte[enc.length];
        for (int i = 0; i < enc.length; i++) {
            plain[i] = (byte) (enc[i] ^ key[i % key.length]);
        }
        byte[] keyAndPlain = new byte[key.length + plain.length];
        System.arraycopy(key, 0, keyAndPlain, 0, key.length);
        System.arraycopy(plain, 0, keyAndPlain, key.length, plain.length);
        byte[] expected = Arrays.copyOf(sha256(keyAndPlain), 4);
        boolean ok = MessageDigest.isEqual(expected, check);
        Arrays.fill(keyAndPlain, (byte) 0);
        if (!ok || plain.length == 0) {
            Arrays.fill(plain, (byte) 0);
            return null;
        }
        try {
            String result = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain)).toString();
            return result.isEmpty() ? null : result;
        } catch (CharacterCodingException e) {
            return null;
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }
}
