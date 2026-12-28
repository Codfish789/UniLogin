package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.StringTextComponent;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

/**
 * Modal UniLogin login/registration screen in unified vanilla UI style v2 (2026-12-27), adapted
 * to the 1.14.4/1.15.2 Screen/TextFieldWidget/Button API (String draw helpers, no MatrixStack):
 * vanilla menu dirt background (renderDirtBackground), white 1x non-bold heading + labels with
 * shadow, vanilla-bordered TextFieldWidgets with #808080 placeholders, vanilla grey buttons
 * (primary 240x20; measured secondary widths; 20x20 grey eye buttons + red hidden slash), and a
 * bottom status line (Time left; Register and Login both show Attempts left: grey labels, gold numbers,
 * grey dot, non-bold). No dark scrim, card, gradient skin or custom hex colours.
 *
 * <p>All behavior from UX_STANDARD §2 is retained: form-name-only heading, independent eye
 * toggles + tooltips, real authDeadline countdown, real remainingAttempts, Enter submit, Tab
 * field cycling, Esc modal, error clears passwords, rebuildKeepingPassword/onServerForm, close
 * clears secrets.</p>
 */
public final class UniLoginScreen extends Screen {
    private TextFieldWidget passwordBox;
    private TextFieldWidget confirmBox;
    private Button submitButton;
    private Button chatButton;
    private Button passwordEye;
    private Button confirmEye;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    private boolean rememberChecked;
    private boolean rememberAutofillDone;
    private String inlineError;
    private String inlineNotice;

    // layout (logical pixels); reference rows are 427x240 and vertically centred on larger canvases
    private int top;
    private int contentX;
    private int eyeX;
    private int headingY;
    private int passLabelY;
    private int passBoxY;
    private int confirmLabelY;
    private int confirmBoxY;
    private int rulesY;
    private int rememberY;
    private int infoY;
    private int submitY;
    private int bottomY;
    private int statusY;
    private boolean showAttempts;

    public UniLoginScreen() {
        super(new StringTextComponent(""));
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    private void computeLayout() {
        this.top = Math.max(0, (this.height - VanillaUiLayout.REF_H) / 2);
        this.contentX = Math.round((this.width - VanillaUiLayout.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + VanillaUiLayout.INPUT_W + VanillaUiLayout.EYE_GAP;
        this.showAttempts = ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts);
        this.headingY = this.top + VanillaUiLayout.HEADING_Y;
        if (this.registerForm) {
            this.passLabelY = this.top + VanillaUiLayout.REG_LABEL1_Y;
            this.passBoxY = this.top + VanillaUiLayout.REG_INPUT1_Y;
            this.confirmLabelY = this.top + VanillaUiLayout.REG_LABEL2_Y;
            this.confirmBoxY = this.top + VanillaUiLayout.REG_INPUT2_Y;
            this.rulesY = this.top + VanillaUiLayout.REG_RULES_Y;
            this.rememberY = 0;
            this.infoY = this.rulesY; // Register: info/error replaces the rules line while present
            this.submitY = this.top + VanillaUiLayout.REG_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.REG_SECONDARY_Y;
        } else {
            this.passLabelY = this.top + VanillaUiLayout.LOGIN_LABEL_Y;
            this.passBoxY = this.top + VanillaUiLayout.LOGIN_INPUT_Y;
            this.confirmLabelY = 0;
            this.confirmBoxY = 0;
            this.rulesY = 0;
            this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;
            this.infoY = this.top + VanillaUiLayout.LOGIN_INFO_Y;
            this.submitY = this.top + VanillaUiLayout.LOGIN_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.LOGIN_SECONDARY_Y;
        }
        this.statusY = this.top + VanillaUiLayout.STATUS_Y;
    }

    @Override
    protected void init() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        // init() also runs on window resize / GUI-scale change: keep anything already typed
        // (both boxes) and the current field focus instead of clearing it. The autofill guard
        // below still prevents a second read of the saved record on non-first init.
        String keepPw = this.passwordBox == null ? "" : this.passwordBox.getText();
        String keepCf = this.confirmBox == null ? "" : this.confirmBox.getText();
        boolean keepConfirmFocused = this.registerForm && this.confirmBox != null
                && this.getFocused() == this.confirmBox;

        this.passwordBox = new TextFieldWidget(this.font, this.contentX, this.passBoxY, VanillaUiLayout.INPUT_W, 20,
                ClientState.text("unilogin.gui.field.password"));
        this.passwordBox.setMaxStringLength(128);
        this.passwordBox.setEnableBackgroundDrawing(true);
        this.passwordBox.setTextColor(VanillaUiLayout.WHITE);
        this.passwordBox.setTextFormatter((text, cursor) -> mask(text, this.showPassword));
        this.addButton(this.passwordBox);

        this.passwordEye = eyeButton(this.eyeX, this.passBoxY, false);
        this.addButton(this.passwordEye);

        if (this.registerForm) {
            this.confirmBox = new TextFieldWidget(this.font, this.contentX, this.confirmBoxY, VanillaUiLayout.INPUT_W, 20,
                    ClientState.text("unilogin.gui.field.confirmPassword"));
            this.confirmBox.setMaxStringLength(128);
            this.confirmBox.setEnableBackgroundDrawing(true);
            this.confirmBox.setTextColor(VanillaUiLayout.WHITE);
            this.confirmBox.setTextFormatter((text, cursor) -> mask(text, this.showConfirm));
            this.addButton(this.confirmBox);
            this.confirmEye = eyeButton(this.eyeX, this.confirmBoxY, true);
            this.addButton(this.confirmEye);
        } else {
            this.confirmBox = null;
            this.confirmEye = null;
        }
        if (keepPw != null && !keepPw.isEmpty()) {
            this.passwordBox.setText(keepPw);
            this.passwordBox.setCursorPosition(keepPw.length());
        }
        if (this.confirmBox != null && keepCf != null && !keepCf.isEmpty()) {
            this.confirmBox.setText(keepCf);
            this.confirmBox.setCursorPosition(keepCf.length());
        }

        String submitLabel = ClientState.text(this.registerForm
                ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = new Button(this.contentX, this.submitY, VanillaUiLayout.CONTENT_W,
                VanillaUiLayout.BUTTON_H, submitLabel, b -> this.attemptSubmit());
        this.addButton(this.submitButton);

        String switchLabel = ClientState.text("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientState.text("unilogin.gui.button.disconnect");
        int[] widths = VanillaUiLayout.secondaryWidths(VanillaUiLayout.CONTENT_W, VanillaUiLayout.SECONDARY_GAP,
                this.font.getStringWidth(switchLabel) + 16, this.font.getStringWidth(disconnectLabel) + 16);
        this.chatButton = new Button(this.contentX, this.bottomY, widths[0], VanillaUiLayout.BUTTON_H,
                switchLabel, b -> {
                    if (!ClientState.isPending() && ClientState.phase != ClientState.Phase.SUBMITTING) {
                        ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
                        this.onClose();
                    }
                });
        this.addButton(this.chatButton);
        Button disconnectButton = new Button(this.contentX + widths[0] + VanillaUiLayout.SECONDARY_GAP,
                this.bottomY, widths[1], VanillaUiLayout.BUTTON_H, disconnectLabel, b -> {
                    try {
                        if (this.minecraft != null && this.minecraft.getConnection() != null) {
                            this.minecraft.getConnection().getNetworkManager().closeChannel(
                                    new StringTextComponent(ClientState.text("unilogin.gui.button.disconnect")));
                        }
                    } catch (Throwable ignored) {
                        // disconnect failure is not fatal
                    }
                });
        this.addButton(disconnectButton);

        boolean firstInit = !this.rememberAutofillDone;
        this.rememberAutofillDone = true;
        if (firstInit && !this.registerForm) {
            String saved = ClientConfig.rememberedPasswordFor(ClientConfig.currentServerKey(),
                    ClientConfig.currentUsername());
            if (saved != null && !saved.isEmpty()) {
                this.passwordBox.setText(saved);
                this.rememberChecked = true;
            }
            this.rememberAutofillDone = true;
        }
        if (this.registerForm) {
            this.rememberChecked = false;
        }

        if (keepConfirmFocused && this.confirmBox != null) {
            this.setFocused(this.confirmBox);
            this.passwordBox.setFocused2(false);
            this.confirmBox.setFocused2(true);
        } else {
            this.setFocused(this.passwordBox);
            this.passwordBox.setFocused2(true);
            if (this.confirmBox != null) {
                this.confirmBox.setFocused2(false);
            }
        }
    }

    private Button eyeButton(int x, int y, boolean confirm) {
        return new Button(x, y, VanillaUiLayout.EYE_SIZE, VanillaUiLayout.EYE_SIZE, "", b -> this.toggleVisibility(confirm));
    }

    /** Each password box toggles independently; the icon is code-drawn in {@link #drawEye}. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.showConfirm = !this.showConfirm;
            if (this.confirmBox != null) {
                this.confirmBox.setCursorPosition(this.confirmBox.getText().length());
            }
        } else {
            this.showPassword = !this.showPassword;
            if (this.passwordBox != null) {
                this.passwordBox.setCursorPosition(this.passwordBox.getText().length());
            }
        }
    }

    /** 1.14.4/1.15.2 TextFieldWidget text formatter returns a plain String. */
    private static String mask(String text, boolean shown) {
        if (shown) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            sb.append('\u2022');
        }
        return sb.toString();
    }

    /** Code-drawn 20x20 eye (light grey) / slashed eye (red) inside the vanilla grey button. */
    private static void drawEye(int x, int y, boolean shown) {
        int col = 0xFFD8D8D8;
        fill(x + 5, y + 7, x + 15, y + 8, col);
        fill(x + 3, y + 8, x + 5, y + 9, col);
        fill(x + 15, y + 8, x + 17, y + 9, col);
        fill(x + 3, y + 11, x + 5, y + 12, col);
        fill(x + 15, y + 11, x + 17, y + 12, col);
        fill(x + 5, y + 12, x + 15, y + 13, col);
        fill(x + 9, y + 8, x + 11, y + 12, shown ? 0xFFFFFFFF : 0xFFB0B0B0);
        if (!shown) {
            for (int i = 3; i <= 16; i++) {
                fill(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF5555);
            }
        }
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

    /** Bottom status line: Time left + Attempts left (Register and Login), non-bold shadow. */
    private void drawStatusLine(int y) {
        int seconds = ClientState.countdownSeconds();
        List<Run> runs = new ArrayList<>();
        addNumberRuns(runs, ClientState.text("unilogin.gui.label.countdown", "seconds", seconds),
                seconds, VanillaUiLayout.GRAY);
        if (this.showAttempts) {
            runs.add(new Run("  \u00b7  ", VanillaUiLayout.DARK_GRAY));
            int attempts = Math.max(0, ClientState.remainingAttempts);
            addNumberRuns(runs, ClientState.text("unilogin.gui.label.remainingAttempts", "attempts", attempts),
                    attempts, VanillaUiLayout.GRAY);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.font.getStringWidth(r.text);
        }
        int x = this.width / 2 - total / 2;
        for (Run r : runs) {
            this.font.drawStringWithShadow(r.text, (float) x, (float) y, r.color);
            x += this.font.getStringWidth(r.text);
        }
    }

    /** Centred shadow text; shrinks only when wider than the 240 logical content width. */
    private void drawCenteredFit(String text, int centerX, int y, int color) {
        int w = this.font.getStringWidth(text);
        float scale = w > VanillaUiLayout.CONTENT_W ? (float) VanillaUiLayout.CONTENT_W / (float) w : 1.0f;
        if (scale < 1.0f) {
            GL11.glPushMatrix();
            GL11.glTranslatef(centerX - w * scale / 2.0f, (float) y, 0.0f);
            GL11.glScalef(scale, scale, 1.0f);
            this.font.drawStringWithShadow(text, 0.0f, 0.0f, color);
            GL11.glPopMatrix();
        } else {
            this.font.drawStringWithShadow(text, centerX - w / 2.0f, (float) y, color);
        }
    }

    private static int minLen() {
        return ClientState.challenge == null ? 6 : ClientState.challenge.minPasswordLength;
    }

    private static int maxLen() {
        return ClientState.challenge == null ? 64 : ClientState.challenge.maxPasswordLength;
    }

    /**
     * Fills every placeholder a GUI/auth error template may carry. The server sends only the
     * error code (and attempts/retry/ban fields), so min/max come from the live Challenge and
     * {millis}/{minutes} from the last AuthResult. {limit} (registration.maxAccountsPerIp) is
     * server-only and not on the wire: the GUI uses a template without a fabricated limit.
     */
    private static String errorText(String key) {
        if ("unilogin.error.register_ip_limit".equals(key)) {
            key = "unilogin.gui.error.register_ip_limit";
        }
        long millis = Math.max(0L, ClientState.retryUntil - System.currentTimeMillis());
        long minutes = Math.max(1L, (ClientState.banRemainingMs + 59999L) / 60000L);
        return ClientState.text(key, "min", minLen(), "max", maxLen(),
                "attempts", Math.max(0, ClientState.remainingAttempts),
                "millis", millis, "minutes", minutes);
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientState.phase == ClientState.Phase.AUTHENTICATED || ClientState.phase == ClientState.Phase.DISCONNECTED
                || ClientState.phase == ClientState.Phase.INCOMPATIBLE || ClientState.challenge == null) {
            this.onClose();
            return;
        }
        if ((ClientState.form == Protocol.FORM_REGISTER) != this.registerForm) {
            this.rebuildKeepingPassword();
        }
        if (ClientState.errorKey != null) {
            String key = ClientState.errorKey;
            ClientState.errorKey = null;
            if ("unilogin.chat.protocolMismatch".equals(key)) {
                this.inlineError = ClientState.text("unilogin.gui.notice.protocolMismatch");
            } else if ("unilogin.gui.error.submitting".equals(key)) {
                this.inlineError = ClientState.text("unilogin.gui.notice.waiting");
            } else {
                this.inlineError = errorText(key);
            }
            if (this.passwordBox != null) {
                this.passwordBox.setText("");
            }
            if (this.confirmBox != null) {
                this.confirmBox.setText("");
            }
        }
        if (ClientState.noticeKey != null) {
            String key = ClientState.noticeKey;
            ClientState.noticeKey = null;
            this.inlineNotice = errorText(key);
            this.inlineError = null;
        }
        if (this.submitButton != null) {
            boolean can = !ClientState.isPending() && System.currentTimeMillis() >= ClientState.retryUntil
                    && ClientState.countdownSeconds() > 0;
            this.submitButton.active = can;
        }
        if (this.chatButton != null) {
            // While an AuthSubmit is in flight, switching to CHAT is rejected (sendModeSwitch
            // guards it) and closing the GUI here would strand the player.
            this.chatButton.active = !ClientState.isPending() && ClientState.phase != ClientState.Phase.SUBMITTING;
        }
    }

    private void attemptSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        String pw = this.passwordBox.getText();
        String confirm = this.confirmBox == null ? "" : this.confirmBox.getText();
        String failure = ClientState.submit(this.registerForm, pw, confirm, this.rememberChecked);
        if (failure != null) {
            this.inlineError = errorText(failure);
            return;
        }
        this.inlineError = null;
        this.inlineNotice = null;
        this.passwordBox.setText("");
        if (this.confirmBox != null) {
            this.confirmBox.setText("");
        }
    }

    private void rebuildKeepingPassword() {
        if (this.minecraft == null) {
            return;
        }
        String keep = this.passwordBox == null ? "" : this.passwordBox.getText();
        this.init(this.minecraft, this.width, this.height);
        if (this.passwordBox != null) {
            this.passwordBox.setText(keep);
            this.passwordBox.setCursorPosition(keep.length());
        }
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTick) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        // Vanilla menu dirt texture even when a world is loaded (renderBackground() would draw the
        // transparent dark gradient in-world instead of dirt).
        this.renderDirtBackground(0);

        // Heading: only the localized form name, plain white 1x, non-bold, with shadow.
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        this.font.drawStringWithShadow(heading, this.width / 2f - this.font.getStringWidth(heading) / 2f,
                (float) this.headingY, VanillaUiLayout.WHITE);

        // Labels: white with shadow, left-aligned to the input edge.
        this.font.drawStringWithShadow(ClientState.text("unilogin.gui.field.password"),
                (float) this.contentX, (float) this.passLabelY, VanillaUiLayout.WHITE);
        if (this.registerForm) {
            this.font.drawStringWithShadow(ClientState.text("unilogin.gui.field.confirmPassword"),
                    (float) this.contentX, (float) this.confirmLabelY, VanillaUiLayout.WHITE);
        } else {
            this.drawRememberCheckbox(mouseX, mouseY);
        }

        String info = this.inlineError != null ? this.inlineError
                : (this.inlineNotice != null ? this.inlineNotice
                : (ClientState.isPending() ? ClientState.text("unilogin.gui.notice.waiting") : null));
        int infoColor = this.inlineError != null ? VanillaUiLayout.RED
                : (this.inlineNotice != null || ClientState.isPending() ? VanillaUiLayout.NOTICE
                : VanillaUiLayout.GRAY);
        if (this.registerForm) {
            if (info != null) {
                // Register: info/error occupies the rules row (rules hidden while info is present).
                this.drawCenteredFit(info, this.width / 2, this.rulesY, infoColor);
            } else if (ClientState.challenge != null) {
                String rules = ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength,
                        "max", ClientState.challenge.maxPasswordLength);
                this.drawCenteredFit(rules, this.width / 2, this.rulesY, VanillaUiLayout.RULES_GRAY);
            }
        } else if (info != null) {
            // Login: info sits between the input (ends y=118) and primary button (starts y=136).
            this.drawCenteredFit(info, this.width / 2, this.infoY, infoColor);
        }

        super.render(mouseX, mouseY, partialTick);

        // Manual #808080 placeholders: no shadow; drawn after super.render so they show on both
        // focused and unfocused empty fields and never append to typed text.
        if (this.passwordBox != null && this.passwordBox.getText().isEmpty()) {
            this.font.drawString(ClientState.text("unilogin.gui.placeholder.password"),
                    (float) (this.contentX + 4), (float) (this.passBoxY + 6), VanillaUiLayout.HINT);
        }
        if (this.registerForm && this.confirmBox != null && this.confirmBox.getText().isEmpty()) {
            this.font.drawString(ClientState.text("unilogin.gui.placeholder.confirmPassword"),
                    (float) (this.contentX + 4), (float) (this.confirmBoxY + 6), VanillaUiLayout.HINT);
        }

        // Eye icons drawn on top of their 20x20 vanilla grey buttons (code-drawn, never text).
        if (this.passwordEye != null) {
            drawEye(this.eyeX, this.passBoxY, this.showPassword);
            if (this.passwordEye.isMouseOver(mouseX, mouseY)) {
                this.renderTooltip(ClientState.text(this.showPassword
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
            }
        }
        if (this.registerForm && this.confirmEye != null) {
            drawEye(this.eyeX, this.confirmBoxY, this.showConfirm);
            if (this.confirmEye.isMouseOver(mouseX, mouseY)) {
                this.renderTooltip(ClientState.text(this.showConfirm
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
            }
        }

        // Bottom status line (below the secondary button row; Time left + Attempts left (both forms)).
        this.drawStatusLine(this.statusY);
    }

    /** Login-only remember-password checkbox: vanilla 10x10 box, gold tick, shadowed label. */
    private void drawRememberCheckbox(int mouseX, int mouseY) {
        if (this.registerForm || this.passwordBox == null || this.rememberY <= 0) {
            return;
        }
        String label = ClientState.text("unilogin.gui.checkbox.rememberPassword");
        int boxX = this.contentX;
        int y = this.rememberY;
        boolean hover = VanillaUiLayout.rememberHit(mouseX, mouseY, boxX, y, this.font.getStringWidth(label));
        int border = 0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY);
        fill(boxX, y, boxX + 10, y + 10, border);
        fill(boxX + 1, y + 1, boxX + 9, y + 9, 0xFF000000);
        if (this.rememberChecked) {
            int gold = 0xFF000000 | VanillaUiLayout.GOLD;
            fill(boxX + 2, y + 5, boxX + 4, y + 7, gold);
            fill(boxX + 3, y + 6, boxX + 5, y + 8, gold);
            fill(boxX + 5, y + 4, boxX + 7, y + 6, gold);
            fill(boxX + 6, y + 3, boxX + 8, y + 5, gold);
            fill(boxX + 7, y + 2, boxX + 9, y + 4, gold);
        }
        this.font.drawStringWithShadow(label, boxX + 14, y + 1,
                VanillaUiLayout.rememberTextColor(this.rememberChecked, hover));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.registerForm && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.rememberY > 0) {
            String label = ClientState.text("unilogin.gui.checkbox.rememberPassword");
            this.computeLayout();
            if (VanillaUiLayout.rememberHit((int) mouseX, (int) mouseY, this.contentX, this.rememberY,
                    this.font.getStringWidth(label))) {
                this.rememberChecked = !this.rememberChecked;
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true; // modal: Esc must not close the auth screen
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            this.attemptSubmit();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            if (this.registerForm && this.passwordBox != null && this.confirmBox != null) {
                boolean toConfirm = this.getFocused() == this.passwordBox;
                this.setFocused(toConfirm ? this.confirmBox : this.passwordBox);
                this.passwordBox.setFocused2(!toConfirm);
                this.confirmBox.setFocused2(toConfirm);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        clearSecrets();
        super.onClose();
    }

    @Override
    public void removed() {
        clearSecrets();
        super.removed();
    }

    private void clearSecrets() {
        if (this.passwordBox != null) {
            this.passwordBox.setText("");
        }
        if (this.confirmBox != null) {
            this.confirmBox.setText("");
        }
    }

    /** Server changed the form while the screen is open (e.g. NOT_REGISTERED / rotated challenge). */
    public void onServerForm(int newForm) {
        ClientState.form = newForm;
        if (this.minecraft != null) {
            this.rebuildKeepingPassword();
        }
    }
}
