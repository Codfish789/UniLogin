package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;

import org.junit.jupiter.api.Test;

/** Vanilla UI style v2: HUD title is single gold+bold; all chat feedback gets the vanilla prefix. */
class VanillaTitleTest {
    @Test
    void hudTitleIsSingleGoldBoldStringWithNoGradient() throws Exception {
        Method m = ForgeBridge.class.getDeclaredMethod("gradientTitle", String.class);
        m.setAccessible(true);
        for (String title : new String[]{"Register", "Login"}) {
            ITextComponent c = (ITextComponent) m.invoke(null, title);
            assertEquals("[ " + title + " ]", c.getUnformattedComponentText(), "whole bracket string in one component");
            Style st = c.getStyle();
            assertEquals(TextFormatting.GOLD, st.getColor(), "vanilla gold #FFAA00 (nearest legacy GOLD)");
            assertTrue(st.getBold(), "maximum title is bold");
            assertEquals(0, c.getSiblings().size(), "no per-character gradient siblings");
        }
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("TextFormatting.GOLD"), "FORGEBRIDGE uses GOLD for title");
        assertTrue(src.contains("gradientTitle(String text)"), "title method retained for compatibility");
        // no aurora per-character colouring left in the title method body
        int start = src.indexOf("private static ITextComponent gradientTitle(String text)");
        int end = src.indexOf("public void reminderActionbar(", start);
        String body = src.substring(start, end);
        assertTrue(body.contains("TextFormatting.GOLD"));
        assertTrue(body.contains("setBold(true)"));
        assertTrue(!body.contains("gradientRgb"), "title must not use aurora gradientRgb anymore");
    }

    @Test
    void chatAddsVanillaPrefixWhenMessageHasNone() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java")), StandardCharsets.UTF_8);
        int at = src.indexOf("public void chat(UUID playerId, String legacyText)");
        int end = src.indexOf("public void disconnect(UUID playerId, String legacyText)", at);
        String chat = src.substring(at, end);
        assertTrue(chat.contains("startsWith(\"[UniLogin]\")"), "auto-prefix guard for missing prefix");
        assertTrue(chat.contains("&8[&bUniLogin&8]&r "), "uses the original vanilla prefix literal");
    }
}
