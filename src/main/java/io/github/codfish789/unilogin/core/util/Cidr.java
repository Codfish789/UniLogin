package io.github.codfish789.unilogin.core.util;

/**
 * CIDR / single-IP matcher for IPv4 and IPv6 literals (numeric prefix comparison, no DNS).
 */
public final class Cidr {
    private final byte[] network;
    private final int prefixBits;

    private Cidr(byte[] network, int prefixBits) {
        this.network = network;
        this.prefixBits = prefixBits;
    }

    /**
     * Parses an IP or CIDR literal.
     *
     * @param text e.g. {@code 10.0.0.0/8}, {@code 203.0.113.7}, {@code 2001:db8::/32}
     * @return matcher, or {@code null} when invalid
     */
    public static Cidr parse(String text) {
        if (text == null) {
            return null;
        }
        String s = text.trim();
        if (s.isEmpty() || !s.equals(text)) {
            return null;
        }
        int slash = s.indexOf('/');
        String ipPart = slash < 0 ? s : s.substring(0, slash);
        byte[] ip = IpUtil.parse(ipPart);
        if (ip == null) {
            return null;
        }
        int maxBits = ip.length * 8;
        int bits = maxBits;
        if (slash >= 0) {
            String p = s.substring(slash + 1);
            if (p.isEmpty() || p.length() > 3) {
                return null;
            }
            for (int i = 0; i < p.length(); i++) {
                if (p.charAt(i) < '0' || p.charAt(i) > '9') {
                    return null;
                }
            }
            bits = Integer.parseInt(p);
            if (bits < 0 || bits > maxBits) {
                return null;
            }
        }
        // Mask host bits.
        byte[] masked = new byte[ip.length];
        for (int i = 0; i < ip.length; i++) {
            int remaining = bits - i * 8;
            if (remaining >= 8) {
                masked[i] = ip[i];
            } else if (remaining <= 0) {
                masked[i] = 0;
            } else {
                int mask = (0xFF << (8 - remaining)) & 0xFF;
                masked[i] = (byte) (ip[i] & mask);
            }
        }
        return new Cidr(masked, bits);
    }

    /** Whether the normalized/raw IP literal matches this network. */
    public boolean matches(String ipLiteral) {
        byte[] ip = IpUtil.parse(ipLiteral);
        if (ip == null || ip.length != network.length) {
            return false;
        }
        int full = prefixBits / 8;
        for (int i = 0; i < full; i++) {
            if (ip[i] != network[i]) {
                return false;
            }
        }
        int rem = prefixBits % 8;
        if (rem != 0) {
            int mask = (0xFF << (8 - rem)) & 0xFF;
            return (ip[full] & mask) == (network[full] & mask);
        }
        return true;
    }
}
