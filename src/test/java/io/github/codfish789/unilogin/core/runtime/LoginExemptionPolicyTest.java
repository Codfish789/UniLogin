package io.github.codfish789.unilogin.core.runtime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

class LoginExemptionPolicyTest {
    @Test
    void dedicatedUsesOnlyItsOwnOnlineModePolicy() {
        assertTrue(LoginExemptionPolicy.isLoginExempt(true, true, false, true, true, false, false));
        assertFalse(LoginExemptionPolicy.isLoginExempt(true, true, true, false, false, true, true));
        assertFalse(LoginExemptionPolicy.isLoginExempt(true, false, false, false, false, true, true));
        assertTrue(LoginExemptionPolicy.verifiedByOnlineMode(true, true, true));
        assertFalse(LoginExemptionPolicy.verifiedByOnlineMode(true, false, true));
    }

    @Test
    void publishedLanChecksTheActualOwnerRegardlessOfOnlineMode() {
        for (boolean online : new boolean[]{false, true}) {
            for (boolean enabled : new boolean[]{false, true}) {
                assertTrue(LoginExemptionPolicy.isLoginExempt(false, online, enabled, false, true, false, true));
                assertTrue(LoginExemptionPolicy.isLoginExempt(false, online, enabled, true, false, false, false));
                assertFalse(LoginExemptionPolicy.isLoginExempt(false, online, enabled, true, true, true, false));
                assertFalse(LoginExemptionPolicy.isLoginExempt(false, online, enabled, true, true, false, true));
                assertTrue(LoginExemptionPolicy.isLoginExempt(false, online, enabled, true, true, true, true));
                assertFalse(LoginExemptionPolicy.verifiedByOnlineMode(false, online, enabled));
            }
        }
    }

    private static String source(String file) throws IOException {
        return new String(Files.readAllBytes(Paths.get("src/main/java/io/github/codfish789/unilogin", file)),
                StandardCharsets.UTF_8);
    }

    @Test
    void duplicateAndJoinChecksUseOneExemptionPolicy() throws Exception {
        String policy = source("forge/ForgeEvents.java");
        assertTrue(policy.contains("LoginExemptionPolicy.isLoginExempt(dedicated,"));
        assertTrue(policy.contains("!dedicated && server.isPublished()"));
        assertFalse(policy.contains("players.isEmpty()"));
        String join = source("forge/ForgeEvents.java");
        assertTrue(join.contains("LoginExemptionPolicy.verifiedByOnlineMode("));
        String guard = source("forge/ForgeLoginGuard.java");
        assertTrue(guard.contains("ForgeEvents.isExemptJoin(server, profile.getName(), cfg)"));
        int beforeJoin = guard.indexOf("public static void beginPreVoidWindow(");
        int gate = guard.indexOf("!ForgeEvents.isExemptJoin(server, player.getScoreboardName(), rm.config())", beforeJoin);
        assertTrue(gate > beforeJoin && gate < guard.indexOf("rm.markPreVoidPending(", beforeJoin),
                "singleplayer and exempt LAN players must receive vanilla join packets");
    }
}
