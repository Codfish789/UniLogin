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
        assertEquals("void", d.protocol.isolationMode, "2026-12-25: default isolation is void");

        Path f = tmp.resolve("config.json");
        ConfigLoader.LoadResult lr = ConfigLoader.loadInitial(f);
        assertTrue(lr.errors.isEmpty(), "default load has no errors: " + lr.errors);
        assertEquals(10, lr.config.protocol.chatReminderIntervalSeconds);
        assertEquals("title", lr.config.protocol.chatReminderDisplay);
        assertEquals("void", lr.config.protocol.isolationMode);
        JsonObject p = root(f).getAsJsonObject("protocol");
        assertEquals(10, p.get("chatReminderIntervalSeconds").getAsInt());
        assertEquals("title", p.get("chatReminderDisplay").getAsString());
        assertEquals("void", p.get("isolationMode").getAsString(), "fresh config writes isolationMode=void");
    }

    @Test
    void validValuesNormalizeCaseAndWhitespace() throws Exception {
        Path f = tmp.resolve("config.json");
        Config cur = ConfigLoader.loadInitial(f).config;
        put(f, "chatReminderDisplay", "  CHAT ");
        put(f, "isolationMode", " LOCKDOWN ");
        put(f, "chatReminderIntervalSeconds", 0);
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(f, cur);
        assertTrue(rr.applied, "reload applies: " + rr.errors);
        assertEquals("chat", rr.config.protocol.chatReminderDisplay);
        assertEquals("lockdown", rr.config.protocol.isolationMode, "explicit lockdown remains available");
        assertEquals(0, rr.config.protocol.chatReminderIntervalSeconds);
        // protocol.* is hot-reloadable: none of the new keys require a restart.
        assertFalse(rr.restartRequired.contains("protocol.chatReminderDisplay"));
        assertFalse(rr.restartRequired.contains("protocol.isolationMode"));
        assertFalse(rr.restartRequired.contains("protocol.chatReminderIntervalSeconds"));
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
        assertEquals("void", rr.config.protocol.isolationMode, "invalid isolation -> void");
        assertTrue(rr.warnings.stream().anyMatch(w -> w.contains("protocol.chatReminderDisplay")),
                "invalid display emits a WARN: " + rr.warnings);
        assertTrue(rr.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")),
                "invalid isolation emits a WARN: " + rr.warnings);
        // Non-string values are invalid too: fall back to void + WARN without echoing the value.
        put(f, "isolationMode", 42);
        ConfigLoader.ReloadResult rr2 = ConfigLoader.reload(f, rr.config);
        assertTrue(rr2.applied);
        assertEquals("void", rr2.config.protocol.isolationMode, "non-string isolation -> void");
        assertTrue(rr2.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")),
                "non-string isolation emits a WARN: " + rr2.warnings);
        assertFalse(rr2.warnings.stream().anyMatch(w -> w.contains("42")), "WARN must not echo the raw invalid value");
        // Explicit void also accepted directly.
        put(f, "isolationMode", "void");
        ConfigLoader.ReloadResult rr3 = ConfigLoader.reload(f, rr2.config);
        assertEquals("void", rr3.config.protocol.isolationMode);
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

    @Test
    void protectionMobTargetImmunityDefaultsTrueAndRoundTrips() throws Exception {
        Config d = Config.defaults();
        assertTrue(d.protection.mobTargetImmunity, "task-139: protection.mobTargetImmunity defaults to true");
        Path f = tmp.resolve("config.json");
        Config cur = ConfigLoader.loadInitial(f).config;
        JsonObject r = root(f);
        JsonObject protection = r.getAsJsonObject("protection");
        assertTrue(protection.get("mobTargetImmunity").getAsBoolean(), "fresh config persists mobTargetImmunity=true");
        protection.addProperty("mobTargetImmunity", false);
        Files.write(f, r.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(f, cur);
        assertTrue(rr.applied, "reload applies: " + rr.errors);
        assertFalse(rr.config.protection.mobTargetImmunity, "explicit false disables mob target immunity");
    }
}
