package io.github.codfish789.unilogin.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.codfish789.unilogin.core.client.RememberBox;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * REMEMBER_PASSWORD_SPEC §4/§6.3/§6.4: Login-form checkbox layout constants, RememberBox geometry
 * and source pins for LoginScreen (autofill + clearInputRequested, submit flag, mouseClicked order,
 * Login-only rendering), ClientAuthState (pending remember lifecycle, matched-result save/forget,
 * invalid-password forget) and ClientConfig (v1 storage API) plus the 10-locale label.
 */
class RememberPasswordWiringTest {
    private static final String SCREEN = "src/main/java/io/github/codfish789/unilogin/fabric/client/LoginScreen.java";
    private static final String STATE = "src/main/java/io/github/codfish789/unilogin/fabric/client/ClientAuthState.java";
    private static final String CONFIG = "src/main/java/io/github/codfish789/unilogin/fabric/client/ClientConfig.java";

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Paths.get(rel)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void layoutConstantsAndInvariantsMatchSpec() throws Exception {
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y, "new remember row");
        assertEquals(138, VanillaUiLayout.LOGIN_INFO_Y, "info/error row moved down");
        assertEquals(150, VanillaUiLayout.LOGIN_PRIMARY_Y, "login primary button moved down");
        assertEquals(178, VanillaUiLayout.LOGIN_SECONDARY_Y, "login secondary row moved down");
        assertEquals(207, VanillaUiLayout.STATUS_Y, "status row unchanged");
        assertEquals(88, VanillaUiLayout.LOGIN_LABEL_Y);
        assertEquals(98, VanillaUiLayout.LOGIN_INPUT_Y);
        // Register layout is completely unchanged.
        assertEquals(62, VanillaUiLayout.REG_LABEL1_Y);
        assertEquals(72, VanillaUiLayout.REG_INPUT1_Y);
        assertEquals(97, VanillaUiLayout.REG_LABEL2_Y);
        assertEquals(107, VanillaUiLayout.REG_INPUT2_Y);
        assertEquals(131, VanillaUiLayout.REG_RULES_Y);
        assertEquals(154, VanillaUiLayout.REG_PRIMARY_Y);
        assertEquals(182, VanillaUiLayout.REG_SECONDARY_Y);
        // Invariants include the remember row and still hold for the 427x240 reference canvas.
        assertTrue(VanillaUiLayout.LOGIN_INPUT_Y + 20 <= VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertTrue(VanillaUiLayout.LOGIN_REMEMBER_Y + 12 <= VanillaUiLayout.LOGIN_INFO_Y);
        assertTrue(VanillaUiLayout.LOGIN_INFO_Y + 9 <= VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_PRIMARY_Y + VanillaUiLayout.BUTTON_H + 4 <= VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_SECONDARY_Y + VanillaUiLayout.BUTTON_H <= VanillaUiLayout.STATUS_Y);
        assertTrue(VanillaUiLayout.referenceRowsFit(), "referenceRowsFit includes LOGIN_REMEMBER_Y");
        String layout = src("src/main/java/io/github/codfish789/unilogin/core/client/VanillaUiLayout.java");
        assertTrue(layout.contains("LOGIN_INPUT_Y + 20 <= LOGIN_REMEMBER_Y"), "invariant: input -> remember");
        assertTrue(layout.contains("LOGIN_REMEMBER_Y + 12 <= LOGIN_INFO_Y"), "invariant: remember -> info");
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
            assertEquals(2, RememberBox.CHECK_RECTS[i][2] - RememberBox.CHECK_RECTS[i][0], "rect width 2");
            assertEquals(2, RememberBox.CHECK_RECTS[i][3] - RememberBox.CHECK_RECTS[i][1], "rect height 2");
        }
        int boxX = 94;
        int rememberY = 60 + 124;
        int labelW = 85;
        assertEquals(boxX + 14 + labelW + 4, RememberBox.hitRight(boxX, labelW));
        assertTrue(RememberBox.hit(boxX, rememberY - 1, boxX, rememberY, labelW), "top-left inclusive (boxX, rememberY-1)");
        assertTrue(RememberBox.hit(boxX + 14 + labelW + 4, rememberY + 12, boxX, rememberY, labelW), "bottom-right inclusive");
        assertTrue(RememberBox.hit(boxX + 5, rememberY + 5, boxX, rememberY, labelW), "inside the 10x10 box");
        assertFalse(RememberBox.hit(boxX - 1, rememberY, boxX, rememberY, labelW), "left of box");
        assertFalse(RememberBox.hit(boxX, rememberY - 2, boxX, rememberY, labelW), "above hit area");
        assertFalse(RememberBox.hit(boxX, rememberY + 13, boxX, rememberY, labelW), "below hit area");
        assertFalse(RememberBox.hit(boxX + 14 + labelW + 5, rememberY, boxX, rememberY, labelW), "right of hit area");
    }

    @Test
    void loginScreenAutofillsOnceConsumesClearFlagAndPassesRememberFlag() throws Exception {
        String screen = src(SCREEN);
        assertTrue(screen.contains("import io.github.codfish789.unilogin.core.client.RememberBox;"));
        assertTrue(screen.contains("this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;"), "login remember row");
        assertTrue(screen.contains("this.rememberY = 0; // Register: no remember checkbox"), "register has no remember row");
        // Autofill only on a fresh Login screen, using the shared server-key/username helpers.
        int init = screen.indexOf("protected void init() {");
        assertTrue(init > 0);
        String initBody = screen.substring(init, screen.indexOf("private OrderedText maskProvider", init));
        assertTrue(initBody.contains("if (!this.rememberInitialized) {"), "autofill only once per screen creation");
        assertTrue(initBody.contains("this.rememberInitialized = true;"));
        assertTrue(initBody.contains("if (!this.registerForm) {"), "autofill only on the LOGIN form");
        assertTrue(initBody.contains("String saved = ClientConfig.rememberedPasswordFor(ClientAuthState.rememberServerKey(),"));
        assertTrue(initBody.contains("ClientAuthState.rememberUsername());"));
        int setText = initBody.indexOf("this.passwordField.setText(saved);");
        int checked = initBody.indexOf("this.rememberChecked = true;");
        int consume = initBody.indexOf("ClientAuthState.consumeClearInput();");
        assertTrue(setText > 0 && checked > setText && consume > checked,
                "autofill sets the password, ticks the box and consumes clearInputRequested");
        assertTrue(initBody.contains("this.rememberChecked = false;"), "no record / Register -> unchecked");
        assertTrue(screen.contains("this.passwordField.setFocused(true);"), "password focus unchanged");
        assertTrue(screen.indexOf("this.passwordField.setFocused(true);")
                < screen.indexOf("if (!this.rememberInitialized) {"), "autofill does not steal/replace focus");

        // Submit passes the Login-only checkbox flag through the 4-arg overload.
        assertTrue(screen.contains("ClientAuthState.submit(action, pw, confirm, !register && this.rememberChecked);"));
        // Form switch resets the checkbox and never refills (autofill is creation-only).
        int tick = screen.indexOf("public void tick() {");
        String tickBody = screen.substring(tick, screen.indexOf("private static final class Run", tick));
        int resetChecked = tickBody.indexOf("this.rememberChecked = false;");
        int clearAndInit = tickBody.indexOf("this.clearAndInit();");
        assertTrue(resetChecked > 0 && clearAndInit > resetChecked, "form switch resets checkbox before clearAndInit");
        // Click handling: vanilla widgets first, then unhandled left click toggles; Login only.
        int mouse = screen.indexOf("public boolean mouseClicked(double mouseX, double mouseY, int button) {");
        assertTrue(mouse > 0, "new mouseClicked override present");
        int mcEnd = screen.indexOf("public boolean keyPressed(", mouse);
        String mouseBody = screen.substring(mouse, mcEnd);
        int superClick = mouseBody.indexOf("if (super.mouseClicked(mouseX, mouseY, button)) {");
        int hit = mouseBody.indexOf("RememberBox.hit((int) mouseX, (int) mouseY, this.contentX, this.rememberY,");
        int toggle = mouseBody.indexOf("this.rememberChecked = !this.rememberChecked;");
        assertTrue(superClick >= 0 && hit > superClick && toggle > hit && mouseBody.contains("return true;"),
                "super first (fields/buttons not swallowed), then checkbox hit toggles and consumes");
        assertTrue(mouseBody.contains("button == 0 && !this.registerForm"), "left click, Login form only");
        assertFalse(screen.contains("unilogin.gui.checkbox.rememberPassword\"), b ->"),
                "checkbox is not a ButtonWidget / not in Tab focus order");
    }

    @Test
    void loginScreenDrawsCheckboxOnlyOnLoginWithExactPaletteAndGeometry() throws Exception {
        String screen = src(SCREEN);
        int draw = screen.indexOf("private void drawRememberBox(MatrixStack matrices, int mouseX, int mouseY) {");
        assertTrue(draw > 0, "drawRememberBox helper present");
        String body = screen.substring(draw, screen.indexOf("public boolean mouseClicked(", draw));
        assertTrue(body.contains("if (this.registerForm || this.textRenderer == null) {"), "Register draws nothing");
        assertTrue(body.contains("boolean hover = RememberBox.hit(mouseX, mouseY, this.contentX, this.rememberY, labelWidth);"));
        assertTrue(body.contains("int border = 0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY);"),
                "border #AAAAAA, white on hover");
        assertTrue(body.contains("DrawableHelper.fill(matrices, this.contentX, this.rememberY, this.contentX + RememberBox.SIZE,")
                && body.contains("this.rememberY + RememberBox.SIZE, border);"), "10x10 border fill");
        assertTrue(body.contains("DrawableHelper.fill(matrices, this.contentX + 1, this.rememberY + 1, this.contentX + RememberBox.SIZE - 1,")
                && body.contains("this.rememberY + RememberBox.SIZE - 1, 0xFF000000);"), "black interior fill");
        assertTrue(body.contains("if (this.rememberChecked) {"), "check drawn only when checked");
        assertTrue(body.contains("for (int[] r : RememberBox.CHECK_RECTS) {"), "five gold rects from RememberBox");
        assertTrue(body.contains("0xFF000000 | VanillaUiLayout.GOLD"), "gold #FFAA00 check");
        assertTrue(body.contains("this.textRenderer.drawWithShadow(matrices, Text.literal(ClientLang.t(\"unilogin.gui.checkbox.rememberPassword\")),")
                && body.contains("(float) (this.contentX + RememberBox.LABEL_DX), (float) (this.rememberY + RememberBox.LABEL_DY), labelColor);"),
                "label at boxX+14, rememberY+1 with shadow");
        assertTrue(body.contains("int labelColor = (this.rememberChecked || hover) ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY;"),
                "label white when checked/hover else #AAAAAA");
        int render = screen.indexOf("public void render(");
        String renderBody = screen.substring(render, screen.indexOf("private void drawRememberBox", render));
        assertTrue(renderBody.contains("if (!this.registerForm) {\n            this.drawRememberBox(matrices, mouseX, mouseY);\n        }"),
                "checkbox drawn only on Login form");
    }

    @Test
    void clientLangDictionariesCarryRegisterSuccessAndWaitKeysAndScreenShowsWelcome() throws Exception {
        // g4: GUI register-only success / pending wait keys were missing from the client lang
        // dictionaries; they must exist in every locale as plain text (no server {prefix}/& codes),
        // and the Login GUI must render the Challenge welcome (serverAnnouncement).
        String[] locales = {"en_us", "zh_cn", "zh_tw", "de_de", "es_es", "fr_fr", "ja_jp", "ko_kr", "pt_br", "ru_ru"};
        for (String loc : locales) {
            String json = src("src/main/resources/assets/unilogin/lang/" + loc + ".json");
            com.google.gson.JsonObject o = new com.google.gson.JsonParser().parse(json).getAsJsonObject();
            for (String key : new String[]{"unilogin.chat.wait", "unilogin.chat.register.successLoginRequired"}) {
                assertTrue(o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isString(),
                        loc + " missing " + key);
                String v = o.get(key).getAsString();
                assertFalse(v.isEmpty(), loc + " empty " + key);
                assertFalse(v.contains("{") || v.contains("}"), loc + " placeholder leak in " + key + ": " + v);
                assertFalse(v.contains("&"), loc + " chat colour code in " + key + ": " + v);
            }
        }
        String screen = src(SCREEN);
        int welcomeAt = screen.indexOf("!ClientAuthState.welcome().isEmpty()");
        assertTrue(welcomeAt > 0, "Login GUI renders the Challenge welcome/serverAnnouncement");
        int pendingAt = screen.indexOf("} else if (ClientAuthState.isPending()) {");
        if (pendingAt < 0) {
            pendingAt = screen.indexOf("} else if (pending) {");
        }
        assertTrue(pendingAt > welcomeAt, "welcome is shown before the pending wait row");
        String server = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(server.contains("action == ProtocolConstants.ACTION_REGISTER && o.code == ResultCode.ERR_ALREADY_REGISTERED.code()"),
                "Register 'already registered' failures move the GUI to LOGIN");
    }

    @Test
    void clientAuthStatePendingRememberLifecycleAndResultRulesAreWired() throws Exception {
        String state = src(STATE);
        assertTrue(state.contains("static boolean pendingRemember;")
                && state.contains("static String pendingPassword;")
                && state.contains("static String pendingServer;")
                && state.contains("static String pendingUsername;"), "pending remember fields");
        assertTrue(state.contains("private static void clearPendingRemember() {"), "pending clear helper");
        // Old 3-arg signature stays compatible and means remember=false.
        assertTrue(state.contains("static boolean submit(int action, String password, String confirm) {\n"
                + "        return submit(action, password, confirm, false);\n    }"), "legacy submit delegates with remember=false");
        assertTrue(state.contains("static boolean submit(int action, String password, String confirm, boolean remember) {"));
        int sub = state.indexOf("static boolean submit(int action, String password, String confirm, boolean remember) {");
        String subBody = state.substring(sub, state.indexOf("static void disconnectButton()", sub));
        assertTrue(subBody.contains("if (pendingRequestId != 0) {\n            return false;\n        }\n        clearPendingRemember();"),
                "local pre-checks / pending rejection clear pending remember");
        int login = subBody.lastIndexOf("if (action == ProtocolConstants.ACTION_LOGIN) {");
        assertTrue(login > 0, "remember snapshot only for ACTION_LOGIN");
        String loginBlock = subBody.substring(login, subBody.indexOf("} else {", login));
        assertTrue(loginBlock.contains("pendingRemember = remember;"));
        assertTrue(loginBlock.contains("pendingPassword = password;"));
        assertTrue(loginBlock.contains("pendingServer = rememberServerKey();"));
        assertTrue(loginBlock.contains("pendingUsername = rememberUsername();"));
        assertTrue(subBody.indexOf("pendingRequestId = submit.requestId();") < login, "snapshot only after a successful send");
        assertTrue(subBody.contains("} catch (Throwable t) {\n            clearPendingRemember();"), "send failure clears pending");

        // onResult: matched GUI LOGIN only; activeOk/stale never act.
        int res = state.indexOf("private static void onResult(Messages.AuthResult ar) {");
        String resBody = state.substring(res, state.indexOf("/** Set when the screen should clear", res));
        int staleReturn = resBody.indexOf("return; // stale result for an older request");
        int matched = resBody.indexOf("boolean matchedPending = pendingRequestId != 0 && ar.requestId() == pendingRequestId;");
        assertTrue(staleReturn > 0 && matched > staleReturn, "stale results return before the remember capture");
        assertTrue(resBody.contains("int resultAction = matchedPending ? pendingAction : 0;"));
        assertTrue(resBody.contains("boolean resultRemember = matchedPending && pendingRemember;"));
        assertTrue(resBody.contains("String resultPassword = matchedPending ? pendingPassword : null;"));
        assertTrue(resBody.contains("String resultServer = matchedPending ? pendingServer : null;"));
        assertTrue(resBody.contains("String resultUsername = matchedPending ? pendingUsername : null;"));
        assertTrue(resBody.contains("pendingRequestId = 0;\n        pendingAction = 0;\n        clearPendingRemember();"),
                "result clears pending remember immediately after capture");
        assertTrue(resBody.contains("if (resultAction == ProtocolConstants.ACTION_LOGIN && resultServer != null && resultUsername != null) {"));
        assertTrue(resBody.contains("if (resultRemember && resultPassword != null) {\n"
                + "                        ClientConfig.rememberLogin(resultServer, resultUsername, resultPassword);\n"
                + "                    } else {\n"
                + "                        ClientConfig.forgetRememberedIfMatches(resultServer, resultUsername);\n"
                + "                    }"), "OK: remember when ticked, else forget matching record");
        assertTrue(resBody.contains("if (ar.code() == 1 && resultAction == ProtocolConstants.ACTION_LOGIN\n"
                + "                && resultServer != null && resultUsername != null) {\n"
                + "            // REMEMBER_PASSWORD_SPEC §3.2 security rule: a wrong password always forgets the\n"
                + "            // matching remembered record (ticked or not) so a stale password is not refilled.\n"
                + "            ClientConfig.forgetRememberedIfMatches(resultServer, resultUsername);\n"
                + "        }"), "ERR_INVALID_PASSWORD forgets matching record regardless of tick");
        // Pending cleared on reset/forceClose/onChallenge/onKick/onError/switchToChat/timeout.
        int clears = state.split("clearPendingRemember\\(\\);", -1).length - 1;
        assertTrue(clears >= 10, "pending remember cleared on all pending reset paths, count=" + clears);
        for (String marker : new String[]{
                "static void reset() {", "private static void forceCloseAndClearPending() {",
                "static void switchToChat() {", "private static void onChallenge(Messages.Challenge ch) {"}) {
            assertTrue(state.contains(marker), marker);
        }
        int switchToChat = state.indexOf("static void switchToChat() {");
        String switchBody = state.substring(switchToChat, state.indexOf("static boolean submit(", switchToChat));
        assertTrue(switchBody.contains("if (pendingRequestId != 0) {\n            return;\n        }"),
                "switch-to-chat must not abandon a pending submission");
        assertTrue(switchBody.indexOf("if (pendingRequestId != 0) {") < switchBody.indexOf("pendingRequestId = 0;"),
                "pending guard runs before pending state is cleared");
        int reset = state.indexOf("static void reset() {");
        assertTrue(state.substring(reset, state.indexOf("static boolean hasChallenge()", reset)).contains("clearPendingRemember();"),
                "reset clears pending remember");
        int challenge = state.indexOf("private static void onChallenge(Messages.Challenge ch) {");
        String challengeBody = state.substring(challenge, state.indexOf("private static void onModeState", challenge));
        assertTrue(challengeBody.split("clearPendingRemember\\(\\);", -1).length - 1 >= 2,
                "onChallenge clears pending remember on reauth and new challenge");
        int kick = state.indexOf("private static void onKick(Messages.Kick kick) {");
        assertTrue(state.substring(kick, state.indexOf("private static void onError", kick)).contains("forceCloseAndClearPending();"),
                "kick clears pending remember");
        int tick = state.indexOf("static void onClientTick(MinecraftClient client) {");
        String tickBody = state.substring(tick, state.indexOf("static boolean isProtocolIncompatible()", tick));
        assertTrue(tickBody.contains("pendingAction = 0;\n            clearPendingRemember();"), "wait timeout clears pending remember");
    }

    @Test
    void serverKeyAndUsernameUseTheSameNormalizationForAutofillAndSave() throws Exception {
        String state = src(STATE);
        int key = state.indexOf("static String rememberServerKey() {");
        assertTrue(key > 0, "rememberServerKey helper present");
        String keyBody = state.substring(key, state.indexOf("static String rememberUsername() {", key));
        assertTrue(keyBody.contains("client.getCurrentServerEntry()"), "current server entry address");
        assertTrue(keyBody.contains("entry.address.trim().toLowerCase(java.util.Locale.ROOT)"), "lowercase normalized key");
        assertTrue(keyBody.contains("if (client.isInSingleplayer()) {\n                return \"local\";"), "singleplayer -> local");
        assertTrue(keyBody.contains("return \"unknown\";"), "no entry -> unknown");
        int user = state.indexOf("static String rememberUsername() {");
        String userBody = state.substring(user, state.indexOf("static void onClientTick(", user));
        assertTrue(userBody.contains("client.getSession().getUsername()"), "session username");
        assertTrue(userBody.contains("return username();"), "player profile fallback");
        // Autofill (LoginScreen) and snapshot (submit) both call these helpers.
        assertTrue(src(SCREEN).contains("ClientConfig.rememberedPasswordFor(ClientAuthState.rememberServerKey(),"));
        assertTrue(src(SCREEN).contains("ClientAuthState.rememberUsername());"));
        assertTrue(state.contains("pendingServer = rememberServerKey();"));
        assertTrue(state.contains("pendingUsername = rememberUsername();"));
    }

    @Test
    void clientConfigApiStoresObfuscatedRecordAfterKeybindWithPosixBestEffort() throws Exception {
        String cfg = src(CONFIG);
        assertTrue(cfg.contains("obfuscated, not encrypted") && cfg.contains("Do not use \"remember password\" on a shared computer"),
                "updated credential comment + security note");
        assertTrue(cfg.contains("static synchronized String rememberedPasswordFor(String server, String username) {"));
        assertTrue(cfg.contains("static synchronized void rememberLogin(String server, String username, String password) {"));
        assertTrue(cfg.contains("static synchronized void forgetRemembered() {"));
        assertTrue(cfg.contains("static synchronized void forgetRememberedIfMatches(String server, String username) {"));
        assertTrue(cfg.contains("String key = ServerKeyNormalizer.normalize(server);")
                && cfg.contains("RememberedSecret.encode(key, username, password)"), "encodes canonical IDNA key via RememberedSecret");
        assertTrue(cfg.contains("ServerKeyNormalizer.normalize(rememberedServer).equals(key)"), "IDNA-canonical server key compare");
        assertFalse(cfg.replaceAll("(?m)//.*$", "").contains("equalsIgnoreCase"), "server keys must never be compared with equalsIgnoreCase in code");
        assertTrue(cfg.contains("RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword)"));
        assertTrue(cfg.contains("if (encoded.isEmpty()) {\n            clearRememberedFields();\n            save();\n            return;\n        }"),
                "empty encode == forget");
        int save = cfg.indexOf("private static void save() {");
        String saveBody = cfg.substring(save);
        int keybind = saveBody.indexOf("o.addProperty(\"keybind\"");
        int rs = saveBody.indexOf("o.addProperty(\"rememberedServer\"");
        int ru = saveBody.indexOf("o.addProperty(\"rememberedUsername\"");
        int rp = saveBody.indexOf("o.addProperty(\"rememberedPassword\"");
        assertTrue(keybind > 0 && keybind < rs && rs < ru && ru < rp, "remembered fields written after keybind");
        assertTrue(saveBody.indexOf("if (isRecordPresent()) {") < rs, "only written when a record exists");
        assertTrue(saveBody.contains("ClientConfigFile.writePrivateAtomically(f, o.toString());"),
                "atomic private write handles POSIX 0600 before rename");
        assertFalse(saveBody.contains("Files.setPosixFilePermissions(f,"),
                "M-04: no post-move chmod on destination path");
        assertTrue(cfg.contains("static volatile Path fileOverride;"), "package-visible test path hook");
        // forget removes the fields by not writing them; load resets them before reading.
        int load = cfg.indexOf("static synchronized void load() {");
        String loadBody = cfg.substring(load, cfg.indexOf("private static String stringField", load));
        assertTrue(loadBody.indexOf("rememberedServer = null;") < loadBody.indexOf("Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)"),
                "load resets remembered fields and rejects symlinks");
        assertTrue(loadBody.contains("Files.isSymbolicLink(f)") && loadBody.contains("MAX_CONFIG_BYTES"),
                "M-04: load rejects symlinks and caps file size at 64 KiB");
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

    @Test
    void allTenClientLangDictionariesMatchI18nRememberLabel() throws Exception {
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
            String loc = e.getKey();
            String i18n = src("src/main/resources/assets/unilogin/i18n/" + loc + ".json");
            String lang = src("src/main/resources/assets/unilogin/lang/" + loc + ".json");
            String key = "\"unilogin.gui.checkbox.rememberPassword\": \"" + e.getValue() + "\"";
            assertTrue(i18n.contains(key), loc + " i18n missing exact label: " + key);
            assertTrue(lang.contains(key), loc + " client lang dictionary missing exact label (runtime label would fall back): " + key);
            int keys = 0;
            for (String line : lang.split("\n")) {
                if (line.startsWith("  \"unilogin.")) {
                    keys++;
                }
            }
            assertEquals(89, keys, loc + " client lang dictionary key count (86 gui/error keys + remember label + 2 chat notice keys)");
        }
    }

    @Test
    void registerStatusLineShowsRemainingAttempts() throws Exception {
        String screen = src("src/main/java/io/github/codfish789/unilogin/fabric/client/LoginScreen.java");
        int d = screen.indexOf("private void drawStatusLine(");
        assertTrue(d > 0, "drawStatusLine present");
        int end = screen.indexOf("private void drawCenteredFit", d);
        assertTrue(end > d, "drawStatusLine end anchor");
        String body = screen.substring(d, end);
        assertTrue(body.contains("if (this.showAttempts) {"), "status line shows attempts whenever showAttempts is true");
        assertFalse(body.contains("!this.registerForm && this.showAttempts"), "Register must not suppress the attempts segment");
        assertTrue(body.contains("unilogin.gui.label.remainingAttempts"), "remaining attempts label is rendered");
        String policy = src("src/main/java/io/github/codfish789/unilogin/core/client/ClientViewPolicy.java");
        assertTrue(policy.contains("form == ProtocolConstants.FORM_LOGIN || form == ProtocolConstants.FORM_REGISTER"),
                "ClientViewPolicy.showAttempts allows Login and Register");
    }
}
