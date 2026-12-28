package io.github.codfish789.unilogin.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** LOGIN_MODE_SPEC §1/§6.1: ui.loginMode + ui.chatLogin.* defaults, 113 leaves, order, validation, reload. */
class LoginModeConfigTest {
    @TempDir
    Path tmp;

    private static int leaves(JsonObject o) {
        int n = 0;
        for (String k : o.keySet()) {
            JsonElement v = o.get(k);
            if (v.isJsonObject()) {
                n += leaves(v.getAsJsonObject());
            } else {
                n++; // primitives and arrays count as one leaf (same definition as the 108-leaf baseline)
            }
        }
        return n;
    }

    private ConfigLoader.LoadResult loadRaw(String json) throws Exception {
        Path file = tmp.resolve("login-mode-config.json");
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
        return ConfigLoader.loadInitial(file);
    }

    private ConfigLoader.LoadResult load(JsonObject root) throws Exception {
        return loadRaw(root.toString());
    }

    private JsonObject defaultsJson() {
        return ConfigLoader.toJson(Config.defaults());
    }

    @Test
    void defaultsAreAutoAndBothChannelsShownWithEmptyTexts() {
        Config c = Config.defaults();
        assertEquals("AUTO", c.ui.loginMode);
        assertEquals("GUI", c.ui.defaultUiMode);
        assertTrue(c.ui.chatLogin.showTitle);
        assertTrue(c.ui.chatLogin.showChat);
        assertEquals("", c.ui.chatLogin.titleText);
        assertEquals("", c.ui.chatLogin.chatText);
    }

    @Test
    void defaultConfigHas113LeavesAndCanonicalUiKeyOrder() {
        JsonObject o = defaultsJson();
        assertEquals(113, leaves(o), "leaves: 108 baseline + 5 new (ui.loginMode + ui.chatLogin x4)");
        List<String> top = new ArrayList<>(o.keySet());
        assertEquals(Arrays.asList("configVersion", "language", "protocol", "threads", "logging", "security", "auth",
                "lan", "premium", "registration", "bans", "session", "proxy", "protection", "ui", "commands", "audit",
                "storage"), top, "top-level key order unchanged");
        JsonObject ui = o.getAsJsonObject("ui");
        assertEquals(Arrays.asList("defaultUiMode", "loginMode", "chatLogin"), new ArrayList<>(ui.keySet()),
                "ui order: defaultUiMode -> loginMode -> chatLogin");
        JsonObject cl = ui.getAsJsonObject("chatLogin");
        assertEquals(Arrays.asList("showTitle", "showChat", "titleText", "chatText"),
                new ArrayList<>(cl.keySet()), "chatLogin order");
        assertEquals("AUTO", ui.get("loginMode").getAsString());
        assertEquals("GUI", ui.get("defaultUiMode").getAsString());
        assertTrue(cl.get("showTitle").getAsBoolean());
        assertTrue(cl.get("showChat").getAsBoolean());
        assertEquals("", cl.get("titleText").getAsString());
        assertEquals("", cl.get("chatText").getAsString());
        assertEquals(1, o.get("configVersion").getAsInt(), "configVersion stays 1");
    }

    @Test
    void legacyConfigWithoutNewKeysLoadsDefaultsWithoutBadKeysOrWarnings() throws Exception {
        ConfigLoader.LoadResult r = loadRaw("{\"configVersion\":1}");
        assertEquals("AUTO", r.config.ui.loginMode);
        assertTrue(r.config.ui.chatLogin.showTitle);
        assertTrue(r.config.ui.chatLogin.showChat);
        assertEquals("", r.config.ui.chatLogin.titleText);
        assertEquals("", r.config.ui.chatLogin.chatText);
        assertTrue(r.ignored.isEmpty(), "missing keys are defaults, not bad keys: " + r.ignored);
        assertTrue(r.warnings.isEmpty(), "missing keys must not warn: " + r.warnings);
        JsonObject normalized = ConfigLoader.toJson(r.config);
        assertEquals(113, leaves(normalized), "normalized output writes all 113 leaves");
        JsonObject ui = normalized.getAsJsonObject("ui");
        assertTrue(ui.has("loginMode") && ui.getAsJsonObject("chatLogin").has("chatText"));
    }

    @Test
    void loginModeIsTrimmedUppercasedAndInvalidFallsBackToAutoWithBadKeyAndWarning() throws Exception {
        assertEquals("CHAT", loadRaw("{\"ui\":{\"loginMode\":\" chat \"}}").config.ui.loginMode);
        assertEquals("GUI", loadRaw("{\"ui\":{\"loginMode\":\"gui\"}}").config.ui.loginMode);
        assertEquals("AUTO", loadRaw("{\"ui\":{\"loginMode\":\"auto\"}}").config.ui.loginMode);
        for (String bad : new String[]{"\"foo\"", "\"\"", "123", "true"}) {
            ConfigLoader.LoadResult r = loadRaw("{\"ui\":{\"loginMode\":" + bad + "}}");
            assertEquals("AUTO", r.config.ui.loginMode, "invalid -> AUTO: " + bad);
            assertTrue(r.ignored.contains("ui.loginMode"), "bad key reported: " + bad + " -> " + r.ignored);
            assertTrue(r.warnings.toString().contains("ui.loginMode"), "WARN contains bad key: " + bad);
        }
    }

    @Test
    void chatLoginSwitchWrongTypesFallBackToTrueWithBadKeys() throws Exception {
        ConfigLoader.LoadResult bad = loadRaw(
                "{\"ui\":{\"chatLogin\":{\"showTitle\":\"yes\",\"showChat\":0}}}");
        assertTrue(bad.config.ui.chatLogin.showTitle);
        assertTrue(bad.config.ui.chatLogin.showChat);
        assertTrue(bad.ignored.contains("ui.chatLogin.showTitle"));
        assertTrue(bad.ignored.contains("ui.chatLogin.showChat"));
        assertTrue(bad.warnings.toString().contains("ui.chatLogin.showTitle"));
        ConfigLoader.LoadResult off = loadRaw("{\"ui\":{\"chatLogin\":{\"showChat\":false}}}");
        assertTrue(off.config.ui.chatLogin.showTitle, "untouched switch stays default true");
        assertFalse(off.config.ui.chatLogin.showChat);
        assertFalse(off.ignored.contains("ui.chatLogin.showChat"));
    }

    @Test
    void customTextsValidatedBoundsControlCharsKeptWhenValid() throws Exception {
        String title = "&6{player} &eWelcome";
        String chat = "&aHi {player}: {seconds}s {attempts} left ({min}-{max}) {unknown}";
        JsonObject root = defaultsJson();
        JsonObject cl = root.getAsJsonObject("ui").getAsJsonObject("chatLogin");
        cl.addProperty("titleText", title);
        cl.addProperty("chatText", chat);
        ConfigLoader.LoadResult ok = load(root);
        assertEquals(title, ok.config.ui.chatLogin.titleText);
        assertEquals(chat, ok.config.ui.chatLogin.chatText);
        assertTrue(ok.ignored.isEmpty());
        assertTrue(ok.warnings.isEmpty());

        StringBuilder t128 = new StringBuilder();
        for (int i = 0; i < 128; i++) {
            t128.append('a');
        }
        StringBuilder c256 = new StringBuilder();
        for (int i = 0; i < 256; i++) {
            c256.append('b');
        }
        JsonObject edge = defaultsJson();
        JsonObject ec = edge.getAsJsonObject("ui").getAsJsonObject("chatLogin");
        ec.addProperty("titleText", t128.toString());
        ec.addProperty("chatText", c256.toString());
        ConfigLoader.LoadResult edgeR = load(edge);
        assertEquals(128, edgeR.config.ui.chatLogin.titleText.length());
        assertEquals(256, edgeR.config.ui.chatLogin.chatText.length());
        assertTrue(edgeR.ignored.isEmpty());

        String tooLongTitle = t128 + "a";
        String tooLongChat = c256 + "b";
        for (String badTitle : new String[]{tooLongTitle, "line1\nline2", "cr\rhere", "ctrl\u0001here", "del\u007fhere"}) {
            JsonObject b = defaultsJson();
            b.getAsJsonObject("ui").getAsJsonObject("chatLogin").addProperty("titleText", badTitle);
            ConfigLoader.LoadResult br = load(b);
            assertEquals("", br.config.ui.chatLogin.titleText, "bad titleText -> empty: " + badTitle);
            assertTrue(br.ignored.contains("ui.chatLogin.titleText"));
            assertTrue(br.warnings.toString().contains("ui.chatLogin.titleText"));
        }
        for (String badChat : new String[]{tooLongChat, "line1\nline2", "cr\rhere", "ctrl\u0001here", "del\u007fhere"}) {
            JsonObject b = defaultsJson();
            b.getAsJsonObject("ui").getAsJsonObject("chatLogin").addProperty("chatText", badChat);
            ConfigLoader.LoadResult br = load(b);
            assertEquals("", br.config.ui.chatLogin.chatText, "bad chatText -> empty: " + badChat);
            assertTrue(br.ignored.contains("ui.chatLogin.chatText"));
            assertTrue(br.warnings.toString().contains("ui.chatLogin.chatText"));
        }
    }

    @Test
    void generatedConfigRoundTripsAndReloadAppliesUiHotReloadably() throws Exception {
        Path file = tmp.resolve("reload.json");
        ConfigLoader.LoadResult initial = ConfigLoader.loadInitial(file);
        JsonObject root = ConfigLoader.toJson(initial.config);
        JsonObject ui = root.getAsJsonObject("ui");
        ui.addProperty("loginMode", "CHAT");
        JsonObject cl = ui.getAsJsonObject("chatLogin");
        cl.addProperty("showTitle", false);
        cl.addProperty("showChat", false);
        cl.addProperty("titleText", "&6Custom {player}");
        cl.addProperty("chatText", "&aCustom {player}");
        Files.write(file, root.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.LoadResult loaded = ConfigLoader.loadInitial(file);
        assertEquals("CHAT", loaded.config.ui.loginMode);
        assertFalse(loaded.config.ui.chatLogin.showTitle);
        assertFalse(loaded.config.ui.chatLogin.showChat);
        assertEquals("&6Custom {player}", loaded.config.ui.chatLogin.titleText);
        assertEquals("&aCustom {player}", loaded.config.ui.chatLogin.chatText);
        JsonObject out = ConfigLoader.toJson(loaded.config);
        assertEquals(113, leaves(out));
        assertEquals(Arrays.asList("defaultUiMode", "loginMode", "chatLogin"),
                new ArrayList<>(out.getAsJsonObject("ui").keySet()));
        assertEquals("CHAT", out.getAsJsonObject("ui").get("loginMode").getAsString());

        cl.addProperty("showTitle", true);
        cl.addProperty("titleText", "&eReloaded {player}");
        Files.write(file, root.toString().getBytes(StandardCharsets.UTF_8));
        ConfigLoader.ReloadResult rr = ConfigLoader.reload(file, loaded.config);
        assertTrue(rr.errors.isEmpty(), "no reload errors: " + rr.errors);
        assertTrue(rr.applied, "ui.chatLogin is hot-reloadable");
        assertTrue(rr.restartRequired.isEmpty(), "ui.* is not restart-required");
        assertTrue(rr.config.ui.chatLogin.showTitle);
        assertFalse(rr.config.ui.chatLogin.showChat);
        assertEquals("&eReloaded {player}", rr.config.ui.chatLogin.titleText);
    }
}
