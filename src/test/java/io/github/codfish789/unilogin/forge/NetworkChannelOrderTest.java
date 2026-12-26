package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * 2026-12-26 P0 regression pin for the Forge ChannelBuilder order bug.
 *
 * <p>Forge 49.2.13 {@code ChannelBuilder.optional()} invokes {@code optionalServer()}+{@code optionalClient()},
 * which build and CACHE the accepted-version tests from the CURRENT {@code networkProtocolVersion}
 * (default 0): {@code exact(0).or(ACCEPT_VANILLA).or(ACCEPT_MISSING)}. Calling
 * {@code networkProtocolVersion(1)} afterwards only changes the advertised version. A real Forge
 * client/server advertising "1" then rejects the other side's "1" and disconnects during
 * Configuration with "mismatched mod channel list". Raw/minimal clients do not negotiate Forge
 * channels, so only this order is correct:
 * {@code networkProtocolVersion(Protocol.VERSION)} BEFORE {@code optional()}.</p>
 *
 * <p>This is a source-order test because constructing a real {@code EventNetworkChannel} needs a
 * bootstrapped Forge runtime; the bytecode proof on Forge 49.2.13 is recorded in
 * {@code docs/VERIFICATION.md} §... (optionalServer/optionalClient/getClientAcceptedVersions).
 * It pins both the direct literal form and the absence of any optional() before version in the
 * builder chain, so a refactor that reintroduces the bug fails the build.</p>
 */
final class NetworkChannelOrderTest {
    @Test
    void channelBuilderSetsProtocolVersionBeforeOptional() throws Exception {
        Path src = Path.of("src/main/java/io/github/codfish789/unilogin/forge/Network.java");
        String text = Files.readString(src, StandardCharsets.UTF_8);
        // Builder chain starts at the CHANNEL assignment (comments before it are ignored).
        int start = text.indexOf("CHANNEL = ChannelBuilder.named(CHANNEL_ID)");
        assertTrue(start >= 0, "Network.register() CHANNEL builder assignment not found");
        int end = text.indexOf(';', start);
        assertTrue(end > start, "unterminated CHANNEL builder chain");
        String chain = text.substring(start, end);
        int versionAt = chain.indexOf(".networkProtocolVersion(Protocol.VERSION)");
        int optionalAt = chain.indexOf(".optional()");
        assertTrue(versionAt >= 0, "CHANNEL must set .networkProtocolVersion(Protocol.VERSION) explicitly");
        assertTrue(optionalAt >= 0, "CHANNEL must remain optional() for vanilla/Fabric peers");
        assertTrue(versionAt < optionalAt,
                "networkProtocolVersion MUST precede optional() (optional caches acceptedVersions at call time): " + chain);
        assertTrue(chain.indexOf(".eventNetworkChannel()") > optionalAt, "eventNetworkChannel must be last");
        // Exactly one optional()/version in the chain (no second optional earlier in the expression).
        Matcher m = Pattern.compile("\\.optional\\(\\)").matcher(chain);
        int optionalCount = 0;
        while (m.find()) {
            optionalCount++;
        }
        assertTrue(optionalCount == 1, "expected exactly one optional() in the chain: " + chain);
        assertFalse(chain.contains(".optionalServer()") || chain.contains(".optionalClient()"),
                "optionalServer()/optionalClient() called before version would cache accepted=0: " + chain);
    }
}
