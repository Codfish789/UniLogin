package io.github.codfish789.unilogin.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** UX_STANDARD.md §1: new protocol config keys, defaults, generation, validation and reload. */
class UxConfigTest {
    @TempDir
    Path tmp;

    private static JsonObject root(Path f) throws Exception {
        return JsonParser.parseString(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static void put(Path f, String key, Object value) throws Exception {
        JsonObject r = root(f);
        r.getAsJsonObject("protocol").add(key, JsonParser.parseString(
                value instanceof String ? "\"" + value + "\"" : String.valueOf(value)));
        Files.write(f, r.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void defaultsAndGeneratedFileCarryUxKeys() throws Exception {
        Config d = Config.defaults();
        assertEquals(10, d.protocol.chatReminderIntervalSeconds, "chatReminderIntervalSeconds default restored to 10");
        assertEquals("title", d.protocol.chatReminderDisplay);
        assertEquals("void", d.protocol.isolationMode);

        Path f = tmp.resolve("config.json");
        ConfigLoader.LoadResult lr = ConfigLoader.loadInitial(f);
        assertTrue(lr.errors.isEmpty(), "default load has no errors: " + lr.errors);
        assertEquals(10, lr.config.protocol.chatReminderIntervalSeconds);
        assertEquals("title", lr.config.protocol.chatReminderDisplay);
        assertEquals("void", lr.config.protocol.isolationMode);
        JsonObject p = root(f).getAsJsonObject("protocol");
        assertEquals(10, p.get("chatReminderIntervalSeconds").getAsInt());
        assertEquals("title", p.get("chatReminderDisplay").getAsString());
        assertEquals("void", p.get("isolationMode").getAsString());
    }

    @Test
    void validValuesNormalizeCaseAndWhitespace() throws Exception {
        Path f = tmp.resolve("config.json");
        Config cur = ConfigLoader.loadInitial(f).config;
        put(f, "chatReminderDisplay", "  CHAT ");
        put(f, "isolationMode", " VOID ");
        put(f, "chatReminderIntervalSeconds", 0);
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(f, cur);
        assertTrue(rr.applied, "reload applies: " + rr.errors);
        assertEquals("chat", rr.config.protocol.chatReminderDisplay);
        assertEquals("void", rr.config.protocol.isolationMode);
        assertEquals(0, rr.config.protocol.chatReminderIntervalSeconds);
        // protocol.* is hot-reloadable: none of the new keys require a restart.
        assertFalse(rr.restartRequired.contains("protocol.chatReminderDisplay"));
        assertFalse(rr.restartRequired.contains("protocol.isolationMode"));
        assertFalse(rr.restartRequired.contains("protocol.chatReminderIntervalSeconds"));
        // explicit legacy lockdown is preserved (only explicit "lockdown" selects it)
        put(f, "isolationMode", "  LOCKDOWN ");
        ConfigLoader.ReloadResult lock = ConfigLoader.reload(f, rr.config);
        assertTrue(lock.applied);
        assertEquals("lockdown", lock.config.protocol.isolationMode, "explicit lockdown preserved");
    }

    @Test
    void invalidValuesFallBackToDefaultWithWarning() throws Exception {
        Path f = tmp.resolve("config.json");
        Config cur = ConfigLoader.loadInitial(f).config;
        put(f, "chatReminderDisplay", "rainbow");
        put(f, "isolationMode", "moon");
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(f, cur);
        assertTrue(rr.applied, "reload still applies valid parts: " + rr.errors);
        assertEquals("title", rr.config.protocol.chatReminderDisplay, "invalid display -> title");
        assertEquals("void", rr.config.protocol.isolationMode, "invalid isolation -> void default");
        assertTrue(rr.warnings.stream().anyMatch(w -> w.contains("protocol.chatReminderDisplay")),
                "invalid display emits a WARN: " + rr.warnings);
        assertTrue(rr.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")),
                "invalid isolation emits a WARN: " + rr.warnings);
    }

    @Test
    void intervalOutsideRangeFallsBackAndMissingKeysKeepDefaults() throws Exception {
        Path f = tmp.resolve("config.json");
        Config cur = ConfigLoader.loadInitial(f).config;
        put(f, "chatReminderIntervalSeconds", 999);
        // Remove the two new keys to emulate an older generated config.
        JsonObject r = root(f);
        r.getAsJsonObject("protocol").remove("chatReminderDisplay");
        r.getAsJsonObject("protocol").remove("isolationMode");
        Files.write(f, r.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(f, cur);
        assertTrue(rr.applied);
        assertEquals("title", rr.config.protocol.chatReminderDisplay, "missing key -> default title");
        assertEquals("void", rr.config.protocol.isolationMode, "missing key -> default void");
        assertEquals(10, rr.config.protocol.chatReminderIntervalSeconds, "out-of-range interval -> previous/default 10");
    }
}
