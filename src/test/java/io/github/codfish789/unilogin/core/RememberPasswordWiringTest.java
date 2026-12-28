package io.github.codfish789.unilogin.core;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * REMEMBER_PASSWORD_SPEC §6.4 source pins for the 26.4.1 Fabric client (LoginScreen/ClientAuthState/
 * ClientConfig are Minecraft/Fabric-coupled and cannot be instantiated in a pure unit test):
 * autofill + clearInputRequested handling, LOGIN-only checkbox geometry/colors/click fall-through,
 * pending remember lifecycle, save/clear-on-result branches, client.json persistence and the new
 * label in both the built-in i18n and the client lang dictionaries.
 */
class RememberPasswordWiringTest {
    private static final String CLIENT = "src/main/java/io/github/codfish789/unilogin/fabric/client/";
    private static final String SCREEN = CLIENT + "LoginScreen.java";
    private static final String STATE = CLIENT + "ClientAuthState.java";
    private static final String CONFIG = CLIENT + "ClientConfig.java";

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Path.of(rel)), StandardCharsets.UTF_8);
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    private static String between(String text, String start, String end) {
        int a = text.indexOf(start);
        assertTrue(a >= 0, "missing start marker: " + start);
        int b = text.indexOf(end, a);
        assertTrue(b > a, "missing end marker: " + end);
        return text.substring(a, b);
    }

    @Test
    void loginScreenAutofillsOnlyOnLoginAndConsumesPendingClearForReauthAndCommandGui() throws Exception {
        String screen = src(SCREEN);
        String init = between(screen, "protected void init() {", "private Button eyeButton(");
        assertTrue(init.contains("this.passwordField.setValue(\"\");"), "fresh LOGIN init starts empty");
        int guard = init.indexOf("if (!this.registerLayout) {");
        int lookup = init.indexOf("ClientConfig.rememberedPasswordFor(ClientAuthState.currentServerKey(),");
        int fill = init.indexOf("this.passwordField.setValue(saved);");
        int check = init.indexOf("this.rememberChecked = true;");
        int consume = init.indexOf("ClientAuthState.consumeClearInput();");
        assertTrue(guard > 0 && lookup > guard && fill > lookup && check > fill && consume > check,
                "LOGIN-only autofill order: guard -> lookup -> fill -> tick checkbox -> consume clear flag");
        assertTrue(init.contains("ClientAuthState.rememberUsername());"), "autofill uses the shared username helper");
        assertTrue(init.contains("this.rememberChecked = false;"), "checkbox starts unchecked");
        assertEquals(1, count(init, "ClientAuthState.consumeClearInput();"),
                "the autofill block consumes the pending clear exactly once");
        // The tick clear path itself is unchanged; consuming the flag in init is what protects autofill.
        String tick = between(screen, "public void tick() {", "private static Component colored(");
        assertTrue(tick.contains("if (ClientAuthState.clearInputRequested) {"));
        assertTrue(tick.contains("ClientAuthState.consumeClearInput();"));
        assertTrue(tick.contains("this.passwordField.setValue(\"\");"));
        assertFalse(init.contains("this.onSubmit();") || tick.contains("onSubmit()"),
                "autofill never auto-submits; Enter/Login click is still required");
        // REAUTH (/logout) sets the clear flag on the new Challenge; OpenGui creates a new LoginScreen.
        String state = src(STATE);
        String challenge = between(state, "private static void onChallenge(", "private static void sendClientHello()");
        assertTrue(challenge.contains("clearInputRequested = true;"),
                "REAUTH Challenge sets clearInputRequested (the flag autofill must consume)");
        String openGui = between(state, "private static void onOpenGui(", "private static void onResult(");
        assertTrue(openGui.contains("client.gui.setScreen(new LoginScreen());"), "OpenGui (/login gui/reauth) creates a fresh LoginScreen");
    }

    @Test
    void screenCheckboxOnlyLoginAndMouseClickFallsThroughToSuper() throws Exception {
        String screen = src(SCREEN);
        assertTrue(screen.contains("public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {"),
                "26.4.1 LoginScreen gains a mouseClicked override");
        String click = between(screen, "public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {",
                "private boolean isRememberHit(");
        assertTrue(click.contains("if (!isRegister() && event.isLeftMouse() && this.isRememberHit(event.x(), event.y())) {"));
        assertTrue(click.contains("this.rememberChecked = !this.rememberChecked;"));
        assertTrue(click.contains("return true;"));
        assertTrue(click.contains("return super.mouseClicked(event, doubleClick);"),
                "every non-checkbox click (fields/buttons) goes to super unchanged");
        String hit = between(screen, "private boolean isRememberHit(double mouseX, double mouseY) {", "private boolean isRememberHovered()");
        assertTrue(hit.contains("if (isRegister() || this.font == null) {"), "Register never hits the checkbox");
        assertTrue(hit.contains("VanillaUiLayout.rememberHit(mouseX, mouseY, this.contentX, this.rememberY, this.font.width(label));"));
        assertEquals(4, count(screen, "Button.builder("),
                "checkbox is pure drawing, not a ButtonWidget (no focus/Tab-order change)");
        String keys = between(screen, "public boolean keyPressed(KeyEvent input) {", "public boolean shouldCloseOnEsc()");
        assertTrue(keys.contains("input.isEscape()") && keys.contains("input.isConfirmation()") && keys.contains("input.isCycleFocus()"),
                "Esc/Enter/Tab behavior untouched");
        assertTrue(screen.contains("this.passwordField.setFocused(true);"), "password field still takes default focus");
    }

    @Test
    void checkboxGeometryColorsLabelAndHitAreaMatchSpec() throws Exception {
        String screen = src(SCREEN);
        assertTrue(screen.contains("this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;"));
        String render = between(screen, "public void extractRenderState(GuiGraphicsExtractor context) {",
                "public boolean keyPressed(KeyEvent input) {");
        int gate = render.indexOf("if (!this.registerLayout) {");
        assertTrue(gate > 0, "checkbox is drawn only on the LOGIN form");
        String box = render.substring(gate);
        assertTrue(box.contains("boolean rememberHover = this.isRememberHovered();"));
        assertTrue(box.contains("int boxColor = 0xFF000000 | (rememberHover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY);"));
        assertTrue(box.contains("context.fill(this.contentX, this.rememberY, this.contentX + 10, this.rememberY + 10, boxColor);"));
        assertTrue(box.contains("context.fill(this.contentX + 1, this.rememberY + 1, this.contentX + 9, this.rememberY + 9, 0xFF000000);"));
        assertTrue(box.contains("if (this.rememberChecked) {"));
        assertTrue(box.contains("int tick = 0xFF000000 | VanillaUiLayout.GOLD;"));
        String[] ticks = {
                "context.fill(this.contentX + 2, this.rememberY + 5, this.contentX + 4, this.rememberY + 7, tick);",
                "context.fill(this.contentX + 3, this.rememberY + 6, this.contentX + 5, this.rememberY + 8, tick);",
                "context.fill(this.contentX + 5, this.rememberY + 4, this.contentX + 7, this.rememberY + 6, tick);",
                "context.fill(this.contentX + 6, this.rememberY + 3, this.contentX + 8, this.rememberY + 5, tick);",
                "context.fill(this.contentX + 7, this.rememberY + 2, this.contentX + 9, this.rememberY + 4, tick);"
        };
        for (String t : ticks) {
            assertTrue(box.contains(t), "gold 5-rect tick: " + t);
        }
        assertTrue(box.contains("tr.accept(TextAlignment.LEFT, this.contentX + 14, this.rememberY + 1,"),
                "label at boxX+14, rememberY+1 via ActiveTextCollector (shadowed like field labels)");
        assertTrue(box.contains("colored(ClientLang.t(\"unilogin.gui.checkbox.rememberPassword\"),"));
        assertTrue(box.contains("this.rememberChecked || rememberHover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY));"),
                "label white when checked/hover, else #AAAAAA");
        String hover = between(screen, "private boolean isRememberHovered() {", "public void tick() {");
        assertTrue(hover.contains("this.minecraft.mouseHandler.getScaledXPos(this.minecraft.getWindow())"));
        assertTrue(hover.contains("this.minecraft.mouseHandler.getScaledYPos(this.minecraft.getWindow())"));
        assertTrue(hover.contains("this.isRememberHit(") && hover.contains("isRegister()"), "hover uses the same hit area and is LOGIN-only");
    }

    @Test
    void authStatePendingRememberIsMatchingGuiLoginOnlyAndClearedEverywhere() throws Exception {
        String state = src(STATE);
        assertTrue(state.contains("static boolean pendingRemember;"));
        assertTrue(state.contains("private static String pendingPassword;"));
        assertTrue(state.contains("private static String pendingServer;"));
        assertTrue(state.contains("private static String pendingUsername;"));
        // Legacy 3-arg submit stays compatible and never remembers.
        String oldSubmit = between(state, "static boolean submit(int action, String password, String confirm) {",
                "static boolean submit(int action, String password, String confirm, boolean remember) {");
        assertTrue(oldSubmit.contains("return submit(action, password, confirm, false);"));
        String submit = between(state, "static boolean submit(int action, String password, String confirm, boolean remember) {",
                "static void disconnectButton() {");
        assertTrue(submit.contains("clearPendingRemember();"), "local pre-check failures clear pending material");
        int send = submit.indexOf("ClientPlayNetworking.send(new UniLoginPayload(wire));");
        int pendingId = submit.indexOf("pendingRequestId = submit.requestId();");
        int pendingAction = submit.indexOf("pendingAction = action;");
        int loginGate = submit.indexOf("if (action == ProtocolConstants.ACTION_LOGIN) {", pendingAction);
        int setRemember = submit.indexOf("pendingRemember = remember;");
        assertTrue(send > 0 && pendingId > send && pendingAction > pendingId && loginGate > pendingAction && setRemember > loginGate,
                "pending remember is set only after the AuthSubmit was sent, only for ACTION_LOGIN");
        assertTrue(submit.contains("pendingPassword = password;"));
        assertTrue(submit.contains("pendingServer = currentServerKey();"));
        assertTrue(submit.contains("pendingUsername = user;"));
        assertTrue(submit.contains("} else {\n                clearPendingRemember();\n            }"),
                "REGISTER submissions never keep pending remember");
        // onResult: stale results return before any pending data is captured.
        String result = between(state, "private static void onResult(Messages.AuthResult ar) {",
                "/** Set when the screen should clear its password input fields");
        int stale = result.indexOf("if (pendingRequestId == 0 || ar.requestId() != pendingRequestId) {");
        int guiLogin = result.indexOf("boolean guiLoginResult = !activeOk && ar.requestId() != 0");
        int rememberLogin = result.indexOf("ClientConfig.rememberLogin(rememberServer, rememberUsername, rememberPassword);");
        int authTrue = result.indexOf("authenticated = true;");
        assertTrue(stale > 0 && stale < guiLogin, "stale/mismatched AuthResult cannot touch the record or pending data");
        assertTrue(guiLogin > 0 && result.contains("&& pendingAction == ProtocolConstants.ACTION_LOGIN;"),
                "only a pending GUI LOGIN result is eligible; activeOk/requestId 0 are excluded");
        assertTrue(rememberLogin > guiLogin && rememberLogin < authTrue, "checked + OK saves before closing");
        assertTrue(result.contains("if (remember) {\n                        ClientConfig.rememberLogin(rememberServer, rememberUsername, rememberPassword);\n"
                        + "                    } else {\n                        ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername);\n                    }"),
                "OK: checked -> rememberLogin; unchecked -> forget matching record only");
        assertTrue(result.contains("if (guiLoginResult && ar.code() == 1) {\n            ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername);\n        }"),
                "ERR_INVALID_PASSWORD clears only a matching record, regardless of the checkbox");
        assertEquals(1, count(state, "ClientConfig.rememberLogin("), "only the OK+checked branch saves");
        assertEquals(2, count(state, "ClientConfig.forgetRememberedIfMatches("), "OK+unchecked and invalid_password only");
        assertFalse(state.contains("ClientConfig.forgetRemembered()"), "never clear a non-matching/other record");
        // Pending is cleared on every terminal path (saved record untouched).
        for (String method : new String[]{"static void reset() {", "private static void forceCloseAndClearPending() {",
                "private static void onChallenge(Messages.Challenge ch) {", "static void switchToChat() {",
                "static void onClientTick(Minecraft client) {"}) {
            String body = between(state, method, "\n    }\n");
            assertTrue(body.contains("clearPendingRemember();"), method + " must clear pending remember");
        }
        String onError = between(state, "private static void onError(Messages.Error err) {",
                "// ------------------------------------------------------------------ outbound");
        assertTrue(onError.contains("clearPendingRemember();"), "bad-request error clears pending remember");
        assertTrue(state.contains("static void clearForDisconnect() {\n        reset();"),
                "disconnect clears pending via reset (saved record untouched)");
        assertFalse(state.contains("rememberedPasswordFor"),
                "autofill is a LoginScreen concern; state never auto-fills or auto-submits");
    }

    @Test
    void clientConfigPersistsAndClearsOnlyMatchingRememberedRecord() throws Exception {
        String cfg = src(CONFIG);
        assertFalse(cfg.contains("no credentials"), "class doc no longer claims no credentials are persisted");
        assertTrue(cfg.contains("obfuscated") && cfg.contains("not encrypted"),
                "class doc states obfuscated, not encrypted, and warns about shared computers");
        assertTrue(cfg.contains("static synchronized String rememberedPasswordFor(String server, String username) {"));
        assertTrue(cfg.contains("static synchronized void rememberLogin(String server, String username, String password) {"));
        assertTrue(cfg.contains("static synchronized void forgetRemembered() {"));
        assertTrue(cfg.contains("static synchronized void forgetRememberedIfMatches(String server, String username) {"));
        String load = between(cfg, "static synchronized void load() {", "private static String stringField(");
        assertTrue(load.contains("rememberedServer = null;") && load.contains("rememberedUsername = null;") && load.contains("rememberedPassword = null;"),
                "load resets remembered fields (no stale static data)");
        assertTrue(load.contains("rememberedServer = stringField(o, \"rememberedServer\");"));
        assertTrue(load.contains("rememberedUsername = stringField(o, \"rememberedUsername\");"));
        assertTrue(load.contains("rememberedPassword = stringField(o, \"rememberedPassword\");"));
        String stringField = between(cfg, "private static String stringField(JsonObject o, String key) {", "private static void ensureLoaded()");
        assertTrue(stringField.contains("!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()"), "non-string fields -> no record");
        String save = between(cfg, "private static void save() {", "\n}\n");
        int keybind = save.indexOf("o.addProperty(\"keybind\"");
        int remembered = save.indexOf("if (hasRemembered()) {");
        assertTrue(keybind > 0 && remembered > keybind, "remembered fields are appended after keybind");
        assertTrue(save.indexOf("o.addProperty(\"rememberedServer\"") > remembered);
        assertTrue(save.indexOf("o.addProperty(\"rememberedUsername\"") > remembered);
        assertTrue(save.indexOf("o.addProperty(\"rememberedPassword\"") > remembered);
        assertTrue(save.contains("Files.setPosixFilePermissions(f, PosixFilePermissions.fromString(\"rw-------\"));"),
                "best-effort POSIX 0600");
        assertTrue(save.contains("catch (Throwable ignored)"), "persistence/permission failures are silent");
        String lookup = between(cfg, "static synchronized String rememberedPasswordFor(String server, String username) {", "static synchronized void rememberLogin(");
        assertTrue(lookup.contains("if (!sameRecord(server, username)) {")
                && lookup.contains("return RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);"));
        String remember = between(cfg, "static synchronized void rememberLogin(String server, String username, String password) {", "static synchronized void forgetRemembered() {");
        assertTrue(remember.contains("String encoded = RememberedSecret.encode(serverKey, user, password);"));
        assertTrue(remember.contains("rememberedPassword = encoded;"));
        assertTrue(remember.contains("save();"));
        String forgetIf = between(cfg, "static synchronized void forgetRememberedIfMatches(String server, String username) {", "private static boolean sameRecord(");
        assertTrue(forgetIf.indexOf("if (!sameRecord(server, username)) {") < forgetIf.indexOf("save();"),
                "forgetRememberedIfMatches only saves when the record matches");
        assertTrue(cfg.contains("static synchronized void setLastUiMode(String mode) {") && cfg.contains("lastUiMode = mode;\n        save();"));
        assertFalse(cfg.contains("LOGGER"), "ClientConfig never logs the secret");
    }

    @Test
    void allTenLocalesHaveRememberLabelInI18nAndClientLang() throws Exception {
        String[][] expected = {
                {"en_us", "Remember password"}, {"zh_cn", "记住密码"}, {"zh_tw", "記住密碼"},
                {"ja_jp", "パスワードを記憶"}, {"ko_kr", "비밀번호 기억"}, {"ru_ru", "Запомнить пароль"},
                {"de_de", "Passwort merken"}, {"fr_fr", "Mémoriser le mot de passe"},
                {"es_es", "Recordar contraseña"}, {"pt_br", "Lembrar senha"}
        };
        for (String[] e : expected) {
            String line = "\"unilogin.gui.checkbox.rememberPassword\": \"" + e[1] + "\"";
            String i18n = src("src/main/resources/assets/unilogin/i18n/" + e[0] + ".json");
            String lang = src("src/main/resources/assets/unilogin/lang/" + e[0] + ".json");
            assertTrue(i18n.contains(line), e[0] + " i18n label");
            assertTrue(lang.contains(line), e[0] + " client lang label (ClientLang reads assets/unilogin/lang)");
            assertFalse(e[1].contains("{"), "checkbox label has no placeholders");
        }
    }

    @Test
    void rememberPasswordIsClientOnlyAndDoesNotTouchServerOrProtocol() throws Exception {
        String server = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertFalse(server.contains("RememberedSecret") || server.contains("rememberedPassword"),
                "remember-password is a pure client feature (no server change)");
        String protocol = src("src/main/java/io/github/codfish789/unilogin/core/protocol/Messages.java");
        assertFalse(protocol.contains("remember") || protocol.contains("Remember"),
                "wire protocol messages are unchanged");
    }
}
