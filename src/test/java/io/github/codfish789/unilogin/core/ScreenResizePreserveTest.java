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
        int previousPassword = screen.indexOf("String previousPassword = this.passwordField != null ? this.passwordField.getText() : null;");
        int previousConfirm = screen.indexOf("String previousConfirm = this.confirmField != null ? this.confirmField.getText() : null;", previousPassword);
        int previousForm = screen.indexOf("boolean previousRegisterForm = this.registerForm;", previousConfirm);
        assertTrue(previousPassword > 0 && previousConfirm > previousPassword && previousForm > previousConfirm,
                "init captures the current password/confirm text and form before rebuilding");
        int guard = screen.indexOf("if (previousPassword != null && previousRegisterForm == this.registerForm) {", previousForm);
        int restore = screen.indexOf("this.passwordField.setText(previousPassword);", guard);
        int confirmRestore = screen.indexOf("this.confirmField.setText(previousConfirm);", restore);
        assertTrue(guard > previousForm && restore > guard && confirmRestore > restore,
                "same-form rebuild (resize) restores password and confirm; a form switch keeps fields empty");
        int autofill = screen.indexOf("if (!this.rememberInitialized) {", previousForm);
        assertTrue(autofill > 0 && autofill < guard, "autofill still runs only once per screen before the restore");
    }

    @Test
    void formSwitchStillStartsEmptyAndOnlyResizePreservesInput() throws Exception {
        String screen = loginScreen();
        int init = screen.indexOf("protected void init() {");
        int previousForm = screen.indexOf("boolean previousRegisterForm = this.registerForm;", init);
        int guard = screen.indexOf("if (previousPassword != null && previousRegisterForm == this.registerForm) {", previousForm);
        assertTrue(previousForm > init && guard > previousForm,
                "restore is guarded by same-form equality, so a real form switch still starts empty");
    }
}
