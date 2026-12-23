package io.github.codfish789.unilogin.client;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumChatFormatting;

/**
 * Modal UniLogin login / registration / first-password screen (1.7.10). Esc, inventory
 * key and other mod popups cannot dismiss it; only its own buttons, a successful
 * AuthResult/active OK, a KICK packet, MODE_STATE(guiOpen=0) or disconnection close it.
 * Password fields are masked by default; the real text lives only in the text fields and
 * is cleared after every submit attempt and on close.
 */
public final class GuiUniLogin extends GuiScreen {

    private GuiTextField pwField;
    private GuiTextField confirmField;
    private GuiButton submitButton;
    private GuiButton toggleButton;
    private GuiButton switchButton;
    private GuiButton disconnectButton;
    private int focused; // 0 = password, 1 = confirm
    private boolean showPassword;
    private String localErrorKey;
    private String localErrorText;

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

    @Override
    public void initGui() {
        this.buttonList.clear();
        int cx = this.width / 2;
        int top = Math.max(30, this.height / 2 - 92);
        int fieldX = cx - 100;
        pwField = new GuiTextField(this.fontRendererObj, fieldX, top + 26, 200, 20);
        pwField.setMaxStringLength(128);
        confirmField = new GuiTextField(this.fontRendererObj, fieldX, top + 26, 200, 20);
        confirmField.setMaxStringLength(128);
        submitButton = new GuiButton(1, cx - 100, top + 58, 200, 20, submitLabel());
        switchButton = new GuiButton(2, cx - 100, top + 82, 200, 20, ClientRuntime.tr("unilogin.gui.button.switchToChat"));
        toggleButton = new GuiButton(4, cx + 106, top + 26, 44, 20, ClientRuntime.tr("unilogin.gui.button.showPassword"));
        disconnectButton = new GuiButton(3, cx - 100, top + 106, 200, 20, ClientRuntime.tr("unilogin.gui.button.disconnect"));
        this.buttonList.add(submitButton);
        this.buttonList.add(switchButton);
        this.buttonList.add(toggleButton);
        this.buttonList.add(disconnectButton);
        focused = 0;
        pwField.setFocused(true);
        localErrorKey = null;
        localErrorText = null;
    }

    private boolean registerForm() {
        return ClientRuntime.form == io.github.codfish789.unilogin.protocol.Frames.FORM_REGISTER;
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
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (pwField == null || confirmField == null) {
            return;
        }
        boolean inPw = mouseX >= pwField.xPosition && mouseX < pwField.xPosition + pwField.width
                && mouseY >= pwField.yPosition - 12 && mouseY < pwField.yPosition + pwField.height;
        boolean inCf = registerForm() && mouseX >= confirmField.xPosition && mouseX < confirmField.xPosition + confirmField.width
                && mouseY >= confirmField.yPosition - 12 && mouseY < confirmField.yPosition + confirmField.height;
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
            case 4:
                showPassword = !showPassword;
                button.displayString = ClientRuntime.tr(showPassword
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword");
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

    private String renderError(String key, java.util.Map<String, String> ph) {
        try {
            String s = ClientRuntime.tr(key);
            if (s == null || s.isEmpty()) {
                s = ClientRuntime.tr("unilogin.error.generic");
            }
            if (ph != null) {
                for (java.util.Map.Entry<String, String> e : ph.entrySet()) {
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
        if (pwField != null) {
            pwField.setFocused(focused == 0);
        }
        if (confirmField != null) {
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

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        FramesHolder h = new FramesHolder();
        if (h.ch == null) {
            return;
        }
        drawRect(0, 0, this.width, this.height, 0xC8101010);
        int cx = this.width / 2;
        int top = Math.max(30, this.height / 2 - 92);
        int white = 0xFFFFFF;
        int gray = 0xA0A0A0;
        String titleKey = registerForm() ? "unilogin.gui.title.register" : "unilogin.gui.title.login";
        drawCenteredString(this.fontRendererObj, ClientRuntime.tr(titleKey), cx, top - 12, white);
        String subKey = registerForm() ? "unilogin.gui.subtitle.register" : "unilogin.gui.subtitle.login";
        drawCenteredString(this.fontRendererObj, ClientRuntime.tr(subKey), cx, top + 2, gray);
        if (h.ch.welcome != null && !h.ch.welcome.isEmpty()) {
            drawCenteredString(this.fontRendererObj, h.ch.welcome, cx, top - 30, 0xA0FFA0);
        }
        // labels
        this.fontRendererObj.drawString(ClientRuntime.tr("unilogin.gui.field.password"), cx - 100, top + 14, gray);
        boolean register = registerForm();
        if (register) {
            this.fontRendererObj.drawString(ClientRuntime.tr("unilogin.gui.field.confirmPassword"), cx - 100, top + 48, gray);
        }
        // password fields (masked unless toggled)
        renderField(pwField, showPassword, cx - 100, top + 26, 200, 20);
        int confirmY = top + 48;
        if (register) {
            confirmField.yPosition = confirmY + 12;
            renderField(confirmField, showPassword, cx - 100, confirmField.yPosition, 200, 20);
        }
        // buttons: reposition submit/switch/disconnect below the fields
        int base = register ? top + 82 : top + 58;
        submitButton.yPosition = base;
        toggleButton.yPosition = top + 26;
        switchButton.yPosition = base + 24;
        disconnectButton.yPosition = base + 48;
        boolean pending = ClientRuntime.pendingRequestId != 0;
        long now = System.currentTimeMillis();
        submitButton.enabled = !pending && now >= ClientRuntime.retryUntil && !ClientRuntime.kickPending;
        submitButton.displayString = pending ? ClientRuntime.tr("unilogin.gui.error.submitting") : submitLabel();
        toggleButton.displayString = ClientRuntime.tr(showPassword
                ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword");
        switchButton.enabled = !ClientRuntime.kickPending;
        disconnectButton.enabled = true;
        super.drawScreen(mouseX, mouseY, partialTicks);

        int infoY = base + 72;
        long opened = ClientRuntime.guiOpenedAt;
        long elapsed = opened <= 0 ? 0 : (now - opened) / 1000;
        int remaining = (int) Math.max(0, h.ch.authTimeoutSeconds - elapsed);
        String countdown = ClientRuntime.tr("unilogin.gui.label.countdown", "seconds", Integer.toString(remaining));
        drawCenteredString(this.fontRendererObj, countdown, cx, infoY, 0xFFFF80);
        // countdown bar
        int barW = 200;
        int barX = cx - 100;
        drawRect(barX, infoY + 11, barX + barW, infoY + 15, 0xFF303030);
        int filled = (int) (barW * Math.min(1.0, Math.max(0.0, (double) remaining
                / Math.max(1, h.ch.authTimeoutSeconds))));
        drawRect(barX, infoY + 11, barX + filled, infoY + 15, remaining <= 10 ? 0xFFFF5555 : 0xFF55FF55);
        String attempts = ClientRuntime.tr("unilogin.gui.label.remainingAttempts",
                "attempts", Integer.toString(h.ch.remainingAttempts));
        drawCenteredString(this.fontRendererObj, attempts, cx, infoY + 20, gray);
        String rules = ClientRuntime.tr("unilogin.gui.label.passwordRules",
                "min", Integer.toString(h.ch.minPasswordLength), "max", Integer.toString(h.ch.maxPasswordLength));
        drawCenteredString(this.fontRendererObj, rules, cx, infoY + 32, gray);
        // inline error: server error takes precedence over local; cleared after submit
        String errText = localErrorText;
        if (ClientRuntime.errorKey != null) {
            errText = renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
        }
        if (pending) {
            drawCenteredString(this.fontRendererObj, ClientRuntime.tr("unilogin.gui.notice.waiting"), cx, infoY + 48, 0xFFFF80);
        } else if (errText != null && !errText.isEmpty()) {
            drawCenteredString(this.fontRendererObj, errText, cx, infoY + 48, 0xFF5555);
        }
        if (ClientRuntime.incompatible) {
            drawCenteredString(this.fontRendererObj, ClientRuntime.tr("unilogin.gui.notice.protocolMismatch"),
                    cx, infoY + 62, 0xFFFF80);
        }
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

    /** Snapshot holder to avoid holding a Challenge reference across drawing. */
    private static final class FramesHolder {
        final io.github.codfish789.unilogin.protocol.Frames.Challenge ch = ClientRuntime.challenge;
    }
}
