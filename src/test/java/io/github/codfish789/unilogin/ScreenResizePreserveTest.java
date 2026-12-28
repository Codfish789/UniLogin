package io.github.codfish789.unilogin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression pins for the residual NeoForge client fix: resizing the window / changing GUI scale
 * re-enters {@code AuthScreen.init()} and must keep the passwords (typed or autofilled) already in
 * the fields. Form switches and error resets still clear them, and remember autofill still runs
 * only on the first init of a screen instance.
 */
class ScreenResizePreserveTest {
    private static final String SCREEN =
            "src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java";

    private static String read(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    private static String squash(String s) {
        return s.replaceAll("\\s+", "");
    }

    private static String method(String src, String signature) {
        int start = src.indexOf(signature);
        assertTrue(start >= 0, "missing method: " + signature);
        int brace = src.indexOf('{', start);
        int depth = 0;
        for (int i = brace; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(start, i + 1);
                }
            }
        }
        throw new AssertionError("unbalanced method: " + signature);
    }

    @Test
    void initKeepsTypedPasswordsAcrossResizeAndScaleChange() throws Exception {
        String src = read(SCREEN);
        String init = squash(method(src, "protected void init()"));

        String capture = "StringkeepPassword=this.passwordBox==null?\"\":this.passwordBox.getValue();"
                + "StringkeepConfirm=this.confirmBox==null?\"\":this.confirmBox.getValue();";
        int captureIdx = init.indexOf(capture);
        int newPassword = init.indexOf("this.passwordBox=newEditBox(");
        int newConfirm = init.indexOf("this.confirmBox=newEditBox(");
        assertTrue(captureIdx >= 0,
                "init must snapshot previously typed passwords before replacing the EditBoxes");
        assertTrue(newPassword > captureIdx && newConfirm > captureIdx,
                "snapshot happens before the old password/confirm fields are rebuilt");

        String restorePassword = "if(!keepPassword.isEmpty()){this.passwordBox.setValue(keepPassword);"
                + "this.passwordBox.setCursorPosition(keepPassword.length());"
                + "this.passwordBox.setHighlightPos(keepPassword.length());}";
        String restoreConfirm = "if(!keepConfirm.isEmpty()){this.confirmBox.setValue(keepConfirm);"
                + "this.confirmBox.setCursorPosition(keepConfirm.length());"
                + "this.confirmBox.setHighlightPos(keepConfirm.length());}";
        int restorePwIdx = init.indexOf(restorePassword);
        int restoreCfIdx = init.indexOf(restoreConfirm);
        assertTrue(restorePwIdx > newPassword,
                "password is restored into the rebuilt field with the caret/highlight at the end");
        assertTrue(restoreCfIdx > newConfirm,
                "confirm password is restored into the rebuilt field with the caret/highlight at the end");

        int firstInit = init.indexOf("booleanfirstInit=this.autofillPending;this.autofillPending=false;");
        int autofill = init.indexOf("if(this.passwordBox.getValue().length()==0){this.passwordBox.setValue(saved);}");
        assertTrue(firstInit > restorePwIdx && firstInit > restoreCfIdx,
                "restore runs before the first-init-only autofill");
        assertTrue(autofill > firstInit
                        && init.contains("if(form!=Protocol.FORM_LOGIN){this.rememberChecked=false;}elseif(firstInit){"),
                "autofill stays gated by firstInit and only fills an empty password field");
    }

    @Test
    void formSwitchAndErrorResetStillClearBeforeReinit() throws Exception {
        String src = read(SCREEN);
        String updateForm = squash(method(src, "void updateForm(int newForm)"));
        String registeredOnly = squash(method(src, "void onRegisteredOnly()"));
        String serverError = squash(method(src, "void onServerError(boolean formChanged)"));
        String clearSecrets = squash(method(src, "private void clearSecrets()"));

        assertTrue(updateForm.contains("form=newForm;clearSecrets();"),
                "form switch clears old boxes before init() snapshots them");
        assertTrue(updateForm.indexOf("clearSecrets();") < updateForm.indexOf("this.init();"),
                "updateForm clears before rebuilding widgets");
        assertTrue(registeredOnly.indexOf("clearSecrets();") > 0
                        && registeredOnly.indexOf("this.init();") > registeredOnly.indexOf("clearSecrets();"),
                "register-success re-init clears before rebuilding widgets");
        assertTrue(serverError.contains("if(formChanged){clearWidgets();init();}"),
                "form-changing server errors still rebuild through init()");
        assertTrue(serverError.indexOf("clearSecrets();") < serverError.indexOf("init();"),
                "server errors clear before rebuilding widgets");
        assertTrue(clearSecrets.contains("passwordBox.setValue(\"\");")
                        && clearSecrets.contains("confirmBox.setValue(\"\");"),
                "clearSecrets empties both fields, so a switch/reset init snapshots empty strings");
    }
}
