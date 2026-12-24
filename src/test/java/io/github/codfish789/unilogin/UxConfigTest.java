package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

/**
 * UX standard §1 config keys: {@code protocol.chatReminderIntervalSeconds=10},
 * {@code chatReminderDisplay=title|chat} (default title), {@code isolationMode=lockdown|void}
 * (default <b>void</b> since the 2026-12-25 revision). Case-insensitive/trimmed inputs, invalid
 * fallback + WARN (invalid key list), generated config contents and reload semantics (invalid keys
 * keep previous values on reload).
 */
class UxConfigTest {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("UniLoginTest");

    private static Config parse(String json, List<String> invalid) {
        return ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid, LOG);
    }

    @Test
    void defaultsMatchUxStandardAndGeneratedJsonContainsTheKeys() {
        List<String> invalid = new ArrayList<>();
        Config c = parse(Config.DEFAULT_JSON, invalid);
        assertTrue(invalid.isEmpty(), "default config has invalid keys: " + invalid);
        assertEquals(10, c.chatReminderIntervalSeconds, "UX standard restores default 10s");
        assertEquals("title", c.chatReminderDisplay, "default display is persistent title");
        assertEquals("void", c.isolationMode, "default isolation is void (2026-12-25 standard)");
        assertTrue(Config.DEFAULT_JSON.contains("\"chatReminderIntervalSeconds\": 10"));
        assertTrue(Config.DEFAULT_JSON.contains("\"chatReminderDisplay\": \"title\""));
        assertTrue(Config.DEFAULT_JSON.contains("\"isolationMode\": \"void\""));
    }

    @Test
    void valuesAreCaseInsensitiveTrimmedAndInvalidFallsBackWithBadKey() {
        String json = Config.DEFAULT_JSON
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \" ChAt \"")
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": \" LOCKDOWN \"");
        List<String> invalid = new ArrayList<>();
        Config c = parse(json, invalid);
        assertTrue(invalid.isEmpty(), "case/space variants are valid: " + invalid);
        assertEquals("chat", c.chatReminderDisplay);
        assertEquals("lockdown", c.isolationMode, "explicit lockdown stays selectable");

        List<String> inv2 = new ArrayList<>();
        Config bad = parse(Config.DEFAULT_JSON
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"banner\"")
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": \"skyblock\""), inv2);
        assertEquals("title", bad.chatReminderDisplay, "invalid display falls back to title");
        assertEquals("void", bad.isolationMode, "invalid isolation falls back to the default void");
        assertTrue(inv2.contains("protocol.chatReminderDisplay"));
        assertTrue(inv2.contains("protocol.isolationMode"));

        // non-string values are invalid too and fall back to the defaults
        List<String> inv3 = new ArrayList<>();
        Config bad2 = parse(Config.DEFAULT_JSON
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": 7")
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": true"), inv3);
        assertEquals("title", bad2.chatReminderDisplay);
        assertEquals("void", bad2.isolationMode);
        assertTrue(inv3.contains("protocol.chatReminderDisplay"));
        assertTrue(inv3.contains("protocol.isolationMode"));

        // missing key also defaults to void (a pre-2026-12-25 file without isolationMode)
        List<String> inv4 = new ArrayList<>();
        Config missing = parse(Config.DEFAULT_JSON.replace(",\n  \"isolationMode\": \"void\"", ""), inv4);
        assertEquals("void", missing.isolationMode, "missing isolationMode defaults to void");
    }

    @Test
    void generatedConfigAndReloadSemantics(@TempDir Path dir) throws Exception {
        Config c = ConfigLoader.loadOrCreate(dir, LOG);
        assertEquals("title", c.chatReminderDisplay);
        assertEquals("void", c.isolationMode);
        assertEquals(10, c.chatReminderIntervalSeconds);
        Path file = ConfigLoader.configFile(dir);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"chatReminderDisplay\": \"title\""), "generated config lists chatReminderDisplay");
        assertTrue(text.contains("\"isolationMode\": \"void\""), "generated config lists isolationMode void");

        // valid reload applies the normalized new values and reports no invalid key
        Files.writeString(file, text
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"CHAT\"")
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": \" LOCKDOWN \"")
                .replace("\"chatReminderIntervalSeconds\": 10", "\"chatReminderIntervalSeconds\": 15"), StandardCharsets.UTF_8);
        ConfigLoader.ReloadOutcome out = ConfigLoader.reload(dir, c, LOG);
        assertTrue(out.ok);
        assertEquals("chat", out.config.chatReminderDisplay);
        assertEquals("lockdown", out.config.isolationMode);
        assertEquals(15, out.config.chatReminderIntervalSeconds);
        assertTrue(out.invalidKeys.isEmpty(), "valid reload keys: " + out.invalidKeys);

        // invalid reload keeps previous effective values and reports the keys (WARN + reload feedback)
        String prev = Files.readString(file, StandardCharsets.UTF_8);
        Files.writeString(file, prev
                .replace("\"chatReminderDisplay\": \"CHAT\"", "\"chatReminderDisplay\": \"bogus\"")
                .replace("\"isolationMode\": \" LOCKDOWN \"", "\"isolationMode\": \"bogus\""), StandardCharsets.UTF_8);
        ConfigLoader.ReloadOutcome bad = ConfigLoader.reload(dir, out.config, LOG);
        assertTrue(bad.ok, "file remains valid JSON; only invalid keys are kept");
        assertEquals("chat", bad.config.chatReminderDisplay, "invalid reload keeps previous display");
        assertEquals("lockdown", bad.config.isolationMode, "invalid reload keeps previous isolation mode");
        assertTrue(bad.invalidKeys.contains("protocol.chatReminderDisplay"));
        assertTrue(bad.invalidKeys.contains("protocol.isolationMode"));
    }
}
