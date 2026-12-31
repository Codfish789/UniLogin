package io.github.codfish789.unilogin.neoforge;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LockedPlayerProtectionTest {
    private static final Path SOURCES = Path.of("src/main/java/io/github/codfish789/unilogin/neoforge");

    @Test
    void floatingCountersAreResetOnlyDuringLockedTicks() throws Exception {
        String source = Files.readString(SOURCES.resolve("ProtectionManager.java"));
        int tick = source.indexOf("public static void tick(");
        String body = source.substring(tick, source.indexOf("\n    }", tick));
        int reset = body.indexOf("p.connection.resetFlyingTicks();");
        assertTrue(reset > 0 && reset < body.indexOf("enforce(s, p, now);"));
        String checks = body.substring(0, reset);
        assertTrue(checks.contains("s.closed || !s.anchored"));
        assertTrue(checks.contains("AuthState.UNAUTHENTICATED") && checks.contains("AuthState.AUTHENTICATING"));
    }

    @Test
    void carpetFakePlayerIsRecognizedByExactClassName() throws Exception {
        String source = Files.readString(SOURCES.resolve("UniLoginServer.java"));
        int check = source.indexOf("static boolean isFakePlayer(");
        String body = source.substring(check, source.indexOf("\n    }", check));
        assertTrue(body.contains("c.getName().equals(\"carpet.patches.EntityPlayerMPFake\")"));
        assertTrue(source.indexOf("isFakePlayer(player)", source.indexOf("public void onJoin(")) > 0);
    }
}
