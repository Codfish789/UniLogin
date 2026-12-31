package io.github.codfish789.unilogin.core.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientIpPolicyTest {
    @Test
    void onlyConfirmedDirectPeersCanUseIpFeatures() {
        assertTrue(IpUtil.isConfirmedClientIp("203.0.113.12", "NONE", ip -> false));
        assertTrue(IpUtil.isConfirmedClientIp("2001:db8::12", "NONE", ip -> false));
        for (String mode : new String[]{"BUNGEE", "VELOCITY", null}) {
            assertFalse(IpUtil.isConfirmedClientIp("203.0.113.12", mode, ip -> false));
        }
        for (String ip : new String[]{"127.0.0.1", "::1", "::ffff:127.0.0.1", "0.0.0.0", "::",
                "local", "<unknown>", "example.invalid", null}) {
            assertFalse(IpUtil.isConfirmedClientIp(ip, "NONE", peer -> false), ip);
        }
        assertFalse(IpUtil.isConfirmedClientIp("203.0.113.12", "NONE", "203.0.113.12"::equals));
    }
}
