package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Vanilla UI style v2 (approved 2026-12-27) login / registration screen for 1.7.10.
 *
 * <ul>
 *   <li>Original Minecraft dirt menu background ({@link GuiScreen#drawBackground(int)} with
 *       {@code options_background.png}) — no dark scrim/card/aurora/hex theme.</li>
 *   <li>White 1x non-bold title (form name only: Register / Login) with shadow; white labels
 *       with shadow; native {@link GuiTextField} look (black fill, light-grey border, white
 *       text, grey placeholder); 20x20 vanilla grey eye buttons (code-drawn eye, red slash
 *       when the password is hidden); native grey {@link GuiButton}s.</li>
 *   <li>Main button 240x20; secondary row measured text widths (Switch 158 + gap 4 +
 *       Disconnect 78 for English) via {@link UiTheme#secondaryWidths}.</li>
 *   <li>"Time left" and "Attempts left" (both Register and Login) at the very bottom: labels #AAAAAA,
 *       numbers #FFAA00, separator #555555, non-bold. Values come from the real server
 *       Challenge (default 60s / 3 attempts on 1.7.10).</li>
 *   <li>Inline error/notice never overlaps: Register replaces the rules line with the
 *       message, Login puts it between the input and the main button; fitted to one line
 *       (shrunk only when wider than the 240px content area, never wrapped over buttons).
 *       Esc ignored; Enter submits; Tab switches; each eye toggles its own field.</li>
 * </ul>
 */
public final class GuiUniLogin extends GuiScreen {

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
    private boolean rememberChecked;
    private boolean rememberInitialized;

    // layout (absolute logical coordinates, recomputed per screen size / form)
    private int offsetY;
    private int contentX;
    private int eyeX;
    private int titleY;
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

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Remember-password hit region (only LOGIN form; pure render + mouseClicked, never a GuiButton). */
    private boolean rememberHit(int mouseX, int mouseY) {
        if (registerForm()) {
            return false;
        }
        String label = ClientRuntime.tr("unilogin.gui.checkbox.rememberPassword");
        return UiTheme.rememberHit(mouseX, mouseY, this.contentX, this.rememberY,
                this.fontRendererObj.getStringWidth(label == null ? "" : label));
    }

    /** 10x10 vanilla checkbox + gold 5-rect check + shadowed label, only on the LOGIN form. */
    private void drawRememberCheckbox(int mouseX, int mouseY) {
        if (registerForm()) {
            return;
        }
        int boxX = this.contentX;
        int y = this.rememberY;
        boolean hover = rememberHit(mouseX, mouseY);
        int border = 0xFF000000 | (hover ? UiTheme.WHITE : UiTheme.MUTED);
        Gui.drawRect(boxX, y, boxX + 10, y + 10, border);
        Gui.drawRect(boxX + 1, y + 1, boxX + 9, y + 9, 0xFF000000);
        if (rememberChecked) {
            int gold = 0xFF000000 | UiTheme.GOLD;
            Gui.drawRect(boxX + 2, y + 5, boxX + 4, y + 7, gold);
            Gui.drawRect(boxX + 3, y + 6, boxX + 5, y + 8, gold);
            Gui.drawRect(boxX + 5, y + 4, boxX + 7, y + 6, gold);
            Gui.drawRect(boxX + 6, y + 3, boxX + 8, y + 5, gold);
            Gui.drawRect(boxX + 7, y + 2, boxX + 9, y + 4, gold);
        }
        String label = ClientRuntime.tr("unilogin.gui.checkbox.rememberPassword");
        int color = 0xFF000000 | ((rememberChecked || hover) ? UiTheme.WHITE : UiTheme.MUTED);
        this.fontRendererObj.drawStringWithShadow(label == null ? "" : label, boxX + 14, y + 1, color);
    }

    private void computeLayout() {
        int w = Math.max(1, this.width);
        int h = Math.max(1, this.height);
        offsetY = UiTheme.verticalOffset(h);
        contentX = Math.round((w - UiTheme.CONTENT_W) / 2.0F);
        eyeX = contentX + UiTheme.INPUT_W + UiTheme.EYE_GAP;
        titleY = offsetY + UiTheme.TITLE_Y;
        rememberY = offsetY + UiTheme.LOGIN_REMEMBER_Y;
        statusY = offsetY + UiTheme.STATUS_Y;
        if (registerForm()) {
            passLabelY = offsetY + UiTheme.REGISTER_LABEL1_Y;
            passBoxY = offsetY + UiTheme.REGISTER_INPUT1_Y;
            confirmLabelY = offsetY + UiTheme.REGISTER_LABEL2_Y;
            confirmBoxY = offsetY + UiTheme.REGISTER_INPUT2_Y;
            rulesY = offsetY + UiTheme.REGISTER_RULES_Y;
            infoY = rulesY;
            submitY = offsetY + UiTheme.REGISTER_PRIMARY_Y;
            secondaryY = offsetY + UiTheme.REGISTER_SECONDARY_Y;
        } else {
            passLabelY = offsetY + UiTheme.LOGIN_LABEL_Y;
            passBoxY = offsetY + UiTheme.LOGIN_INPUT_Y;
            confirmLabelY = offsetY + UiTheme.REGISTER_LABEL2_Y;
            confirmBoxY = offsetY + UiTheme.REGISTER_INPUT2_Y;
            rulesY = offsetY + UiTheme.REGISTER_RULES_Y;
            infoY = offsetY + UiTheme.LOGIN_INFO_Y;
            submitY = offsetY + UiTheme.LOGIN_PRIMARY_Y;
            secondaryY = offsetY + UiTheme.LOGIN_SECONDARY_Y;
        }
    }

    @Override
    public void initGui() {
        org.lwjgl.input.Keyboard.enableRepeatEvents(true);
        String prevPw = pwField != null ? pwField.getText() : null;
        String prevConfirm = confirmField != null ? confirmField.getText() : null;
        int prevFocused = focused;
        computeLayout();
        // Once-per-screen guard: initGui() also runs on window resize / form rebuild, where we
        // must NOT re-read the saved record, overwrite the user's field or re-check the box.
        boolean firstInit = !rememberInitialized;
        rememberInitialized = true;
        if (firstInit) {
            focused = 0;
            localErrorKey = null;
            localErrorText = null;
        }
        rebuildWidgets();
        boolean register = registerForm();
        String saved = null;
        if (firstInit && !register && !ClientRuntime.suppressAutofill) {
            saved = ClientRuntime.rememberedPasswordFor(ClientRuntime.currentServerKey(),
                    ClientRuntime.currentUsername());
        }
        boolean hasSaved = saved != null && !saved.isEmpty();
        rememberChecked = UiTheme.rememberCheckedForInit(firstInit, register, rememberChecked, hasSaved);
        if (firstInit) {
            if (hasSaved) {
                pwField.setText(saved);
            }
            pwField.setFocused(true);
            confirmField.setFocused(false);
        } else {
            if (prevPw != null) {
                pwField.setText(prevPw);
            }
            if (prevConfirm != null) {
                confirmField.setText(prevConfirm);
            }
            focused = register && prevFocused == 1 ? 1 : 0;
            pwField.setFocused(focused == 0);
            confirmField.setFocused(focused == 1 && register);
        }
    }

    private String submitLabel() {
        String key = registerForm() ? "unilogin.gui.button.register" : "unilogin.gui.button.login";
        String s = ClientRuntime.tr(key);
        return s == null || s.isEmpty() ? ClientRuntime.tr("unilogin.gui.button.login") : s;
    }

    private void rebuildWidgets() {
        this.buttonList.clear();
        pwField = new GuiTextField(this.fontRendererObj, contentX, passBoxY, UiTheme.INPUT_W, UiTheme.INPUT_H);
        pwField.setMaxStringLength(128);
        pwField.setEnableBackgroundDrawing(true);
        pwField.setTextColor(UiTheme.WHITE);
        pwField.setDisabledTextColour(0xA0A0A0);
        pwField.setFocused(true);
        confirmField = new GuiTextField(this.fontRendererObj, contentX, confirmBoxY, UiTheme.INPUT_W, UiTheme.INPUT_H);
        confirmField.setMaxStringLength(128);
        confirmField.setEnableBackgroundDrawing(true);
        confirmField.setTextColor(UiTheme.WHITE);
        confirmField.setDisabledTextColour(0xA0A0A0);
        confirmField.setFocused(false);

        int[] widths = secondaryWidths();
        int discX = contentX + widths[0] + UiTheme.SECONDARY_GAP;
        submitButton = new GuiButton(1, contentX, submitY, UiTheme.CONTENT_W, UiTheme.BUTTON_H, submitLabel());
        switchButton = new GuiButton(2, contentX, secondaryY, widths[0], UiTheme.BUTTON_H,
                ClientRuntime.tr("unilogin.gui.button.switchToChat"));
        disconnectButton = new GuiButton(3, discX, secondaryY, widths[1], UiTheme.BUTTON_H,
                ClientRuntime.tr("unilogin.gui.button.disconnect"));
        eyePwButton = new EyeButton(5, eyeX, passBoxY, showPw);
        eyeConfirmButton = new EyeButton(6, eyeX, confirmBoxY, showConfirm);
        eyeConfirmButton.visible = registerForm();
        this.buttonList.add(submitButton);
        this.buttonList.add(switchButton);
        this.buttonList.add(disconnectButton);
        this.buttonList.add(eyePwButton);
        this.buttonList.add(eyeConfirmButton);
    }

    /** Returns {switchW, disconnectW} measured from the current localized labels. */
    private int[] secondaryWidths() {
        String switchLabel = ClientRuntime.tr("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientRuntime.tr("unilogin.gui.button.disconnect");
        return UiTheme.secondaryWidths(UiTheme.CONTENT_W, UiTheme.SECONDARY_GAP,
                this.fontRendererObj.getStringWidth(switchLabel == null ? "" : switchLabel),
                this.fontRendererObj.getStringWidth(disconnectLabel == null ? "" : disconnectLabel));
    }

    /** Keep widget positions/labels in sync with the current screen size, form and locale. */
    private void syncWidgets() {
        boolean register = registerForm();
        if (pwField != null) {
            pwField.xPosition = contentX;
            pwField.yPosition = passBoxY;
            pwField.width = UiTheme.INPUT_W;
            pwField.height = UiTheme.INPUT_H;
        }
        if (confirmField != null) {
            confirmField.xPosition = contentX;
            confirmField.yPosition = confirmBoxY;
            confirmField.width = UiTheme.INPUT_W;
            confirmField.height = UiTheme.INPUT_H;
        }
        if (eyePwButton != null) {
            eyePwButton.xPosition = eyeX;
            eyePwButton.yPosition = passBoxY;
            eyePwButton.visible = true;
        }
        if (eyeConfirmButton != null) {
            eyeConfirmButton.xPosition = eyeX;
            eyeConfirmButton.yPosition = confirmBoxY;
            eyeConfirmButton.visible = register;
        }
        if (submitButton != null) {
            submitButton.xPosition = contentX;
            submitButton.yPosition = submitY;
            submitButton.width = UiTheme.CONTENT_W;
            submitButton.height = UiTheme.BUTTON_H;
            submitButton.displayString = submitLabel();
        }
        if (switchButton != null && disconnectButton != null) {
            int[] widths = secondaryWidths();
            switchButton.xPosition = contentX;
            switchButton.yPosition = secondaryY;
            switchButton.width = widths[0];
            switchButton.height = UiTheme.BUTTON_H;
            switchButton.displayString = ClientRuntime.tr("unilogin.gui.button.switchToChat");
            disconnectButton.xPosition = contentX + widths[0] + UiTheme.SECONDARY_GAP;
            disconnectButton.yPosition = secondaryY;
            disconnectButton.width = widths[1];
            disconnectButton.height = UiTheme.BUTTON_H;
            disconnectButton.displayString = ClientRuntime.tr("unilogin.gui.button.disconnect");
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
        boolean masked = (target == pwField && !showPw) || (target == confirmField && !showConfirm);
        if (masked && isCopyOrCutCombo(typedChar, keyCode)) {
            return; // block Ctrl+C / Ctrl+X on masked password fields
        }
        if (target != null && target.textboxKeyTyped(typedChar, keyCode)) {
            localErrorKey = null;
            localErrorText = null;
            ClientRuntime.clearError(); // server error stays visible until the player edits
        }
    }

    static boolean isCopyOrCutCombo(char typedChar, int keyCode) {
        if (typedChar == 3 || typedChar == 24) {
            return true;
        }
        return GuiScreen.isCtrlKeyDown() && (keyCode == 46 || keyCode == 45);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (pwField == null || confirmField == null) {
            return;
        }
        if (mouseButton == 0 && rememberHit(mouseX, mouseY)) {
            rememberChecked = !rememberChecked;
            return;
        }
        boolean inPw = inside(mouseX, mouseY, contentX, passBoxY, UiTheme.INPUT_W, UiTheme.INPUT_H);
        boolean inCf = registerForm() && inside(mouseX, mouseY, contentX, confirmBoxY, UiTheme.INPUT_W, UiTheme.INPUT_H);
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
            case 5:
                showPw = !showPw;
                if (eyePwButton != null) {
                    eyePwButton.setPlain(showPw);
                }
                if (pwField != null) {
                    pwField.setCursorPosition(pwField.getText().length());
                }
                break;
            case 6:
                showConfirm = !showConfirm;
                if (eyeConfirmButton != null) {
                    eyeConfirmButton.setPlain(showConfirm);
                }
                if (confirmField != null) {
                    confirmField.setCursorPosition(confirmField.getText().length());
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
            localErrorText = renderError(localErrorKey, Collections.singletonMap(
                    "millis", Long.toString(Math.max(1, ClientRuntime.retryUntil - now))));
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
            pwField.setFocused(focused == 0);
        }
        if (confirmField != null) {
            confirmField.setText("");
            confirmField.setFocused(focused == 1 && registerForm());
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
        computeLayout();
        syncWidgets();
    }

    // ------------------------------------------------------------------ rendering (vanilla v2)

    private String infoText() {
        if (ClientRuntime.pendingRequestId != 0) {
            return ClientRuntime.tr("unilogin.gui.notice.waiting");
        }
        String errText = localErrorText;
        if (ClientRuntime.errorKey != null) {
            errText = renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
        }
        if (errText != null && !errText.isEmpty()) {
            return errText;
        }
        if (ClientRuntime.incompatible) {
            return ClientRuntime.tr("unilogin.gui.notice.protocolMismatch");
        }
        return null;
    }

    private int infoColor() {
        if (ClientRuntime.pendingRequestId != 0) {
            return UiTheme.NOTICE;
        }
        String errText = localErrorText;
        if (ClientRuntime.errorKey != null) {
            errText = renderError(ClientRuntime.errorKey, ClientRuntime.errorPh);
        }
        if (errText != null && !errText.isEmpty()) {
            return UiTheme.ERROR;
        }
        return UiTheme.NOTICE;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Frames.Challenge ch = ClientRuntime.challenge;
        if (ch == null) {
            return;
        }
        boolean register = registerForm();
        computeLayout();
        syncWidgets();

        boolean pending = ClientRuntime.pendingRequestId != 0;
        long now = System.currentTimeMillis();
        submitButton.enabled = !pending && now >= ClientRuntime.retryUntil && !ClientRuntime.kickPending
                && ClientRuntime.authTimeLeft();
        submitButton.displayString = pending ? ClientRuntime.tr("unilogin.gui.error.submitting") : submitLabel();
        switchButton.enabled = !pending && !ClientRuntime.kickPending;
        disconnectButton.enabled = true;

        // Vanilla dirt menu background. In 1.7.10 GuiScreen.drawDefaultBackground() only paints
        // a world tint when theWorld != null; drawBackground(0) is the actual vanilla menu
        // surface (options_background.png, brown dirt, tinted like every vanilla menu). Do NOT
        // add a dark scrim/card/aurora on top.
        this.drawBackground(0);
        int cx = contentX + UiTheme.CONTENT_W / 2;

        if (ch.welcome != null && !ch.welcome.isEmpty()) {
            drawFittedCentered(ch.welcome, cx, offsetY + 8, UiTheme.CONTENT_W, UiTheme.SUCCESS, true);
        }
        // White 1x non-bold title with shadow (form name only: Register / Login).
        drawCenteredShadow(ClientRuntime.tr(register ? "unilogin.gui.title.register" : "unilogin.gui.title.login"),
                this.width / 2, titleY, UiTheme.WHITE);

        // White labels with shadow, left-aligned to the input edge.
        this.fontRendererObj.drawStringWithShadow(ClientRuntime.tr("unilogin.gui.field.password"),
                contentX, passLabelY, UiTheme.WHITE);
        if (register) {
            this.fontRendererObj.drawStringWithShadow(ClientRuntime.tr("unilogin.gui.field.confirmPassword"),
                    contentX, confirmLabelY, UiTheme.WHITE);
        }

        // Native GuiTextField look (black fill / light-grey border / white text), placeholder grey.
        drawField(pwField, showPw, "unilogin.gui.placeholder.password");
        if (register) {
            drawField(confirmField, showConfirm, "unilogin.gui.placeholder.confirmPassword");
        }
        drawRememberCheckbox(mouseX, mouseY);

        // Inline error / notice / pending OR the rules line (Register only, when no info).
        // Register: at the rules position (131); Login: between input and main button (124).
        // Fitted to one line (never overlapping the buttons or clipped).
        String info = infoText();
        if (info != null) {
            drawFittedCentered(info, cx, infoY, UiTheme.CONTENT_W, infoColor(), true);
        } else if (register) {
            String rules = ClientRuntime.tr("unilogin.gui.label.passwordRules",
                    "min", Integer.toString(ch.minPasswordLength), "max", Integer.toString(ch.maxPasswordLength));
            drawFittedCentered(rules, cx, rulesY, UiTheme.CONTENT_W, UiTheme.MUTED, true);
        }

        // Native grey buttons (vanilla texture/bevel/hover/disabled + white shadowed labels).
        super.drawScreen(mouseX, mouseY, partialTicks);

        // Bottom status line: Time left + Attempts left (both Register and Login). Labels grey, numbers
        // gold, separator dark grey, non-bold, values from the real server Challenge.
        drawStatusLine();

        // Native hover tooltip for the eye buttons.
        if (rememberHit(mouseX, mouseY)) {
            drawHoveringText(this.fontRendererObj.listFormattedStringToWidth(
                    ClientRuntime.tr("unilogin.gui.tooltip.rememberPassword"), Math.max(80, Math.min(200, width / 2 - 16))),
                    mouseX, mouseY, this.fontRendererObj);
        } else if (eyePwButton != null && eyePwButton.visible && eyePwButton.func_146115_a()) {
            drawHoveringText(Arrays.asList(ClientRuntime.tr(showPw
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")),
                    mouseX, mouseY, this.fontRendererObj);
        } else if (eyeConfirmButton != null && eyeConfirmButton.visible && eyeConfirmButton.func_146115_a()) {
            drawHoveringText(Arrays.asList(ClientRuntime.tr(showConfirm
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")),
                    mouseX, mouseY, this.fontRendererObj);
        }
    }

    /**
     * Draw a native-looking password field. Uses GuiTextField.drawTextBox() for the real
     * vanilla look (black fill, light-grey border, white text, cursor); when hidden the
     * display text is temporarily replaced with stars (cursor saved/restored), and an empty
     * field shows the localized grey placeholder instead of a value.
     */
    private void drawField(GuiTextField f, boolean show, String placeholderKey) {
        if (f == null) {
            return;
        }
        if (f.getText().isEmpty()) {
            f.drawTextBox();
            this.fontRendererObj.drawString(ClientRuntime.tr(placeholderKey),
                    f.xPosition + 4, f.yPosition + (UiTheme.INPUT_H - 8) / 2, UiTheme.PLACEHOLDER);
            return;
        }
        if (show) {
            f.drawTextBox();
            return;
        }
        String real = f.getText();
        int cursor = f.getCursorPosition();
        int selectionEnd = f.getSelectionEnd();
        f.setText(stars(real.length()));
        f.setCursorPosition(Math.min(cursor, real.length()));
        f.setSelectionPos(Math.min(selectionEnd, real.length()));
        f.drawTextBox();
        // restore the real value + caret for editing (never persist masked text)
        f.setText(real);
        f.setCursorPosition(cursor);
        f.setSelectionPos(selectionEnd);
    }

    private void drawCenteredShadow(String text, int cx, int top, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int w = this.fontRendererObj.getStringWidth(text);
        this.fontRendererObj.drawStringWithShadow(text, cx - w / 2, top, color);
    }

    /** Centred text; shrinks only when wider than maxWidth (never wraps/clips/overlaps). */
    private void drawFittedCentered(String text, int cx, int top, int maxWidth, int color, boolean shadow) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int w = this.fontRendererObj.getStringWidth(text);
        if (w <= maxWidth) {
            if (shadow) {
                this.fontRendererObj.drawStringWithShadow(text, cx - w / 2, top, color);
            } else {
                this.fontRendererObj.drawString(text, cx - w / 2, top, color);
            }
            return;
        }
        float scale = maxWidth / (float) w;
        float startX = cx - (w * scale) / 2.0F;
        GL11.glPushMatrix();
        GL11.glTranslatef(startX, top, 0.0F);
        GL11.glScalef(scale, scale, 1.0F);
        if (shadow) {
            this.fontRendererObj.drawStringWithShadow(text, 0, 0, color);
        } else {
            this.fontRendererObj.drawString(text, 0, 0, color);
        }
        GL11.glPopMatrix();
    }

    private static final class Run {
        final String text;
        final int color;

        Run(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    private void drawRunsCentered(int cx, int top, List<Run> runs) {
        int total = 0;
        for (Run r : runs) {
            total += this.fontRendererObj.getStringWidth(r.text);
        }
        int x = cx - total / 2;
        for (Run r : runs) {
            this.fontRendererObj.drawString(r.text, x, top, r.color);
            x += this.fontRendererObj.getStringWidth(r.text);
        }
    }

    /**
     * Bottom status line: localized labels (grey #AAAAAA), numbers (gold #FFAA00), separator
     * (#555555), non-bold. Register and Login both show Time left + separator + Attempts left
     * when the server supplied a real remainingAttempts (0..254, not 0xFF). Values are the real
     * server Challenge deadline / remainingAttempts.
     */
    private void drawStatusLine() {
        List<Run> runs = new ArrayList<Run>();
        appendPlaceholderRuns(runs, "unilogin.gui.label.countdown", "seconds",
                String.valueOf(ClientRuntime.remainingSeconds()));
        Frames.Challenge ch = ClientRuntime.challenge;
        int attempts = ch == null ? 0xFF : ch.remainingAttempts;
        if (attempts != 0xFF && attempts >= 0) {
            String loc = ClientRuntime.currentLocale();
            boolean compact = loc != null && (loc.startsWith("zh") || loc.startsWith("ja"));
            runs.add(new Run(compact ? " \u00b7 " : "  \u00b7  ", UiTheme.SEPARATOR));
            appendPlaceholderRuns(runs, "unilogin.gui.label.remainingAttempts", "attempts",
                    String.valueOf(attempts));
        }
        drawRunsCentered(contentX + UiTheme.CONTENT_W / 2, statusY, runs);
    }

    /** Split a localized template at one placeholder so only the number is gold; no literals. */
    private static void appendPlaceholderRuns(List<Run> out, String key, String placeholder, String value) {
        String marker = "\u0001";
        String templ = ClientRuntime.tr(key, placeholder, marker);
        if (templ == null) {
            templ = "";
        }
        int at = templ.indexOf(marker);
        if (at < 0) {
            out.add(new Run(templ, UiTheme.MUTED));
            return;
        }
        out.add(new Run(templ.substring(0, at), UiTheme.MUTED));
        out.add(new Run(value, UiTheme.GOLD));
        out.add(new Run(templ.substring(at + marker.length()), UiTheme.MUTED));
    }

    private static String stars(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    /**
     * Light-grey code-drawn eye inside the 20x20 vanilla grey button; red slash when the
     * password is hidden (matches the approved v2 mockup and pilot).
     */
    private static void drawEye(int x, int y, boolean hidden) {
        int col = 0xFF000000 | UiTheme.EYE_LIGHT;
        Gui.drawRect(x + 5, y + 7, x + 15, y + 8, col);
        Gui.drawRect(x + 3, y + 8, x + 5, y + 9, col);
        Gui.drawRect(x + 15, y + 8, x + 17, y + 9, col);
        Gui.drawRect(x + 3, y + 11, x + 5, y + 12, col);
        Gui.drawRect(x + 15, y + 11, x + 17, y + 12, col);
        Gui.drawRect(x + 5, y + 12, x + 15, y + 13, col);
        Gui.drawRect(x + 9, y + 8, x + 11, y + 12, col);
        if (hidden) {
            int red = 0xFF000000 | UiTheme.EYE_RED;
            for (int i = 3; i <= 16; i++) {
                Gui.drawRect(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), red);
            }
        }
    }

    /**
     * 20x20 vanilla grey GuiButton (native texture/hover) with a code-drawn eye on top.
     * The red slash is shown while this field's password is hidden (the v2 mockup state).
     */
    static final class EyeButton extends GuiButton {
        /** true = password currently shown as plaintext; false = masked (red slash drawn). */
        private boolean plain;

        EyeButton(int id, int x, int y, boolean plain) {
            super(id, x, y, UiTheme.EYE_SIZE, UiTheme.EYE_SIZE, "");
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
            super.drawButton(mc, mouseX, mouseY);
            // Vanilla v2: red slash while the password is hidden (plain == false).
            GuiUniLogin.drawEye(xPosition, yPosition, !plain);
        }
    }
}
