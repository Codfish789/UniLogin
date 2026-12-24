package io.github.codfish789.unilogin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;

import java.util.Map;

/**
 * Modal UniLogin login / registration / first-password screen for 1.12.2, following the
 * post-preview UX standard (AuthMe-style):
 *
 * <ul>
 *   <li>heading is only the localized form name (Register / Login / Set Password); no product
 *       title and no subtitle;</li>
 *   <li>each password field has its own 20x20 eye icon button immediately to its right
 *       (code-drawn eye, no text on the button) toggling that field between masked and plain;</li>
 *   <li>Time left (server authDeadline countdown) and Attempts left (real server count, LOGIN
 *       form only, hidden for 0xFF/unknown) sit below the fields and above the action buttons;</li>
 *   <li>Esc / inventory / other mod popups cannot dismiss it; only its own buttons, a
 *       successful AuthResult/active OK, a KICK packet, MODE_STATE(guiOpen=0), a mode switch
 *       or disconnection close it.</li>
 * </ul>
 *
 * Passwords live only in the text fields and are cleared after every submit attempt and on
 * close; nothing here is persisted.
 */
public final class GuiUniLogin extends GuiScreen {

    private static final int FIELD_W = 220;
    private static final int EYE_GAP = 2;

    private GuiTextField pwField;
    private GuiTextField confirmField;
    private GuiButton submitButton;
    private GuiButton switchButton;
    private GuiButton disconnectButton;
    private EyeButton pwEye;
    private EyeButton cfEye;
    private boolean revealPw;
    private boolean revealConfirm;
    private int focused; // 0 = password, 1 = confirm
    private String localErrorKey;
    private String localErrorText;

    // Adaptive layout (computed from height/width in initGui). 854x480 @ guiScale 2 is a
    // 427x240 logical screen: the compact block keeps every control on-screen and unclipped.
    private int layoutFieldW;
    private int layoutInputW;
    private int layoutWidgetH;
    private int layoutEyeSize;
    private int titleY;
    private int welcomeY;
    private int errorY;
    private int rulesY;
    private int passwordY;
    private int confirmY;
    private int statusTimeY;
    private int statusAttemptsY;
    private int submitY;
    private int chatY;
    private int disconnectY;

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
        return ClientRuntime.form == io.github.codfish789.unilogin.protocol.Frames.FORM_REGISTER;
    }

    private String submitLabel() {
        String key = registerForm() ? "unilogin.gui.button.register" : "unilogin.gui.button.login";
        String s = ClientRuntime.tr(key);
        return s == null || s.isEmpty() ? ClientRuntime.tr("unilogin.gui.button.login") : s;
    }

    private void computeLayout() {
        int h = this.height;
        this.layoutFieldW = Math.min(FIELD_W, Math.max(120, this.width - 24));
        this.layoutWidgetH = h >= 240 ? 20 : Math.max(12, (int) Math.round(20 * Math.max(0.55, h / 240.0)));
        this.layoutEyeSize = this.layoutWidgetH;
        this.layoutInputW = Math.max(60, this.layoutFieldW - this.layoutEyeSize - EYE_GAP);
        if (h >= 300) {
            // airy tall-window layout, vertically centred
            int top = Math.max(24, (h - 244) / 2);
            titleY = top;
            welcomeY = top + 18;
            errorY = top + 36;
            rulesY = top + 54;
            passwordY = top + 72;
            confirmY = top + 100;
            statusTimeY = top + 128;
            statusAttemptsY = top + 142;
            submitY = top + 164;
            chatY = top + 190;
            disconnectY = top + 216;
        } else if (h >= 240) {
            // compact block designed for 240 logical px; centred vertically
            int top = Math.max(2, (h - 180) / 2);
            titleY = top;
            welcomeY = top + 10;
            errorY = top + 20;
            rulesY = top + 31;
            passwordY = top + 43;
            confirmY = top + 66;
            statusTimeY = top + 90;
            statusAttemptsY = top + 101;
            submitY = top + 114;
            chatY = top + 136;
            disconnectY = top + 158;
        } else {
            // very small logical heights (e.g. 480x270 @3): proportionally fit the 240 design
            double s = Math.max(0.55, h / 240.0);
            titleY = (int) Math.round(8 * s);
            welcomeY = (int) Math.round(18 * s);
            errorY = (int) Math.round(28 * s);
            rulesY = (int) Math.round(39 * s);
            passwordY = (int) Math.round(51 * s);
            confirmY = (int) Math.round(74 * s);
            statusTimeY = (int) Math.round(98 * s);
            statusAttemptsY = (int) Math.round(109 * s);
            submitY = (int) Math.round(122 * s);
            chatY = (int) Math.round(144 * s);
            disconnectY = (int) Math.round(166 * s);
        }
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
        computeLayout();
        int cx = this.width / 2;
        int left = cx - layoutFieldW / 2;
        int eyeX = left + layoutFieldW - layoutEyeSize;
        int eyeYOff = Math.max(0, (layoutWidgetH - layoutEyeSize) / 2);

        pwField = new GuiTextField(0, this.fontRenderer, left, passwordY, layoutInputW, layoutWidgetH);
        pwField.setMaxStringLength(128);
        pwField.setText("");
        confirmField = new GuiTextField(1, this.fontRenderer, left, confirmY, layoutInputW, layoutWidgetH);
        confirmField.setMaxStringLength(128);
        confirmField.setText("");

        submitButton = new GuiButton(1, left, submitY, layoutFieldW, layoutWidgetH, submitLabel());
        switchButton = new GuiButton(2, left, chatY, layoutFieldW, layoutWidgetH,
                ClientRuntime.tr("unilogin.gui.button.switchToChat"));
        disconnectButton = new GuiButton(3, left, disconnectY, layoutFieldW, layoutWidgetH,
                ClientRuntime.tr("unilogin.gui.button.disconnect"));
        pwEye = new EyeButton(4, eyeX, passwordY + eyeYOff, layoutEyeSize,
                ClientRuntime.tr("unilogin.gui.button.showPassword"));
        cfEye = new EyeButton(5, eyeX, confirmY + eyeYOff, layoutEyeSize,
                ClientRuntime.tr("unilogin.gui.button.showPassword"));

        this.buttonList.add(pwEye);
        this.buttonList.add(cfEye);
        this.buttonList.add(submitButton);
        this.buttonList.add(switchButton);
        this.buttonList.add(disconnectButton);

        revealPw = false;
        revealConfirm = false;
        pwEye.revealed = false;
        cfEye.revealed = false;
        focused = 0;
        pwField.setFocused(true);
        confirmField.setFocused(false);
        localErrorKey = null;
        localErrorText = null;
        applyFormVisibility();
    }

    private void applyFormVisibility() {
        boolean reg = registerForm();
        if (cfEye != null) {
            cfEye.visible = reg;
        }
        if (confirmField != null) {
            confirmField.setVisible(reg);
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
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
        if (keyCode == 28 || keyCode == 156) { // Enter / numpad Enter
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
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        try {
            super.mouseClicked(mouseX, mouseY, mouseButton);
        } catch (Throwable ignored) {
            // button click errors must not break the modal
        }
        if (pwField == null || confirmField == null) {
            return;
        }
        boolean inPw = mouseX >= pwField.x && mouseX < pwField.x + pwField.width
                && mouseY >= pwField.y && mouseY < pwField.y + pwField.height;
        boolean inCf = registerForm() && mouseX >= confirmField.x && mouseX < confirmField.x + confirmField.width
                && mouseY >= confirmField.y && mouseY < confirmField.y + confirmField.height;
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
    protected void actionPerformed(GuiButton button) {
        if (button == null || !button.enabled || !button.visible) {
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
            case 4:
                revealPw = !revealPw;
                pwEye.revealed = revealPw;
                break;
            case 5:
                revealConfirm = !revealConfirm;
                cfEye.revealed = revealConfirm;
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
            localErrorText = ClientRuntime.tr("unilogin.error.rate_limited",
                    "millis", Long.toString(Math.max(1, ClientRuntime.retryUntil - now)));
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
                localErrorText = renderError(localErrorKey, java.util.Collections.<String, String>emptyMap());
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
        }
        if (confirmField != null) {
            confirmField.setText("");
        }
        focused = 0;
        if (pwField != null) {
            pwField.setFocused(true);
        }
        if (confirmField != null) {
            confirmField.setFocused(false);
        }
        revealPw = false;
        revealConfirm = false;
        if (pwEye != null) {
            pwEye.revealed = false;
        }
        if (cfEye != null) {
            cfEye.revealed = false;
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
        applyFormVisibility();
        if (submitButton != null) {
            submitButton.displayString = submitLabel();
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
    }

    /** Centered text trimmed to the screen width so 427px logical screens never clip. */
    private void drawCenteredTrimmed(String text, int y, int color) {
        if (text == null) {
            return;
        }
        int maxW = Math.max(40, this.width - 16);
        String out = this.fontRenderer.getStringWidth(text) > maxW
                ? this.fontRenderer.trimStringToWidth(text, maxW) : text;
        drawCenteredString(this.fontRenderer, out, this.width / 2, y, color);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        boolean register = registerForm();
        drawRect(0, 0, this.width, this.height, 0xD0101018);

        // Heading is only the localized form name; no product name and no subtitle.
        String titleKey = register ? "unilogin.gui.title.register" : "unilogin.gui.title.login";
        drawCenteredTrimmed(ClientRuntime.tr(titleKey), titleY, 0xFFFFFFFF);

        FramesHolder h = new FramesHolder();
        if (h.ch != null && h.ch.welcome != null && !h.ch.welcome.isEmpty()) {
            drawCenteredTrimmed(h.ch.welcome, welcomeY, 0xFF9AE6A0);
        }
        String rules = ClientRuntime.tr("unilogin.gui.label.passwordRules",
                "min", Integer.toString(h.ch == null ? 6 : h.ch.minPasswordLength),
                "max", Integer.toString(h.ch == null ? 64 : h.ch.maxPasswordLength));
        drawCenteredTrimmed(rules, rulesY, 0xFF9090A0);

        // Real server countdown (authDeadline based) and real remaining attempts.
        drawCenteredTrimmed(ClientRuntime.tr("unilogin.gui.label.countdown",
                "seconds", Integer.toString(ClientRuntime.remainingSeconds())), statusTimeY, 0xFFB0B0C0);
        if (ClientRuntime.showAttempts(register)) {
            drawCenteredTrimmed(ClientRuntime.tr("unilogin.gui.label.remainingAttempts",
                    "attempts", Integer.toString(ClientRuntime.remainingAttempts)), statusAttemptsY, 0xFFB0B0C0);
        }

        // Inline error / notice line (between rules and fields, or under the status rows if tall).
        String errText = localErrorText;
        int errColor = 0xFFFF6060;
        if (ClientRuntime.errorKey != null) {
            errText = renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
        }
        if (errText == null || errText.isEmpty()) {
            if (ClientRuntime.pendingRequestId != 0) {
                errText = ClientRuntime.tr("unilogin.gui.notice.waiting");
                errColor = 0xFFFFD060;
            } else if (ClientRuntime.incompatible) {
                errText = ClientRuntime.tr("unilogin.gui.notice.protocolMismatch");
                errColor = 0xFFFFD060;
            }
        }
        if (errText != null && !errText.isEmpty()) {
            drawCenteredTrimmed(errText, errorY, errColor);
        }

        boolean pending = ClientRuntime.pendingRequestId != 0;
        long now = System.currentTimeMillis();
        if (submitButton != null) {
            submitButton.enabled = !pending && now >= ClientRuntime.retryUntil && !ClientRuntime.kickPending;
            submitButton.displayString = pending ? ClientRuntime.tr("unilogin.gui.error.submitting") : submitLabel();
            submitButton.y = submitY;
            switchButton.y = chatY;
            disconnectButton.y = disconnectY;
            switchButton.enabled = !ClientRuntime.kickPending;
            disconnectButton.enabled = true;
            pwEye.enabled = !pending;
            cfEye.enabled = !pending;
        }
        super.drawScreen(mouseX, mouseY, partialTicks);

        // Custom field rendering (masked unless this field's eye toggle is on).
        drawField(pwField, revealPw, "unilogin.gui.placeholder.password", focused == 0);
        if (register) {
            drawField(confirmField, revealConfirm, "unilogin.gui.placeholder.confirmPassword", focused == 1);
        }

        // Eye-button tooltips (button text is kept as its accessible label but never drawn).
        if (pwEye != null && pwEye.visible && isHover(pwEye, mouseX, mouseY)) {
            drawHoveringText(pwEye.displayString, mouseX, mouseY);
        } else if (cfEye != null && cfEye.visible && isHover(cfEye, mouseX, mouseY)) {
            drawHoveringText(cfEye.displayString, mouseX, mouseY);
        }
    }

    private static boolean isHover(GuiButton b, int mouseX, int mouseY) {
        return mouseX >= b.x && mouseX < b.x + b.width && mouseY >= b.y && mouseY < b.y + b.height;
    }

    private void drawField(GuiTextField f, boolean reveal, String placeholderKey, boolean focusedNow) {
        if (f == null) {
            return;
        }
        int x = f.x;
        int y = f.y;
        int w = f.width;
        int h = f.height;
        int border = focusedNow ? 0xFFB0B0D0 : 0xFF6E6E82;
        drawRect(x - 1, y - 1, x + w + 1, y + h + 1, border);
        drawRect(x, y, x + w, y + h, 0xFF000000);
        String text = f.getText();
        String display;
        int color = 0xFFE8E8F0;
        if (text == null || text.isEmpty()) {
            display = ClientRuntime.tr(placeholderKey);
            color = 0xFF6A6A78;
        } else if (reveal) {
            display = text;
        } else {
            display = stars(text.length());
        }
        int ty = y + (h - 8) / 2;
        this.fontRenderer.drawString(display, x + 4, ty, color);
        if (focusedNow) {
            int tx = x + 4 + this.fontRenderer.getStringWidth(display);
            if (text != null && !text.isEmpty() && !reveal) {
                tx = x + 4 + this.fontRenderer.getStringWidth(stars(text.length()));
            }
            if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
                drawRect(tx, y + 3, tx + 1, y + h - 3, 0xFFFFFFFF);
            }
        }
    }

    private static String stars(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    /** Snapshot holder so a stale Challenge reference is never held across drawing. */
    private static final class FramesHolder {
        final io.github.codfish789.unilogin.protocol.Frames.Challenge ch = ClientRuntime.challenge;
    }

    /**
     * Small square eye-icon button beside its password field. Its {@code displayString}
     * stays the localized Show/Hide password label (tooltip + accessible name); the button
     * itself draws only a code-drawn eye outline/pupil, plus a diagonal slash when revealed.
     */
    static final class EyeButton extends GuiButton {
        boolean revealed;

        EyeButton(int id, int x, int y, int size, String label) {
            super(id, x, y, size, size, label);
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY, float partialTicks) {
            if (!this.visible) {
                return;
            }
            boolean hover = this.enabled && isHover(this, mouseX, mouseY);
            int bg = !this.enabled ? 0xFF24242C : (hover ? 0xFF4A4A5A : 0xFF2E2E38);
            int border = !this.enabled ? 0xFF44444E : (hover ? 0xFFB0B0D0 : 0xFF6E6E82);
            int icon = !this.enabled ? 0xFF6E6E78 : 0xFFE8E8F0;
            Gui.drawRect(this.x, this.y, this.x + this.width, this.y + this.height, bg);
            Gui.drawRect(this.x, this.y, this.x + this.width, this.y + 1, border);
            Gui.drawRect(this.x, this.y + this.height - 1, this.x + this.width, this.y + this.height, border);
            Gui.drawRect(this.x, this.y, this.x + 1, this.y + this.height, border);
            Gui.drawRect(this.x + this.width - 1, this.y, this.x + this.width, this.y + this.height, border);
            drawEye(this.x, this.y, this.width, this.height, icon, this.revealed);
            // displayString intentionally not drawn: the eye is drawn, the label is the tooltip.
            String label = ClientRuntime.tr(this.revealed
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword");
            if (label != null && !label.isEmpty()) {
                this.displayString = label;
            }
        }

        /** Code-drawn eye: almond outline + pupil; revealed state adds a diagonal slash. */
        private static void drawEye(int x, int y, int w, int h, int color, boolean slashed) {
            int cx = x + w / 2;
            int cy = y + h / 2;
            int hw = Math.max(4, Math.min(6, w / 2 - 3));
            int hh = Math.max(2, Math.min(3, h / 2 - 6));
            for (int dx = -hw; dx <= hw; dx++) {
                int dy = (int) Math.round(hh * (1.0 - (double) (dx * dx) / (double) (hw * hw)));
                Gui.drawRect(cx + dx, cy - dy, cx + dx + 1, cy - dy + 1, color);
                Gui.drawRect(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
            }
            Gui.drawRect(cx - 1, cy - 1, cx + 2, cy + 2, color); // pupil
            if (slashed) {
                for (int i = -hw; i <= hw; i++) {
                    Gui.drawRect(cx + i, cy + i, cx + i + 1, cy + i + 1, color);
                }
            }
        }
    }
}
