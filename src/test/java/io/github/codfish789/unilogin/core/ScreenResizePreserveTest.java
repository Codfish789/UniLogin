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
        int keepPassword = screen.indexOf("String keepPassword = this.passwordField == null ? \"\" : this.passwordField.getValue();");
        int keepConfirm = screen.indexOf("String keepConfirm = this.confirmField == null ? \"\" : this.confirmField.getValue();", keepPassword);
        assertTrue(keepPassword > 0 && keepConfirm > keepPassword,
                "init captures the current password/confirm text before rebuilding");
        int restore = screen.indexOf("if (!keepPassword.isEmpty()) {", keepConfirm);
        int setValue = screen.indexOf("this.passwordField.setValue(keepPassword);", restore);
        int cursor = screen.indexOf("this.passwordField.moveCursorToEnd(false);", setValue);
        assertTrue(restore > keepConfirm && setValue > restore && cursor > setValue,
                "init restores the captured password after rebuilding and moves the cursor to the end");
        int confirmRestore = screen.indexOf("if (!keepConfirm.isEmpty()) {", restore);
        int confirmSet = screen.indexOf("this.confirmField.setValue(keepConfirm);", confirmRestore);
        int confirmCursor = screen.indexOf("this.confirmField.moveCursorToEnd(false);", confirmSet);
        assertTrue(confirmRestore > restore && confirmSet > confirmRestore && confirmCursor > confirmSet,
                "init restores the captured confirm text too");
        int firstInit = screen.indexOf("boolean firstInit = !this.rememberInitialized;", restore);
        assertTrue(firstInit > 0 && screen.indexOf("this.passwordField.setValue(saved);", firstInit) > firstInit,
                "once-per-screen autofill stays unchanged and only runs on the first LOGIN init");
    }

    @Test
    void formSwitchStillStartsEmptyAndOnlyResizePreservesInput() throws Exception {
        String screen = loginScreen();
        int tick = screen.indexOf("public void tick() {");
        int clearPw = screen.indexOf("this.passwordField.setValue(\"\");", tick);
        int clearConfirm = screen.indexOf("this.confirmField.setValue(\"\");", clearPw);
        int rebuild = screen.indexOf("this.rebuildWidgets();", clearConfirm);
        assertTrue(tick > 0 && clearPw > tick && clearConfirm > clearPw && rebuild > clearConfirm,
                "a real form switch clears the fields before rebuildWidgets() re-enters init()");
    }
}
