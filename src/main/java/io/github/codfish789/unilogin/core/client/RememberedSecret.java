package io.github.codfish789.unilogin.core.client;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;

/**
 * Client-local obfuscation for the optional "remember password" record (v1).
 *
 * <p>This is deliberately simple XOR + checksum obfuscation, NOT encryption: anyone who can read
 * the client directory can recover the password. It only prevents the password from appearing in
 * plain text in client.json. The server still stores only the bcrypt hash.</p>
 */
public final class RememberedSecret {
    private static final String PREFIX = "v1:";
    private static final byte[] DOMAIN = "UniLogin.Remember.v1|".getBytes(StandardCharsets.UTF_8);

    private RememberedSecret() {
    }

    private static byte[] sha256(byte[]... parts) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (byte[] p : parts) {
            md.update(p);
        }
        return md.digest();
    }

    private static byte[] deriveKey(String server, String username) throws Exception {
        String s = server.toLowerCase(Locale.ROOT);
        String u = username.toLowerCase(Locale.ROOT);
        return sha256(DOMAIN, s.getBytes(StandardCharsets.UTF_8), "|".getBytes(StandardCharsets.UTF_8),
                u.getBytes(StandardCharsets.UTF_8));
    }

    /** Encodes server/username/password as "v1:" + Base64(xored password || 4-byte check). */
    public static String encode(String server, String username, String password) {
        if (password == null || password.isEmpty() || server == null || server.isEmpty()
                || username == null || username.isEmpty()) {
            return "";
        }
        try {
            byte[] key = deriveKey(server, username);
            byte[] plain = password.getBytes(StandardCharsets.UTF_8);
            byte[] out = new byte[plain.length + 4];
            for (int i = 0; i < plain.length; i++) {
                out[i] = (byte) (plain[i] ^ key[i % 32]);
            }
            byte[] check = sha256(key, plain);
            System.arraycopy(check, 0, out, plain.length, 4);
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            return "";
        }
    }

    /** Returns the decoded password only when the server/username binding and checksum are valid. */
    public static String decode(String server, String username, String encoded) {
        if (server == null || username == null || encoded == null || encoded.isEmpty()
                || !encoded.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
            if (raw.length < 4) {
                return null;
            }
            int len = raw.length - 4;
            byte[] key = deriveKey(server, username);
            byte[] plain = new byte[len];
            for (int i = 0; i < len; i++) {
                plain[i] = (byte) (raw[i] ^ key[i % 32]);
            }
            byte[] check = sha256(key, plain);
            for (int i = 0; i < 4; i++) {
                if (raw[len + i] != check[i]) {
                    return null;
                }
            }
            String decoded;
            try {
                decoded = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(plain)).toString();
            } catch (CharacterCodingException e) {
                return null;
            }
            return decoded.isEmpty() ? null : decoded;
        } catch (Exception e) {
            return null;
        } finally {
            // no-op: DOMAIN is a constant
        }
    }
}
