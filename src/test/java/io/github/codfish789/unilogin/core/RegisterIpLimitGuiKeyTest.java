package io.github.codfish789.unilogin.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ERR_REGISTER_IP_LIMIT must never render a fabricated numeric limit in the GUI: the protocol
 * does not send registration.maxAccountsPerIp to the client. The GUI maps the error to a dedicated
 * numeric-placeholder-free template, while the server/chat template keeps {limit}.
 */
class RegisterIpLimitGuiKeyTest {
    private static final String CHAT_KEY = "unilogin.error.register_ip_limit";
    private static final String GUI_KEY = "unilogin.gui.error.register_ip_limit";
    private static final String[] LOCALES = {
            "en_us", "zh_cn", "zh_tw", "de_de", "es_es", "fr_fr", "ja_jp", "ko_kr", "pt_br", "ru_ru"
    };

    private static String text(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8);
    }

    private static String clientSource(String fileName) throws Exception {
        for (String pkg : new String[]{"fabric", "forge", "neoforge"}) {
            Path p = Paths.get("src/main/java/io/github/codfish789/unilogin/" + pkg + "/client/" + fileName);
            if (Files.exists(p)) {
                return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException(fileName + " not found");
    }

    @Test
    void onlyRegisterIpLimitIsMappedToItsGuiTemplate() {
        assertEquals(GUI_KEY, ClientViewPolicy.guiErrorKey(CHAT_KEY));
        assertEquals("unilogin.error.invalid_password", ClientViewPolicy.guiErrorKey("unilogin.error.invalid_password"));
        assertEquals("unilogin.error.generic", ClientViewPolicy.guiErrorKey("unilogin.error.generic"));
        assertEquals("unilogin.error.register_disabled", ClientViewPolicy.guiErrorKey("unilogin.error.register_disabled"));
        assertNull(ClientViewPolicy.guiErrorKey(null));
    }

    @Test
    void guiTemplateExistsInAllTenClientLocalesWithoutLimitPlaceholder() throws Exception {
        for (String loc : LOCALES) {
            JsonObject lang = new JsonParser().parse(text("src/main/resources/assets/unilogin/lang/" + loc + ".json")).getAsJsonObject();
            assertTrue(lang.has(GUI_KEY), loc + " client lang missing " + GUI_KEY);
            String gui = lang.get(GUI_KEY).getAsString();
            assertFalse(gui.trim().isEmpty(), loc + " empty " + GUI_KEY);
            assertFalse(gui.contains("{") || gui.contains("}"), loc + " GUI template must not carry placeholders: " + gui);
            assertFalse(gui.contains("&"), loc + " GUI template must be plain text: " + gui);
            assertTrue(lang.has(CHAT_KEY), loc + " client lang missing chat key " + CHAT_KEY);
            assertTrue(lang.get(CHAT_KEY).getAsString().contains("{limit}"), loc + " client chat template must keep {limit}");
            JsonObject i18n = new JsonParser().parse(text("src/main/resources/assets/unilogin/i18n/" + loc + ".json")).getAsJsonObject();
            assertTrue(i18n.has(CHAT_KEY), loc + " server i18n missing " + CHAT_KEY);
            assertTrue(i18n.get(CHAT_KEY).getAsString().contains("{limit}"), loc + " server chat template must keep {limit}");
            assertFalse(i18n.has(GUI_KEY), loc + " GUI-only key must not be added to the server dictionary");
        }
    }

    @Test
    void clientNeverFabricatesLimitAndRendersThroughTheMapping() throws Exception {
        String state = clientSource("ClientAuthState.java");
        String screen = clientSource("LoginScreen.java");
        assertFalse(state.contains("args.put(\"limit\""), "client must not fabricate registration.maxAccountsPerIp");
        assertFalse(state.contains("\"limit\", \"3\"") || state.contains("\"limit\", 3"), "no hardcoded limit 3");
        assertTrue(state.contains("case 22: return \"unilogin.error.register_ip_limit\";"),
                "raw ERR_REGISTER_IP_LIMIT key (code 22) stays unchanged in the client state");
        assertTrue(screen.contains("ClientViewPolicy.guiErrorKey(ClientAuthState.errorKey)"),
                "GUI renders the error through ClientViewPolicy.guiErrorKey");
        assertTrue(screen.contains("import io.github.codfish789.unilogin.core.client.ClientViewPolicy;"),
                "LoginScreen imports ClientViewPolicy");
    }
}
