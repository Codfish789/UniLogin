package io.github.codfish789.unilogin.core.util;

import java.net.InetAddress;
import java.util.Locale;

/**
 * Strict IP literal handling. Only numeric IPv4/IPv6 literals are accepted; no DNS resolution is
 * ever performed. IPv4-mapped IPv6 addresses are normalized to IPv4 and IPv6 is emitted in
 * canonical compressed lowercase form.
 */
public final class IpUtil {
    private IpUtil() {
    }

    /** Parses a numeric IP literal into 4 bytes (IPv4) or 16 bytes (IPv6); returns null when invalid. */
    public static byte[] parse(String input) {
        if (input == null || input.isEmpty() || input.length() > 45) {
            return null;
        }
        // Reject whitespace/zone ids or anything outside hex digits, dots and colons.
        boolean hasColon = false;
        boolean hasDot = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == ':') {
                hasColon = true;
            } else if (c == '.') {
                hasDot = true;
            } else if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return null;
            }
        }
        if (!hasColon) {
            if (!hasDot) {
                return null;
            }
            return parseIpv4(input);
        }
        byte[] v6 = parseIpv6(input, hasDot);
        if (v6 == null) {
            return null;
        }
        if (isV4Mapped(v6)) {
            return new byte[]{v6[12], v6[13], v6[14], v6[15]};
        }
        return v6;
    }

    private static byte[] parseIpv4(String input) {
        String[] parts = input.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.isEmpty() || p.length() > 3) {
                return null;
            }
            int value = 0;
            for (int j = 0; j < p.length(); j++) {
                char c = p.charAt(j);
                if (c < '0' || c > '9') {
                    return null;
                }
                value = value * 10 + (c - '0');
            }
            if (value > 255) {
                return null;
            }
            out[i] = (byte) value;
        }
        return out;
    }

    private static byte[] parseIpv6(String input, boolean hasDot) {
        if (input.length() < 2 || input.length() > 45) {
            return null;
        }
        int doubleColon = input.indexOf("::");
        if (doubleColon >= 0 && input.indexOf("::", doubleColon + 2) >= 0) {
            return null;
        }
        String head;
        String tail = null;
        if (doubleColon >= 0) {
            head = input.substring(0, doubleColon);
            tail = input.substring(doubleColon + 2);
            if (head.startsWith(":") || head.endsWith(":") || tail.startsWith(":") || tail.endsWith(":")) {
                return null;
            }
        } else {
            head = input;
            if (input.startsWith(":") || input.endsWith(":")) {
                return null;
            }
        }
        java.util.List<Integer> headGroups = parseIpv6Groups(head, hasDot && doubleColon < 0);
        if (headGroups == null) {
            return null;
        }
        java.util.List<Integer> tailGroups = tail == null ? new java.util.ArrayList<>() : parseIpv6Groups(tail, hasDot && doubleColon >= 0);
        if (tailGroups == null) {
            return null;
        }
        java.util.List<Integer> all = new java.util.ArrayList<>(headGroups);
        if (doubleColon >= 0) {
            int zeroGroups = 8 - headGroups.size() - tailGroups.size();
            if (zeroGroups < 1) {
                return null;
            }
            for (int i = 0; i < zeroGroups; i++) {
                all.add(0);
            }
        }
        all.addAll(tailGroups);
        if (all.size() != 8) {
            return null;
        }
        byte[] out = new byte[16];
        for (int i = 0; i < 8; i++) {
            out[i * 2] = (byte) (all.get(i) >>> 8);
            out[i * 2 + 1] = (byte) (int) all.get(i);
        }
        return out;
    }

    private static java.util.List<Integer> parseIpv6Groups(String part, boolean allowIpv4Tail) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        if (part.isEmpty()) {
            return out;
        }
        String[] pieces = part.split(":", -1);
        for (int i = 0; i < pieces.length; i++) {
            String p = pieces[i];
            if (p.isEmpty()) {
                return null;
            }
            if (p.indexOf('.') >= 0) {
                if (!allowIpv4Tail || i != pieces.length - 1) {
                    return null;
                }
                byte[] v4 = parseIpv4(p);
                if (v4 == null) {
                    return null;
                }
                out.add(((v4[0] & 0xFF) << 8) | (v4[1] & 0xFF));
                out.add(((v4[2] & 0xFF) << 8) | (v4[3] & 0xFF));
            } else {
                if (p.length() > 4) {
                    return null;
                }
                try {
                    out.add(Integer.parseInt(p, 16));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            if (out.size() > 8) {
                return null;
            }
        }
        return out;
    }

    private static boolean isV4Mapped(byte[] v6) {
        for (int i = 0; i < 10; i++) {
            if (v6[i] != 0) {
                return false;
            }
        }
        return (v6[10] & 0xFF) == 0xFF && (v6[11] & 0xFF) == 0xFF;
    }

    /** Canonicalizes an IP literal; returns null when invalid. */
    public static String normalize(String input) {
        byte[] bytes = parse(input);
        return bytes == null ? null : format(bytes);
    }

    public static String format(byte[] bytes) {
        if (bytes.length == 4) {
            return (bytes[0] & 0xFF) + "." + (bytes[1] & 0xFF) + "." + (bytes[2] & 0xFF) + "." + (bytes[3] & 0xFF);
        }
        StringBuilder sb = new StringBuilder();
        int bestStart = -1;
        int bestLen = 0;
        int start = -1;
        for (int i = 0; i < 8; i++) {
            if (bytes[i * 2] == 0 && bytes[i * 2 + 1] == 0) {
                if (start < 0) {
                    start = i;
                }
            } else if (start >= 0) {
                if (i - start > bestLen) {
                    bestLen = i - start;
                    bestStart = start;
                }
                start = -1;
            }
        }
        if (start >= 0 && 8 - start > bestLen) {
            bestLen = 8 - start;
            bestStart = start;
        }
        if (bestLen < 2) {
            bestStart = -1;
            bestLen = 0;
        }
        for (int i = 0; i < 8; i++) {
            if (i == bestStart) {
                sb.append("::");
                i += bestLen - 1;
                continue;
            }
            if (i > 0 && !(bestStart >= 0 && i == bestStart + bestLen)) {
                sb.append(':');
            }
            sb.append(Integer.toHexString(((bytes[i * 2] & 0xFF) << 8) | (bytes[i * 2 + 1] & 0xFF)));
        }
        return sb.toString();
    }

    /** True for loopback addresses (127.0.0.0/8, ::1) in normalized form. */
    public static boolean isLoopback(String normalizedIp) {
        if (normalizedIp == null) {
            return false;
        }
        return normalizedIp.startsWith("127.") || normalizedIp.equals("::1");
    }

    /**
     * Fail-closed confirmation check for peer addresses: any non-IP peer string (such as
     * {@code "local"}, {@code "<unknown>"}, {@code null}, hostnames, or port-suffixed strings where
     * {@link #normalize(String)} returns {@code null}), loopback address, or trusted proxy address
     * is treated as unconfirmed ({@code false}).
     */
    public static boolean isConfirmedClientIp(String ipRaw, java.util.function.Predicate<String> isTrustedProxy) {
        String norm = normalize(ipRaw);
        if (norm == null) {
            return false;
        }
        if (isLoopback(norm) || "0.0.0.0".equals(norm) || "::".equals(norm)) {
            return false;
        }
        return isTrustedProxy == null || !isTrustedProxy.test(norm);
    }

    /** No forwarding protocol is implemented. A proxy's socket address cannot identify its clients. */
    public static boolean isConfirmedClientIp(String ipRaw, String proxyMode,
                                               java.util.function.Predicate<String> isTrustedProxy) {
        return "NONE".equals(proxyMode) && isConfirmedClientIp(ipRaw, isTrustedProxy);
    }

    public static java.net.InetSocketAddress toAddress(String host, int port) {
        // Only called with literals already validated via normalize(); never resolves a hostname.
        try {
            byte[] bytes = parse(host);
            InetAddress address = InetAddress.getByAddress(bytes == null ? new byte[]{127, 0, 0, 1} : bytes);
            return new java.net.InetSocketAddress(address, port);
        } catch (Exception e) {
            return null;
        }
    }

    /** Lowercases a raw string without validation (diagnostics only). */
    public static String lower(String s) {
        return s == null ? null : s.toLowerCase(Locale.ROOT);
    }
}
