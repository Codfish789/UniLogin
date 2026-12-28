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

class LoginModeConfigTest {
    @TempDir
    Path tmp;

    private static JsonObject root(Path f) throws Exception {
        return JsonParser.parseString(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).getAsJsonObject();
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
