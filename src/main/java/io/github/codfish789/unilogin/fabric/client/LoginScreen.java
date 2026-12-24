package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.OrderedText;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Modal authentication GUI (LOGIN / REGISTER) for Minecraft 1.18.2 (Yarn). It is a thin view over
 * {@link ClientAuthState}: the server is authoritative for every decision. Esc cannot close the
 * screen; the only exits are the explicit switch-to-chat button, Disconnect, authentication
 * success, MODE_STATE(guiOpen=0), KICK or connection loss. Password inputs live only in the text
 * fields and are cleared on submit/close; nothing is persisted.
 *
 * <p>Unified UX standard (post-preview):
 * <ul>
 *   <li>heading is the localized form name (Register / Login), no product name or subtitle;</li>
 *   <li>each password field has its own small eye icon button right next to it (no text on the
 *       button; tooltip/narration carry the localized Show/Hide password label);</li>
 *   <li>the countdown (overall authDeadline) and the server-provided remaining attempts are drawn
 *       directly below the input rows and above the action buttons; attempts only on the LOGIN
 *       form and only when the server sent a real count (0xFF/unknown hides them).</li>
 * </ul>
 *
 * <p>Minecraft 1.18.2 uses {@link MatrixStack} (no DrawContext) and the legacy ButtonWidget
 * constructor/tooltip mechanism, so the render code is the 1.16.5-compatible variant and hover
 * tooltips are drawn by this screen in {@link #render(MatrixStack, int, int, float)}.
 */
public final class LoginScreen extends Screen {
    private static final int FIELD_W = 220;
    private static final int EYE_GAP = 2;

    private TextFieldWidget passwordField;
    private TextFieldWidget confirmField;
    private EyeButton passwordEye;
    private EyeButton confirmEye;
    private ButtonWidget submitButton;
    private ButtonWidget chatButton;
    private ButtonWidget disconnectButton;
    private boolean passwordRevealed;
    private boolean confirmRevealed;
    private boolean allowClose;
    private int shownForm;

    // Adaptive layout (computed from this.height / this.width in init): 854x480 at GUI scale 2 is a
    // 427x240 logical screen and must contain every control; tall windows (1280x720 -> 640x360)
    // get the airy AuthMe-style layout. Status rows sit between the input rows and the buttons.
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

    public LoginScreen() {
        super(new LiteralText(ClientLang.t("unilogin.gui.title")));
        this.shownForm = ClientAuthState.form;
    }

    /** The screen title (used by narration/harness) is the current form name, not the product name. */
    @Override
    public Text getTitle() {
        return new LiteralText(ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)));
    }

    /** Computes a layout that always fits the current logical screen height (240px compact gate). */
    private void computeLayout() {
        int h = this.height;
        this.layoutFieldW = Math.min(FIELD_W, Math.max(120, this.width - 24));
        this.layoutWidgetH = h >= 240 ? 20 : Math.max(12, (int) Math.round(20 * Math.max(0.55, h / 240.0)));
        this.layoutEyeSize = this.layoutWidgetH;
        this.layoutInputW = Math.max(60, this.layoutFieldW - this.layoutEyeSize - EYE_GAP);
        if (h >= 300) {
            // airy tall-window layout, vertically centred
            int top = Math.max(24, (h - 244) / 2);
            titleY = top; welcomeY = top + 18; errorY = top + 36; rulesY = top + 54;
            passwordY = top + 70; confirmY = top + 94;
            statusTimeY = top + 122; statusAttemptsY = top + 136;
            submitY = top + 164; chatY = top + 190; disconnectY = top + 216;
        } else if (h >= 240) {
            // compact block designed for 240 logical px (ends at ~209); centred vertically
            int top = Math.max(2, (h - 180) / 2);
            titleY = top; welcomeY = top + 11; errorY = top + 21; rulesY = top + 32;
            passwordY = top + 45; confirmY = top + 67;
            statusTimeY = top + 91; statusAttemptsY = top + 102;
            submitY = top + 115; chatY = top + 137; disconnectY = top + 159;
        } else {
            // very small logical heights (e.g. 480x270 @3): proportionally fit the 240 design
            double s = Math.max(0.55, h / 240.0);
            titleY = (int) Math.round(9 * s); welcomeY = (int) Math.round(20 * s);
            errorY = (int) Math.round(30 * s); rulesY = (int) Math.round(41 * s);
            passwordY = (int) Math.round(54 * s); confirmY = (int) Math.round(76 * s);
            statusTimeY = (int) Math.round(100 * s); statusAttemptsY = (int) Math.round(111 * s);
            submitY = (int) Math.round(124 * s); chatY = (int) Math.round(146 * s);
            disconnectY = (int) Math.round(168 * s);
        }
    }

    @Override
    protected void init() {
        computeLayout();
        this.passwordRevealed = false;
        this.confirmRevealed = false;
        int cx = this.width / 2;
        int left = cx - this.layoutFieldW / 2;
        int eyeX = left + this.layoutFieldW - this.layoutEyeSize;
        int eyeYOffset = Math.max(0, (this.layoutWidgetH - this.layoutEyeSize) / 2);
        this.passwordField = new TextFieldWidget(this.textRenderer, left, passwordY, this.layoutInputW, this.layoutWidgetH,
                new LiteralText(ClientLang.t("unilogin.gui.placeholder.password")));
        this.passwordField.setMaxLength(128);
        this.passwordField.setText("");
        this.passwordField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.passwordField);
        this.passwordEye = new EyeButton(eyeX, passwordY + eyeYOffset, this.layoutEyeSize, false, revealed -> {
            this.passwordRevealed = revealed;
        });
        this.addDrawableChild(this.passwordEye);

        this.confirmField = new TextFieldWidget(this.textRenderer, left, confirmY, this.layoutInputW, this.layoutWidgetH,
                new LiteralText(ClientLang.t("unilogin.gui.placeholder.confirmPassword")));
        this.confirmField.setMaxLength(128);
        this.confirmField.setText("");
        this.confirmField.setRenderTextProvider(this::confirmMaskProvider);
        this.addDrawableChild(this.confirmField);
        this.confirmEye = new EyeButton(eyeX, confirmY + eyeYOffset, this.layoutEyeSize, false, revealed -> {
            this.confirmRevealed = revealed;
        });
        this.addDrawableChild(this.confirmEye);

        this.submitButton = new ButtonWidget(left, submitY, this.layoutFieldW, this.layoutWidgetH,
                new LiteralText(ClientLang.t("unilogin.gui.button.login")), b -> this.onSubmit());
        this.addDrawableChild(this.submitButton);

        this.chatButton = new ButtonWidget(left, chatY, this.layoutFieldW, this.layoutWidgetH,
                new LiteralText(ClientLang.t("unilogin.gui.button.switchToChat")), b -> ClientAuthState.switchToChat());
        this.addDrawableChild(this.chatButton);

        this.disconnectButton = new ButtonWidget(left, disconnectY, this.layoutFieldW, this.layoutWidgetH,
                new LiteralText(ClientLang.t("unilogin.gui.button.disconnect")), b -> ClientAuthState.disconnectButton());
        this.addDrawableChild(this.disconnectButton);

        this.passwordField.setTextFieldFocused(true);
        this.shownForm = ClientAuthState.form;
        this.applyFormState();
    }

    private OrderedText maskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.passwordRevealed);
    }

    private OrderedText confirmMaskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.confirmRevealed);
    }

    private static OrderedText maskedText(String text, boolean revealed) {
        String out = revealed ? text : "\u2022".repeat(text.length());
        return new LiteralText(out).asOrderedText();
    }

    private void resetRevealState() {
        this.passwordRevealed = false;
        this.confirmRevealed = false;
        if (this.passwordEye != null) {
            this.passwordEye.setRevealed(false);
        }
        if (this.confirmEye != null) {
            this.confirmEye.setRevealed(false);
        }
    }

    private void applyFormState() {
        boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
        if (this.confirmField != null) {
            this.confirmField.visible = register;
        }
        if (this.confirmEye != null) {
            this.confirmEye.visible = register;
        }
    }

    private void onSubmit() {
        if (this.passwordField == null) {
            return;
        }
        boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
        String pw = this.passwordField.getText();
        String confirm = register && this.confirmField != null ? this.confirmField.getText() : "";
        int action = register ? ProtocolConstants.ACTION_REGISTER : ProtocolConstants.ACTION_LOGIN;
        ClientAuthState.submit(action, pw, confirm);
        // Password material never lingers in the widgets after a submit attempt or local rejection.
        this.passwordField.setText("");
        if (this.confirmField != null) {
            this.confirmField.setText("");
        }
        this.passwordField.setTextFieldFocused(true);
        ClientAuthState.consumeClearInput();
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientAuthState.authenticated || ClientAuthState.kickPending || ClientAuthState.incompatible || !ClientAuthState.helloSent) {
            this.forceClose();
            return;
        }
        if (ClientAuthState.form != this.shownForm) {
            this.shownForm = ClientAuthState.form;
            if (this.passwordField != null) {
                this.passwordField.setText("");
            }
            if (this.confirmField != null) {
                this.confirmField.setText("");
            }
            this.resetRevealState();
            this.applyFormState();
            if (this.passwordField != null) {
                this.passwordField.setTextFieldFocused(true);
            }
        }
        if (ClientAuthState.clearInputRequested) {
            ClientAuthState.consumeClearInput();
            if (this.passwordField != null) {
                this.passwordField.setText("");
            }
            if (this.confirmField != null) {
                this.confirmField.setText("");
            }
            if (this.passwordField != null) {
                this.passwordField.setTextFieldFocused(true);
            }
        }
        if (this.submitButton != null) {
            boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
            boolean pending = ClientAuthState.isPending();
            boolean cooling = System.currentTimeMillis() < ClientAuthState.retryAt;
            this.submitButton.setMessage(new LiteralText(pending
                    ? ClientLang.t("unilogin.gui.error.submitting")
                    : ClientLang.t(register ? "unilogin.gui.button.register" : "unilogin.gui.button.login")));
            this.submitButton.active = !pending && !cooling;
            if (this.passwordEye != null) {
                this.passwordEye.active = !pending;
            }
            if (this.confirmEye != null) {
                this.confirmEye.active = !pending;
            }
        }
    }

    /** Draws centered text trimmed to the screen width so 427px logical screens never clip text. */
    private void drawCenteredTrimmed(MatrixStack matrices, String text, int y, int color) {
        int maxW = Math.max(40, this.width - 16);
        String out = this.textRenderer.getWidth(text) > maxW ? this.textRenderer.trimToWidth(text, maxW) : text;
        int x = (this.width - this.textRenderer.getWidth(out)) / 2;
        this.textRenderer.drawWithShadow(matrices, out, (float) x, (float) y, color);
    }

    @Override
    public void renderBackground(MatrixStack matrices) {
        fill(matrices, 0, 0, this.width, this.height, 0xD0101018);
    }

    @Override
    public void render(MatrixStack matrices, int mouseX, int mouseY, float delta) {
        this.renderBackground(matrices);
        super.render(matrices, mouseX, mouseY, delta);
        boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
        // Form-name heading only: no product title, no subtitle (unified UX standard).
        drawCenteredTrimmed(matrices, ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)), this.titleY, 0xFFFFFFFF);
        if (!ClientAuthState.welcome().isEmpty()) {
            drawCenteredTrimmed(matrices, ClientAuthState.welcome(), this.welcomeY, 0xFF9AE6A0);
        }
        String error = null;
        int errorColor = 0xFFFF6060;
        if (ClientAuthState.errorKey != null) {
            error = ClientLang.t(ClientAuthState.errorKey, ClientAuthState.errorArgs);
        } else if (ClientAuthState.noticeKey != null && System.currentTimeMillis() < ClientAuthState.noticeUntil) {
            error = ClientLang.t(ClientAuthState.noticeKey, Map.of());
            errorColor = 0xFF9AE6A0;
        }
        if (error != null) {
            drawCenteredTrimmed(matrices, error, this.errorY, errorColor);
        }
        drawCenteredTrimmed(matrices, ClientLang.t("unilogin.gui.label.passwordRules",
                Map.of("min", ClientAuthState.minLen(), "max", ClientAuthState.maxLen())), this.rulesY, 0xFF9090A0);
        // Status rows are directly below the input rows and above the action buttons.
        drawCenteredTrimmed(matrices, ClientLang.t("unilogin.gui.label.countdown",
                Map.of("seconds", ClientAuthState.remainingSeconds())), this.statusTimeY, 0xFFB0B0C0);
        if (ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts())) {
            drawCenteredTrimmed(matrices, ClientLang.t("unilogin.gui.label.remainingAttempts",
                    Map.of("attempts", ClientAuthState.remainingAttempts())), this.statusAttemptsY, 0xFFB0B0C0);
        }
        // Lightweight hover tooltips (1.18.2 has no Tooltip.of / setTooltip on ClickableWidget).
        if (this.passwordEye != null && this.passwordEye.visible && this.passwordEye.active && this.passwordEye.isHovered()) {
            this.renderTooltip(matrices, this.passwordEye.getMessage(), mouseX, mouseY);
        } else if (this.confirmEye != null && this.confirmEye.visible && this.confirmEye.active && this.confirmEye.isHovered()) {
            this.renderTooltip(matrices, this.confirmEye.getMessage(), mouseX, mouseY);
        } else if (this.chatButton != null && this.chatButton.isHovered()) {
            this.renderTooltip(matrices, new LiteralText(ClientLang.t("unilogin.gui.tooltip.switchToChat")), mouseX, mouseY);
        } else if (this.disconnectButton != null && this.disconnectButton.isHovered()) {
            this.renderTooltip(matrices, new LiteralText(ClientLang.t("unilogin.gui.tooltip.disconnect")), mouseX, mouseY);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true; // modal: Esc never closes the authentication GUI
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            this.onSubmit();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB && ClientAuthState.form == ProtocolConstants.FORM_REGISTER
                && this.passwordField != null && this.confirmField != null) {
            boolean toConfirm = this.passwordField.isFocused();
            this.passwordField.setTextFieldFocused(!toConfirm);
            this.confirmField.setTextFieldFocused(toConfirm);
            if (toConfirm) {
                this.confirmField.setCursorToEnd();
            } else {
                this.passwordField.setCursorToEnd();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void onClose() {
        if (this.allowClose) {
            super.onClose();
        }
    }

    /** Internal close path: authentication success, mode switch, kick or disconnect. */
    void forceClose() {
        this.allowClose = true;
        if (this.passwordField != null) {
            this.passwordField.setText("");
        }
        if (this.confirmField != null) {
            this.confirmField.setText("");
        }
        if (this.client != null) {
            this.client.setScreen(null);
        }
    }

    @Override
    public void removed() {
        if (this.passwordField != null) {
            this.passwordField.setText("");
        }
        if (this.confirmField != null) {
            this.confirmField.setText("");
        }
        super.removed();
    }

    /**
     * Small square eye-icon button beside a password field. Its {@code getMessage()} / tooltip /
     * narration stay the localized "Show password" / "Hide password" text so existing harnesses
     * can locate it and read state, but {@code renderButton} draws ONLY the eye icon (no text).
     * Clicking toggles this field between masked and plain text; each field has its own
     * button/state (password fields are independent).
     */
    static final class EyeButton extends ButtonWidget {
        private boolean revealed;
        private final Consumer<Boolean> onToggle;

        EyeButton(int x, int y, int size, boolean revealed, Consumer<Boolean> onToggle) {
            super(x, y, size, size, label(revealed), button -> { });
            this.revealed = revealed;
            this.onToggle = onToggle;
        }

        private static Text label(boolean revealed) {
            return new LiteralText(ClientLang.t(revealed ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"));
        }

        void setRevealed(boolean revealed) {
            this.revealed = revealed;
            this.setMessage(label(revealed));
        }

        boolean isRevealed() {
            return this.revealed;
        }

        @Override
        public void onPress() {
            this.revealed = !this.revealed;
            this.setMessage(label(this.revealed));
            if (this.onToggle != null) {
                this.onToggle.accept(this.revealed);
            }
        }

        @Override
        public void renderButton(MatrixStack matrices, int mouseX, int mouseY, float delta) {
            boolean hover = this.active && mouseX >= this.x && mouseX < this.x + this.width
                    && mouseY >= this.y && mouseY < this.y + this.height;
            int bg = !this.active ? 0xFF24242C : (hover ? 0xFF4A4A5A : 0xFF2E2E38);
            int border = !this.active ? 0xFF44444E : (hover ? 0xFFB0B0D0 : 0xFF6E6E82);
            int icon = !this.active ? 0xFF6E6E78 : 0xFFE8E8F0;
            int x = this.x;
            int y = this.y;
            int w = this.width;
            int h = this.height;
            fill(matrices, x, y, x + w, y + h, bg);
            fill(matrices, x, y, x + w, y + 1, border);
            fill(matrices, x, y + h - 1, x + w, y + h, border);
            fill(matrices, x, y, x + 1, y + h, border);
            fill(matrices, x + w - 1, y, x + w, y + h, border);
            drawEye(matrices, x, y, w, h, icon, this.revealed);
        }

        /** Code-drawn eye: almond outline + pupil; revealed state adds a diagonal slash. */
        private static void drawEye(MatrixStack matrices, int x, int y, int w, int h, int color, boolean slashed) {
            int cx = x + w / 2;
            int cy = y + h / 2;
            int hw = Math.max(4, Math.min(6, w / 2 - 3));
            int hh = Math.max(2, Math.min(3, h / 2 - 6));
            for (int dx = -hw; dx <= hw; dx++) {
                int dy = (int) Math.round(hh * (1.0 - (double) (dx * dx) / (double) (hw * hw)));
                fill(matrices, cx + dx, cy - dy, cx + dx + 1, cy - dy + 1, color);
                fill(matrices, cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
            }
            fill(matrices, cx - 1, cy - 1, cx + 2, cy + 2, color); // pupil
            if (slashed) {
                for (int i = -hw; i <= hw; i++) {
                    fill(matrices, cx + i, cy + i, cx + i + 1, cy + i + 1, color);
                }
            }
        }
    }
}
