package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.i18n.I18n;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Vanilla UI style v2 chat follow-up: non-{prefix} player feedback (invalid_password etc.)
 * gets the original &8[&bUniLogin&8]&r prefix prepended, without duplicating an existing
 * prefix and without touching clickable spans; console/log paths are never prefixed.
 * Also pins that invalid_password's {attempts} is filled with the real remaining attempts
 * at the GUI, chat-login and replyErrorForCode call sites (and that non-login commands use
 * the placeholder-free generic wording instead of leaking it).
 */
public class VanillaChatPrefixTest {

    private static final Set<String> ALLOWED_GUI = new HashSet<String>(Arrays.asList("/login gui", "/unilogin gui"));

    private static I18n loadI18n() {
        File dir = new File("build/test-db/vanilla-chat-" + System.nanoTime());
        dir.mkdirs();
        return I18n.load(dir, "en_us", "config/unilogin/lang", ALLOWED_GUI);
    }

    private static String source(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get("src/main/java/io/github/codfish789/unilogin/" + rel)),
                StandardCharsets.UTF_8);
    }

    @Test
    public void missingPrefixGetsTrustedLegacyPrefixAndExistingIsNotDuplicated() {
        I18n i18n = loadI18n();
        I18n.Message body = i18n.render("en_us", "unilogin.error.invalid_password",
                Collections.singletonMap("attempts", "2"), true);
        assertEquals("Incorrect password. 2 attempts left.", body.plain());
        assertFalse("invalid_password template has no {prefix}", I18n.hasChatPrefix(body.plain()));

        I18n.Message prefix = i18n.render("en_us", "unilogin.chat.prefix", Collections.<String, String>emptyMap(), true);
        assertEquals("[UniLogin] ", prefix.plain());
        I18n.Message prefixed = body.prepend(prefix);
        assertEquals("[UniLogin] Incorrect password. 2 attempts left.", prefixed.plain());
        assertTrue(I18n.hasChatPrefix(prefixed.plain()));
        assertFalse("must not be double-prefixed", prefixed.plain().startsWith("[UniLogin] [UniLogin]"));

        // Style retained: trusted prefix aqua "UniLogin", error red text, number gold.
        boolean aqua = false, red = false, goldNumber = false;
        for (I18n.Span sp : prefixed.spans) {
            if ("UniLogin".equals(sp.text) && "aqua".equals(sp.color)) {
                aqua = true;
            }
            if (sp.text.contains("Incorrect password.") && "red".equals(sp.color)) {
                red = true;
            }
            if ("2".equals(sp.text) && "gold".equals(sp.color)) {
                goldNumber = true;
            }
        }
        assertTrue("prefix aqua UniLogin retained", aqua);
        assertTrue("error text red retained", red);
        assertTrue("attempts number gold retained", goldNumber);

        // Messages whose template already carries {prefix} are already prefixed -> runtime skips prepend.
        I18n.Message guide = i18n.render("en_us", "unilogin.chat.guide.login",
                Collections.singletonMap("guiButton", i18n.rawButton("en_us")), true);
        assertTrue(I18n.hasChatPrefix(guide.plain()));
        assertEquals("[UniLogin] Please log in: /login <password>. [Window login]", guide.plain());
        assertFalse(guide.plain().startsWith("[UniLogin] [UniLogin]"));
    }

    @Test
    public void clickableMarkersSurvivePrefixPrependAndLogoutIsOnePrefixedLine() {
        I18n i18n = loadI18n();
        I18n.Message prefix = i18n.render("en_us", "unilogin.chat.prefix", Collections.<String, String>emptyMap(), true);
        // raw button template has no prefix: prepending must keep its click span intact.
        I18n.Message button = i18n.render("en_us", "unilogin.chat.button.gui", Collections.<String, String>emptyMap(), true);
        assertFalse(I18n.hasChatPrefix(button.plain()));
        I18n.Message combined = button.prepend(prefix);
        assertTrue(I18n.hasChatPrefix(combined.plain()));
        boolean clickable = false;
        for (I18n.Span sp : combined.spans) {
            if ("/login gui".equals(sp.clickCommand) && sp.text.contains("[Window login]")) {
                clickable = true;
                assertNotNull(sp.hoverText);
            }
        }
        assertTrue("clickable [Window login] span must be preserved", clickable);

        // CHAT /logout (v2): one line, prefix + green logged out + clickable [Window login].
        I18n.Message logout = i18n.render("en_us", "unilogin.chat.logout.success",
                Collections.singletonMap("guiButton", i18n.rawButton("en_us")), true);
        assertTrue(I18n.hasChatPrefix(logout.plain()));
        assertEquals("[UniLogin] Logged out. [Window login]", logout.plain());
        assertTrue(i18n.raw("en_us", "unilogin.chat.logout.success").contains("&a"));
    }

    @Test
    public void allPlayerFeedbackPathsUsePrefixAndRealAttemptsWithoutPlaceholderLeaks() throws Exception {
        String runtime = source("server/UniLoginRuntime.java");
        // player chat paths route through withChatPrefix; console path (cs.player == null) does not.
        int sendChat = runtime.indexOf("private void sendChat(AuthSession s, String key,");
        int sendChatEnd = runtime.indexOf("private IChatComponent toComponent", sendChat);
        assertTrue(sendChat > 0 && sendChatEnd > sendChat);
        String sendChatBody = runtime.substring(sendChat, sendChatEnd);
        assertTrue("sendChat prefixes player feedback", sendChatBody.contains("m = withChatPrefix(locale, m);"));
        int reply = runtime.indexOf("private void reply(CmdSender cs, String key,");
        int replyEnd = runtime.indexOf("private void replyUsage", reply);
        assertTrue(reply > 0 && replyEnd > reply);
        String replyBody = runtime.substring(reply, replyEnd);
        assertTrue("reply prefixes only player feedback (not console/RCON)",
                replyBody.contains("if (cs.player != null) {") && replyBody.contains("m = withChatPrefix(locale, m);"));
        assertTrue("prefix decision uses I18n.hasChatPrefix", runtime.contains("I18n.hasChatPrefix(plain)"));
        assertTrue("auto prefix uses the original trusted legacy prefix",
                runtime.contains("i18n.render(locale, \"unilogin.chat.prefix\""));

        // invalid_password {attempts} filled with real values at every call site.
        assertTrue("chat /login failure fills real remaining attempts",
                runtime.contains("ph.put(\"attempts\", Integer.toString(remaining));"));
        assertTrue("replyErrorForCode login context fills real session attempts",
                runtime.contains("ph.put(\"attempts\", Integer.toString(login.remainingAttempts));"));
        assertTrue("non-login invalid_password contexts use the placeholder-free generic key",
                runtime.contains("reply(cs, \"unilogin.error.invalid_password_generic\", null);"));
        String client = source("client/ClientRuntime.java");
        assertTrue("GUI AuthResult fills attempts from the real remainingAttempts",
                client.contains("ph.put(\"attempts\", Integer.toString(Math.max(0, r.remainingAttempts)));"));
        // the GUI renders that placeholder for invalid_password (not the generic key).
        assertTrue(client.contains("case ERR_INVALID_PASSWORD: return \"unilogin.error.invalid_password\";"));
    }
}
