package io.github.codfish789.unilogin.i18n;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Regression tests for the 2026-12-25 UX clarification: the subtitle is command-only, while the
 * countdown and remaining attempts live in the actionbar (overlay) line. Runs for all 10
 * built-in locales shipped by the branch.
 */
public class ReminderCopyTest {

    private static final String[] LOCALES = {
            "de_de", "en_us", "es_es", "fr_fr", "ja_jp", "ko_kr", "pt_br", "ru_ru", "zh_cn", "zh_tw"
    };

    private static JsonObject load(String locale) throws Exception {
        InputStream in = ReminderCopyTest.class.getResourceAsStream("/assets/unilogin/i18n/" + locale + ".json");
        assertNotNull("missing locale resource " + locale, in);
        try {
            InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8);
            try {
                return new JsonParser().parse(r).getAsJsonObject();
            } finally {
                r.close();
            }
        } finally {
            in.close();
        }
    }

    @Test
    public void subtitleIsCommandOnlyAndActionbarCarriesCountdownAndAttempts() throws Exception {
        for (String loc : LOCALES) {
            JsonObject o = load(loc);
            String reg = o.get("unilogin.reminder.subtitle.register").getAsString();
            String login = o.get("unilogin.reminder.subtitle.login").getAsString();
            assertFalse(loc + " register subtitle must not contain a countdown", reg.contains("{seconds}"));
            assertFalse(loc + " login subtitle must not contain a countdown", login.contains("{seconds}"));
            assertFalse(loc + " register subtitle must not contain attempts", reg.contains("{attempts}"));
            assertFalse(loc + " login subtitle must not contain attempts", login.contains("{attempts}"));
            assertTrue(loc + " register subtitle must show /register", reg.contains("/register"));
            assertTrue(loc + " login subtitle must show /login", login.contains("/login"));

            assertTrue(loc + " actionbar key missing", o.has("unilogin.reminder.actionbar"));
            String ab = o.get("unilogin.reminder.actionbar").getAsString();
            assertTrue(loc + " actionbar needs {seconds}", ab.contains("{seconds}"));
            assertTrue(loc + " actionbar needs {attempts}", ab.contains("{attempts}"));
            // Vanilla UI style v2: labels grey, numeric values gold, non-bold; distinct runs.
            assertFalse(loc + " actionbar must be non-bold", ab.contains("&l"));
            assertTrue(loc + " actionbar seconds must be gold", ab.contains("&6{seconds}"));
            assertTrue(loc + " actionbar attempts must be gold", ab.contains("&6{attempts}"));
            assertTrue(loc + " actionbar labels must be grey", ab.contains("&7"));
            assertTrue(loc + " actionbar should visually separate the two values", ab.contains("&8"));
        }
    }

    @Test
    public void englishActionbarAndSubtitleMatchTheClarifiedStandard() throws Exception {
        JsonObject en = load("en_us");
        String ab = en.get("unilogin.reminder.actionbar").getAsString()
                .replace("{seconds}", "119").replace("{attempts}", "3");
        assertTrue(ab.contains("Time left: "));
        assertTrue(ab.contains("Attempts left: "));
        assertTrue(ab.contains("119s"));
        assertTrue(ab.contains("3"));
        assertEquals("&b/register&r &7<password> <confirm>",
                en.get("unilogin.reminder.subtitle.register").getAsString());
        assertEquals("&b/login&r &7<password>",
                en.get("unilogin.reminder.subtitle.login").getAsString());
        // The title word is still just the form name (no product name in the big title).
        assertEquals("Register", en.get("unilogin.reminder.title.register").getAsString());
        assertEquals("Login", en.get("unilogin.reminder.title.login").getAsString());
    }
}
