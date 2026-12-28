package io.github.codfish789.unilogin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.I18n;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression pins for the residual NeoForge client fix: the protocol never carries
 * registration.maxAccountsPerIp, so the GUI must not render a fabricated "{limit}: 3".
 * The GUI maps the server error key to a numeric-free GUI template; server chat keeps the
 * original {limit} template, substituted with the real configured value server-side.
 */
class RegisterIpLimitPlaceholderTest {
    private static final String BOOT =
            "src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java";
    private static final String SCREEN =
            "src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java";
    private static final String AUTH =
            "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java";
    private static final String SERVER_KEY = "unilogin.error.register_ip_limit";
    private static final String GUI_KEY = "unilogin.gui.error.register_ip_limit";
    private static final List<String> LOCALES = I18n.BUILTIN_LOCALES;

    private static String read(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    private static String squash(String s) {
        return s.replaceAll("\\s+", "");
    }

    @Test
    void clientDoesNotFabricateTheRegistrationLimit() throws Exception {
        String boot = read(BOOT);
        String sq = squash(boot);
        assertFalse(sq.contains("p.put(\"limit\""),
                "client must not fabricate {limit}: registration.maxAccountsPerIp is not on the wire");
        assertFalse(boot.contains("p.put(\"limit\", \"3\")"),
                "no hard-coded limit \"3\" placeholder param");
    }

    @Test
    void authScreenMapsTheIpLimitErrorToTheGuiOnlyTemplate() throws Exception {
        String screen = squash(read(SCREEN));
        int errKey = screen.indexOf("StringerrKey=localErrorKey!=null?localErrorKey:ClientBootstrap.errorKey;");
        int params = screen.indexOf("Map<String,String>errParams=localErrorKey!=null?localErrorParams:ClientBootstrap.errorParams;");
        int map = screen.indexOf("if(\"unilogin.error.register_ip_limit\".equals(errKey)){errKey=\"unilogin.gui.error.register_ip_limit\";}");
        int render = screen.indexOf("Stringinfo=errKey!=null?ClientBootstrap.t(errKey,errParams)");
        assertTrue(errKey >= 0 && params > errKey, "error key and params are still resolved from server/local state");
        assertTrue(map > params && render > map,
                "GUI error rendering maps the server IP-limit key to the numeric-free GUI template before translating");
    }

    @Test
    void guiTemplateExistsInAllTenLocalesWithoutNumericPlaceholders() throws Exception {
        for (String loc : LOCALES) {
            for (String dir : new String[] {"i18n", "lang"}) {
                String path = "src/main/resources/assets/unilogin/" + dir + "/" + loc + ".json";
                JsonObject root = JsonParser.parseString(read(path)).getAsJsonObject();
                assertTrue(root.has(GUI_KEY), dir + " " + loc + " missing " + GUI_KEY);
                String gui = root.get(GUI_KEY).getAsString();
                assertFalse(gui.isBlank(), dir + " " + loc + " empty GUI IP-limit copy");
                assertFalse(gui.contains("{") || gui.contains("}"),
                        dir + " " + loc + " GUI IP-limit copy must not carry placeholders: " + gui);
                assertTrue(root.has(SERVER_KEY), dir + " " + loc + " lost the server chat key");
                assertTrue(root.get(SERVER_KEY).getAsString().contains("{limit}"),
                        dir + " " + loc + " server chat template must keep {limit}");
            }
        }
    }

    @Test
    void builtInI18nResolvesTheGuiTemplateAndKeepsTheServerTemplate() {
        I18n i18n = new I18n(Path.of("").toAbsolutePath(), new Config());
        assertTrue(i18n.isComplete(), "10 locales cover the same keys/placeholders after the new GUI key");
        for (String loc : LOCALES) {
            String text = i18n.plain(loc, GUI_KEY, Map.of());
            assertFalse(text.isEmpty() || text.contains("{") || text.contains("}"),
                    loc + " GUI IP-limit text must resolve without placeholders: " + text);
            assertTrue(i18n.template(loc, SERVER_KEY).contains("{limit}"),
                    loc + " server chat template must still expect {limit}");
        }
        assertEquals("Too many accounts have been registered from this IP.",
                i18n.plain("en_us", GUI_KEY, Map.of()));
    }

    @Test
    void serverChatStillSuppliesTheRealConfiguredLimit() throws Exception {
        String auth = read(AUTH);
        assertTrue(auth.contains("case Protocol.ERR_REGISTER_IP_LIMIT: return \"unilogin.error.register_ip_limit\";"),
                "server chat keeps using the {limit} template key");
        assertTrue(auth.contains("m.put(\"limit\", Integer.toString(cfg.maxAccountsPerIp));"),
                "server chat fills {limit} with the configured registration.maxAccountsPerIp");
    }
}
