package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/** Forge screen wiring pins for autofill, checkbox-only-Login, left-click hit and submit flag. */
class RememberPasswordScreenPinTest {
    private static String screenSource() throws Exception {
        return new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
    }

    private static String compact(String src) {
        return src.replaceAll("\\s+", " ");
    }

    @Test
    void autofillRunsOnlyForLoginInInitAndNeverAutomaticallySubmits() throws Exception {
        String src = screenSource();
        int init = src.indexOf("protected void init()");
        if (init < 0) {
            init = src.indexOf("protected void initGui()");
        }
        int initEnd = -1;
        for (String marker : new String[]{"private Button eyeButton", "private void rebuildFields",
                "private void toggleVisibility"}) {
            int at = src.indexOf(marker, init);
            if (at > init && (initEnd < 0 || at < initEnd)) {
                initEnd = at;
            }
        }
        assertTrue(init > 0 && initEnd > init, "init method present");
        String initBody = src.substring(init, initEnd);
        assertTrue(initBody.contains("ClientConfig.rememberedPasswordFor(ClientConfig.currentServerKey(),"),
                "init reads the saved password for the current server key");
        assertTrue(initBody.contains("ClientConfig.currentUsername()"), "init reads the current username");
        int arm = initBody.indexOf("boolean firstInit = !this.rememberAutofillDone;");
        int armSet = initBody.indexOf("this.rememberAutofillDone = true;", arm);
        int cond = initBody.indexOf("if (firstInit && !this.registerForm)", armSet);
        int lookup = initBody.indexOf("ClientConfig.rememberedPasswordFor", cond);
        assertTrue(arm >= 0 && armSet > arm && cond > armSet && lookup > cond,
                "first init unconditionally arms the guard, then only first LOGIN reads the record");
        assertFalse(initBody.contains("if (!this.registerForm && !this.rememberAutofillDone)"),
                "old Register-initialized bypass guard removed");
        assertTrue(initBody.contains("this.passwordBox.setValue(saved)")
                        || initBody.contains("this.passwordBox.setText(saved)"),
                "autofill fills the password box");
        assertTrue(initBody.contains("this.rememberChecked = true"), "autofill checks the checkbox");
        assertTrue(initBody.contains("if (this.registerForm) {") && initBody.contains("this.rememberChecked = false"),
                "Register form never autofills or checks the box");
        assertFalse(initBody.contains("ClientState.submit("), "init never auto-submits credentials");
        assertFalse(src.contains("rememberedPasswordFor") && src.indexOf("rememberedPasswordFor") > initEnd,
                "autofill is not repeated from tick/render/other paths");
        assertFalse(src.contains("clearInputRequested"), "Forge branch has no clearInputRequested flag to consume");
        int rebuild = src.indexOf("private void rebuildKeepingPassword");
        if (src.contains("private void rebuildFields") && rebuild >= 0) {
            int rebuildEnd = src.indexOf("private ", rebuild + 10);
            String rebuildBody = src.substring(rebuild, rebuildEnd < 0 ? src.length() : rebuildEnd);
            assertTrue(compact(rebuildBody).contains("if (this.registerForm) { this.rememberChecked = false; }"),
                    "1.13.2 rebuildKeepingPassword clears rememberChecked when entering Register");
        }
    }

    @Test
    void checkboxIsDrawnOnlyOnLoginWithExactGeometryAndNoButtonWidget() throws Exception {
        String src = screenSource();
        assertTrue(src.contains("unilogin.gui.checkbox.rememberPassword"), "label i18n key used");
        assertTrue(src.contains("this.drawRememberCheckbox(g, mouseX, mouseY)")
                        || src.contains("this.drawRememberCheckbox(mouseX, mouseY)"),
                "checkbox drawing is wired into render");
        int draw = src.indexOf("private void drawRememberCheckbox");
        int drawEnd = src.indexOf("@Override", draw);
        assertTrue(draw > 0 && drawEnd > draw);
        String drawBody = src.substring(draw, drawEnd);
        assertTrue(drawBody.contains("if (this.registerForm || this.passwordBox == null || this.rememberY <= 0)"),
                "Register form returns before drawing");
        assertTrue(drawBody.contains("boxX, y, boxX + 10, y + 10") && drawBody.contains("RULES_GRAY"),
                "10x10 outer border fill with #AAAAAA default");
        assertTrue(drawBody.contains("hover ?") && drawBody.contains("WHITE"),
                "border #FFFFFF on hover");
        assertTrue(drawBody.contains("boxX + 1, y + 1, boxX + 9, y + 9") && drawBody.contains("0xFF000000"),
                "black inner fill");
        assertTrue(drawBody.contains("0xFF000000") && drawBody.contains("GOLD"), "gold tick #FFAA00");
        assertTrue(drawBody.contains("boxX + 2, y + 5, boxX + 4, y + 7")
                        && drawBody.contains("boxX + 3, y + 6, boxX + 5, y + 8")
                        && drawBody.contains("boxX + 5, y + 4, boxX + 7, y + 6")
                        && drawBody.contains("boxX + 6, y + 3, boxX + 8, y + 5")
                        && drawBody.contains("boxX + 7, y + 2, boxX + 9, y + 4"),
                "five 2px gold tick rectangles at spec coordinates");
        assertTrue(drawBody.contains("boxX + 14, y + 1")
                        && (drawBody.contains("drawShadow") || drawBody.contains("drawStringWithShadow")),
                "shadowed label at boxX+14, rememberY+1");
        assertTrue(drawBody.contains("rememberTextColor(this.rememberChecked, hover)"),
                "label colour follows checked/hover");
        assertFalse(src.contains("addRenderableWidget(this.remember")
                        || src.contains("new Button(this.contentX, this.rememberY"),
                "checkbox is not a ButtonWidget and does not consume Tab/focus");
    }

    @Test
    void mouseClickedTogglesOnlyLoginCheckboxAndDelegatesEverythingElse() throws Exception {
        String src = screenSource();
        int click = src.indexOf("public boolean mouseClicked(double mouseX, double mouseY, int button)");
        int clickEnd = src.indexOf("@Override", click);
        assertTrue(click > 0 && clickEnd > click, "mouseClicked override present");
        String body = src.substring(click, clickEnd);
        assertTrue(body.contains("!this.registerForm && button == GLFW.GLFW_MOUSE_BUTTON_LEFT")
                        || body.contains("!this.registerForm && button == 0"),
                "only left click on LOGIN can toggle");
        assertTrue(body.contains("rememberHit(") && body.contains("this.contentX, this.rememberY"),
                "uses the shared checkbox hit region");
        assertTrue(body.contains("this.rememberChecked = !this.rememberChecked"), "left click toggles state");
        assertTrue(body.contains("return true;"), "checkbox click is consumed");
        assertTrue(body.contains("return super.mouseClicked(mouseX, mouseY, button);"),
                "all other clicks (fields/buttons) are delegated to super");
        assertTrue(compact(src).contains("ClientState.submit(this.registerForm, pw, confirm, this.rememberChecked)"),
                "attemptSubmit forwards the remember checkbox state");
        assertTrue(src.contains("this.passwordBox.setFocus(true);")
                        || src.contains("this.setInitialFocus(this.passwordBox);")
                        || src.contains("this.setFocused(this.passwordBox);")
                        || src.contains("this.passwordBox.setFocused(true);"),
                "password focus behaviour retained");
    }
}
