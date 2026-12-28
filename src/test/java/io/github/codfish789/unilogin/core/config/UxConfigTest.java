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
    private static int countLeaves(com.google.gson.JsonElement e) {
        if (e.isJsonObject()) {
            int n = 0;
            for (java.util.Map.Entry<String, com.google.gson.JsonElement> en : e.getAsJsonObject().entrySet()) {
                n += countLeaves(en.getValue());
            }
            return n;
        }
        if (e.isJsonArray()) {
            return 1;
        }
        return 1;
    }

    @Test
    void loginModeDefaultsLeavesKeyOrderAndLegacyMissingKeys() throws Exception {
        Config d = Config.defaults();
        assertEquals("AUTO", d.ui.loginMode);
        assertTrue(d.ui.chatLogin.showTitle);
        assertTrue(d.ui.chatLogin.showChat);
        assertEquals("", d.ui.chatLogin.titleText);
        assertEquals("", d.ui.chatLogin.chatText);
        Path f = tmp.resolve("login-default.json");
        ConfigLoader.LoadResult lr = ConfigLoader.loadInitial(f);
        assertTrue(lr.errors.isEmpty(), "default load has no errors: " + lr.errors);
        assertTrue(lr.warnings.stream().noneMatch(w -> w.contains("ui.")), "default load has no ui warnings: " + lr.warnings);
        JsonObject r = root(f);
        assertEquals(1, r.get("configVersion").getAsInt(), "configVersion stays 1");
        JsonObject ui = r.getAsJsonObject("ui");
        assertEquals(java.util.Arrays.asList("defaultUiMode", "loginMode", "chatLogin"),
                new java.util.ArrayList<>(ui.keySet()), "ui key order");
        JsonObject cl = ui.getAsJsonObject("chatLogin");
        assertEquals(java.util.Arrays.asList("showTitle", "showChat", "titleText", "chatText"),
                new java.util.ArrayList<>(cl.keySet()), "ui.chatLogin key order");
        assertEquals(113, countLeaves(r), "108 + 5 new leaves");
        // Old generated config without the 5 new keys: defaults, no WARN/unknown.
        ui.remove("loginMode");
        ui.remove("chatLogin");
        Files.write(f, r.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.LoadResult old = ConfigLoader.loadInitial(f);
        assertEquals("AUTO", old.config.ui.loginMode);
        assertTrue(old.config.ui.chatLogin.showTitle);
        assertTrue(old.config.ui.chatLogin.showChat);
        assertEquals("", old.config.ui.chatLogin.titleText);
        assertTrue(old.warnings.stream().noneMatch(w -> w.contains("ui.")), "missing new keys are defaults without warnings: " + old.warnings);
        // Round-trip writes the nested keys back.
        JsonObject back = JsonParser.parseString(ConfigLoader.toPrettyJson(old.config)).getAsJsonObject();
        JsonObject bui = back.getAsJsonObject("ui");
        assertEquals("AUTO", bui.get("loginMode").getAsString());
        assertEquals("", bui.getAsJsonObject("chatLogin").get("titleText").getAsString());
        assertEquals(113, countLeaves(back));
    }

    @Test
    void loginModeValidationNormalizesAndRejectsInvalidValues() throws Exception {
        Path f = tmp.resolve("login-validate.json");
        Config cur = ConfigLoader.loadInitial(f).config;
        JsonObject r = root(f);
        JsonObject ui = r.getAsJsonObject("ui");
        ui.addProperty("loginMode", " chat ");
        JsonObject cl = new JsonObject();
        cl.addProperty("showTitle", false);
        cl.addProperty("showChat", false);
        cl.addProperty("titleText", "&6Hi {player} {unknown}");
        cl.addProperty("chatText", "&eYo {player} {seconds} {attempts} {min} {max} {unknown}");
        ui.add("chatLogin", cl);
        Files.write(f, r.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(f, cur);
        assertTrue(rr.applied, "valid new keys apply: " + rr.errors);
        assertEquals("CHAT", rr.config.ui.loginMode);
        assertFalse(rr.config.ui.chatLogin.showTitle);
        assertFalse(rr.config.ui.chatLogin.showChat);
        assertEquals("&6Hi {player} {unknown}", rr.config.ui.chatLogin.titleText);
        assertEquals("&eYo {player} {seconds} {attempts} {min} {max} {unknown}", rr.config.ui.chatLogin.chatText);

        // Invalid values fall back to the built-in defaults (AUTO/true/""), report the bad key.
        JsonObject r2 = root(f);
        JsonObject u2 = r2.getAsJsonObject("ui");
        u2.addProperty("loginMode", "foo");
        JsonObject c2 = u2.getAsJsonObject("chatLogin");
        c2.addProperty("showTitle", "yes");
        c2.addProperty("showChat", 42);
        c2.addProperty("titleText", "x".repeat(129));
        c2.addProperty("chatText", "bad\nline");
        Files.write(f, r2.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.ReloadResult rr2 = ConfigLoader.reload(f, rr.config);
        assertTrue(rr2.applied);
        assertEquals("AUTO", rr2.config.ui.loginMode, "invalid loginMode -> AUTO");
        assertTrue(rr2.config.ui.chatLogin.showTitle, "invalid showTitle -> true");
        assertTrue(rr2.config.ui.chatLogin.showChat, "invalid showChat -> true");
        assertEquals("", rr2.config.ui.chatLogin.titleText, "too long titleText -> empty");
        assertEquals("", rr2.config.ui.chatLogin.chatText, "control char chatText -> empty");
        for (String path : new String[]{"ui.loginMode", "ui.chatLogin.showTitle", "ui.chatLogin.showChat",
                "ui.chatLogin.titleText", "ui.chatLogin.chatText"}) {
            assertTrue(rr2.warnings.stream().anyMatch(w -> w.contains(path)), "WARN for " + path + ": " + rr2.warnings);
            assertTrue(rr2.ignored.contains(path), "bad key recorded for " + path + ": " + rr2.ignored);
        }
        // Non-string loginMode also falls back to AUTO + bad key.
        JsonObject r3 = root(f);
        r3.getAsJsonObject("ui").addProperty("loginMode", 7);
        Files.write(f, r3.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.ReloadResult rr3 = ConfigLoader.reload(f, rr2.config);
        assertEquals("AUTO", rr3.config.ui.loginMode);
        assertTrue(rr3.ignored.contains("ui.loginMode") && rr3.warnings.stream().anyMatch(w -> w.contains("ui.loginMode")));
    }
}
