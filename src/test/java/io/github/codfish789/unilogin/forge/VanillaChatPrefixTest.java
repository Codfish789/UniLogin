package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * Vanilla UI style v2 follow-up: non-{prefix} chat templates (e.g. invalid_password) must still
 * render the gray-bracket/aqua [UniLogin] prefix, without duplicating an existing prefix and
 * without touching clickable button markers. Console/log path is intentionally not prefixed.
 */
class VanillaChatPrefixTest {
    private static final String PREFIX = "&8[&bUniLogin&8]&r ";

    @Test
    void missingPrefixGetsLegacyVanillaPrefixAndExistingIsNotDuplicated() {
        String err = "&cIncorrect password. &6{attempts}&c attempts left.";
        String out = ForgeBridge.withChatPrefix(err);
        assertTrue(out.startsWith(PREFIX), "missing prefix gets [UniLogin]: " + out);
        assertEquals(PREFIX + err, out);

        String guide = PREFIX + "&eNot registered. Use &a/register &7<password> <confirm>&e.";
        assertEquals(guide, ForgeBridge.withChatPrefix(guide), "existing prefix must not be duplicated");
        assertEquals(PREFIX + "&aLogin successful.", ForgeBridge.withChatPrefix("&aLogin successful."));

        assertEquals("", ForgeBridge.withChatPrefix(""));
        assertEquals("", ForgeBridge.withChatPrefix(null));
        assertFalse(ForgeBridge.withChatPrefix(err).startsWith(PREFIX + PREFIX));
    }

    @Test
    void clickableMarkersArePreservedAndPlainPrefixAlsoCountsAsPrefixed() {
        String clickable = "&cIncorrect password. &b[[[Window login]|/login gui]]&r";
        String out = ForgeBridge.withChatPrefix(clickable);
        assertTrue(out.startsWith(PREFIX));
        assertTrue(out.contains("[[[Window login]|/login gui]]"), "clickable marker preserved: " + out);
        // A plain [UniLogin] text (e.g. a template that already resolved the prefix) is left alone.
        assertEquals("[UniLogin] x", ForgeBridge.withChatPrefix("[UniLogin] x"));
    }

    @Test
    void chatAppliesPrefixToPlayerPathOnlyNotConsoleOrLog() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java")), StandardCharsets.UTF_8);
        int chat = src.indexOf("public void chat(UUID playerId, String legacyText)");
        int disconnect = src.indexOf("public void disconnect(UUID playerId", chat);
        String method = src.substring(chat, disconnect);
        assertTrue(method.contains("final String text = withChatPrefix(raw)"),
                "player path goes through withChatPrefix");
        int console = method.indexOf("if (playerId == null)");
        int runOnMain = method.indexOf("runOnMain(");
        int prefixed = method.indexOf("withChatPrefix(raw)");
        assertTrue(console > 0 && prefixed > console && prefixed < runOnMain,
                "console/log path returns before prefixing; only the player send path is prefixed");
        assertTrue(method.contains("server.sendMessage(Components.fromLegacy(raw), Util.NIL_UUID)"),
                "console system message text remains unmodified");
        assertTrue(method.contains("LOG.info(\"[UniLogin] {}\", I18n.stripFormatting(raw))"),
                "log line keeps its single [UniLogin] tag");
    }
}
