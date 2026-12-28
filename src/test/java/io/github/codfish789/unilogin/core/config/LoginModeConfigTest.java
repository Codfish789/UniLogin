package io.github.codfish789.unilogin.core.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** LOGIN_MODE_SPEC §1/§6.1 (1.13.2-Fabric): ui.loginMode + ui.chatLogin.* defaults, 113 leaves, key order, validation, legacy compat. */
class LoginModeConfigTest {
    private static ConfigLoader.LoadResult load(String json) throws Exception {
        Path p = Files.createTempFile("unilogin-loginmode-", ".json");
        Files.write(p, json.getBytes(StandardCharsets.UTF_8));
        return ConfigLoader.loadInitial(p);
    }

    private static List<String> keys(JsonObject o) {
        List<String> r = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            r.add(e.getKey());
        }
        return r;
    }

    private static int leaves(JsonObject o) {
        int n = 0;
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            JsonElement v = e.getValue();
            if (v.isJsonObject()) {
                n += leaves(v.getAsJsonObject());
            } else {
                n++; // primitives and arrays count as one leaf (same definition as the 108-leaf baseline)
            }
        }
        return n;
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
        JsonObject o = ConfigLoader.toJson(Config.defaults());
        assertEquals(113, leaves(o), "leaves: 108 baseline + 5 new (ui.loginMode + ui.chatLogin x4)");
        List<String> top = keys(o);
        assertEquals(Arrays.asList("configVersion", "language", "protocol", "threads", "logging", "security", "auth", "lan",
                "premium", "registration", "bans", "session", "proxy", "protection", "ui", "commands", "audit", "storage"), top,
                "top-level key order unchanged");
        JsonObject ui = o.getAsJsonObject("ui");
        assertEquals(Arrays.asList("defaultUiMode", "loginMode", "chatLogin"), keys(ui),
                "ui order: defaultUiMode -> loginMode -> chatLogin");
        JsonObject cl = ui.getAsJsonObject("chatLogin");
        assertEquals(Arrays.asList("showTitle", "showChat", "titleText", "chatText"), keys(cl),
                "chatLogin order: showTitle -> showChat -> titleText -> chatText");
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
        ConfigLoader.LoadResult r = load("{\"configVersion\":1}");
        assertEquals("AUTO", r.config.ui.loginMode);
        assertTrue(r.config.ui.chatLogin.showTitle);
        assertTrue(r.config.ui.chatLogin.showChat);
        assertEquals("", r.config.ui.chatLogin.titleText);
        assertEquals("", r.config.ui.chatLogin.chatText);
        assertFalse(r.ignored.contains("ui.loginMode"), "missing new keys are defaults, not bad keys: " + r.ignored);
        assertFalse(r.warnings.toString().contains("loginMode"), "missing new keys must not warn: " + r.warnings);
        assertEquals(113, leaves(ConfigLoader.toJson(r.config)), "normalized output writes all 113 leaves");
    }

    @Test
    void loginModeIsTrimmedUppercasedAndInvalidFallsBackToAutoWithBadKeyAndWarning() throws Exception {
        assertEquals("CHAT", load("{\"configVersion\":1,\"ui\":{\"loginMode\":\" chat \"}}").config.ui.loginMode);
        assertEquals("GUI", load("{\"configVersion\":1,\"ui\":{\"loginMode\":\"gui\"}}").config.ui.loginMode);
        assertEquals("AUTO", load("{\"configVersion\":1,\"ui\":{\"loginMode\":\"auto\"}}").config.ui.loginMode);
        for (String bad : new String[]{"\"foo\"", "\"\"", "123", "true"}) {
            ConfigLoader.LoadResult r = load("{\"configVersion\":1,\"ui\":{\"loginMode\":" + bad + "}}");
            assertEquals("AUTO", r.config.ui.loginMode, "invalid -> AUTO: " + bad);
            assertTrue(r.ignored.contains("ui.loginMode"), "bad key reported: " + bad + " ignored=" + r.ignored);
            assertTrue(r.warnings.toString().contains("ui.loginMode"), "WARN contains bad key: " + bad + " warnings=" + r.warnings);
        }
    }

    @Test
    void chatLoginSwitchWrongTypesFallBackToTrueWithBadKeys() throws Exception {
        ConfigLoader.LoadResult bad = load("{\"configVersion\":1,\"ui\":{\"chatLogin\":{\"showTitle\":\"yes\",\"showChat\":0}}}");
        assertTrue(bad.config.ui.chatLogin.showTitle);
        assertTrue(bad.config.ui.chatLogin.showChat);
        assertTrue(bad.ignored.contains("ui.chatLogin.showTitle"));
        assertTrue(bad.ignored.contains("ui.chatLogin.showChat"));
        ConfigLoader.LoadResult off = load("{\"configVersion\":1,\"ui\":{\"chatLogin\":{\"showChat\":false}}}");
        assertTrue(off.config.ui.chatLogin.showTitle, "untouched switch stays default true");
        assertFalse(off.config.ui.chatLogin.showChat);
        assertFalse(off.ignored.contains("ui.chatLogin.showChat"));
    }

    @Test
    void customTextsValidatedBoundsControlCharsKeptWhenValid() throws Exception {
        String okJson = "{\"configVersion\":1,\"ui\":{\"chatLogin\":{\"titleText\":\"&6{player} &eWelcome\","
                + "\"chatText\":\"{prefix}&eHi {player}: {seconds}s {attempts} left ({min}-{max}) {unknown}\"}}}";
        ConfigLoader.LoadResult ok = load(okJson);
        assertEquals("&6{player} &eWelcome", ok.config.ui.chatLogin.titleText);
        assertEquals("{prefix}&eHi {player}: {seconds}s {attempts} left ({min}-{max}) {unknown}", ok.config.ui.chatLogin.chatText);
        assertFalse(ok.ignored.contains("ui.chatLogin.titleText"));
        assertFalse(ok.ignored.contains("ui.chatLogin.chatText"));

        StringBuilder t129 = new StringBuilder();
        for (int i = 0; i < 129; i++) t129.append('a');
        StringBuilder c257 = new StringBuilder();
        for (int i = 0; i < 257; i++) c257.append('b');
        ConfigLoader.LoadResult over = load("{\"configVersion\":1,\"ui\":{\"chatLogin\":{\"titleText\":\"" + t129 + "\",\"chatText\":\"" + c257 + "\"}}}");
        assertEquals("", over.config.ui.chatLogin.titleText, "titleText >128 -> empty default");
        assertEquals("", over.config.ui.chatLogin.chatText, "chatText >256 -> empty default");
        assertTrue(over.ignored.contains("ui.chatLogin.titleText"));
        assertTrue(over.ignored.contains("ui.chatLogin.chatText"));

        ConfigLoader.LoadResult ctl = load("{\"configVersion\":1,\"ui\":{\"chatLogin\":{\"titleText\":\"a\\nb\",\"chatText\":\"c\\u0001d\"}}}");
        assertEquals("", ctl.config.ui.chatLogin.titleText, "newline rejected");
        assertEquals("", ctl.config.ui.chatLogin.chatText, "control char rejected");
        assertTrue(ctl.ignored.contains("ui.chatLogin.titleText"));
        assertTrue(ctl.ignored.contains("ui.chatLogin.chatText"));

        StringBuilder t128 = new StringBuilder();
        for (int i = 0; i < 128; i++) t128.append('x');
        StringBuilder c256 = new StringBuilder();
        for (int i = 0; i < 256; i++) c256.append('y');
        ConfigLoader.LoadResult exact = load("{\"configVersion\":1,\"ui\":{\"chatLogin\":{\"titleText\":\"" + t128 + "\",\"chatText\":\"" + c256 + "\"}}}");
        assertEquals(128, exact.config.ui.chatLogin.titleText.length(), "128 accepted");
        assertEquals(256, exact.config.ui.chatLogin.chatText.length(), "256 accepted");
        assertFalse(exact.ignored.contains("ui.chatLogin.titleText"));
        assertFalse(exact.ignored.contains("ui.chatLogin.chatText"));
    }
}
