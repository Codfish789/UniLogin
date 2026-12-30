package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.i18n.I18n;
import org.junit.Test;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Remember-password UI/layout pins for legacy Forge: fixed logical geometry, hit region,
 * autofill only on new LOGIN screens, pure-drawn checkbox (not a GuiButton), and save/clear
 * wiring in ClientRuntime.
 */
public class RememberPasswordUiTest {

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static String block(String src, String startSig, String nextSig) {
        int a = src.indexOf(startSig);
        assertTrue("missing " + startSig, a >= 0);
        int b = src.indexOf(nextSig, a + startSig.length());
        assertTrue("missing next " + nextSig, b > a);
        return src.substring(a, b);
    }

    @Test
    public void loginLayoutMovesDownForRememberRowAndRegisterLayoutIsUnchanged() {
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertEquals(138, VanillaUiLayout.LOGIN_INFO_Y);
        assertEquals(150, VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertEquals(178, VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertEquals(207, VanillaUiLayout.STATUS_Y);
        assertEquals(88, VanillaUiLayout.LOGIN_LABEL_Y);
        assertEquals(98, VanillaUiLayout.LOGIN_INPUT_Y);
        // Register form untouched.
        assertEquals(62, VanillaUiLayout.REG_LABEL1_Y);
        assertEquals(72, VanillaUiLayout.REG_INPUT1_Y);
        assertEquals(97, VanillaUiLayout.REG_LABEL2_Y);
        assertEquals(107, VanillaUiLayout.REG_INPUT2_Y);
        assertEquals(131, VanillaUiLayout.REG_RULES_Y);
        assertEquals(154, VanillaUiLayout.REG_PRIMARY_Y);
        assertEquals(182, VanillaUiLayout.REG_SECONDARY_Y);
        assertTrue("reference rows fit including login remember row", VanillaUiLayout.referenceRowsFit());
        // Non-overlap invariants.
        assertTrue(VanillaUiLayout.LOGIN_INPUT_Y + 20 <= VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertTrue(VanillaUiLayout.LOGIN_REMEMBER_Y + 12 <= VanillaUiLayout.LOGIN_INFO_Y);
        assertTrue(VanillaUiLayout.LOGIN_INFO_Y + 9 <= VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_PRIMARY_Y + 20 <= VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertTrue(VanillaUiLayout.LOGIN_SECONDARY_Y + 20 <= VanillaUiLayout.STATUS_Y);
    }

    @Test
    public void rememberHitRegionMatchesInclusiveSpecBounds() {
        int boxX = 100;
        int y = 200;
        int textWidth = 50;
        int right = boxX + 14 + textWidth + 4; // 168
        assertTrue(VanillaUiLayout.rememberHit(boxX, y - 1, boxX, y, textWidth));
        assertTrue(VanillaUiLayout.rememberHit(right, y + 12, boxX, y, textWidth));
        assertTrue(VanillaUiLayout.rememberHit(boxX, y, boxX, y, textWidth));
        assertTrue(VanillaUiLayout.rememberHit(right, y, boxX, y, textWidth));
        assertFalse(VanillaUiLayout.rememberHit(boxX - 1, y, boxX, y, textWidth));
        assertFalse(VanillaUiLayout.rememberHit(right + 1, y, boxX, y, textWidth));
        assertFalse(VanillaUiLayout.rememberHit(boxX, y - 2, boxX, y, textWidth));
        assertFalse(VanillaUiLayout.rememberHit(boxX, y + 13, boxX, y, textWidth));
    }

    private static int countOccurrences(String s, String needle) {
        int n = 0;
        int i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    @Test
    public void oncePerScreenInitGuardStateMatrix() throws Exception {
        // resolveRememberCheckedForInit(firstInit, register, currentChecked, hasSaved)
        assertTrue("first LOGIN init with saved record autofills + checks",
                VanillaUiLayout.rememberCheckedForInit(true, false, false, true));
        assertFalse("first LOGIN init without record stays unchecked",
                VanillaUiLayout.rememberCheckedForInit(true, false, false, false));
        assertFalse("first init on REGISTER never checks/autofills",
                VanillaUiLayout.rememberCheckedForInit(true, true, true, true));
        assertFalse("non-first LOGIN init (resize after failure) must not re-check from saved record",
                VanillaUiLayout.rememberCheckedForInit(false, false, false, true));
        assertTrue("non-first LOGIN init (resize) preserves user's current checked state",
                VanillaUiLayout.rememberCheckedForInit(false, false, true, true));
        assertFalse("Login -> Register init clears checkbox",
                VanillaUiLayout.rememberCheckedForInit(false, true, true, true));
        assertFalse("then Register -> Login init keeps cleared state and does not autofill",
                VanillaUiLayout.rememberCheckedForInit(false, false, false, true));

        String gui = read("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        String init = block(gui, "public void initGui()", "private void applyFormVisibility()");
        assertTrue("instance field defaults to false (new screen is first init)",
                gui.contains("private boolean rememberInitialized;"));
        assertTrue("second initGui does not reset the flag", init.indexOf("rememberInitialized = true;")
                > init.indexOf("boolean firstInit = !rememberInitialized;"));
        assertTrue("only the first init+LOGIN branch queries the record",
                (init.contains("if (firstInit && !register) {")
                        || init.contains("if (firstInit && !register && !ClientRuntime.suppressAutofill) {"))
                        && countOccurrences(init, "rememberedPasswordFor(") == 1);
        assertTrue("password written only when a record was read on first init",
                init.indexOf("if (hasSaved)") > init.indexOf("rememberCheckedForInit(")
                        && init.indexOf("pwField.setText(saved);") > init.indexOf("if (hasSaved)"));
        // onResult clears checkbox after failure; a later non-first resize cannot restore it.
        String onResult = block(gui, "void onResult()", "public void updateScreen()");
        assertTrue(onResult.contains("rememberChecked = false;"));
        assertFalse(onResult.contains("rememberInitialized = false;"));
    }

    @Test
    public void guiAutofillsOnlyOnNewLoginScreenAndRendersPureCheckbox() throws Exception {
        String gui = read("src/main/java/io/github/codfish789/unilogin/client/GuiUniLogin.java");
        String init = block(gui, "public void initGui()", "private void applyFormVisibility()");
        assertTrue("once-per-screen guard", init.contains("boolean firstInit = !rememberInitialized;")
                && init.contains("rememberInitialized = true;"));
        assertTrue("autofill only on first init of a LOGIN screen",
                init.contains("if (firstInit && !register)")
                        || init.contains("if (firstInit && !register && !ClientRuntime.suppressAutofill)"));
        assertTrue("autofill hooks into initGui", init.contains("rememberedPasswordFor(ClientRuntime.currentServerKey(),"));
        assertTrue("autofill sets password field", init.contains("pwField.setText(saved);"));
        assertTrue("init state goes through explicit helper",
                init.contains("VanillaUiLayout.rememberCheckedForInit(firstInit, register, rememberChecked, hasSaved)"));
        assertFalse("init must not directly force checked true/false (helper owns the matrix)",
                init.contains("rememberChecked = true;") || init.contains("rememberChecked = false;"));
        assertTrue("saved record query occurs after the guard decision",
                init.indexOf("boolean firstInit = !rememberInitialized;") < init.indexOf("rememberedPasswordFor("));
        assertEquals("one saved-record query in initGui", 1, countOccurrences(init, "rememberedPasswordFor("));
        String onResult = block(gui, "void onResult()", "public void updateScreen()");
        assertFalse("failed/result screen must not refill the password", onResult.contains("rememberedPasswordFor"));
        assertFalse("failed/result screen must not set autofill password", onResult.contains("pwField.setText(saved)"));
        String update = block(gui, "public void updateScreen()", "private String infoText()");
        assertFalse("tick/update must not refill the password", update.contains("rememberedPasswordFor"));

        String submit = block(gui, "private void doSubmit()", "private String renderError(");
        assertTrue("GUI passes checkbox state to submit", submit.contains("ClientRuntime.submit(pw, cf, register, !register && rememberChecked)"));

        String mouse = block(gui, "protected void mouseClicked(", "protected void actionPerformed(");
        assertTrue("mouse hit-test uses shared geometry", mouse.contains("rememberHit(mouseX, mouseY)"));
        assertTrue("left click toggles checkbox", mouse.contains("rememberChecked = !rememberChecked;"));
        assertTrue("checkbox click is consumed before field focus logic",
                mouse.indexOf("rememberHit(mouseX, mouseY)") < mouse.indexOf("boolean inPw"));
        assertFalse("checkbox must not be a GuiButton", gui.contains("RememberButton") || gui.contains("RememberCheckbox extends GuiButton"));

        String drawBox = block(gui, "private void drawRememberCheckbox(", "public void drawScreen(");
        assertTrue("checkbox hidden on REGISTER", drawBox.contains("if (registerForm()) {"));
        assertTrue("10x10 border box", drawBox.contains("Gui.drawRect(boxX, y, boxX + 10, y + 10, border)"));
        assertTrue("hover border uses WHITE, normal uses #AAAAAA", drawBox.contains("VanillaUiLayout.WHITE : VanillaUiLayout.GRAY"));
        assertTrue("inner black fill", drawBox.contains("Gui.drawRect(boxX + 1, y + 1, boxX + 9, y + 9, 0xFF000000)"));
        assertTrue("gold check", drawBox.contains("VanillaUiLayout.GOLD"));
        for (String rect : new String[]{
                "Gui.drawRect(boxX + 2, y + 5, boxX + 4, y + 7, gold);",
                "Gui.drawRect(boxX + 3, y + 6, boxX + 5, y + 8, gold);",
                "Gui.drawRect(boxX + 5, y + 4, boxX + 7, y + 6, gold);",
                "Gui.drawRect(boxX + 6, y + 3, boxX + 8, y + 5, gold);",
                "Gui.drawRect(boxX + 7, y + 2, boxX + 9, y + 4, gold);"}) {
            assertTrue("gold check rect " + rect, drawBox.contains(rect));
        }
        assertTrue("label key", drawBox.contains("unilogin.gui.checkbox.rememberPassword"));
        assertTrue("label x/y boxX+14 / y+1 with shadow", drawBox.contains("boxX + 14, y + 1") && drawBox.contains("drawStringWithShadow"));
        assertTrue("label checked/hover white otherwise #AAAAAA",
                drawBox.contains("(rememberChecked || hover) ? VanillaUiLayout.WHITE : VanillaUiLayout.GRAY"));
        assertTrue("drawScreen invokes checkbox", gui.contains("drawRememberCheckbox(mouseX, mouseY);"));
        assertFalse("old Forge has no clearInputRequested tick flag clearing autofill", gui.contains("clearInputRequested"));
    }

    @Test
    public void clientRuntimePinsAutofillRecordLifecycle() throws Exception {
        String rt = read("src/main/java/io/github/codfish789/unilogin/client/ClientRuntime.java");
        String result = block(rt, "static void handleAuthResult(Frames.AuthResult r)", "private static void handleError(");
        assertTrue("OK GUI LOGIN branch", result.contains("wasGuiLogin && r.action == Frames.ACTION_LOGIN"));
        assertTrue("checked OK saves", result.contains("rememberLogin(rememberedSrv, rememberedUsr, rememberedPw);"));
        assertTrue("unchecked OK clears matching only", result.contains("forgetRememberedIfMatches(rememberedSrv, rememberedUsr);"));
        assertTrue("invalid password clears matching regardless of checkbox",
                result.contains("r.code == ResultCode.ERR_INVALID_PASSWORD") && result.contains("forgetRememberedIfMatches"));
        assertTrue("pending cleared after matching result", result.contains("clearPendingRemember();"));
        String submit = block(rt, "static boolean submit(String password, String confirm, boolean register, boolean remember)",
                "private static Map<String, String> phMinMax(");
        assertTrue("submit snapshots pending remember", submit.contains("pendingRemember = remember;"));
        assertTrue("submit snapshots password", submit.contains("pendingPassword = pwStr;"));
        assertTrue("submit snapshots server", submit.contains("pendingServer = currentServerKey();"));
        assertTrue("submit snapshots username", submit.contains("pendingUsername = currentUsername();"));
        assertTrue("submit clears pending on local precheck/catch", submit.contains("clearPendingRemember();"));
        assertTrue("legacy 3-arg submit retained", rt.contains("static boolean submit(String password, String confirm, boolean register) {"));
        String challenge = block(rt, "static void handleChallenge(Frames.Challenge ch)", "/** Clear the visible server error");
        assertTrue("new Challenge clears pending (not saved record)", challenge.contains("clearPendingRemember();"));
        String reset = block(rt, "static void resetForNewSession()", "static boolean shouldHoldGui(");
        assertTrue("reconnect reset clears pending", reset.contains("clearPendingRemember();"));
        assertFalse("old Forge has no clearInputRequested flag", rt.contains("clearInputRequested"));
        assertTrue("saveConfig writes remembered fields", rt.contains("\"rememberedServer\"")
                && rt.contains("\"rememberedUsername\"") && rt.contains("\"rememberedPassword\""));
        assertTrue("saveConfig keeps existing fields", rt.contains("o.addProperty(\"configVersion\", 1);")
                && rt.contains("lastUiMode") && rt.contains("keybind"));
        assertTrue("atomic private write delegates POSIX 0600 to ClientConfigFile (no post-move chmod)",
                rt.contains("ClientConfigFile.writePrivateAtomically")
                        && !rt.contains("setPosixFilePermissions"));
    }

    @Test
    public void rememberLabelInAllLocalesHasNoPlaceholders() throws Exception {
        File dir = new File("build/test-db/remember-i18n-" + System.nanoTime());
        dir.mkdirs();
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", java.util.Collections.<String>emptySet());
        for (String loc : I18n.BUILTIN_LOCALES) {
            String raw = i18n.raw(loc, "unilogin.gui.checkbox.rememberPassword");
            assertNotNull("missing remember checkbox label for " + loc, raw);
            assertFalse("no placeholders in " + loc + ": " + raw, raw.contains("{") || raw.contains("}"));
        }
        assertEquals("Save password on trusted devices only", i18n.raw("en_us", "unilogin.gui.checkbox.rememberPassword"));
        assertEquals("\u4ec5\u5728\u53ef\u4fe1\u8bbe\u5907\u4e0a\u8bb0\u4f4f\u5bc6\u7801", i18n.raw("zh_cn", "unilogin.gui.checkbox.rememberPassword"));
    }
}
