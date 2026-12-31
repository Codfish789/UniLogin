package io.github.codfish789.unilogin.fabric;

import net.minecraft.text.Text;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.16.5-specific regression tests for {@link ChatFx}. The dedicated 1.16.5 server jar strips a few
 * client-only methods from shared text classes (Formatting.byCode(char), Style.withUnderline,
 * MutableText.getStyle override), so ChatFx translates '&amp;' codes through its own table and uses
 * only server-safe formatting methods. These tests run against the real remapped Minecraft classes.
 */
class ChatFx1165Test {
    @Test
    void registerGuideRendersExpectedPlainText() {
        Text t = ChatFx.render("&8[&bUniLogin&8]&r &eNot registered. Use &a/register <password> <confirm>", null, "en_us");
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>", t.getString());
    }

    @Test
    void subtitleRendersAndAppliesFormattingOnServerSafePaths() {
        Text s = ChatFx.render("&b&l/register&r &7<password> <confirm>&8 \u00b7 &6&l49s", null, "en_us");
        assertEquals("/register <password> <confirm> \u00b7 49s", s.getString());
        assertFalse(s.getSiblings().isEmpty(), "styled runs are emitted as sibling components");
        assertTrue(s.getSiblings().get(0).getStyle().isBold(), "first run is bold");
        assertTrue(s.getSiblings().get(0).getStyle().getColor() != null, "first run has a colour");
    }

    @Test
    void underlineAndStrikethroughUseServerSafeFormatting() {
        // &n / &m must not call the client-only Style.withUnderline(Boolean) on a dedicated server.
        Text t = ChatFx.render("&aone&n two&m three&r four", null, "en_us");
        assertEquals("one two three four", t.getString());
        assertTrue(t.getSiblings().size() >= 3);
        boolean underlined = false;
        boolean struck = false;
        for (Text run : t.getSiblings()) {
            if (run.getStyle().isUnderlined()) {
                underlined = true;
            }
            if (run.getStyle().isStrikethrough()) {
                struck = true;
            }
        }
        assertTrue(underlined, "&n produces an underlined run");
        assertTrue(struck, "&m produces a strikethrough run");
    }

    @Test
    void unknownColorCodesAreKeptLiterallyAndPlainStripsKnownCodes() {
        Text unknown = ChatFx.render("&zA&rB", null, "en_us");
        assertEquals("&zAB", unknown.getString());
        assertEquals("Error text", ChatFx.plain("&cError &ltext").getString());
    }
}
