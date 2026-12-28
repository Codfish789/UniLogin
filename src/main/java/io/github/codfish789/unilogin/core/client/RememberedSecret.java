package io.github.codfish789.unilogin.core.client;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;

/**
 * Client-side obfuscation for the optional "remember password" record (LOGIN_MODE-independent,
 * REMEMBER_PASSWORD_SPEC §2). Pure Java, no Minecraft dependency, identical algorithm on every
 * branch.
 *
 * <p><b>Security:</b> this is obfuscation, NOT encryption. Anyone who can read the client's
 * {@code config/unilogin/client.json} can recover the password. It only prevents casual plaintext
 * exposure. Do not enable "remember password" on a shared computer; the server still stores only
 * bcrypt password hashes.</p>
 */
public final class RememberedSecret {
    private static final String PREFIX = "v1:";
    private static final String DOMAIN = "UniLogin.Remember.v1|";
    private static final int CHECK_LEN = 4;

    private RememberedSecret() {
    }

    /** Returns "" for any null/empty server/username/password; otherwise the {@code v1:} record. */
    public static String encode(String server, String username, String password) {
        if (server == null || server.isEmpty() || username == null || username.isEmpty()
                || password == null || password.isEmpty()) {
            return "";
        }
        try {
            byte[] key = deriveKey(server, username);
            byte[] plain = password.getBytes(StandardCharsets.UTF_8);
            byte[] enc = new byte[plain.length];
            for (int i = 0; i < plain.length; i++) {
                enc[i] = (byte) (plain[i] ^ key[i % key.length]);
            }
            byte[] check = MessageDigest.getInstance("SHA-256").digest(concat(key, plain));
            byte[] out = new byte[enc.length + CHECK_LEN];
            System.arraycopy(enc, 0, out, 0, enc.length);
            System.arraycopy(check, 0, out, enc.length, CHECK_LEN);
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Returns the password, or null for missing/empty/malformed/mismatching/tampered records. */
    public static String decode(String server, String username, String encoded) {
        if (server == null || server.isEmpty() || username == null || username.isEmpty()
                || encoded == null || encoded.isEmpty() || !encoded.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
            if (raw.length < CHECK_LEN) {
                return null;
            }
            int encLen = raw.length - CHECK_LEN;
            if (encLen == 0) {
                return null;
            }
            byte[] key = deriveKey(server, username);
            byte[] plain = new byte[encLen];
            for (int i = 0; i < encLen; i++) {
                plain[i] = (byte) (raw[i] ^ key[i % key.length]);
            }
            byte[] expected = MessageDigest.getInstance("SHA-256").digest(concat(key, plain));
            for (int i = 0; i < CHECK_LEN; i++) {
                if (raw[encLen + i] != expected[i]) {
                    return null;
                }
            }
            // Strict UTF-8 validation: malformed sequences are rejected, never replaced.
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain))
                    .toString();
            return text.isEmpty() ? null : text;
        } catch (CharacterCodingException e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] deriveKey(String server, String username) throws Exception {
        String material = DOMAIN + server.toLowerCase(Locale.ROOT) + "|" + username.toLowerCase(Locale.ROOT);
        return MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
