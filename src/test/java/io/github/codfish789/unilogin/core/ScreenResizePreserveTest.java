package io.github.codfish789.unilogin.core;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A window resize / GUI-scale change re-enters LoginScreen.init(). Input the player typed or the
 * once-per-screen autofill wrote must survive that rebuild; a real form switch must still start
 * from empty fields and must never re-trigger autofill.
 */
class ScreenResizePreserveTest {
    private static String loginScreen() throws Exception {
        for (String pkg : new String[]{"fabric", "forge", "neoforge"}) {
            Path p = Paths.get("src/main/java/io/github/codfish789/unilogin/" + pkg + "/client/LoginScreen.java");
            if (Files.exists(p)) {
                return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
            }
        }
        throw new IllegalStateException("LoginScreen.java not found");
    }

    @Test
    void initRestoresTypedOrAutofilledInputAfterRebuild() throws Exception {
        String screen = loginScreen();
        int init = screen.indexOf("protected void init() {");
        int keepPassword = screen.indexOf("String keepPassword = this.clearInputOnNextInit || this.passwordField == null ? \"\" : this.passwordField.getText();", init);
        int keepConfirm = screen.indexOf("String keepConfirm = this.clearInputOnNextInit || this.confirmField == null ? \"\" : this.confirmField.getText();", keepPassword);
        assertTrue(init > 0 && keepPassword > init && keepConfirm > keepPassword,
                "init captures the current password/confirm text before rebuilding");
        int restore = screen.indexOf("if (!keepPassword.isEmpty()) {", keepConfirm);
        int setText = screen.indexOf("this.passwordField.setText(keepPassword);", restore);
        int cursor = screen.indexOf("this.passwordField.setCursorToEnd();", setText);
        assertTrue(restore > keepConfirm && setText > restore && cursor > setText,
                "init restores the captured password after rebuilding and moves the cursor to the end");
        int confirmRestore = screen.indexOf("if (this.registerForm && !keepConfirm.isEmpty()) {", restore);
        int confirmSet = screen.indexOf("this.confirmField.setText(keepConfirm);", confirmRestore);
        int confirmCursor = screen.indexOf("this.confirmField.setCursorToEnd();", confirmSet);
        assertTrue(confirmRestore > restore && confirmSet > confirmRestore && confirmCursor > confirmSet,
                "init restores the captured confirm text on the Register form");
        int autofill = screen.indexOf("if (!this.rememberInitialized) {", init);
        assertTrue(autofill > init && autofill < restore, "autofill stays gated once per screen and runs before the restore");
        assertTrue(screen.indexOf("this.passwordField.setText(saved);", autofill) > autofill,
                "the first-init autofill itself is unchanged");
    }

    @Test
    void formSwitchStillStartsEmptyAndOnlyResizePreservesInput() throws Exception {
        String screen = loginScreen();
        int tick = screen.indexOf("public void tick() {");
        int flag = screen.indexOf("this.clearInputOnNextInit = true;", tick);
        int reinit = screen.indexOf("this.init(this.client, this.width, this.height);", tick);
        assertTrue(tick > 0 && flag > tick && reinit > flag,
                "a real form switch flags the next init to start with empty inputs before re-initialising");
    }
}
