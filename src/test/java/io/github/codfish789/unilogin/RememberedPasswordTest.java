package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.client.ClientConfig;
import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Remembered login settings. ClientConfig persistence, layout/checkbox geometry and AuthScreen /
 * ClientBootstrap wiring pins for NeoForge 1.21.11.
 */
class RememberedPasswordTest {
    private static final String AUTH = "src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java";
    private static final String BOOT = "src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java";
    private static final String CLIENT_JSON = "config/unilogin/client.json";

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }

    private static String squashed(String s) {
        return s.replaceAll("\\s+", " ");
    }

    private static String method(String src, String signature) {
        int i = src.indexOf(signature);
        assertTrue(i >= 0, "method not found: " + signature);
        int b = src.indexOf('{', i);
        int d = 0;
        for (int k = b; k < src.length(); k++) {
            if (src.charAt(k) == '{') {
                d++;
            } else if (src.charAt(k) == '}') {
                d--;
                if (d == 0) {
                    return src.substring(i, k + 1);
                }
            }
        }
        throw new AssertionError("unclosed method: " + signature);
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static JsonObject json(Path dir) throws Exception {
        return JsonParser.parseString(Files.readString(dir.resolve(CLIENT_JSON), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    // ------------------------------------------------------------------ layout / geometry

    @Test
    void layoutConstantsAndRememberHitAreaMatchDesign() {
        assertEquals(22, VanillaUiLayout.HEADING_Y);
        assertEquals(62, VanillaUiLayout.REG_LABEL1_Y);
        assertEquals(72, VanillaUiLayout.REG_INPUT1_Y);
        assertEquals(97, VanillaUiLayout.REG_LABEL2_Y);
        assertEquals(107, VanillaUiLayout.REG_INPUT2_Y);
        assertEquals(131, VanillaUiLayout.REG_RULES_Y);
        assertEquals(154, VanillaUiLayout.REG_PRIMARY_Y);
        assertEquals(182, VanillaUiLayout.REG_SECONDARY_Y);
        assertEquals(88, VanillaUiLayout.LOGIN_LABEL_Y);
        assertEquals(98, VanillaUiLayout.LOGIN_INPUT_Y);
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertEquals(138, VanillaUiLayout.LOGIN_INFO_Y);
        assertEquals(150, VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertEquals(178, VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertEquals(207, VanillaUiLayout.STATUS_Y);
        assertEquals(10, VanillaUiLayout.REMEMBER_BOX_SIZE);
        assertEquals(14, VanillaUiLayout.REMEMBER_LABEL_X);
        assertEquals(4, VanillaUiLayout.REMEMBER_HIT_PAD);
        assertTrue(VanillaUiLayout.referenceRowsFit(), "reference rows must fit with remember row");

        // Hit area: [boxX, boxX + 14 + textWidth + 4] x [rememberY - 1, rememberY + 12], inclusive.
        int boxX = 100;
        int rememberY = 124;
        int textWidth = 80;
        assertTrue(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 100, 123));
        assertTrue(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 198, 136));
        assertTrue(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 150, 130));
        assertFalse(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 99, 130));
        assertFalse(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 199, 130));
        assertFalse(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 150, 122));
        assertFalse(VanillaUiLayout.rememberHitTest(boxX, rememberY, textWidth, 150, 137));
    }

    // ------------------------------------------------------------------ ClientConfig behavior

    @Test
    void clientConfigRememberedRecordLifecycleAndCompatibility(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(CLIENT_JSON);
        Files.createDirectories(file.getParent());
        // Old 3-key client.json: no remembered record, normal load.
        Files.writeString(file, "{\n  \"configVersion\": 1,\n  \"lastUiMode\": \"GUI\",\n  \"keybind\": \"N\"\n}\n",
                StandardCharsets.UTF_8);
        ClientConfig.load(dir);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor(null, "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", null));

        ClientConfig.rememberLogin("PLAY.Example.COM", "Steve", "P@ssw0rd!");
        JsonObject root = json(dir);
        assertEquals("play.example.com", root.get("rememberedServer").getAsString());
        assertEquals("Steve", root.get("rememberedUsername").getAsString());
        assertEquals("v1:uUakU45SmSCkgF+1+A==", root.get("rememberedPassword").getAsString(),
                "fixed vector for the stored record");
        assertEquals(1, root.get("configVersion").getAsInt());
        assertEquals("GUI", root.get("lastUiMode").getAsString());
        assertEquals("N", root.get("keybind").getAsString());
        assertFalse(Files.readString(file, StandardCharsets.UTF_8).contains("P@ssw0rd!"),
                "client.json must never contain the plaintext password");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("PLAY.EXAMPLE.COM", "STEVE"));
        assertNull(ClientConfig.rememberedPasswordFor("other.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Alex"));

        // Restart-style reload: record survives, and existing-field updates preserve remembered keys.
        ClientConfig.load(dir);
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        ClientConfig.get().lastUiMode = "CHAT";
        ClientConfig.get().keybind = "K";
        ClientConfig.get().save(dir);
        root = json(dir);
        assertEquals("CHAT", root.get("lastUiMode").getAsString());
        assertEquals("K", root.get("keybind").getAsString());
        assertEquals("v1:uUakU45SmSCkgF+1+A==", root.get("rememberedPassword").getAsString());

        // Mismatching clear leaves the record intact; matching clear removes all three keys.
        ClientConfig.forgetRememberedIfMatches("other.example.com", "Steve");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        ClientConfig.forgetRememberedIfMatches("PLAY.EXAMPLE.COM", "steve");
        root = json(dir);
        assertFalse(root.has("rememberedServer"));
        assertFalse(root.has("rememberedUsername"));
        assertFalse(root.has("rememberedPassword"));
        assertEquals("CHAT", root.get("lastUiMode").getAsString());
        assertEquals("K", root.get("keybind").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));

        // Local vector + empty-password equivalent-to-forget + forgetRemembered.
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        assertEquals("v1:rBmwgK2H8pxFeBg=", json(dir).get("rememberedPassword").getAsString());
        ClientConfig.rememberLogin("local", "Alex", "");
        assertFalse(json(dir).has("rememberedPassword"));
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.forgetRemembered();
        assertFalse(json(dir).has("rememberedServer"));
        assertFalse(json(dir).has("rememberedUsername"));
        assertFalse(json(dir).has("rememberedPassword"));
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
    }

    @Test
    void clientConfigRejectsCorruptRecordsWithoutCrashing(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(CLIENT_JSON);
        Files.createDirectories(file.getParent());
        String[] corruptPayloads = {
                "{\"configVersion\":1,\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\",\"rememberedPassword\":\"v1:%%%\"}",
                "{\"configVersion\":1,\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\",\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\"}",
                "{\"configVersion\":1,\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\",\"rememberedPassword\":123}",
                "{\"configVersion\":1,\"rememberedServer\":123,\"rememberedUsername\":\"u\",\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\"}",
                "{\"configVersion\":1,\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\"}",
                "not json"
        };
        for (String payload : corruptPayloads) {
            Files.writeString(file, payload, StandardCharsets.UTF_8);
            ClientConfig.load(dir); // must not throw
            assertNull(ClientConfig.rememberedPasswordFor("s", "u"));
        }
        // Uppercase stored server/username with a matching valid record still autofills case-insensitively.
        Files.writeString(file, "{\"configVersion\":1,\"rememberedServer\":\"PLAY.Example.COM\","
                + "\"rememberedUsername\":\"steve\",\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\"}");
        ClientConfig.load(dir);
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
    }

    @Test
    void serverKeysUseIDNANormalizationAndNeverCaseFoldHomographs(@TempDir Path dir) throws Exception {
        ClientConfig.load(dir);
        // ASCII i and dotless-i are distinct DNS names even though String.equalsIgnoreCase says equal.
        ClientConfig.rememberLogin("i.example.com", "Steve", "P@ssw0rd!");
        assertEquals("i.example.com", json(dir).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("I.EXAMPLE.COM", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"),
                "dotless-i homograph must not match i.example.com");
        ClientConfig.forgetRememberedIfMatches("\u0131.example.com", "Steve");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "Steve"),
                "homograph forget must not delete the i.example.com record");

        // Reverse: a dotless-i record canonicalizes to IDNA punycode and never matches ASCII i.
        ClientConfig.rememberLogin("\u0131.example.com", "Steve", "P@ssw0rd!");
        assertEquals("xn--cfa.example.com", json(dir).get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("xn--cfa.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"));

        // Port stays part of the key; host is case-folded and canonicalized.
        ClientConfig.rememberLogin("PLAY.Example.COM:25565", "Steve", "P@ssw0rd!");
        assertEquals("play.example.com:25565", json(dir).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com:25565", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com:25566", "Steve"));

        // Username matching is Locale.ROOT lower-case equality, not equalsIgnoreCase (dotless-i differs).
        ClientConfig.rememberLogin("i.example.com", "I", "P@ssw0rd!");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "i"));
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "\u0131"));
        ClientConfig.rememberLogin("i.example.com", "\u0131", "P@ssw0rd!");
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "I"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "\u0131"));

        // Real IDN host: Unicode and punycode forms are the same server; a different IDN is not.
        ClientConfig.rememberLogin("b\u00fccher.example.com", "Steve", "P@ssw0rd!");
        assertEquals("xn--bcher-kva.example.com", json(dir).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("xn--bcher-kva.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("b\u00fccher.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("bucher.example.com", "Steve"));

        // IDNA2003 is lossy for sharp-s/eszett: fa\u00df.de and fass.de are distinct registrable names.
        ClientConfig.rememberLogin("fa\u00df.de", "Steve", "P@ssw0rd!");
        assertEquals("u:fa\u00df.de", json(dir).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("u:fa\u00df.de", "Steve"),
                "stored raw u: key is accepted for the same host");
        assertNull(ClientConfig.rememberedPasswordFor("fass.de", "Steve"),
                "fa\u00df.de must not match fass.de after IDNA2003 folding");
        ClientConfig.forgetRememberedIfMatches("fass.de", "Steve");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"),
                "fass.de must not clear the fa\u00df.de record");
        ClientConfig.rememberLogin("fass.de", "Steve", "P@ssw0rd!");
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"),
                "fass.de must not match fa\u00df.de in the reverse direction");
        ClientConfig.rememberLogin("stra\u00dfe.de", "Steve", "P@ssw0rd!");
        assertEquals("u:stra\u00dfe.de", json(dir).get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("strasse.de", "Steve"));
        ClientConfig.rememberLogin("strasse.de", "Steve", "P@ssw0rd!");
        assertNull(ClientConfig.rememberedPasswordFor("stra\u00dfe.de", "Steve"));
        ClientConfig.rememberLogin("fa\u00df.de:25565", "Steve", "P@ssw0rd!");
        assertEquals("u:fa\u00df.de:25565", json(dir).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("fa\u00df.de:25565", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("fass.de:25565", "Steve"));
        String cfgSrc = read("src/main/java/io/github/codfish789/unilogin/client/ClientConfig.java");
        assertTrue(cfgSrc.contains("ServerKeyNormalizer.normalize(server)"));
        assertFalse(cfgSrc.contains(".equalsIgnoreCase("), "ClientConfig must not use equalsIgnoreCase for server/user matching");
        assertEquals("xn--cfa.example.com", ServerKeyNormalizer.normalize("\u0131.example.com"));
        assertFalse(ServerKeyNormalizer.normalize("i.example.com")
                .equals(ServerKeyNormalizer.normalize("\u0131.example.com")));
        assertEquals("v1:uUakU45SmSCkgF+1+A==", RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"),
                "RememberedSecret vectors remain unchanged by server-key normalization");
    }

    // ------------------------------------------------------------------ AuthScreen wiring / UI

    @Test
    void authScreenAutofillsOnlyOnFirstLoginInitAndKeepsCheckboxOutOfFocusFlow() throws Exception {
        String src = read(AUTH);
        String sq = squashed(src);
        assertTrue(sq.contains("private boolean rememberChecked;"));
        assertTrue(sq.contains("private boolean autofillPending = true;"));
        assertTrue(sq.contains("this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;"));

        String init = squashed(method(src, "protected void init()"));
        assertTrue(init.contains("boolean firstInit = this.autofillPending; this.autofillPending = false;"));
        assertTrue(init.contains("if (form != Protocol.FORM_LOGIN) { this.rememberChecked = false; } else if (firstInit) {"));
        assertTrue(init.contains("ClientConfig.rememberedPasswordFor(currentServerKey(), accountUsername())"));
        assertTrue(init.contains("ClientBootstrap.suppressRememberAutofill"));
        assertTrue(init.contains("if (this.passwordBox.getValue().length() == 0) { this.passwordBox.setValue(saved); } this.rememberChecked = true;"));
        assertTrue(init.contains("} else { this.rememberChecked = false; }"));
        assertTrue(init.contains("this.setInitialFocus(this.passwordBox);"));
        int focusIdx = init.indexOf("this.setInitialFocus(this.passwordBox);");
        int autofillIdx = init.indexOf("boolean firstInit = this.autofillPending;");
        assertTrue(focusIdx >= 0 && autofillIdx > focusIdx, "autofill happens after focus setup and does not steal focus");

        // No clearInputRequested flag exists on NeoForge, and tick() never clears fields after autofill.
        assertFalse(src.contains("clearInputRequested"));
        String removed = squashed(method(src, "public void removed()"));
        assertTrue(removed.contains("ClientBootstrap.clearPendingRemember(); clearSecrets();"), "screen removal clears pending remember data");
        String tick = squashed(method(src, "public void tick()"));
        assertFalse(tick.contains("clearSecrets") || tick.contains("setValue(\"\")"),
                "tick must not wipe the autofilled password");
        assertFalse(sq.contains("rememberButton") || sq.contains("addRenderableWidget(remember") || sq.contains("setFocused(remember"),
                "checkbox is drawn by hand, not a focusable ButtonWidget");

          String render = squashed(method(src, "public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick)"));
          assertTrue(render.contains("if (form == Protocol.FORM_LOGIN) { renderRememberCheckbox(g, mouseX, mouseY); }"));
          int superRender = render.indexOf("super.render(g, mouseX, mouseY, partialTick);");
          int headingDraw = render.indexOf("g.drawCenteredString(this.font, Component.literal(heading)");
          int rememberDraw = render.indexOf("if (form == Protocol.FORM_LOGIN) { renderRememberCheckbox(g, mouseX, mouseY); }");
          assertTrue(superRender >= 0 && render.indexOf("this.renderDirtBackground(g);") >= 0
                          && render.indexOf("this.renderDirtBackground(g);") < superRender,
                  "dirt background is drawn before super.render");
          assertTrue(headingDraw > superRender && rememberDraw > superRender,
                  "foreground heading and remember checkbox are drawn after super.render so widgets/background cannot dim them");
          String background = squashed(method(src, "public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick)"));
          assertTrue(background.contains("public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) { }"),
                  "renderBackground override is empty so super.render does not darken the dirt background twice");
          assertTrue(count(render, "renderDirtBackground(g)") == 1, "menu dirt background drawn once in render");
          String box = squashed(method(src, "private void renderRememberCheckbox(GuiGraphics g, int mouseX, int mouseY)"));
        assertTrue(box.contains("if (form != Protocol.FORM_LOGIN) { return; }"));
        assertTrue(box.contains("g.fill(boxX, rememberY, boxX + 10, rememberY + 10, 0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY));"));
        assertTrue(box.contains("g.fill(boxX + 1, rememberY + 1, boxX + 9, rememberY + 9, 0xFF000000);"));
        for (String rect : new String[] {
                "g.fill(boxX + 2, rememberY + 5, boxX + 4, rememberY + 7, gold);",
                "g.fill(boxX + 3, rememberY + 6, boxX + 5, rememberY + 8, gold);",
                "g.fill(boxX + 5, rememberY + 4, boxX + 7, rememberY + 6, gold);",
                "g.fill(boxX + 6, rememberY + 3, boxX + 8, rememberY + 5, gold);",
                "g.fill(boxX + 7, rememberY + 2, boxX + 9, rememberY + 4, gold);" }) {
            assertTrue(box.contains(rect), "gold checkmark rect missing: " + rect);
        }
        assertTrue(box.contains("unilogin.gui.checkbox.rememberPassword"));
        assertTrue(box.contains("boxX + VanillaUiLayout.REMEMBER_LABEL_X, rememberY + 1, labelColor, true"));
        String hover = squashed(method(src, "private boolean isRememberHovered(double mouseX, double mouseY)"));
        assertTrue(hover.contains("VanillaUiLayout.rememberHitTest(this.contentX, this.rememberY, this.font.width(label), mouseX, mouseY)"));

        String click = squashed(method(src, "public boolean mouseClicked(double mouseX, double mouseY, int button)"));
        assertTrue(click.contains("if (form == Protocol.FORM_LOGIN && button == 0 && isRememberHovered(mouseX, mouseY)) { rememberChecked = !rememberChecked; return true; }"));
        assertTrue(click.contains("return super.mouseClicked(mouseX, mouseY, button);"));
        assertTrue(click.indexOf("isRememberHovered") < click.indexOf("super.mouseClicked"),
                "checkbox hit-test precedes super so fields/buttons still receive non-checkbox clicks");

        String submit = squashed(method(src, "private void onSubmit()"));
        assertTrue(submit.contains("ClientBootstrap.clearPendingRemember(); localErrorKey = null;"),
                "local pre-check start clears stale pending remember");
        assertTrue(submit.contains("if (form == Protocol.FORM_LOGIN) { ClientBootstrap.setPendingRemember(rememberChecked, currentServerKey(), accountUsername(), password); } else { ClientBootstrap.clearPendingRemember(); }"));
        assertTrue(submit.indexOf("ClientBootstrap.setPendingRemember(rememberChecked") < submit.indexOf("NetworkHandler.sendToServer(Protocol.C2S_AUTH_SUBMIT, appFrame);"));
        assertTrue(submit.contains("setLocalError(\"unilogin.error.internal_error\", null); ClientBootstrap.clearPendingRemember(); clearSecrets();"));

        String server = squashed(method(src, "static String currentServerKey()"));
        assertTrue(server.contains("ServerData server = mc.getCurrentServer();"));
        assertTrue(server.contains("String address = server.ip;"));
        assertFalse(server.contains("server.name"), "a display name cannot identify a credential");
        assertTrue(server.contains("address != null && !address.trim().isEmpty()"));
        assertTrue(server.contains("return address.trim().toLowerCase(java.util.Locale.ROOT);"));
        assertTrue(server.contains("return \"local\";"));
        assertTrue(server.contains("return \"unknown\";"));
        String account = squashed(method(src, "static String accountUsername()"));
        assertTrue(account.contains("mc.getUser() != null && mc.getUser().getName() != null"));
        assertTrue(account.contains("return username();"));
    }

    @Test
    void registerFormResetsRememberCheckboxAndStaleLoginDoesNotRefill() throws Exception {
        String src = read(AUTH);
        String init = squashed(method(src, "protected void init()"));
        // One-time gate: autofillPending is consumed on the very first init regardless of form.
        assertTrue(init.contains("boolean firstInit = this.autofillPending; this.autofillPending = false;"));
        // Register reset is OUTSIDE the firstInit branch: always clears the checkbox when form != LOGIN.
        assertTrue(init.contains("if (form != Protocol.FORM_LOGIN) { this.rememberChecked = false; } else if (firstInit) {"));
        int formBranch = init.indexOf("if (form != Protocol.FORM_LOGIN)");
        int autoBranch = init.indexOf("else if (firstInit)");
        int autofill = init.indexOf("ClientConfig.rememberedPasswordFor(currentServerKey(), accountUsername())");
        assertTrue(formBranch >= 0 && autoBranch > formBranch && autofill > autoBranch,
                "Register reset precedes and is independent of the first-Login autofill branch");
        // Only first-Login autofill assigns true; only Register reset + first-Login no-record fallback assign false.
        // A second init while still Login (resize) enters neither branch: it preserves the user's choice
        // and never overwrites a typed password.
        assertEquals(1, count(init, "this.rememberChecked = true"));
        assertEquals(2, count(init, "this.rememberChecked = false"));
        assertEquals(1, count(init, "this.autofillPending = false"));
        assertFalse(src.contains("this.autofillPending = true"), "autofillPending is never re-armed");
        assertFalse(init.contains("else if (this.autofillPending)"), "autofill is gated by the captured firstInit flag");
        // Login -> Register -> Login and success-register notices rebuild widgets through init().
        String updateForm = squashed(method(src, "void updateForm(int newForm)"));
        String serverError = squashed(method(src, "void onServerError(boolean formChanged)"));
        String registeredOnly = squashed(method(src, "void onRegisteredOnly()"));
        assertTrue(serverError.contains("if (formChanged)") && serverError.indexOf("clearWidgets") > 0
                        && serverError.indexOf("init();") > serverError.indexOf("clearWidgets"),
                "ERR_NOT_REGISTERED / form-changing errors re-init through init()");
        assertTrue(registeredOnly.indexOf("clearWidgets") > 0
                        && registeredOnly.indexOf("init();") > registeredOnly.indexOf("clearWidgets"),
                "register success without auto-login re-inits Login through init()");
        assertTrue(updateForm.indexOf("clearWidgets") > 0
                        && updateForm.indexOf("init();") > updateForm.indexOf("clearWidgets"),
                "form switches re-init through init()");
    }

    // ------------------------------------------------------------------ ClientBootstrap wiring

    @Test
    void clientBootstrapPersistsOrClearsOnlyMatchingGuiLoginResults() throws Exception {
        String src = read(BOOT);
        String sq = squashed(src);
        assertTrue(sq.contains("static volatile boolean pendingRemember;"));
        assertTrue(sq.contains("static volatile String pendingServer;"));
        assertTrue(sq.contains("static volatile String pendingUsername;"));
        assertTrue(sq.contains("static volatile String pendingPassword;"));

        String set = squashed(method(src, "static synchronized void setPendingRemember(boolean remember, String server, String username, String password)"));
        assertTrue(set.contains("pendingRemember = remember; pendingServer = server; pendingUsername = username; pendingPassword = password;"));
        String clear = squashed(method(src, "static synchronized void clearPendingRemember()"));
        assertTrue(clear.contains("pendingRemember = false; pendingServer = null; pendingUsername = null; pendingPassword = null;"));

        String check = squashed(method(src, "private static boolean isPendingGuiLoginResult(Messages.AuthResult r)"));
        assertTrue(check.contains("pendingPassword != null && pendingAction == Protocol.ACTION_LOGIN && pendingRequestId != 0 && r.requestId == pendingRequestId"));
        assertFalse(check.contains("r.requestId == 0"), "no requestId==0/activeOk shortcut for remember records");

        String handle = squashed(method(src, "private static void handleAuthResult(Messages.AuthResult r)"));
        assertTrue(handle.contains("boolean pendingLogin = isPendingGuiLoginResult(r); if (pendingLogin) { if (pendingRemember) { ClientConfig.rememberLogin(pendingServer, pendingUsername, pendingPassword); } else { ClientConfig.forgetRememberedIfMatches(pendingServer, pendingUsername); } } if (pendingLogin || r.requestId == 0L || r.requestId == pendingRequestId) { clearPendingRemember(); }"));
        assertTrue(handle.contains("if (r.requestId == 0L || r.requestId == pendingRequestId) { onAuthenticated(); }"), "stale non-matching success neither saves nor restores auth");
        assertTrue(handle.contains("boolean pendingLogin = isPendingGuiLoginResult(r); if (pendingLogin && r.code == Protocol.ERR_INVALID_PASSWORD) { ClientConfig.forgetRememberedIfMatches(pendingServer, pendingUsername); } clearPendingRemember();"));
        assertTrue(handle.contains("if (r.code == Protocol.OK && r.authMethod == 0 && r.action == Protocol.ACTION_REGISTER) { if (r.requestId == pendingRequestId) { clearPendingRemember();"));
        assertTrue(handle.indexOf("if (r.requestId != 0 && r.requestId != pendingRequestId) { return; }")
                        < handle.indexOf("if (pendingLogin && r.code == Protocol.ERR_INVALID_PASSWORD)"),
                "stale/mismatched results return before any remember save/clear");
        assertEquals(1, count(sq, "ClientConfig.rememberLogin("), "only the pending GUI LOGIN success path writes a record");
        assertEquals(3, count(sq, "ClientConfig.forgetRememberedIfMatches("), "success-with-unchecked + invalid_password + M-04 lifecycle clear");
        assertFalse(sq.contains("ClientConfig.forgetRemembered()"), "invalid/other failures must only clear matching records");

        for (String sig : new String[] {
                "static void resetState()", "static void closeAuthScreen()", "private static void onAuthenticated()",
                "private static void handleIncompatible(int serverVersion)", "private static void handleChallenge(Messages.Challenge c)",
                "private static void handleKick(Messages.Kick k)", "private static void handleError(Messages.ErrorMessage e)" }) {
            assertTrue(squashed(method(src, sig)).contains("clearPendingRemember();"), "pending clear in " + sig);
        }
        assertTrue(squashed(method(src, "private static void handleError(Messages.ErrorMessage e)"))
                .contains("case Protocol.ERR_BAD_REQUEST: clearPendingRemember(); pendingRequestId = 0;"));
    }

    // ------------------------------------------------------------------ i18n

    @Test
    void checkboxLabelExistsInAllTenLocalesWithoutPlaceholders() throws Exception {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("en_us", "Save password on trusted devices only");
        expected.put("zh_cn", "仅在可信设备上记住密码");
        expected.put("zh_tw", "僅在可信任的裝置上記住密碼");
        expected.put("ja_jp", "信頼できる端末でのみパスワードを保存");
        expected.put("ko_kr", "신뢰할 수 있는 기기에만 비밀번호 저장");
        expected.put("ru_ru", "Запомнить только на доверенном ПК");
        expected.put("de_de", "Nur auf vertrauten Geräten speichern");
        expected.put("fr_fr", "Mémoriser uniquement sur un PC fiable");
        expected.put("es_es", "Guardar clave solo en un equipo fiable");
        expected.put("pt_br", "Salvar senha só em aparelho confiável");
        for (Map.Entry<String, String> e : expected.entrySet()) {
            String path = "src/main/resources/assets/unilogin/i18n/" + e.getKey() + ".json";
            JsonObject root = JsonParser.parseString(read(path)).getAsJsonObject();
            assertTrue(root.has("unilogin.gui.checkbox.rememberPassword"), e.getKey() + " missing checkbox label");
            String value = root.get("unilogin.gui.checkbox.rememberPassword").getAsString();
            assertEquals(e.getValue(), value, e.getKey() + " translation");
            assertFalse(value.contains("{") || value.contains("}"), e.getKey() + " label must not carry placeholders");
            assertEquals(170, root.size(), e.getKey() + " keeps existing keys + remember + GUI IP-limit labels");
        }
    }
}
