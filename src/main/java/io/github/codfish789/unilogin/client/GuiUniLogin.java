package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/**
 * AuthMe-style modal login / registration screen for 1.8.9 (UX_STANDARD section 2).
 *
 * <ul>
 *   <li>Title is only the form name: Register / Login (localized, no "UniLogin" suffix,
 *       no "First time here?" subtitle).</li>
 *   <li>Each password field has its own 20x20 eye icon button to the right (code-drawn
 *       eye / eye-with-slash, tooltip "Toggle password visibility") instead of a full-width
 *       text toggle.</li>
 *   <li>"Time left" (true remaining seconds from the server-issued Challenge deadline) and
 *       "Attempts left" (Login form only, real server remainingAttempts) sit under the
 *       input fields and above the main button. Local validation never decrements attempts.</li>
 *   <li>Compact layout fits a 427x240 logical window (854x480 at guiScale 2) as well as
 *       1280x720. Esc is ignored; inline errors are red and cleared after a submit attempt.</li>
 * </ul>
 */
public final class GuiUniLogin extends GuiScreen {

    private static final int FIELD_W = 200;
    private static final int FIELD_H = 20;
    private static final int EYE_W = 20;

    private GuiTextField pwField;
    private GuiTextField confirmField;
    private GuiButton submitButton;
    private GuiButton switchButton;
    private GuiButton disconnectButton;
    private EyeButton eyePwButton;
    private EyeButton eyeConfirmButton;
    private int focused; // 0 = password, 1 = confirm
    private boolean showPw;
    private boolean showConfirm;
    private String localErrorKey;
    private String localErrorText;

    // layout (computed per screen size; logical coordinates)
    private int fieldX;
    private int base;
    private int yPw;
    private int yConfirm;
    private int yInfo;
    private int yAttempts;
    private int ySubmit;
    private int ySwitch;
    private int yDisconnect;
    private int yError;
    private int yRules;

    public GuiUniLogin() {
        ClientRuntime.guiOpenedAt = System.currentTimeMillis();
    }

    static void reopen() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (!(mc.currentScreen instanceof GuiUniLogin)) {
                mc.displayGuiScreen(new GuiUniLogin());
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    private boolean registerForm() {
        return ClientRuntime.form == Frames.FORM_REGISTER;
    }

    private void layout() {
        fieldX = this.width / 2 - FIELD_W / 2;
        base = Math.max(6, this.height / 2 - 90);
        yPw = base + 24;
        if (registerForm()) {
            yConfirm = base + 58;
            yInfo = base + 82;
            ySubmit = base + 96;
            ySwitch = base + 120;
            yDisconnect = base + 144;
            yError = base + 170;
            yRules = base + 182;
            yAttempts = -1;
        } else {
            yConfirm = -1;
            yInfo = base + 48;
            yAttempts = base + 59;
            ySubmit = base + 72;
            ySwitch = base + 96;
            yDisconnect = base + 120;
            yError = base + 146;
            yRules = base + 158;
        }
    }

    @Override
    public void initGui() {
        layout();
        this.buttonList.clear();
        pwField = new GuiTextField(0, this.fontRendererObj, fieldX, yPw, FIELD_W, FIELD_H);
        pwField.setMaxStringLength(128);
        confirmField = new GuiTextField(1, this.fontRendererObj, fieldX, yConfirm < 0 ? yPw : yConfirm, FIELD_W, FIELD_H);
        confirmField.setMaxStringLength(128);

        submitButton = new GuiButton(1, fieldX, ySubmit, FIELD_W, FIELD_H, submitLabel());
        switchButton = new GuiButton(2, fieldX, ySwitch, FIELD_W, FIELD_H, ClientRuntime.tr("unilogin.gui.button.switchToChat"));
        disconnectButton = new GuiButton(3, fieldX, yDisconnect, FIELD_W, FIELD_H, ClientRuntime.tr("unilogin.gui.button.disconnect"));
        eyePwButton = new EyeButton(5, fieldX + FIELD_W + 2, yPw, showPw);
        eyeConfirmButton = new EyeButton(6, fieldX + FIELD_W + 2, yConfirm < 0 ? yPw : yConfirm, showConfirm);
        eyeConfirmButton.visible = registerForm();

        this.buttonList.add(submitButton);
        this.buttonList.add(switchButton);
        this.buttonList.add(disconnectButton);
        this.buttonList.add(eyePwButton);
        this.buttonList.add(eyeConfirmButton);

        focused = 0;
        pwField.setFocused(true);
        localErrorKey = null;
        localErrorText = null;
    }

    private String submitLabel() {
        String key = registerForm() ? "unilogin.gui.button.register" : "unilogin.gui.button.login";
        String s = ClientRuntime.tr(key);
        return s == null || s.isEmpty() ? ClientRuntime.tr("unilogin.gui.button.login") : s;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws java.io.IOException {
        if (keyCode == 1) {
            return; // Esc must not close the modal auth GUI
        }
        if (keyCode == 15) { // Tab
            if (registerForm()) {
                focused = focused == 0 ? 1 : 0;
                pwField.setFocused(focused == 0);
                confirmField.setFocused(focused == 1);
            }
            return;
        }
        if (keyCode == 28) { // Enter
            doSubmit();
            return;
        }
        GuiTextField target = (focused == 1 && registerForm()) ? confirmField : pwField;
        if (target != null && target.textboxKeyTyped(typedChar, keyCode)) {
            localErrorKey = null;
            localErrorText = null;
            ClientRuntime.clearError(); // server error stays visible until the player edits
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws java.io.IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (pwField == null || confirmField == null) {
            return;
        }
        boolean inPw = mouseX >= fieldX && mouseX < fieldX + FIELD_W
                && mouseY >= yPw && mouseY < yPw + FIELD_H;
        boolean inCf = registerForm() && mouseX >= fieldX && mouseX < fieldX + FIELD_W
                && mouseY >= yConfirm && mouseY < yConfirm + FIELD_H;
        if (inPw) {
            focused = 0;
        } else if (inCf) {
            focused = 1;
        }
        pwField.setFocused(focused == 0);
        confirmField.setFocused(focused == 1 && registerForm());
        if (inPw) {
            pwField.mouseClicked(mouseX, mouseY, mouseButton);
        } else if (inCf) {
            confirmField.mouseClicked(mouseX, mouseY, mouseButton);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) throws java.io.IOException {
        if (button == null || !button.enabled) {
            return;
        }
        switch (button.id) {
            case 1:
                doSubmit();
                break;
            case 2:
                clearFields();
                ClientRuntime.switchToChat();
                break;
            case 3:
                clearFields();
                ClientRuntime.disconnect();
                break;
            case 5:
                showPw = !showPw;
                if (eyePwButton != null) {
                    eyePwButton.setPlain(showPw);
                }
                break;
            case 6:
                showConfirm = !showConfirm;
                if (eyeConfirmButton != null) {
                    eyeConfirmButton.setPlain(showConfirm);
                }
                break;
            default:
                break;
        }
    }

    private void doSubmit() {
        if (ClientRuntime.pendingRequestId != 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now < ClientRuntime.retryUntil) {
            localErrorKey = "unilogin.error.rate_limited";
            localErrorText = renderError(localErrorKey, java.util.Collections.<String, String>singletonMap(
                    "millis", Long.toString(Math.max(1, ClientRuntime.retryUntil - now))));
            return;
        }
        String pw = pwField == null ? "" : pwField.getText();
        String cf = confirmField == null ? "" : confirmField.getText();
        boolean register = registerForm();
        localErrorKey = null;
        localErrorText = null;
        boolean sent = ClientRuntime.submit(pw, cf, register);
        // Always clear password widgets after a submit attempt (success or local/server error).
        clearFields();
        if (!sent) {
            if (ClientRuntime.errorKey != null) {
                localErrorKey = ClientRuntime.errorKey;
                localErrorText = renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
            } else if (localErrorKey != null && localErrorText == null) {
                localErrorText = renderError(localErrorKey, Collections.<String, String>emptyMap());
            }
            focused = 0;
            if (pwField != null) {
                pwField.setFocused(true);
            }
        }
    }

    private String renderError(String key, Map<String, String> ph) {
        try {
            String s = ClientRuntime.tr(key);
            if (s == null || s.isEmpty()) {
                s = ClientRuntime.tr("unilogin.error.generic");
            }
            if (ph != null) {
                for (Map.Entry<String, String> e : ph.entrySet()) {
                    s = s.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
                }
            }
            return s;
        } catch (Throwable t) {
            return ClientRuntime.tr("unilogin.error.generic");
        }
    }

    private void clearFields() {
        if (pwField != null) {
            pwField.setText("");
            pwField.setFocused(focused == 0);
        }
        if (confirmField != null) {
            confirmField.setText("");
            confirmField.setFocused(focused == 1 && registerForm());
        }
    }

    @Override
    public void onGuiClosed() {
        clearFields();
    }

    /** Called by ClientRuntime when an AuthResult/Error changed state. */
    void onResult() {
        clearFields();
        localErrorKey = null;
        localErrorText = null;
        focused = 0;
        if (pwField != null) {
            pwField.setFocused(true);
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (pwField != null) {
            pwField.updateCursorCounter();
        }
        if (confirmField != null) {
            confirmField.updateCursorCounter();
        }
        layout();
        if (submitButton != null) {
            submitButton.yPosition = ySubmit;
        }
        if (switchButton != null) {
            switchButton.yPosition = ySwitch;
        }
        if (disconnectButton != null) {
            disconnectButton.yPosition = yDisconnect;
        }
        if (eyePwButton != null) {
            eyePwButton.yPosition = yPw;
        }
        if (eyeConfirmButton != null) {
            eyeConfirmButton.yPosition = yConfirm < 0 ? yPw : yConfirm;
            eyeConfirmButton.visible = registerForm();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Frames.Challenge ch = ClientRuntime.challenge;
        if (ch == null) {
            return;
        }
        layout();
        boolean register = registerForm();
        // keep widgets aligned with the freshly computed layout (window resize, form change)
        if (pwField != null) {
            pwField.xPosition = fieldX;
            pwField.yPosition = yPw;
        }
        if (confirmField != null) {
            confirmField.xPosition = fieldX;
            confirmField.yPosition = yConfirm < 0 ? yPw : yConfirm;
            confirmField.setVisible(register);
        }
        if (submitButton != null) {
            submitButton.xPosition = fieldX;
            submitButton.yPosition = ySubmit;
        }
        if (switchButton != null) {
            switchButton.xPosition = fieldX;
            switchButton.yPosition = ySwitch;
        }
        if (disconnectButton != null) {
            disconnectButton.xPosition = fieldX;
            disconnectButton.yPosition = yDisconnect;
        }
        if (eyePwButton != null) {
            eyePwButton.xPosition = fieldX + FIELD_W + 2;
            eyePwButton.yPosition = yPw;
        }
        if (eyeConfirmButton != null) {
            eyeConfirmButton.xPosition = fieldX + FIELD_W + 2;
            eyeConfirmButton.yPosition = yConfirm < 0 ? yPw : yConfirm;
            eyeConfirmButton.visible = register;
        }

        drawRect(0, 0, this.width, this.height, 0xC8101010);
        int cx = this.width / 2;
        int white = 0xFFFFFF;
        int gray = 0xA0A0A0;

        if (ch.welcome != null && !ch.welcome.isEmpty()) {
            drawCenteredString(this.fontRendererObj, ch.welcome, cx, Math.max(2, base - 12), 0xA0FFA0);
        }
        // Title: only Register / Login (no UniLogin brand, no "First time here?" subtitle)
        String titleKey = register ? "unilogin.gui.title.register" : "unilogin.gui.title.login";
        drawCenteredString(this.fontRendererObj, ClientRuntime.tr(titleKey), cx, base, white);

        // field labels
        this.fontRendererObj.drawString(ClientRuntime.tr("unilogin.gui.field.password"), fieldX, yPw - 10, gray);
        if (register) {
            this.fontRendererObj.drawString(ClientRuntime.tr("unilogin.gui.field.confirmPassword"), fieldX, yConfirm - 10, gray);
        }
        renderField(pwField, showPw, fieldX, yPw, FIELD_W, FIELD_H);
        if (register) {
            renderField(confirmField, showConfirm, fieldX, yConfirm, FIELD_W, FIELD_H);
        }

        boolean pending = ClientRuntime.pendingRequestId != 0;
        long now = System.currentTimeMillis();
        submitButton.enabled = !pending && now >= ClientRuntime.retryUntil && !ClientRuntime.kickPending;
        submitButton.displayString = pending ? ClientRuntime.tr("unilogin.gui.error.submitting") : submitLabel();
        switchButton.enabled = !ClientRuntime.kickPending;
        disconnectButton.enabled = true;
        super.drawScreen(mouseX, mouseY, partialTicks);

        // Time left (true auth deadline; Challenge rotation never resets it to full) + Attempts left
        int remaining = ClientRuntime.remainingSeconds();
        String countdown = ClientRuntime.tr("unilogin.gui.label.countdown", "seconds", Integer.toString(remaining));
        drawCenteredString(this.fontRendererObj, countdown, cx, yInfo, remaining <= 10 ? 0xFFFF5555 : 0xFFFF80);
        if (!register && yAttempts >= 0) {
            int attempts = ch.remainingAttempts;
            if (attempts != 0xFF && attempts >= 0) {
                drawCenteredString(this.fontRendererObj,
                        ClientRuntime.tr("unilogin.gui.label.remainingAttempts", "attempts", Integer.toString(attempts)),
                        cx, yAttempts, gray);
            }
        }

        // inline error / pending notice, then rules (wrapped up to 2 lines, kept on screen)
        int rulesY = yRules;
        String errText = localErrorText;
        if (ClientRuntime.errorKey != null) {
            errText = renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
        }
        if (pending) {
            drawCenteredString(this.fontRendererObj, ClientRuntime.tr("unilogin.gui.notice.waiting"), cx, yError, 0xFFFF80);
        } else if (errText != null && !errText.isEmpty()) {
            int h = drawWrappedCentered(errText, yError, 0xFF5555, Math.min(300, this.width - 24), 2);
            if (h > 10) {
                rulesY = yError + h + 2;
            }
        }
        if (ClientRuntime.incompatible) {
            drawCenteredString(this.fontRendererObj, ClientRuntime.tr("unilogin.gui.notice.protocolMismatch"),
                    cx, yError, 0xFFFF80);
        }
        if (rulesY + 8 <= this.height) {
            String rules = ClientRuntime.tr("unilogin.gui.label.passwordRules",
                    "min", Integer.toString(ch.minPasswordLength), "max", Integer.toString(ch.maxPasswordLength));
            drawCenteredString(this.fontRendererObj, rules, cx, rulesY, gray);
        }

        // eye icon tooltips
        if (eyePwButton != null && eyePwButton.visible && hovering(eyePwButton, mouseX, mouseY)) {
            drawHoveringText(Arrays.asList(ClientRuntime.tr("unilogin.gui.tooltip.showPassword")), mouseX, mouseY, this.fontRendererObj);
        } else if (eyeConfirmButton != null && eyeConfirmButton.visible && hovering(eyeConfirmButton, mouseX, mouseY)) {
            drawHoveringText(Arrays.asList(ClientRuntime.tr("unilogin.gui.tooltip.showPassword")), mouseX, mouseY, this.fontRendererObj);
        }
    }

    private static boolean hovering(GuiButton b, int mouseX, int mouseY) {
        return mouseX >= b.xPosition && mouseX < b.xPosition + b.width
                && mouseY >= b.yPosition && mouseY < b.yPosition + b.height;
    }

    /** Draw wrapped centered text; returns the height in pixels. */
    private int drawWrappedCentered(String text, int y, int color, int maxWidth, int maxLines) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        java.util.List<String> lines;
        try {
            lines = this.fontRendererObj.listFormattedStringToWidth(text, Math.max(60, maxWidth));
        } catch (Throwable t) {
            lines = java.util.Collections.singletonList(text);
        }
        if (lines == null || lines.isEmpty()) {
            lines = java.util.Collections.singletonList(text);
        }
        int n = Math.min(lines.size(), Math.max(1, maxLines));
        for (int i = 0; i < n; i++) {
            drawCenteredString(this.fontRendererObj, lines.get(i), this.width / 2, y + i * 10, color);
        }
        return n * 10;
    }

    private void renderField(GuiTextField f, boolean show, int x, int y, int w, int h) {
        drawRect(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFA0A0A0);
        drawRect(x, y, x + w, y + h, 0xFF000000);
        if (f == null) {
            return;
        }
        String text = f.getText();
        String display = show ? text : stars(text.length());
        this.fontRendererObj.drawString(display, x + 4, y + (h - 8) / 2, 0xE0E0E0);
        boolean focusedNow = (f == pwField && focused == 0) || (f == confirmField && focused == 1 && registerForm());
        if (focusedNow) {
            int tx = x + 4 + this.fontRendererObj.getStringWidth(display);
            drawRect(tx, y + 2, tx + 1, y + h - 2, 0xFFFFFFFF);
        }
    }

    private static String stars(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    /**
     * 20x20 eye icon button drawn with rectangles (no text): open eye when the field is
     * hidden (click to reveal) and a red slash over the eye when it is shown (click to hide).
     * Tooltip text is provided by the screen through drawHoveringText.
     */
    static final class EyeButton extends GuiButton {
        private boolean plain;

        EyeButton(int id, int x, int y, boolean plain) {
            super(id, x, y, EYE_W, EYE_W, "");
            this.plain = plain;
        }

        void setPlain(boolean plain) {
            this.plain = plain;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!this.visible) {
                return;
            }
            boolean hover = mouseX >= xPosition && mouseX < xPosition + width
                    && mouseY >= yPosition && mouseY < yPosition + height;
            this.hovered = hover;
            int bg = !enabled ? 0xFF2A2A2A : (hover ? 0xFF5A6A82 : 0xFF3B4658);
            Gui.drawRect(xPosition, yPosition, xPosition + width, yPosition + height, bg);
            Gui.drawRect(xPosition, yPosition, xPosition + width, yPosition + 1, 0xFF8FA3BF);
            Gui.drawRect(xPosition, yPosition + height - 1, xPosition + width, yPosition + height, 0xFF1A2029);
            Gui.drawRect(xPosition, yPosition, xPosition + 1, yPosition + height, 0xFF8FA3BF);
            Gui.drawRect(xPosition + width - 1, yPosition, xPosition + width, yPosition + height, 0xFF1A2029);
            int cx = xPosition + width / 2;
            int cy = yPosition + height / 2;
            int eye = enabled ? 0xFFE6F1FF : 0xFF777777;
            // almond-shaped eye: stacked horizontal bars
            Gui.drawRect(cx - 1, cy - 4, cx + 2, cy - 3, eye);
            Gui.drawRect(cx - 3, cy - 3, cx + 4, cy - 2, eye);
            Gui.drawRect(cx - 5, cy - 2, cx + 6, cy - 1, eye);
            Gui.drawRect(cx - 6, cy - 1, cx + 7, cy + 1, eye);
            Gui.drawRect(cx - 5, cy + 1, cx + 6, cy + 2, eye);
            Gui.drawRect(cx - 3, cy + 2, cx + 4, cy + 3, eye);
            Gui.drawRect(cx - 1, cy + 3, cx + 2, cy + 4, eye);
            // pupil
            Gui.drawRect(cx - 2, cy - 2, cx + 3, cy + 2, 0xFF161A20);
            Gui.drawRect(cx - 1, cy - 2, cx + 2, cy + 2, 0xFF4FC3F7);
            if (plain) {
                // slash = password currently visible
                for (int i = -8; i <= 8; i++) {
                    Gui.drawRect(cx + i, cy + i, cx + i + 2, cy + i + 2, 0xFFFF6B6B);
                }
            }
        }
    }
}
