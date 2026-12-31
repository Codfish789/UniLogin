package io.github.codfish789.unilogin.core.util;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Strict UTF-8 decoding (rejects malformed, overlong and truncated sequences).
 */
public final class StrictUtf8 {
    private StrictUtf8() {
    }

    /**
     * Decodes strict UTF-8.
     *
     * @param data bytes
     * @return decoded text or {@code null} when the bytes are not valid UTF-8
     */
    public static String decode(byte[] data) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            CharBuffer cb = decoder.decode(ByteBuffer.wrap(data));
            return cb.toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /**
     * Whether the text contains ASCII control characters (0x00-0x1F, 0x7F), optionally allowing
     * newline.
     *
     * @param text text
     * @param allowNewline whether '\n' is allowed
     * @return true when an illegal control character is present
     */
    public static boolean hasIllegalControl(String text, boolean allowNewline) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' && allowNewline) {
                continue;
            }
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    /**
     * UTF-8 byte length.
     *
     * @param text text
     * @return encoded length
     */
    public static int utf8Length(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Truncates text to at most {@code maxBytes} of UTF-8 without splitting a code point.
     *
     * @param text text
     * @param maxBytes maximum UTF-8 bytes
     * @return truncated text
     */
    public static String truncateUtf8(String text, int maxBytes) {
        if (text.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int n = Character.charCount(cp);
            int len = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + len > maxBytes) {
                break;
            }
            sb.appendCodePoint(cp);
            bytes += len;
            i += n;
        }
        return sb.toString();
    }
}
