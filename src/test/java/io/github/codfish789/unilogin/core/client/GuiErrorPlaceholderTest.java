package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import io.github.codfish789.unilogin.core.i18n.I18n;

import org.junit.jupiter.api.Test;

/**
 * P2: GUI error text must fill min/max/attempts/limit/millis/minutes, so Register policy,
 * rate-limit and temp-ban errors never display raw {...} placeholders.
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
                "unilogin.error.register_ip_limit", "unilogin.error.rate_limited",
                "unilogin.error.account_temp_banned", "unilogin.error.invalid_password"}) {
            String text = render(key);
            assertFalse(text.contains("{") || text.contains("}"), key + " leaked placeholder: " + text);
        }
        assertTrue(render("unilogin.error.password_too_short").contains("6"));
        assertTrue(render("unilogin.error.password_too_long").contains("64"));
        assertTrue(render("unilogin.error.rate_limited").contains("250"));
        assertTrue(render("unilogin.error.account_temp_banned").contains("2"));
    }
}
