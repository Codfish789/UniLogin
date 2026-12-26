package io.github.codfish789.unilogin.core;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Numeric-IP literal normalization, loopback detection and CIDR matching (RUNTIME.md §3).
 * Never performs DNS resolution: only numeric IPv4/IPv6 literals are accepted.
 */
public final class IpUtil {
    private static final Pattern IPV4 = Pattern.compile(
            "^(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])(\\.(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])){3}$");
    private static final Pattern IPV6 = Pattern.compile("^[0-9A-Fa-f:.]+$");

    private IpUtil() {
    }

    /** Canonical numeric IP string, or null if the input is not a numeric literal. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw;
        if (s.length() < 2 || s.length() > 64) {
            return null;
        }
        if (s.indexOf('%') >= 0 || s.indexOf('[') >= 0 || s.indexOf(']') >= 0 || s.indexOf(' ') >= 0) {
            return null;
        }
        boolean v4 = IPV4.matcher(s).matches();
        boolean v6 = !v4 && s.indexOf(':') >= 0 && IPV6.matcher(s).matches();
        if (!v4 && !v6) {
            return null;
        }
        try {
            InetAddress addr = InetAddress.getByName(s); // literal only (validated above): no DNS
            return canonical(addr);
        } catch (Exception e) {
            return null;
        }
    }

    private static String canonical(InetAddress addr) {
        if (addr instanceof Inet4Address) {
            return addr.getHostAddress().toLowerCase(Locale.ROOT);
        }
        if (addr instanceof Inet6Address) {
            byte[] b = addr.getAddress();
            // IPv4-mapped IPv6 (::ffff:a.b.c.d) -> IPv4
            boolean mapped = b.length == 16;
            for (int i = 0; i < 10 && mapped; i++) {
                if (b[i] != 0) {
                    mapped = false;
                }
            }
            if (mapped && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF) {
                return (b[12] & 0xFF) + "." + (b[13] & 0xFF) + "." + (b[14] & 0xFF) + "." + (b[15] & 0xFF);
            }
            return addr.getHostAddress().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    public static boolean isIpLiteral(String raw) {
        return normalize(raw) != null;
    }

    /** True for IPv4 127.0.0.0/8 or IPv6 ::1 (already normalized or raw literal). */
    public static boolean isLoopback(String ip) {
        String norm = normalize(ip);
        if (norm == null) {
            return false;
        }
        if (norm.indexOf(':') < 0) {
            return norm.startsWith("127.");
        }
        return norm.equals("0:0:0:0:0:0:0:1") || norm.equals("::1");
    }

    private static byte[] bytes(String normalized) {
        try {
            InetAddress a = InetAddress.getByName(normalized);
            return a.getAddress();
        } catch (Exception e) {
            return null;
        }
    }

    /** Parsed CIDR or single-address matcher. */
    public static final class Cidr {
        final byte[] network;
        final int prefixBits;

        Cidr(byte[] network, int prefixBits) {
            this.network = network;
            this.prefixBits = prefixBits;
        }

        public boolean matches(String ip) {
            String norm = normalize(ip);
            if (norm == null) {
                return false;
            }
            byte[] b = bytes(norm);
            if (b == null || b.length != network.length) {
                return false;
            }
            int full = prefixBits / 8;
            int rem = prefixBits % 8;
            for (int i = 0; i < full; i++) {
                if (b[i] != network[i]) {
                    return false;
                }
            }
            if (rem > 0) {
                int mask = 0xFF << (8 - rem);
                if ((b[full] & mask) != (network[full] & mask)) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Parses "ip" or "ip/prefix"; returns null for invalid entries (invalid items are ignored). */
    public static Cidr parseCidr(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || s.length() > 80) {
            return null;
        }
        int slash = s.indexOf('/');
        String ipPart = slash < 0 ? s : s.substring(0, slash);
        String norm = normalize(ipPart);
        if (norm == null) {
            return null;
        }
        byte[] b = bytes(norm);
        if (b == null) {
            return null;
        }
        int maxBits = b.length * 8;
        int prefix = maxBits;
        if (slash >= 0) {
            String p = s.substring(slash + 1);
            if (p.isEmpty() || p.length() > 3 || !p.matches("[0-9]+")) {
                return null;
            }
            prefix = Integer.parseInt(p);
            if (prefix < 0 || prefix > maxBits) {
                return null;
            }
        }
        byte[] net = b.clone();
        int full = prefix / 8;
        int rem = prefix % 8;
        if (rem > 0) {
            net[full] = (byte) (net[full] & (0xFF << (8 - rem)));
        }
        for (int i = full + (rem > 0 ? 1 : 0); i < net.length; i++) {
            net[i] = 0;
        }
        return new Cidr(net, prefix);
    }

    /** Parses a list of IP/CIDR entries, silently dropping invalid ones. */
    public static List<Cidr> parseList(List<String> raw) {
        List<Cidr> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String s : raw) {
            Cidr c = parseCidr(s);
            if (c != null) {
                out.add(c);
            }
        }
        return out;
    }

    public static boolean matchesAny(String ip, List<Cidr> list) {
        if (ip == null || list == null) {
            return false;
        }
        for (Cidr c : list) {
            if (c.matches(ip)) {
                return true;
            }
        }
        return false;
    }
}
