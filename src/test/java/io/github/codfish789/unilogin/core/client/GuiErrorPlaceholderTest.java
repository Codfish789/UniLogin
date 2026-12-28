package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Map;

import io.github.codfish789.unilogin.core.i18n.I18n;

import org.junit.jupiter.api.Test;

/**
 * P2: GUI error text must fill every placeholder a template may carry. The registration IP limit
 * is not on the wire, so the GUI uses its own template without a fabricated {limit} number; the
 * server chat template keeps {limit} for the real configured value.
 */
class GuiErrorPlaceholderTest {
    private static final I18n TEXT = new I18n("en_us", null, null);

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static String render(String key) {
        return I18n.stripFormatting(TEXT.text("en_us", key, "min", 6, "max", 64, "attempts", 2,
                "limit", 3, "millis", 250, "minutes", 2));
    }

    @Test
    void guiErrorTextFillsEveryPlaceholder() throws Exception {
        String src = read("src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java");
        assertTrue(src.contains("private static String errorText(String key)"), "errorText helper present");
        assertTrue(src.contains("this.inlineError = errorText(key);"), "server errorKey path uses errorText");
        assertTrue(src.contains("this.inlineError = errorText(failure);"), "local failure path uses errorText");
        assertFalse(src.contains("ClientState.text(failure)"), "local failure must not drop placeholders");
        assertFalse(src.contains("ClientState.text(key, \"attempts\""), "server error must not fill only attempts");
        assertTrue(src.contains("\"millis\"") && src.contains("\"minutes\""), "millis/minutes filled");
        assertTrue(src.contains("banRemainingMs"), "temp-ban minutes come from the AuthResult");
        String state = read("src/main/java/io/github/codfish789/unilogin/client/ClientState.java");
        assertTrue(state.contains("banRemainingMs = ar.banRemainingMs;"), "AuthResult ban remaining stored");
        for (String key : new String[]{
                "unilogin.error.password_too_short", "unilogin.error.password_too_long",
                "unilogin.error.rate_limited", "unilogin.error.account_temp_banned",
                "unilogin.error.invalid_password"}) {
            String text = render(key);
            assertFalse(text.contains("{") || text.contains("}"), key + " leaked placeholder: " + text);
        }
        assertTrue(render("unilogin.error.password_too_short").contains("6"));
        assertTrue(render("unilogin.error.password_too_long").contains("64"));
        assertTrue(render("unilogin.error.rate_limited").contains("250"));
        assertTrue(render("unilogin.error.account_temp_banned").contains("2"));
    }

    @Test
    void registerIpLimitUsesDedicatedGuiTemplateWithoutFabricatedLimit() throws Exception {
        String src = read("src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java");
        assertTrue(src.contains("if (\"unilogin.error.register_ip_limit\".equals(key))"),
                "errorText must redirect the server ip-limit key to the GUI template");
        assertTrue(src.contains("key = \"unilogin.gui.error.register_ip_limit\";"),
                "GUI ip-limit template key must be used");
        assertFalse(src.contains("\"limit\", 3"), "GUI must not fabricate limit=3");
        String gui = I18n.stripFormatting(TEXT.text("en_us", "unilogin.gui.error.register_ip_limit"));
        assertFalse(gui.isEmpty() || gui.equals("unilogin.gui.error.register_ip_limit"),
                "GUI ip-limit key must exist");
        assertFalse(gui.contains("{") || gui.contains("}"),
                "GUI ip-limit text must not carry placeholders: " + gui);
        assertFalse(gui.contains("3"), "GUI ip-limit text must not show a fabricated limit: " + gui);
        String server = I18n.stripFormatting(TEXT.text("en_us", "unilogin.error.register_ip_limit",
                "limit", 7));
        assertTrue(server.contains("7"), "server chat template keeps the configured {limit}: " + server);
        for (String loc : I18n.BUILTIN) {
            Map<String, String> snap = TEXT.snapshot(loc);
            String raw = snap.get("unilogin.gui.error.register_ip_limit");
            assertNotNull(raw, loc + " missing GUI ip-limit key");
            assertFalse(raw.isEmpty(), loc + " empty GUI ip-limit key");
            String text = I18n.stripFormatting(TEXT.text(loc, "unilogin.gui.error.register_ip_limit"));
            assertFalse(text.contains("{") || text.contains("}"), loc + " leaked placeholder: " + text);
            String serverRaw = snap.get("unilogin.error.register_ip_limit");
            assertNotNull(serverRaw, loc + " missing server ip-limit key");
            assertTrue(serverRaw.contains("{limit}"), loc + " server ip-limit template lost {limit}");
        }
    }
}
