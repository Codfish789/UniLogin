package io.github.codfish789.unilogin.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.client.RememberBox;
import io.github.codfish789.unilogin.core.client.UiTheme;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * REMEMBER_PASSWORD_SPEC §4/§6.3/§6.4 for 1.13.2-Fabric (old GuiUniLogin / ClientState /
 * ClientConfig / UiTheme architecture): Login-form checkbox layout constants, RememberBox
 * geometry, source pins for GuiUniLogin (autofill once, submit flag, mouseClicked order, Login-only
 * rendering), ClientState (pending remember lifecycle, matched-result save/forget, invalid-password
 * forget, no auto-login) and ClientConfig (v1 storage API), plus the 10-locale label.
 */
class RememberPasswordWiringTest {
    private static final String GUI = "src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java";
    private static final String STATE = "src/main/java/io/github/codfish789/unilogin/client/ClientState.java";
    private static final String CONFIG = "src/main/java/io/github/codfish789/unilogin/client/ClientConfig.java";

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void layoutConstantsMatchSpec() throws Exception {
        assertEquals(124, UiTheme.LOGIN_REMEMBER_Y, "new remember row");
        assertEquals(138, UiTheme.LOGIN_INFO_Y, "info/error row moved down");
        assertEquals(150, UiTheme.LOGIN_PRIMARY_Y, "login primary button moved down");
        assertEquals(178, UiTheme.LOGIN_SECONDARY_Y, "login secondary row moved down");
        assertEquals(207, UiTheme.STATUS_Y, "status row unchanged");
        assertEquals(22, UiTheme.TITLE_Y);
        assertEquals(88, UiTheme.LOGIN_LABEL_Y);
        assertEquals(98, UiTheme.LOGIN_INPUT_Y);
        // Register layout is completely unchanged.
        assertEquals(62, UiTheme.REGISTER_LABEL1_Y);
        assertEquals(72, UiTheme.REGISTER_INPUT1_Y);
        assertEquals(97, UiTheme.REGISTER_LABEL2_Y);
        assertEquals(107, UiTheme.REGISTER_INPUT2_Y);
        assertEquals(131, UiTheme.REGISTER_RULES_Y);
        assertEquals(154, UiTheme.REGISTER_PRIMARY_Y);
        assertEquals(182, UiTheme.REGISTER_SECONDARY_Y);
        assertEquals(240, UiTheme.BASE_HEIGHT);
        assertEquals(0, UiTheme.verticalOffset(240));
        // Row geometry invariants for the 427x240 reference canvas.
        assertTrue(UiTheme.TITLE_Y + 9 <= UiTheme.LOGIN_LABEL_Y);
        assertTrue(UiTheme.LOGIN_LABEL_Y + 9 <= UiTheme.LOGIN_INPUT_Y);
        assertTrue(UiTheme.LOGIN_INPUT_Y + 20 <= UiTheme.LOGIN_REMEMBER_Y);
        assertTrue(UiTheme.LOGIN_REMEMBER_Y + 12 <= UiTheme.LOGIN_INFO_Y);
        assertTrue(UiTheme.LOGIN_INFO_Y + 9 <= UiTheme.LOGIN_PRIMARY_Y);
        assertTrue(UiTheme.LOGIN_PRIMARY_Y + UiTheme.BUTTON_H + 4 <= UiTheme.LOGIN_SECONDARY_Y);
        assertTrue(UiTheme.LOGIN_SECONDARY_Y + UiTheme.BUTTON_H <= UiTheme.STATUS_Y);
        assertTrue(UiTheme.STATUS_Y + 9 <= UiTheme.BASE_HEIGHT);
        // Palette used by the checkbox.
        assertEquals(0xFFFFFF, UiTheme.WHITE);
        assertEquals(0xAAAAAA, UiTheme.MUTED);
        assertEquals(0xFFAA00, UiTheme.GOLD);
        String theme = src("src/main/java/io/github/codfish789/unilogin/core/client/UiTheme.java");
        assertTrue(theme.contains("public static final int LOGIN_REMEMBER_Y = 124;"));
        assertTrue(theme.contains("public static final int LOGIN_INFO_Y = 138;"));
        assertTrue(theme.contains("public static final int LOGIN_PRIMARY_Y = 150;"));
        assertTrue(theme.contains("public static final int LOGIN_SECONDARY_Y = 178;"));
    }

    @Test
    void rememberBoxGeometryMatchesSpec() {
        assertEquals(10, RememberBox.SIZE);
        assertEquals(14, RememberBox.LABEL_DX);
        assertEquals(1, RememberBox.LABEL_DY);
        int[][] expected = {{2, 5, 4, 7}, {3, 6, 5, 8}, {5, 4, 7, 6}, {6, 3, 8, 5}, {7, 2, 9, 4}};
        assertEquals(5, RememberBox.CHECK_RECTS.length, "five 2px gold check rectangles");
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals(expected[i], RememberBox.CHECK_RECTS[i], "check rect " + i);
        }
        int boxX = 94;
        int rememberY = 60 + 124;
        int labelW = 85;
        assertEquals(boxX + 14 + labelW + 4, RememberBox.hitRight(boxX, labelW));
        assertTrue(RememberBox.hit(boxX, rememberY - 1, boxX, rememberY, labelW), "top-left inclusive");
        assertTrue(RememberBox.hit(boxX + 14 + labelW + 4, rememberY + 12, boxX, rememberY, labelW), "bottom-right inclusive");
        assertFalse(RememberBox.hit(boxX - 1, rememberY, boxX, rememberY, labelW), "left of box");
        assertFalse(RememberBox.hit(boxX, rememberY - 2, boxX, rememberY, labelW), "above hit area");
        assertFalse(RememberBox.hit(boxX, rememberY + 13, boxX, rememberY, labelW), "below hit area");
        assertFalse(RememberBox.hit(boxX + 14 + labelW + 5, rememberY, boxX, rememberY, labelW), "right of hit area");
    }

    @Test
    void guiAutofillsOnceOnNewLoginScreenAndPassesRememberFlag() throws Exception {
        String gui = src(GUI);
        assertTrue(gui.contains("import io.github.codfish789.unilogin.core.client.RememberBox;"));
        assertTrue(gui.contains("this.rememberY = this.offset + UiTheme.LOGIN_REMEMBER_Y;"), "login remember row");
        assertTrue(gui.contains("this.rememberY = 0; // Register: no remember checkbox"), "register has no remember row");
        int init = gui.indexOf("protected void init() {");
        assertTrue(init > 0);
        String initBody = gui.substring(init, gui.indexOf("private void rebuildFields", init));
        assertTrue(initBody.contains("if (!this.rememberInitialized) {"), "autofill only once per screen creation");
        assertTrue(initBody.contains("this.rememberInitialized = true;"));
        assertTrue(initBody.contains("if (!this.registerForm && this.passwordBox != null) {"), "autofill only on LOGIN form");
        assertTrue(initBody.contains("String saved = ClientConfig.rememberedPasswordFor(ClientState.rememberServerKey(),"));
        assertTrue(initBody.contains("ClientState.rememberUsername());"));
        int rebuild = initBody.indexOf("this.rebuildFields(keepPw);");
        int saved = initBody.indexOf("String saved = ClientConfig.rememberedPasswordFor");
        int setText = initBody.indexOf("this.passwordBox.setText(saved);");
        int cursor = initBody.indexOf("this.passwordBox.setCursor(saved.length());");
        int checked = initBody.indexOf("this.rememberChecked = true;");
        assertTrue(rebuild >= 0 && saved > rebuild && setText > saved && checked > setText,
                "autofill runs after field creation/focus and sets password + checkbox");
        assertTrue(cursor > setText, "cursor placed at end of autofilled password");
        assertTrue(initBody.contains("this.rememberChecked = false;"), "no record / Register -> unchecked");
        // No clearInputRequested flag exists in 1.13.2; the only normal tick clear is on errorKey, so
        // autofill is not wiped by a stale clear flag. Focus stays on the password box (rebuildFields).
        assertTrue(gui.contains("this.passwordBox.setFocused(true);"), "password focus unchanged");

        assertTrue(gui.contains("ClientState.submit(this.registerForm, pw, confirm, !this.registerForm && this.rememberChecked);"),
                "submit passes the Login-only checkbox flag");
        int rebuildKeep = gui.indexOf("private void rebuildKeepingPassword() {");
        String rebuildBody = gui.substring(rebuildKeep, gui.indexOf("private boolean canSubmit()", rebuildKeep));
        assertTrue(rebuildBody.contains("this.rememberChecked = false;"), "form switch resets checkbox (no refill)");
        assertTrue(rebuildBody.contains("this.rebuildFields(keep);"), "form switch keeps typed password");
        // Click handling: existing fields/buttons handled first, then an unhandled left click in the
        // Login-only checkbox hit area toggles and consumes; everything else falls through to super.
        int mouse = gui.indexOf("public boolean mouseClicked(double mouseX, double mouseY, int button) {");
        assertTrue(mouse > 0, "existing mouseClicked override present");
        String mouseBody = gui.substring(mouse, gui.indexOf("public boolean keyPressed(", mouse));
        int inConfirm = mouseBody.indexOf("if (inConfirm && this.confirmBox != null) {");
        int hit = mouseBody.indexOf("RememberBox.hit(mx, my, this.contentX, this.rememberY,");
        int toggle = mouseBody.indexOf("this.rememberChecked = !this.rememberChecked;");
        int superClick = mouseBody.indexOf("return super.mouseClicked(mouseX, mouseY, button);");
        assertTrue(inConfirm >= 0 && hit > inConfirm && toggle > hit && superClick > toggle,
                "field clicks first, then checkbox hit toggles/returns true, then super for other clicks");
        assertTrue(mouseBody.contains("button == 0 && !this.registerForm"), "left click, Login form only");
        assertFalse(gui.contains("unilogin.gui.checkbox.rememberPassword\"), b ->"),
                "checkbox is not a ButtonWidget / not in Tab focus order");
        // autofill never logs the password
        assertFalse(gui.contains("rememberedPasswordFor") && gui.contains("LOG.info(\"UniLogin client: Challenge received"),
                "sanity");
    }

    @Test
    void guiDrawsCheckboxOnlyOnLoginWithExactPaletteAndGeometry() throws Exception {
        String gui = src(GUI);
        int draw = gui.indexOf("private void drawRememberBox(int mouseX, int mouseY) {");
        assertTrue(draw > 0, "drawRememberBox helper present");
        String body = gui.substring(draw, gui.indexOf("public boolean mouseClicked(", draw));
        assertTrue(body.contains("if (this.registerForm || this.textRenderer == null) {"), "Register draws nothing");
        assertTrue(body.contains("int labelWidth = this.textRenderer.getStringWidth(ClientState.text(\"unilogin.gui.checkbox.rememberPassword\"));"));
        assertTrue(body.contains("boolean hover = RememberBox.hit(mouseX, mouseY, this.contentX, this.rememberY, labelWidth);"));
        assertTrue(body.contains("int border = 0xFF000000 | (hover ? UiTheme.WHITE : UiTheme.MUTED);"),
                "border #AAAAAA, white on hover");
        assertTrue(body.contains("fill(this.contentX, this.rememberY, this.contentX + RememberBox.SIZE, this.rememberY + RememberBox.SIZE, border);"),
                "10x10 border fill");
        assertTrue(body.contains("fill(this.contentX + 1, this.rememberY + 1, this.contentX + RememberBox.SIZE - 1,")
                        && body.contains("this.rememberY + RememberBox.SIZE - 1, 0xFF000000);"), "black interior fill");
        assertTrue(body.contains("if (this.rememberChecked) {"), "check drawn only when checked");
        assertTrue(body.contains("for (int[] r : RememberBox.CHECK_RECTS) {"), "five gold rects from RememberBox");
        assertTrue(body.contains("0xFF000000 | UiTheme.GOLD"), "gold #FFAA00 check");
        assertTrue(body.contains("this.contentX + RememberBox.LABEL_DX, this.rememberY + RememberBox.LABEL_DY, 0xFF000000 | labelColor);"),
                "label at boxX+14, rememberY+1 with shadow");
        assertTrue(body.contains("int labelColor = (this.rememberChecked || hover) ? UiTheme.WHITE : UiTheme.MUTED;"),
                "label white when checked/hover else #AAAAAA");
        int render = gui.indexOf("public void render(int mouseX, int mouseY, float partialTicks) {");
        String renderBody = gui.substring(render, gui.indexOf("private void drawRememberBox", render));
        assertTrue(renderBody.contains("if (!this.registerForm) {\n            this.drawRememberBox(mouseX, mouseY);\n        }"),
                "checkbox drawn only on Login form");
    }

    @Test
    void clientStatePendingRememberLifecycleAndResultRulesAreWired() throws Exception {
        String state = src(STATE);
        assertTrue(state.contains("public static volatile int pendingAction;")
                && state.contains("public static volatile boolean pendingRemember;")
                && state.contains("public static volatile String pendingPassword;")
                && state.contains("public static volatile String pendingServer;")
                && state.contains("public static volatile String pendingUsername;"), "pending remember fields");
        assertTrue(state.contains("private static void clearPendingRemember() {"), "pending clear helper");
        // Old 3-arg signature stays compatible and means remember=false.
        assertTrue(state.contains("public static String submit(boolean register, String password, String confirm) {\n"
                + "        return submit(register, password, confirm, false);\n    }"), "legacy submit delegates with remember=false");
        assertTrue(state.contains("public static String submit(boolean register, String password, String confirm, boolean remember) {"));
        int sub = state.indexOf("public static String submit(boolean register, String password, String confirm, boolean remember) {");
        String subBody = state.substring(sub, state.indexOf("public static void sendModeSwitch", sub));
        assertTrue(subBody.contains("if (pendingId != 0) {\n            return \"unilogin.gui.error.submitting\";\n        }\n"
                + "        pendingAction = 0;\n        clearPendingRemember();"), "local pre-checks clear pending remember");
        int snapshot = subBody.indexOf("pendingAction = action;");
        assertTrue(snapshot > 0, "pendingAction set on successful send");
        String snapshotBlock = subBody.substring(snapshot, subBody.indexOf("Arrays.fill(built.aesKey", snapshot));
        assertTrue(snapshotBlock.contains("if (!register) {"));
        assertTrue(snapshotBlock.contains("pendingRemember = remember;"));
        assertTrue(snapshotBlock.contains("pendingPassword = password;"));
        assertTrue(snapshotBlock.contains("pendingServer = rememberServerKey();"));
        assertTrue(snapshotBlock.contains("pendingUsername = rememberUsername();"));
        assertTrue(subBody.contains("} catch (Throwable t) {\n            pendingId = 0;\n            pendingAction = 0;\n            clearPendingRemember();"),
                "send failure clears pending");

        // onAuthResult: capture only for a matched (rid != 0 == pendingId) request; activeOk never acts.
        int res = state.indexOf("private static void onAuthResult(Messages.AuthResult ar) {");
        String resBody = state.substring(res, state.indexOf("private static void onKick", res));
        int guard = resBody.indexOf("if (rid == 0 && !proactiveOk) {");
        int matched = resBody.indexOf("boolean matchedPending = rid != 0 && rid == pendingId;");
        assertTrue(guard > 0 && matched > guard, "capture after the proactive/stale guards");
        assertTrue(resBody.contains("int resultAction = matchedPending ? pendingAction : 0;"));
        assertTrue(resBody.contains("boolean resultRemember = matchedPending && pendingRemember;"));
        assertTrue(resBody.contains("String resultPassword = matchedPending ? pendingPassword : null;"));
        assertTrue(resBody.contains("String resultServer = matchedPending ? pendingServer : null;"));
        assertTrue(resBody.contains("String resultUsername = matchedPending ? pendingUsername : null;"));
        assertTrue(resBody.contains("if (ar.authMethod >= 1 && ar.authMethod <= 4\n"
                + "                    && resultAction == Protocol.ACTION_LOGIN && resultServer != null && resultUsername != null) {\n"
                + "                if (resultRemember && resultPassword != null) {\n"
                + "                    ClientConfig.rememberLogin(resultServer, resultUsername, resultPassword);\n"
                + "                } else {\n"
                + "                    ClientConfig.forgetRememberedIfMatches(resultServer, resultUsername);\n"
                + "                }\n"
                + "            }"), "OK: remember when ticked, else forget matching record");
        assertTrue(resBody.contains("if (ar.code == ResultCode.ERR_INVALID_PASSWORD && resultAction == Protocol.ACTION_LOGIN\n"
                + "                && resultServer != null && resultUsername != null) {\n"
                + "            // REMEMBER_PASSWORD_SPEC §3.2 security rule: a wrong password always forgets the\n"
                + "            // matching remembered record (ticked or not) so a stale password is not refilled.\n"
                + "            ClientConfig.forgetRememberedIfMatches(resultServer, resultUsername);\n"
                + "        }"), "ERR_INVALID_PASSWORD forgets matching record regardless of tick");
        // pending cleared on reset/onChallenge/onKick/onError/incompatible/sendModeSwitch/timeout.
        int clears = state.split("clearPendingRemember\\(\\);", -1).length - 1;
        assertTrue(clears >= 9, "pending remember cleared on all pending reset paths, count=" + clears);
        int reset = state.indexOf("public static void reset() {");
        assertTrue(state.substring(reset, state.indexOf("public static String locale()", reset)).contains("clearPendingRemember();"),
                "reset clears pending remember");
        int challenge = state.indexOf("private static void onChallenge(Messages.Challenge c) {");
        assertTrue(state.substring(challenge, state.indexOf("private static void onModeState", challenge)).contains("clearPendingRemember();"),
                "onChallenge clears pending remember");
        int kick = state.indexOf("private static void onKick(Messages.Kick kick) {");
        assertTrue(state.substring(kick, state.indexOf("private static void onError", kick)).contains("clearPendingRemember();"),
                "kick clears pending remember");
        int tick = state.indexOf("public static void tick() {");
        String tickBody = state.substring(tick);
        assertTrue(tickBody.contains("clearPendingRemember();"), "wait timeout clears pending remember");
        // No auto-login/auto-submit was added: the screen still submits only via attemptSubmit/Enter.
        assertTrue(src(GUI).contains("ClientState.submit(this.registerForm, pw, confirm, !this.registerForm && this.rememberChecked);"));
        assertFalse(state.contains("rememberedPasswordFor("), "ClientState never reads the saved password (autofill lives in the screen)");
    }

    @Test
    void serverKeyAndUsernameUseTheSameNormalizationForAutofillAndSave() throws Exception {
        String state = src(STATE);
        int key = state.indexOf("public static String rememberServerKey() {");
        assertTrue(key > 0, "rememberServerKey helper present");
        String keyBody = state.substring(key, state.indexOf("public static String rememberUsername() {", key));
        assertTrue(keyBody.contains("client.getCurrentServerEntry()"), "current server entry address");
        assertTrue(keyBody.contains("entry.address.trim().toLowerCase(Locale.ROOT)"), "lowercase normalized key");
        assertTrue(keyBody.contains("if (client.isInSingleplayer()) {\n                return \"local\";"), "singleplayer -> local");
        assertTrue(keyBody.contains("return \"unknown\";"), "no entry -> unknown");
        int user = state.indexOf("public static String rememberUsername() {");
        String userBody = state.substring(user, state.indexOf("public static boolean isAuthenticated()", user));
        assertTrue(userBody.contains("client.getSession().getUsername()"), "session username");
        assertTrue(userBody.contains("client.player.getGameProfile().getName()"), "player profile fallback");
        // Autofill (GuiUniLogin) and snapshot (submit) both call these helpers.
        assertTrue(src(GUI).contains("ClientConfig.rememberedPasswordFor(ClientState.rememberServerKey(),"));
        assertTrue(src(GUI).contains("ClientState.rememberUsername());"));
        assertTrue(state.contains("pendingServer = rememberServerKey();"));
        assertTrue(state.contains("pendingUsername = rememberUsername();"));
    }

    @Test
    void clientConfigApiStoresObfuscatedRecordAfterKeybindWithPosixBestEffort() throws Exception {
        String cfg = src(CONFIG);
        assertTrue(cfg.contains("obfuscated, not encrypted") && cfg.contains("Do not use \"remember password\" on a shared computer"),
                "updated credential comment + security note");
        assertTrue(cfg.contains("public static synchronized String rememberedPasswordFor(String server, String username) {"));
        assertTrue(cfg.contains("public static synchronized void rememberLogin(String server, String username, String password) {"));
        assertTrue(cfg.contains("public static synchronized void forgetRemembered() {"));
        assertTrue(cfg.contains("public static synchronized void forgetRememberedIfMatches(String server, String username) {"));
        assertTrue(cfg.contains("String key = ServerKeyNormalizer.normalize(server);"), "canonical IDNA server key");
        assertTrue(cfg.contains("RememberedSecret.encode(key, username, password)"), "encodes canonical key via RememberedSecret");
        assertTrue(cfg.contains("RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword)"));
        assertTrue(cfg.contains("if (encoded.isEmpty()) {\n            clearRememberedFields();\n            save();\n            return;\n        }"),
                "empty encode == forget");
        int save = cfg.indexOf("public static synchronized void save() {");
        String saveBody = cfg.substring(save);
        int keybind = saveBody.indexOf("o.addProperty(\"keybind\"");
        int rs = saveBody.indexOf("o.addProperty(\"rememberedServer\"");
        int ru = saveBody.indexOf("o.addProperty(\"rememberedUsername\"");
        int rp = saveBody.indexOf("o.addProperty(\"rememberedPassword\"");
        assertTrue(keybind > 0 && keybind < rs && rs < ru && ru < rp, "remembered fields written after keybind");
        assertTrue(saveBody.indexOf("if (isRecordPresent()) {") < rs, "only written when a record exists");
        assertTrue(saveBody.contains("ClientConfigFile.writePrivateAtomically("),
                "atomic private write (POSIX 0600 on temp file before move)");
        assertFalse(saveBody.contains("Files.setPosixFilePermissions(f,"),
                "M-04: no post-move setPosixFilePermissions on destination path");
        assertTrue(cfg.contains("static volatile Path fileOverride;"), "package-visible test path hook");
        int load = cfg.indexOf("public static synchronized void load() {");
        String loadBody = cfg.substring(load, cfg.indexOf("public static synchronized void save()", load));
        assertTrue(loadBody.indexOf("rememberedServer = null;") < loadBody.indexOf("Path f = file();"),
                "load resets remembered fields");
    }

    @Test
    void allTenLocalesHaveTheRememberPasswordLabelWithoutPlaceholders() throws Exception {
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
            String json = src("src/main/resources/assets/unilogin/i18n/" + e.getKey() + ".json");
            String key = "\"unilogin.gui.checkbox.rememberPassword\": \"" + e.getValue() + "\"";
            assertTrue(json.contains(key), e.getKey() + " missing exact label: " + key);
            int at = json.indexOf("\"unilogin.gui.checkbox.rememberPassword\"");
            int lineEnd = json.indexOf('\n', at);
            String line = json.substring(at, lineEnd < 0 ? json.length() : lineEnd);
            assertFalse(line.contains("{") || line.contains("}"), e.getKey() + " label must have no placeholders: " + line);
        }
    }
}
