package io.github.codfish789.unilogin.core.config;


import io.github.codfish789.unilogin.testutil.J8;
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

/** UX_STANDARD §1: new protocol config keys, defaults, normalisation, WARN fallback and reload. */
class UxStandardConfigTest {
    @TempDir
    Path tmp;

    @Test
    void defaultsMatchUxStandard() {
        Config c = Config.defaults();
        assertEquals(10, c.protocol.chatReminderIntervalSeconds, "default reminder interval 10s");
        assertEquals("title", c.protocol.chatReminderDisplay, "default reminder display title");
        assertEquals("void", c.protocol.isolationMode, "default isolation void (2026-12-25 default change)");
        assertTrue(c.protocol.reminderUsesTitle());
        assertTrue(c.protocol.isolationVoid());
        assertEquals(60, c.protocol.authTimeoutSeconds, "existing default unchanged");
    }

    @Test
    void generatedConfigWritesNewKeysAndRoundTrips() throws Exception {
        Path file = tmp.resolve("config.json");
        ConfigLoader.LoadResult first = ConfigLoader.loadInitial(file);
        assertTrue(first.allDefaults);
        String raw = J8.readString(file, StandardCharsets.UTF_8);
        JsonObject proto = JsonParser.parseString(raw).getAsJsonObject().getAsJsonObject("protocol");
        assertEquals(10, proto.get("chatReminderIntervalSeconds").getAsInt());
        assertEquals("title", proto.get("chatReminderDisplay").getAsString());
        assertEquals("void", proto.get("isolationMode").getAsString());
        ConfigLoader.LoadResult again = ConfigLoader.loadInitial(file);
        assertEquals("title", again.config.protocol.chatReminderDisplay);
        assertEquals("void", again.config.protocol.isolationMode);
        assertEquals(10, again.config.protocol.chatReminderIntervalSeconds);
    }

    @Test
    void choiceValuesAreTrimmedCaseInsensitiveAndInvalidFallsBackWithWarn() throws Exception {
        Path file = tmp.resolve("custom.json");
        JsonObject root = ConfigLoader.toJson(Config.defaults());
        JsonObject proto = root.getAsJsonObject("protocol");
        proto.addProperty("chatReminderDisplay", "  CHAT  ");
        proto.addProperty("isolationMode", " LOCKDOWN ");
        proto.addProperty("chatReminderIntervalSeconds", 0);
        J8.writeString(file, root.toString(), StandardCharsets.UTF_8);
        ConfigLoader.LoadResult ok = ConfigLoader.loadInitial(file);
        assertEquals("chat", ok.config.protocol.chatReminderDisplay);
        assertEquals("lockdown", ok.config.protocol.isolationMode, "explicit lockdown is still selectable");
        assertFalse(ok.config.protocol.reminderUsesTitle());
        assertFalse(ok.config.protocol.isolationVoid());
        assertEquals(0, ok.config.protocol.chatReminderIntervalSeconds);
        assertTrue(ok.warnings.stream().noneMatch(w -> w.contains("chatReminderDisplay") || w.contains("isolationMode")),
                "valid choices must not warn: " + ok.warnings);

        JsonObject bad = ConfigLoader.toJson(Config.defaults());
        JsonObject bp = bad.getAsJsonObject("protocol");
        bp.addProperty("chatReminderDisplay", "banner");
        bp.addProperty("isolationMode", 42);
        J8.writeString(file, bad.toString(), StandardCharsets.UTF_8);
        ConfigLoader.LoadResult fallback = ConfigLoader.loadInitial(file);
        assertEquals("title", fallback.config.protocol.chatReminderDisplay, "invalid display -> title");
        assertEquals("void", fallback.config.protocol.isolationMode, "invalid mode -> default void");
        assertTrue(fallback.warnings.stream().anyMatch(w -> w.contains("protocol.chatReminderDisplay")),
                "WARN for invalid chatReminderDisplay: " + fallback.warnings);
        assertTrue(fallback.warnings.stream().anyMatch(w -> w.contains("protocol.isolationMode")),
                "WARN for invalid isolationMode: " + fallback.warnings);
    }

    @Test
    void missingKeysKeepDefaultsAndReloadAppliesNewValues() throws Exception {
        Path file = tmp.resolve("reload.json");
        JsonObject root = ConfigLoader.toJson(Config.defaults());
        JsonObject proto = root.getAsJsonObject("protocol");
        proto.remove("chatReminderDisplay");
        proto.remove("isolationMode");
        J8.writeString(file, root.toString(), StandardCharsets.UTF_8);
        ConfigLoader.LoadResult loaded = ConfigLoader.loadInitial(file);
        assertEquals("title", loaded.config.protocol.chatReminderDisplay);
        assertEquals("void", loaded.config.protocol.isolationMode);

        proto.addProperty("chatReminderDisplay", "chat");
        proto.addProperty("isolationMode", "lockdown");
        proto.addProperty("chatReminderIntervalSeconds", 5);
        J8.writeString(file, root.toString(), StandardCharsets.UTF_8);
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(file, loaded.config);
        assertTrue(rr.errors.isEmpty(), "no reload errors: " + rr.errors);
        assertTrue(rr.applied, "protocol UX fields are hot-reloadable");
        assertEquals("chat", rr.config.protocol.chatReminderDisplay);
        assertEquals("lockdown", rr.config.protocol.isolationMode);
        assertEquals(5, rr.config.protocol.chatReminderIntervalSeconds);
    }
}
