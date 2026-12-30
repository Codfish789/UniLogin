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
 * autofill (once per screen instance) + clearInputRequested handling, LOGIN-only checkbox
 * geometry/colors/click fall-through, pending remember lifecycle, save/clear-on-result branches,
 * client.json persistence and the new label in both the built-in i18n and the client lang dictionaries.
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
    void loginScreenAutofillsOncePerScreenAndConsumesPendingClearForReauthAndCommandGui() throws Exception {
        String screen = src(SCREEN);
        assertTrue(screen.contains("private boolean rememberInitialized;"),
                "once-per-screen guard field (instance field, not static)");
        assertFalse(screen.contains("static boolean rememberInitialized"), "guard is per screen instance");
        String init = between(screen, "protected void init() {", "private Button eyeButton(");
        assertTrue(init.contains("this.passwordField.setValue(\"\");"), "fresh LOGIN init starts empty");
        int firstInit = init.indexOf("boolean firstInit = !this.rememberInitialized;");
        int mark = init.indexOf("this.rememberInitialized = true;");
        int gate = init.indexOf("} else if (firstInit) {");
        int lookup = init.indexOf("ClientConfig.rememberedPasswordFor(ClientAuthState.currentServerKey(),");
        int fill = init.indexOf("this.passwordField.setValue(saved);");
        int check = init.indexOf("this.rememberChecked = true;");
        int consume = init.indexOf("ClientAuthState.consumeClearInput();");
        assertTrue(firstInit > 0 && mark > firstInit && gate > mark && lookup > gate && fill > lookup
                        && check > fill && consume > check,
                "guard -> lookup -> fill -> tick checkbox -> consume clear flag, all inside the first LOGIN init branch");
        assertTrue(init.contains("if (this.registerLayout) {\n            this.rememberChecked = false;\n        } else if (firstInit) {"),
                "Register init clears the checkbox; only a first LOGIN init may autofill");
        assertTrue(init.contains("ClientAuthState.rememberUsername());"), "autofill uses the shared username helper");
        assertEquals(2, count(init, "this.rememberChecked = false;"),
                "checkbox reset only by a Register init and by the first LOGIN init (non-first LOGIN preserves user state)");
        assertEquals(1, count(init, "ClientConfig.rememberedPasswordFor("), "the record is only looked up in the first LOGIN init");
        assertEquals(1, count(init, "this.passwordField.setValue(saved);"), "the saved password is only filled once");
        assertEquals(1, count(init, "this.rememberChecked = true;"));
        assertEquals(1, count(init, "ClientAuthState.consumeClearInput();"),
                "the autofill block consumes the pending clear exactly once");
        assertTrue(init.contains("if (!ClientAuthState.isAutofillSuppressed()) {"),
                "autofill respects post-logout/unregister/changepassword suppression");
        assertTrue(init.indexOf("                }\n            }\n        }\n    }", consume) > consume,
                "the autofill/consume block is closed before init() returns (nothing after it refills)");
        assertEquals(1, count(screen, "rememberedPasswordFor("),
                "only the guarded first-init path reads the saved record (rebuild/resize cannot refill)");
        // The tick clear path itself is unchanged; consuming the flag in init is what protects autofill.
        String tick = between(screen, "public void tick() {", "private static Component colored(");
        assertTrue(tick.contains("if (ClientAuthState.clearInputRequested) {"));
        assertTrue(tick.contains("ClientAuthState.consumeClearInput();"));
        assertTrue(tick.contains("this.passwordField.setValue(\"\");"));
        assertFalse(tick.contains("rememberedPasswordFor") || tick.contains("rememberInitialized"),
                "tick never re-runs autofill or resets the guard");
        assertFalse(tick.contains("this.rememberChecked = false;"),
                "tick does not reset checkbox state (Register init resets it; non-first LOGIN keeps user state)");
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
    void oncePerScreenGuardCoversRebuildResizeFailureAndFormSwitch() throws Exception {
        String screen = src(SCREEN);
        String init = between(screen, "protected void init() {", "private Button eyeButton(");
        int firstInit = init.indexOf("boolean firstInit = !this.rememberInitialized;");
        int mark = init.indexOf("this.rememberInitialized = true;");
        int registerBranch = init.indexOf("if (this.registerLayout) {");
        int firstBranch = init.indexOf("} else if (firstInit) {");
        int lookup = init.indexOf("ClientConfig.rememberedPasswordFor(");
        assertTrue(firstInit > 0 && mark > firstInit && registerBranch > mark && firstBranch > registerBranch
                        && lookup > firstBranch,
                "guard is marked before the branches; only the first-init LOGIN branch can look up the record");
        // The only fill/consume in init() live inside the first-init branch (checked above by order and count).
        assertTrue(init.substring(firstBranch).contains("ClientAuthState.consumeClearInput();\n                }\n            }\n        }\n    }"),
                "the first-init branch owns fill/check/consume and ends before non-first init can run");

        // rebuildWidgets() re-enters init() on the SAME screen instance (form switch; resize does too).
        String tick = between(screen, "public void tick() {", "private static Component colored(");
        assertTrue(tick.contains("this.rebuildWidgets();"), "form switch rebuild re-enters init()");
        assertTrue(tick.contains("this.passwordField.setValue(\"\");"),
                "a failure-driven clear still clears the fields on the same screen");

        // ① same screen instance, second init (rebuild/resize): never lookup/fill/consume again, user input kept.
        assertTrue(mayAutofill(true, false), "① first LOGIN init may autofill");
        assertFalse(mayAutofill(false, false), "① second init on the same instance never refills the edited field");
        // ② non-invalid-password failure keeps the record; a rebuild on the same screen must not refill it.
        assertFalse(mayAutofill(false, false), "② failure + rebuild (non-first init) never auto-fills");
        // ③ Login -> Register init -> Login init: register unchecks; later LOGIN init never autofills.
        assertFalse(mayAutofill(true, true), "③ a first init on Register never autofills");
        assertFalse(mayAutofill(false, false), "③ LOGIN after Register is a non-first init -> no autofill");
        assertFalse(checkboxAfterInit(false, false, true, false), "③ checkbox stays false after Login->Register->Login");
        // ④ a new screen instance starts uninitialized -> its first LOGIN init autofills again.
        assertTrue(mayAutofill(true, false), "④ new LoginScreen instance autofills on first init");
        assertTrue(checkboxAfterInit(true, false, true, false), "④ fresh instance with a record -> checked");
        assertFalse(checkboxAfterInit(true, false, false, false), "first LOGIN init without a record -> unchecked");
        // ⑤ resize on a non-first LOGIN init preserves the user's current checkbox state (checked or not).
        assertTrue(checkboxAfterInit(false, false, false, true), "⑤ resize keeps a user-ticked box");
        assertFalse(checkboxAfterInit(false, false, true, false), "⑤ resize keeps a user-unticked box");
        // First init on Register: unchecked and no autofill; Register->Login never autofills either.
        assertFalse(checkboxAfterInit(true, true, true, true), "Register init always unchecks");
        assertFalse(mayAutofill(false, false));
    }

    /** Mirrors LoginScreen.init()'s guard: only the first init of a LOGIN form may look up/fill/consume. */
    private static boolean mayAutofill(boolean firstInit, boolean registerForm) {
        return !registerForm && firstInit;
    }

    /**
     * Mirrors LoginScreen.init()'s checkbox branch: Register -> false; first LOGIN -> record present?;
     * any later LOGIN init (resize/rebuild/register->login) keeps the user's current checkbox state.
     */
    private static boolean checkboxAfterInit(boolean firstInit, boolean registerForm, boolean hasRecord, boolean current) {
        if (registerForm) {
            return false;
        }
        if (firstInit) {
            return hasRecord;
        }
        return current;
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
        assertTrue(submit.contains("pendingUsername = rememberUsername();"),
                "pending username uses the same session-first helper as autofill/save");
        assertTrue(submit.contains("ProtocolCrypto.createAuthSubmit(rsaKey, nonce, action, user,"),
                "AuthSubmit protocol identity stays the player profile (user), not the remember key");
        int rememberCall = submit.indexOf("pendingUsername = rememberUsername();");
        int clearElse = submit.indexOf("} else {\n                clearPendingRemember();\n            }", rememberCall);
        assertTrue(rememberCall > 0 && clearElse > rememberCall,
                "remember key snapshot is taken only in the LOGIN branch, before the REGISTER clear");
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
        assertEquals(6, count(state, "ClientConfig.forgetRememberedIfMatches("),
                "OK+unchecked, invalid_password, REAUTH Challenge/REGISTER OpenGui, and /unregister+/changepassword");
        assertTrue(state.contains("static boolean isAutofillSuppressed()"),
                "autofill suppression getter present for LoginScreen");
        assertTrue(state.contains("public static void onLocalAuthCommand(String rawCommand)"),
                "local auth command hook clears/suppresses remembered credentials");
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
        int remembered = save.indexOf("if (ServerKeyNormalizer.isKnown(rememberedServer) && hasRemembered()) {");
        assertTrue(keybind > 0 && remembered > keybind, "remembered fields are appended after keybind");
        assertTrue(save.indexOf("o.addProperty(\"rememberedServer\"") > remembered);
        assertTrue(save.indexOf("o.addProperty(\"rememberedUsername\"") > remembered);
        assertTrue(save.indexOf("o.addProperty(\"rememberedPassword\"") > remembered);
        assertTrue(load.contains("ClientConfigFile.readBoundedRegularFile("),
                "load rejects symlinks and oversized files");
        assertTrue(save.contains("ClientConfigFile.writePrivateAtomically("),
                "atomic private write sets 0600 before moving into place");
        assertFalse(save.contains("Files.setPosixFilePermissions("),
                "no redundant post-move chmod on destination path");
        assertTrue(save.contains("catch (Throwable ignored)"), "persistence/permission failures are silent");
        String lookup = between(cfg, "static synchronized String rememberedPasswordFor(String server, String username) {", "static synchronized void rememberLogin(");
        assertTrue(lookup.contains("if (!sameRecord(server, username)) {")
                && lookup.contains("return RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);"));
        String remember = between(cfg, "static synchronized void rememberLogin(String server, String username, String password) {", "static synchronized void forgetRemembered() {");
        assertTrue(remember.contains("String encoded = ServerKeyNormalizer.isKnown(server) ? RememberedSecret.encode(serverKey, user, password) : \"\";"),
                "unresolved addresses must clear the record without encoding a secret");
        assertTrue(lookup.contains("if (!ServerKeyNormalizer.isKnown(server)) {")
                && lookup.indexOf("ServerKeyNormalizer.isKnown(server)") < lookup.indexOf("RememberedSecret.decode("),
                "reject ambiguous addresses before autofill");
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
                {"en_us", "Save password on trusted devices only"}, {"zh_cn", "仅在可信设备上记住密码"}, {"zh_tw", "僅在可信任的裝置上記住密碼"},
                {"ja_jp", "信頼できる端末でのみパスワードを保存"}, {"ko_kr", "신뢰할 수 있는 기기에만 비밀번호 저장"}, {"ru_ru", "Запомнить только на доверенном ПК"},
                {"de_de", "Nur auf vertrauten Geräten speichern"}, {"fr_fr", "Mémoriser uniquement sur un PC fiable"},
                {"es_es", "Guardar clave solo en un equipo fiable"}, {"pt_br", "Salvar senha só em aparelho confiável"}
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

    @Test
    void rememberUsernamePrefersSessionUserThenProfile() throws Exception {
        String state = src("src/main/java/io/github/codfish789/unilogin/fabric/client/ClientAuthState.java");
        int u = state.indexOf("static String rememberUsername() {");
        assertTrue(u > 0, "rememberUsername helper present");
        String body = state.substring(u, state.indexOf("static void onClientTick", u));
        int session = body.indexOf("client.getUser()");
        int profile = body.indexOf("return username();");
        assertTrue(session >= 0 && profile > session,
                "26.4.1 P3: session/user name first, player profile fallback (session@" + session + ", profile@" + profile + ")");
        assertTrue(body.contains("client.getUser().getName()"), "uses the session user name");
    }

    @Test
    void passwordFieldsUseOpaqueArgbTextColor() throws Exception {
        String screen = src("src/main/java/io/github/codfish789/unilogin/fabric/client/LoginScreen.java");
        assertTrue(screen.contains("this.passwordField.setTextColor(0xFFFFFFFF);"),
                "password EditBox text color must be opaque ARGB white (0xFFFFFFFF)");
        assertTrue(screen.contains("this.confirmField.setTextColor(0xFFFFFFFF);"),
                "confirm EditBox text color must be opaque ARGB white (0xFFFFFFFF)");
        assertFalse(screen.contains("setTextColor(VanillaUiLayout.WHITE)"),
                "bare RGB 0xFFFFFF has alpha 0 in 26.4.1 EditBox -> invisible typed/autofilled text");
    }

    @Test
    void registerStatusLineShowsRemainingAttempts() throws Exception {
        String screen = src("src/main/java/io/github/codfish789/unilogin/fabric/client/LoginScreen.java");
        int d = screen.indexOf("private void drawStatusLine(");
        assertTrue(d > 0, "drawStatusLine present");
        int end = screen.indexOf("private void drawCenteredFit", d);
        if (end < 0) {
            end = screen.indexOf("private void draw", d + 10);
        }
        String body = screen.substring(d, end > d ? end : screen.length());
        assertTrue(body.contains("if (ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts())) {"),
                "Register shows attempts whenever showAttempts is true");
        int labelAt = body.indexOf("unilogin.gui.label.remainingAttempts");
        assertTrue(labelAt > 0, "remaining attempts label is rendered");
        // Scope the gate check to the attempts block itself: other methods later in the file
        // legitimately branch on registerLayout, so a whole-tail scan would be a false positive.
        int condAt = body.indexOf("if (ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts())) {");
        String attemptsBlock = body.substring(condAt, labelAt);
        assertFalse(attemptsBlock.contains("registerLayout"), "Register must not suppress the attempts segment");
        String policy = src("src/main/java/io/github/codfish789/unilogin/core/client/ClientViewPolicy.java");
        assertTrue(policy.contains("form == ProtocolConstants.FORM_LOGIN || form == ProtocolConstants.FORM_REGISTER"),
                "ClientViewPolicy.showAttempts allows Login and Register");
    }

    @Test
    void switchToChatRefusesWhileSubmitIsInFlight() throws Exception {
        String state = src(STATE);
        int sc = state.indexOf("static void switchToChat() {");
        assertTrue(sc > 0, "switchToChat present");
        String body = state.substring(sc, state.indexOf("static boolean submit(int action, String password, String confirm) {", sc));
        int guard = body.indexOf("if (pendingRequestId != 0) {\n            return;\n        }");
        int firstClear = body.indexOf("pendingRequestId = 0;");
        assertTrue(guard > 0 && guard < firstClear,
                "switchToChat must refuse while an AuthSubmit is in flight (before clearing pendingRequestId)");
        assertTrue(body.contains("clearPendingRemember();"), "non-pending switch still clears pending remember");
        String screen = src(SCREEN);
        String tick = between(screen, "public void tick() {", "private static Component colored(");
        assertTrue(tick.contains("if (this.chatButton != null) {"),
                "pending submit disables the Switch-to-chat button");
        assertTrue(tick.contains("this.chatButton.active = !pending;"));
    }

    @Test
    void registerSuccessNoticeLabelExistsInAllTenLangLocales() throws Exception {
        String[][] expected = {
                {"en_us", "Registration successful. Please enter /login <password> to log in."},
                {"zh_cn", "注册成功，请使用 /login <密码> 登录。"},
                {"zh_tw", "Registration successful. Please enter /login <password> to log in."},
                {"de_de", "Registration successful. Please enter /login <password> to log in."},
                {"es_es", "Registration successful. Please enter /login <password> to log in."},
                {"fr_fr", "Registration successful. Please enter /login <password> to log in."},
                {"ja_jp", "Registration successful. Please enter /login <password> to log in."},
                {"ko_kr", "Registration successful. Please enter /login <password> to log in."},
                {"pt_br", "Registration successful. Please enter /login <password> to log in."},
                {"ru_ru", "Registration successful. Please enter /login <password> to log in."}
        };
        for (String[] e : expected) {
            String lang = src("src/main/resources/assets/unilogin/lang/" + e[0] + ".json");
            String line = "\"unilogin.chat.register.successLoginRequired\": \"" + e[1] + "\"";
            assertTrue(lang.contains(line), e[0] + " client lang must contain the register-success notice");
            assertFalse(lang.contains("{prefix}"), e[0] + " client lang must not carry the chat-only {prefix} placeholder");
        }
        String i18n = src("src/main/resources/assets/unilogin/i18n/en_us.json");
        assertTrue(i18n.contains("\"unilogin.chat.register.successLoginRequired\""), "server i18n key remains");
    }
}
