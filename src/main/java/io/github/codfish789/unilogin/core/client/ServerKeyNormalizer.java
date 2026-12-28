package io.github.codfish789.unilogin.core.client;

import java.net.IDN;
import java.util.Locale;

/**
 * Canonical server key for the locally remembered-password record.
 *
 * <p>The key is the current server address (host[:port] or a sentinel such as {@code local} /
 * {@code unknown}) with the host converted to ASCII via IDNA and all ASCII folded to lower case.
 * Converting the host before case folding is security-relevant: {@code i.example.com} and the
 * dotless-&iota; homograph are distinct DNS names, even though Java's {@code equalsIgnoreCase}
 * considers them equal. Callers must compare normalized keys with {@code equals}, never
 * {@code equalsIgnoreCase}.</p>
 */
public final class ServerKeyNormalizer {
    private ServerKeyNormalizer() {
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
        try {
            String ascii = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED);
            if (ascii != null && !ascii.isEmpty()) {
                host = ascii;
            }
        } catch (RuntimeException ignored) {
            // Keep the raw host. Matching below is exact, so distinct Unicode names still never match.
        }
        return (host + suffix).toLowerCase(Locale.ROOT);
    }
}
