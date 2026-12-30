package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.protocol.Frames;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Modal UniLogin login / registration / first-password screen following the approved vanilla
 * UI style v2 (VANILLA_PILOT_BRIEF + v2-01..v2-03, 2026-12-27).
 *
 * <p>Vanilla look: original dirt menu background, white 1x non-bold title/labels with shadow,
 * native grey {@link GuiButton}s, vanilla black-filled/light-bordered input fields with white
 * text and grey #808080 placeholders, 20x20 vanilla grey eye buttons with a code-drawn eye/red
 * slash, measured secondary buttons and a bottom Time left / Attempts left status line. No dark
 * scrim, panels, aurora or custom button colours are used.</p>
 *
 * <p>All pre-existing behaviour is preserved: Enter submits, Tab switches fields, Esc is modal,
 * eye toggles are independent, inline error/notice handling, countdown from the server auth
 * deadline, real remaining attempts, no password persistence and clearing on close.</p>
 */
public final class GuiUniLogin extends GuiScreen {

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
    private boolean rememberChecked;
    private boolean rememberInitialized;

    // logical layout (427x240 base, vertically centred in taller canvases)
    private int offsetY;
    private int contentX;
    private int eyeX;
    private int headingY;
    private int passLabelY;
    private int passBoxY;
    private int rememberY;
    private int confirmLabelY;
    private int confirmBoxY;
    private int rulesY;
    private int infoY;
    private int submitY;
    private int secondaryY;
    private int statusY;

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

    private String submitLabel() {
        String key = registerForm() ? "unilogin.gui.button.register" : "unilogin.gui.button.login";
        String s = ClientRuntime.tr(key);
        return s == null || s.isEmpty() ? ClientRuntime.tr("unilogin.gui.button.login") : s;
    }

    private void computeLayout() {
        int w = Math.max(1, this.width);
        int h = Math.max(1, this.height);
        this.offsetY = VanillaUiLayout.verticalOffset(h);
        this.contentX = Math.round((w - VanillaUiLayout.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + VanillaUiLayout.INPUT_W + VanillaUiLayout.EYE_GAP;
        this.headingY = this.offsetY + VanillaUiLayout.HEADING_Y;
        this.rememberY = this.offsetY + VanillaUiLayout.LOGIN_REMEMBER_Y;
        this.confirmLabelY = this.offsetY + VanillaUiLayout.REG_LABEL2_Y;
        this.confirmBoxY = this.offsetY + VanillaUiLayout.REG_INPUT2_Y;
        this.rulesY = this.offsetY + VanillaUiLayout.REG_RULES_Y;
        this.statusY = this.offsetY + VanillaUiLayout.STATUS_Y;
        if (registerForm()) {
            this.passLabelY = this.offsetY + VanillaUiLayout.REG_LABEL1_Y;
            this.passBoxY = this.offsetY + VanillaUiLayout.REG_INPUT1_Y;
            this.infoY = this.rulesY;
            this.submitY = this.offsetY + VanillaUiLayout.REG_PRIMARY_Y;
            this.secondaryY = this.offsetY + VanillaUiLayout.REG_SECONDARY_Y;
        } else {
            this.passLabelY = this.offsetY + VanillaUiLayout.LOGIN_LABEL_Y;
            this.passBoxY = this.offsetY + VanillaUiLayout.LOGIN_INPUT_Y;
            this.infoY = this.offsetY + VanillaUiLayout.LOGIN_INFO_Y;
            this.submitY = this.offsetY + VanillaUiLayout.LOGIN_PRIMARY_Y;
            this.secondaryY = this.offsetY + VanillaUiLayout.LOGIN_SECONDARY_Y;
        }
    }

    @Override
    public void initGui() {
        org.lwjgl.input.Keyboard.enableRepeatEvents(true);
        this.computeLayout();
        this.buttonList.clear();
        // Window resize / GUI-scale changes re-run initGui on the same screen. Keep whatever the
        // player already typed (and the focus/error/reveal state) instead of silently wiping it;
        // the autofill guard below still prevents a second saved-record read or refill.
        String keepPw = pwField == null ? "" : pwField.getText();
        String keepCf = confirmField == null ? "" : confirmField.getText();
        int keepFocused = focused;
        boolean keepRevealPw = revealPw;
        boolean keepRevealConfirm = revealConfirm;
        String keepLocalErrorKey = localErrorKey;
        String keepLocalErrorText = localErrorText;
        pwField = new GuiTextField(0, this.fontRenderer, this.contentX, this.passBoxY,
                VanillaUiLayout.INPUT_W, VanillaUiLayout.BUTTON_H);
        pwField.setMaxStringLength(128);
        pwField.setText(keepPw == null ? "" : keepPw);
        pwField.setFocused(keepFocused == 0);
        confirmField = new GuiTextField(1, this.fontRenderer, this.contentX, this.confirmBoxY,
                VanillaUiLayout.INPUT_W, VanillaUiLayout.BUTTON_H);
        confirmField.setMaxStringLength(128);
        confirmField.setText(keepCf == null ? "" : keepCf);
        confirmField.setFocused(keepFocused == 1);
        // Once-per-screen guard: initGui() also runs on window resize / form rebuild, where we
        // must NOT re-read the saved record, overwrite the user's field or re-check the box.
        boolean firstInit = !rememberInitialized;
        rememberInitialized = true;
        boolean register = registerForm();
        String saved = null;
        if (firstInit && !register && !ClientRuntime.suppressAutofill) {
            saved = ClientRuntime.rememberedPasswordFor(ClientRuntime.currentServerKey(),
                    ClientRuntime.currentUsername());
        }
        boolean hasSaved = saved != null && !saved.isEmpty();
        rememberChecked = VanillaUiLayout.rememberCheckedForInit(firstInit, register, rememberChecked, hasSaved);
        if (hasSaved) {
            pwField.setText(saved);
        }

        submitButton = new GuiButton(1, this.contentX, this.submitY, VanillaUiLayout.CONTENT_W,
                VanillaUiLayout.BUTTON_H, submitLabel());
        switchButton = new GuiButton(2, this.contentX, this.secondaryY, VanillaUiLayout.CONTENT_W,
                VanillaUiLayout.BUTTON_H, ClientRuntime.tr("unilogin.gui.button.switchToChat"));
        disconnectButton = new GuiButton(3, this.contentX, this.secondaryY, VanillaUiLayout.CONTENT_W,
                VanillaUiLayout.BUTTON_H, ClientRuntime.tr("unilogin.gui.button.disconnect"));
        pwEye = new EyeButton(4, this.eyeX, this.passBoxY, VanillaUiLayout.EYE_SIZE);
        cfEye = new EyeButton(5, this.eyeX, this.confirmBoxY, VanillaUiLayout.EYE_SIZE);

        this.buttonList.add(pwEye);
        this.buttonList.add(cfEye);
        this.buttonList.add(submitButton);
        this.buttonList.add(switchButton);
        this.buttonList.add(disconnectButton);

        revealPw = keepRevealPw;
        revealConfirm = keepRevealConfirm;
        pwEye.revealed = revealPw;
        cfEye.revealed = revealConfirm;
        focused = register && keepFocused == 1 ? 1 : 0;
        localErrorKey = keepLocalErrorKey;
        localErrorText = keepLocalErrorText;
        this.applyFormVisibility();
        this.syncWidgets();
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

    /** Aligns widgets with the freshly computed layout (resize, form change). */
    private void syncWidgets() {
        if (pwField != null) {
            pwField.x = this.contentX;
            pwField.y = this.passBoxY;
        }
        if (confirmField != null) {
            confirmField.x = this.contentX;
            confirmField.y = this.confirmBoxY;
        }
        if (pwEye != null) {
            pwEye.x = this.eyeX;
            pwEye.y = this.passBoxY;
        }
        if (cfEye != null) {
            cfEye.x = this.eyeX;
            cfEye.y = this.confirmBoxY;
        }
        if (submitButton != null) {
            submitButton.x = this.contentX;
            submitButton.y = this.submitY;
            submitButton.width = VanillaUiLayout.CONTENT_W;
            submitButton.height = VanillaUiLayout.BUTTON_H;
        }
        int[] widths = this.secondaryWidths();
        if (switchButton != null) {
            switchButton.x = this.contentX;
            switchButton.y = this.secondaryY;
            switchButton.width = widths[0];
            switchButton.height = VanillaUiLayout.BUTTON_H;
        }
        if (disconnectButton != null) {
            disconnectButton.x = this.contentX + widths[0] + VanillaUiLayout.SECONDARY_GAP;
            disconnectButton.y = this.secondaryY;
            disconnectButton.width = widths[1];
            disconnectButton.height = VanillaUiLayout.BUTTON_H;
        }
    }

    /** Measured secondary row: label width + 16 padding; target 158 + 4 + 78 for 240 content. */
    private int[] secondaryWidths() {
        String switchLabel = ClientRuntime.tr("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientRuntime.tr("unilogin.gui.button.disconnect");
        return VanillaUiLayout.secondaryWidths(VanillaUiLayout.CONTENT_W, VanillaUiLayout.SECONDARY_GAP,
                this.fontRenderer.getStringWidth(switchLabel) + 16,
                this.fontRenderer.getStringWidth(disconnectLabel) + 16);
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
        boolean masked = (target == confirmField) ? !revealConfirm : !revealPw;
        if (masked && (GuiScreen.isKeyComboCtrlC(keyCode) || GuiScreen.isKeyComboCtrlX(keyCode)
                || typedChar == 3 || typedChar == 24)) {
            return; // block copy/cut while password field is masked
        }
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
        if (mouseButton == 0 && rememberHit(mouseX, mouseY)) {
            rememberChecked = !rememberChecked;
            return;
        }
        boolean inPw = mouseX >= pwField.x && mouseX < pwField.x + pwField.width
                && mouseY >= pwField.y && mouseY < pwField.y + pwField.height;
        boolean inCf = registerForm() && mouseX >= confirmField.x
                && mouseX < confirmField.x + confirmField.width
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
                if (pwEye != null) {
                    pwEye.revealed = revealPw;
                }
                break;
            case 5:
                revealConfirm = !revealConfirm;
                if (cfEye != null) {
                    cfEye.revealed = revealConfirm;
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
            localErrorText = ClientRuntime.tr("unilogin.error.rate_limited",
                    "millis", Long.toString(Math.max(1, ClientRuntime.retryUntil - now)));
            return;
        }
        String pw = pwField == null ? "" : pwField.getText();
        String cf = confirmField == null ? "" : confirmField.getText();
        boolean register = registerForm();
        localErrorKey = null;
        localErrorText = null;
        boolean sent = ClientRuntime.submit(pw, cf, register, !register && rememberChecked);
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
            // registration.maxAccountsPerIp is not on the wire: use the GUI-only template
            // without a fabricated {limit} (the numbered chat template stays server-side).
            if ("unilogin.error.register_ip_limit".equals(key)) {
                key = "unilogin.gui.error.register_ip_limit";
            }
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
        org.lwjgl.input.Keyboard.enableRepeatEvents(false);
        clearFields();
    }

    /** Called by ClientRuntime when an AuthResult/Error changed state. */
    void onResult() {
        clearFields();
        rememberChecked = false;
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
        computeLayout();
        applyFormVisibility();
        syncWidgets();
    }

    private String infoText() {
        if (localErrorText != null && !localErrorText.isEmpty()) {
            return localErrorText;
        }
        if (ClientRuntime.errorKey != null) {
            return renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
        }
        if (ClientRuntime.pendingRequestId != 0) {
            return ClientRuntime.tr("unilogin.gui.notice.waiting");
        }
        if (ClientRuntime.incompatible) {
            return ClientRuntime.tr("unilogin.gui.notice.protocolMismatch");
        }
        return null;
    }

    private int infoColor() {
        if (localErrorText != null && !localErrorText.isEmpty()) {
            return 0xFF000000 | VanillaUiLayout.RED;
        }
        if (ClientRuntime.errorKey != null) {
            return 0xFF000000 | VanillaUiLayout.RED;
        }
        return 0xFF000000 | VanillaUiLayout.NOTICE;
    }

    private boolean showAttempts(boolean register) {
        return ClientRuntime.showAttempts(register);
    }

    private int attemptsValue() {
        return Math.max(0, ClientRuntime.remainingAttempts);
    }

    private int countdownSeconds() {
        return Math.max(0, ClientRuntime.remainingSeconds());
    }

    private static final class Run {
        final String text;
        final int color;

        Run(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    /** Splits a localized "label {number} suffix" line into grey label + gold number runs. */
    private static void addNumberRuns(List<Run> out, String localized, int number, int labelColor) {
        String num = String.valueOf(number);
        int idx = localized.indexOf(num);
        if (idx < 0) {
            out.add(new Run(localized, labelColor));
            return;
        }
        if (idx > 0) {
            out.add(new Run(localized.substring(0, idx), labelColor));
        }
        out.add(new Run(num, VanillaUiLayout.GOLD));
        if (idx + num.length() < localized.length()) {
            out.add(new Run(localized.substring(idx + num.length()), labelColor));
        }
    }

    /** Bottom status line: Time left + Attempts left on both Register and Login, un-bold. */
    private void drawStatusLine() {
        int seconds = countdownSeconds();
        List<Run> runs = new ArrayList<Run>();
        addNumberRuns(runs, ClientRuntime.tr("unilogin.gui.label.countdown",
                "seconds", Integer.toString(seconds)), seconds, VanillaUiLayout.GRAY);
        if (showAttempts(registerForm())) {
            runs.add(new Run("  \u00b7  ", VanillaUiLayout.DARK_GRAY));
            int attempts = Math.max(0, attemptsValue());
            addNumberRuns(runs, ClientRuntime.tr("unilogin.gui.label.remainingAttempts",
                    "attempts", Integer.toString(attempts)), attempts, VanillaUiLayout.GRAY);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.fontRenderer.getStringWidth(r.text);
        }
        int x = this.width / 2 - total / 2;
        for (Run r : runs) {
            this.fontRenderer.drawString(r.text, x, this.statusY, r.color);
            x += this.fontRenderer.getStringWidth(r.text);
        }
    }

    private void drawCenteredShadow(String text, int cx, int top, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int w = this.fontRenderer.getStringWidth(text);
        this.fontRenderer.drawStringWithShadow(text, cx - w / 2, top, color);
    }

    /** Centred single line; shrinks only when wider than the 240 logical content width. */
    private void drawFittedCentered(String text, int cx, int top, int color, boolean shadow) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int w = this.fontRenderer.getStringWidth(text);
        if (w <= VanillaUiLayout.CONTENT_W) {
            if (shadow) {
                this.fontRenderer.drawStringWithShadow(text, cx - w / 2, top, color);
            } else {
                this.fontRenderer.drawString(text, cx - w / 2, top, color);
            }
            return;
        }
        float scale = (float) VanillaUiLayout.CONTENT_W / (float) w;
        GlStateManager.pushMatrix();
        GlStateManager.translate(cx - w * scale / 2.0f, top, 0.0f);
        GlStateManager.scale(scale, scale, 1.0f);
        if (shadow) {
            this.fontRenderer.drawStringWithShadow(text, 0, 0, color);
        } else {
            this.fontRenderer.drawString(text, 0, 0, color);
        }
        GlStateManager.popMatrix();
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Remember-password hit region (only LOGIN form; checkbox is pure render + mouseClicked, never a GuiButton). */
    private boolean rememberHit(int mouseX, int mouseY) {
        if (registerForm()) {
            return false;
        }
        String label = ClientRuntime.tr("unilogin.gui.checkbox.rememberPassword");
        return VanillaUiLayout.rememberHit(mouseX, mouseY, this.contentX, this.rememberY,
                this.fontRenderer.getStringWidth(label == null ? "" : label));
    }

    /** 10x10 vanilla checkbox + gold 5-rect check + shadowed label, only on the LOGIN form. */
    private void drawRememberCheckbox(int mouseX, int mouseY) {
        if (registerForm()) {
            return;
        }
        int boxX = this.contentX;
        int y = this.rememberY;
        boolean hover = rememberHit(mouseX, mouseY);
        int border = 0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.GRAY);
        Gui.drawRect(boxX, y, boxX + 10, y + 10, border);
        Gui.drawRect(boxX + 1, y + 1, boxX + 9, y + 9, 0xFF000000);
        if (rememberChecked) {
            int gold = 0xFF000000 | VanillaUiLayout.GOLD;
            Gui.drawRect(boxX + 2, y + 5, boxX + 4, y + 7, gold);
            Gui.drawRect(boxX + 3, y + 6, boxX + 5, y + 8, gold);
            Gui.drawRect(boxX + 5, y + 4, boxX + 7, y + 6, gold);
            Gui.drawRect(boxX + 6, y + 3, boxX + 8, y + 5, gold);
            Gui.drawRect(boxX + 7, y + 2, boxX + 9, y + 4, gold);
        }
        String label = ClientRuntime.tr("unilogin.gui.checkbox.rememberPassword");
        int color = 0xFF000000 | ((rememberChecked || hover) ? VanillaUiLayout.WHITE : VanillaUiLayout.GRAY);
        this.fontRenderer.drawStringWithShadow(label == null ? "" : label, boxX + 14, y + 1, color);
    }

    /** Light-grey code-drawn eye on the 20x20 vanilla grey button; red slash while hidden. */
    private static void drawEye(int x, int y, boolean shown) {
        int col = 0xFFD8D8D8;
        Gui.drawRect(x + 5, y + 7, x + 15, y + 8, col);
        Gui.drawRect(x + 3, y + 8, x + 5, y + 9, col);
        Gui.drawRect(x + 15, y + 8, x + 17, y + 9, col);
        Gui.drawRect(x + 3, y + 11, x + 5, y + 12, col);
        Gui.drawRect(x + 15, y + 11, x + 17, y + 12, col);
        Gui.drawRect(x + 5, y + 12, x + 15, y + 13, col);
        Gui.drawRect(x + 9, y + 8, x + 11, y + 12, shown ? 0xFFFFFFFF : 0xFFB0B0B0);
        if (!shown) {
            for (int i = 3; i <= 16; i++) {
                Gui.drawRect(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF5555);
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        computeLayout();
        applyFormVisibility();
        syncWidgets();

        // Original vanilla menu dirt surface; no dark scrim, panel or custom theme.
        drawDefaultBackground();
        drawBackground(0);
        boolean register = registerForm();
        int cx = this.width / 2;

        // White 1x non-bold form-name heading with shadow.
        String titleKey = register ? "unilogin.gui.title.register" : "unilogin.gui.title.login";
        drawCenteredShadow(ClientRuntime.tr(titleKey), cx, this.headingY, 0xFFFFFFFF);
        if (ClientRuntime.challenge != null && ClientRuntime.challenge.welcome != null
                && !ClientRuntime.challenge.welcome.isEmpty()) {
            drawFittedCentered(ClientRuntime.challenge.welcome, cx, this.headingY + 14, 0xFFAAAAAA, true);
        }

        // White labels with shadow, left-aligned to the input edge.
        this.fontRenderer.drawStringWithShadow(ClientRuntime.tr("unilogin.gui.field.password"),
                this.contentX, this.passLabelY, 0xFFFFFFFF);
        if (register) {
            this.fontRenderer.drawStringWithShadow(ClientRuntime.tr("unilogin.gui.field.confirmPassword"),
                    this.contentX, this.confirmLabelY, 0xFFFFFFFF);
        }

        // Vanilla black-filled, light-bordered fields with white text / grey placeholder.
        drawField(pwField, revealPw, "unilogin.gui.placeholder.password", focused == 0);
        if (register) {
            drawField(confirmField, revealConfirm, "unilogin.gui.placeholder.confirmPassword", focused == 1);
        }
        drawRememberCheckbox(mouseX, mouseY);

        // Real server countdown and real remaining attempts; bottom status line, un-bold.
        drawStatusLine();

        // Rules row (Register) OR inline error/notice/pending line (never overlapping a button).
        String info = infoText();
        if (register) {
            if (info != null) {
                drawFittedCentered(info, cx, this.infoY, infoColor(), true);
            } else if (ClientRuntime.challenge != null) {
                String rules = ClientRuntime.tr("unilogin.gui.label.passwordRules",
                        "min", Integer.toString(ClientRuntime.challenge.minPasswordLength),
                        "max", Integer.toString(ClientRuntime.challenge.maxPasswordLength));
                drawFittedCentered(rules, cx, this.rulesY, 0xFFAAAAAA, true);
            }
        } else if (info != null) {
            drawFittedCentered(info, cx, this.infoY, infoColor(), true);
        }

        // Button enablement/labels (native grey GuiButton appearance drawn by super.drawScreen).
        boolean pending = ClientRuntime.pendingRequestId != 0;
        long now = System.currentTimeMillis();
        if (submitButton != null) {
            submitButton.enabled = !pending && now >= ClientRuntime.retryUntil && !ClientRuntime.kickPending;
            submitButton.displayString = pending ? ClientRuntime.tr("unilogin.gui.error.submitting") : submitLabel();
        }
        if (switchButton != null) {
            // In-flight auth: switching to CHAT would cancel/zero the pending request, so the
            // button is disabled until the AuthResult (or the pending timeout) clears it.
            switchButton.enabled = !ClientRuntime.kickPending && ClientRuntime.pendingRequestId == 0;
            switchButton.displayString = ClientRuntime.tr("unilogin.gui.button.switchToChat");
        }
        if (disconnectButton != null) {
            disconnectButton.enabled = true;
            disconnectButton.displayString = ClientRuntime.tr("unilogin.gui.button.disconnect");
        }
        if (pwEye != null) {
            pwEye.enabled = !pending;
        }
        if (cfEye != null) {
            cfEye.enabled = !pending;
        }
        super.drawScreen(mouseX, mouseY, partialTicks);

        // Tooltips last (native hover text); eye icons are code-drawn over the grey buttons.
        if (rememberHit(mouseX, mouseY)) {
            drawHoveringText(this.fontRenderer.listFormattedStringToWidth(
                    ClientRuntime.tr("unilogin.gui.tooltip.rememberPassword"), Math.max(80, Math.min(200, width / 2 - 16))),
                    mouseX, mouseY, this.fontRenderer);
        } else if (pwEye != null && pwEye.visible && inside(mouseX, mouseY, this.eyeX, this.passBoxY,
                VanillaUiLayout.EYE_SIZE, VanillaUiLayout.EYE_SIZE)) {
            drawHoveringText(Collections.singletonList(ClientRuntime.tr(revealPw
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")),
                    mouseX, mouseY, this.fontRenderer);
        } else if (register && cfEye != null && cfEye.visible && inside(mouseX, mouseY, this.eyeX,
                this.confirmBoxY, VanillaUiLayout.EYE_SIZE, VanillaUiLayout.EYE_SIZE)) {
            drawHoveringText(Collections.singletonList(ClientRuntime.tr(revealConfirm
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")),
                    mouseX, mouseY, this.fontRenderer);
        }
    }

    /** Vanilla-style field: black fill, light-grey border, white text / #808080 placeholder. */
    private void drawField(GuiTextField f, boolean reveal, String placeholderKey, boolean focusedNow) {
        if (f == null) {
            return;
        }
        int x = f.x;
        int y = f.y;
        int w = f.width;
        int h = f.height;
        Gui.drawRect(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFA0A0A0);
        Gui.drawRect(x, y, x + w, y + h, 0xFF000000);
        String text = f.getText();
        int ty = y + (h - 8) / 2;
        if (text == null || text.isEmpty()) {
            String display = ClientRuntime.tr(placeholderKey);
            int color = 0xFF808080;
            this.fontRenderer.drawString(display, x + 4, ty, color);
            if (focusedNow && (System.currentTimeMillis() / 500L) % 2L == 0L) {
                Gui.drawRect(x + 4, y + 3, x + 5, y + h - 3, 0xFFFFFFFF);
            }
            return;
        }
        // Mask dots stay one per character; masked and revealed text share one fitting window so
        // the newest input stays inside the 4px inner padding and never runs over the eye button.
        String display = reveal ? text : stars(text.length());
        int maxTextWidth = Math.max(0, w - 8);
        int[] charWidths = new int[display.length()];
        for (int i = 0; i < charWidths.length; i++) {
            charWidths[i] = this.fontRenderer.getStringWidth(display.substring(i, i + 1));
        }
        int cursor = Math.max(0, Math.min(text.length(), f.getCursorPosition()));
        int start = VanillaUiLayout.visibleTailStart(charWidths, maxTextWidth);
        int end = display.length();
        if (cursor < start) {
            // Caret moved before the tail window: keep it visible and draw from there.
            start = cursor;
            end = VanillaUiLayout.visiblePrefixEnd(charWidths, start, maxTextWidth);
        }
        String visible = display.substring(start, end);
        this.fontRenderer.drawString(visible, x + 4, ty, 0xFFFFFFFF);
        if (focusedNow) {
            int tx = x + 4;
            if (cursor > start) {
                tx += this.fontRenderer.getStringWidth(display.substring(start, Math.min(cursor, end)));
            }
            if (tx > x + w - 2) {
                tx = x + w - 2;
            }
            if ((System.currentTimeMillis() / 500L) % 2L == 0L) {
                Gui.drawRect(tx, y + 3, tx + 1, y + h - 3, 0xFFFFFFFF);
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

    /**
     * 20x20 vanilla grey eye button beside its password field. The native button background is
     * drawn by {@link GuiButton}; a light-grey code-drawn eye and red hidden slash sit on top.
     */
    static final class EyeButton extends GuiButton {
        boolean revealed;

        EyeButton(int id, int x, int y, int size) {
            super(id, x, y, size, size, "");
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY, float partialTicks) {
            if (!this.visible) {
                return;
            }
            super.drawButton(mc, mouseX, mouseY, partialTicks);
            drawEye(this.x, this.y, this.revealed);
        }
    }
}
