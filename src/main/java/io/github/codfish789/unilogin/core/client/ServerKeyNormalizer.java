package io.github.codfish789.unilogin.core.client;

import java.net.IDN;
import java.text.Normalizer;
import java.util.Locale;

/**
 * Canonical server key for the locally remembered-password record.
 *
 * <p>The key is the current server address (host[:port] or a sentinel such as {@code local} /
 * {@code unknown}) with the host converted to ASCII via IDNA and all ASCII folded to lower case.</p>
 *
 * <p>Security: Java's built-in {@link IDN} implements IDNA2003, which maps distinct registrable
 * names such as {@code faß.de} and {@code fass.de} to the same ASCII form. Converting a host is
 * therefore accepted only when the IDNA round-trip reproduces the original Unicode host (NFC,
 * lower-cased); otherwise the key uses an opaque {@code "u:"} form of the original host. Such a
 * key never compares equal to a different ASCII/punycode host. Callers must compare normalized
 * keys with {@code equals}, never {@code equalsIgnoreCase}.</p>
 */
public final class ServerKeyNormalizer {
    private static final String RAW_PREFIX = "u:";

    private ServerKeyNormalizer() {
    }

    /** The fallback used before a server entry exists must never identify a credential. */
    public static boolean isKnown(String server) {
        String key = normalize(server);
        return !key.isEmpty() && !"unknown".equals(key) && !"<unknown>".equals(key);
    }

    /** Returns the canonical key; null/blank input yields "". Never throws. */
    public static String normalize(String server) {
        if (server == null) {
            return "";
        }
        String s = server.trim();
        if (s.isEmpty()) {
            return "";
        }
        // Bracketed IPv6 literals and bare IPv6 addresses are not DNS names; only lower-case them.
        if (s.startsWith("[")) {
            return s.toLowerCase(Locale.ROOT);
        }
        int first = s.indexOf(':');
        int last = s.lastIndexOf(':');
        if (first >= 0 && (first != last || first == 0)) {
            return s.toLowerCase(Locale.ROOT);
        }
        String host = first >= 0 ? s.substring(0, first) : s;
        String suffix = first >= 0 ? s.substring(first) : "";
        String canonicalHost = canonicalHost(host);
        return (canonicalHost + suffix).toLowerCase(Locale.ROOT);
    }

    private static String canonicalHost(String host) {
        String original = Normalizer.normalize(host, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        if (isAscii(original)) {
            // ASCII names (including already-punycoded names) need no IDNA mapping.
            return original;
        }
        try {
            String ascii = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED);
            if (ascii != null && !ascii.isEmpty()) {
                String roundTrip = IDN.toUnicode(ascii);
                String roundTripNorm = roundTrip == null ? ""
                        : Normalizer.normalize(roundTrip, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
                if (original.equals(roundTripNorm)) {
                    return ascii;
                }
            }
        } catch (RuntimeException ignored) {
            // Fall through to the opaque raw form.
        }
        // IDNA2003 is lossy for this host (e.g. sharp-s -> "ss"); never let it collide with a
        // different ASCII/punycode name. Same-host lookups still normalize to this same form.
        return RAW_PREFIX + original;
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }
}
