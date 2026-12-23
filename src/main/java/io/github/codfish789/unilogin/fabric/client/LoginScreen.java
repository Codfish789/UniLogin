package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.Map;

/**
 * Modal authentication GUI (LOGIN / REGISTER / first-password). It is a thin view over
 * {@link ClientAuthState}: the server is authoritative for every decision. Esc cannot close the
 * screen; the only exits are the explicit switch-to-chat button, Disconnect, authentication
 * success, MODE_STATE(guiOpen=0), KICK or connection loss. Password inputs live only in the text
 * fields and are cleared on submit/close; nothing is persisted.
 */
public final class LoginScreen extends Screen {
    private static final int FIELD_W = 220;
    private TextFieldWidget passwordField;
    private TextFieldWidget confirmField;
    private ButtonWidget toggleButton;
    private ButtonWidget submitButton;
    private ButtonWidget chatButton;
    private ButtonWidget disconnectButton;
    private boolean masked = true;
    private boolean allowClose;
    private int shownForm;
    // Adaptive layout (computed from this.height / this.width in init): the default 854x480
    // window at GUI scale 2 gives a 427x240 logical screen, so the original fixed y coordinates
    // (disconnect 242, remaining 274, countdown 288) were off-screen. Tall windows keep the
    // original layout; compact windows (<300 logical px) use a fitted, vertically centred layout.
    private int layoutFieldW;
    private int titleY;
    private int subtitleY;
    private int welcomeY;
    private int errorY;
    private int rulesY;
    private int passwordY;
    private int confirmY;
    private int toggleY;
    private int submitY;
    private int chatY;
    private int disconnectY;
    private int remainingY;
    private int countdownY;

    public LoginScreen() {
        super(Text.literal(ClientLang.t("unilogin.gui.title")));
        this.shownForm = ClientAuthState.form;
    }

    /** Computes a layout that always fits the current logical screen height (240px compact gate). */
    private void computeLayout() {
        int h = this.height;
        this.layoutFieldW = Math.min(FIELD_W, Math.max(120, this.width - 24));
        if (h >= 300) {
            // original tall-window layout (e.g. 1280x720 @2 -> 640x360)
            titleY = 34; subtitleY = 52; welcomeY = 68; errorY = 86; rulesY = 102;
            passwordY = 120; confirmY = 144; toggleY = 170; submitY = 194; chatY = 218; disconnectY = 242;
            remainingY = 274; countdownY = 288;
        } else if (h >= 240) {
            // compact block designed for 240 logical px (ends at ~222); centred vertically
            int top = (h - 222) / 2;
            titleY = top; subtitleY = top + 11; welcomeY = top + 22; errorY = top + 33; rulesY = top + 44;
            passwordY = top + 56; confirmY = top + 78; toggleY = top + 102; submitY = top + 124; chatY = top + 146;
            disconnectY = top + 168; remainingY = top + 192; countdownY = top + 204;
        } else {
            // very small logical heights (e.g. 480x270 @3): proportionally fit the 240 design
            double s = Math.max(0.55, h / 240.0);
            titleY = (int) Math.round(9 * s); subtitleY = (int) Math.round(20 * s);
            welcomeY = (int) Math.round(31 * s); errorY = (int) Math.round(42 * s);
            rulesY = (int) Math.round(53 * s); passwordY = (int) Math.round(65 * s);
            confirmY = (int) Math.round(87 * s); toggleY = (int) Math.round(111 * s);
            submitY = (int) Math.round(133 * s); chatY = (int) Math.round(155 * s);
            disconnectY = (int) Math.round(177 * s); remainingY = (int) Math.round(201 * s);
            countdownY = (int) Math.round(213 * s);
        }
    }

    @Override
    protected void init() {
        computeLayout();
        int cx = this.width / 2;
        int left = cx - this.layoutFieldW / 2;
        this.passwordField = new TextFieldWidget(this.textRenderer, left, passwordY, this.layoutFieldW, 20,
                Text.literal(ClientLang.t("unilogin.gui.placeholder.password")));
        this.passwordField.setMaxLength(128);
        this.passwordField.setText("");
        this.passwordField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.passwordField);

        this.confirmField = new TextFieldWidget(this.textRenderer, left, confirmY, this.layoutFieldW, 20,
                Text.literal(ClientLang.t("unilogin.gui.placeholder.confirmPassword")));
        this.confirmField.setMaxLength(128);
        this.confirmField.setText("");
        this.confirmField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.confirmField);

        this.toggleButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.hidePassword")), b -> {
            this.masked = !this.masked;
            this.updateButtonLabels();
        }).dimensions(left, toggleY, this.layoutFieldW, 20).build();
        this.toggleButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.showPassword"))));
        this.addDrawableChild(this.toggleButton);

        this.submitButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.login")), b -> this.onSubmit())
                .dimensions(left, submitY, this.layoutFieldW, 20).build();
        this.addDrawableChild(this.submitButton);

        this.chatButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.switchToChat")), b -> ClientAuthState.switchToChat())
                .dimensions(left, chatY, this.layoutFieldW, 20).build();
        this.chatButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.switchToChat"))));
        this.addDrawableChild(this.chatButton);

        this.disconnectButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.disconnect")), b -> ClientAuthState.disconnectButton())
                .dimensions(left, disconnectY, this.layoutFieldW, 20).build();
        this.disconnectButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.disconnect"))));
        this.addDrawableChild(this.disconnectButton);

        this.passwordField.setFocused(true);
        this.shownForm = ClientAuthState.form;
        this.applyFormState();
    }

    private OrderedText maskProvider(String text, int firstCharacterIndex) {
        String out = this.masked ? "\u2022".repeat(text.length()) : text;
        return Text.literal(out).asOrderedText();
    }

    private void updateButtonLabels() {
        if (this.toggleButton != null) {
            this.toggleButton.setMessage(Text.literal(ClientLang.t(this.masked
                    ? "unilogin.gui.button.showPassword" : "unilogin.gui.button.hidePassword")));
        }
    }

    private void applyFormState() {
        boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
        if (this.confirmField != null) {
            this.confirmField.setVisible(register);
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
        this.passwordField.setFocused(true);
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
            this.applyFormState();
            if (this.passwordField != null) {
                this.passwordField.setFocused(true);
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
                this.passwordField.setFocused(true);
            }
        }
        if (this.submitButton != null) {
            boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
            boolean pending = ClientAuthState.isPending();
            boolean cooling = System.currentTimeMillis() < ClientAuthState.retryAt;
            this.submitButton.setMessage(Text.literal(pending
                    ? ClientLang.t("unilogin.gui.error.submitting")
                    : ClientLang.t(register ? "unilogin.gui.button.register" : "unilogin.gui.button.login")));
            this.submitButton.active = !pending && !cooling;
            if (this.toggleButton != null) {
                this.toggleButton.active = !pending;
            }
            this.updateButtonLabels();
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // dark backdrop, then widgets, then labels (labels never overlap the widgets)
        context.fill(0, 0, this.width, this.height, 0xD0101018);
        super.render(context, mouseX, mouseY, delta);
        int cx = this.width / 2;
        boolean register = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
        String title = ClientAuthState.title() != null && !ClientAuthState.title().isEmpty()
                ? ClientAuthState.title() : ClientLang.t("unilogin.gui.title");
        String subtitleKey = register ? "unilogin.gui.subtitle.register" : "unilogin.gui.subtitle.login";
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(title), cx, this.titleY, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t(subtitleKey)), cx, this.subtitleY, 0xFFB0B0C0);
        if (!ClientAuthState.welcome().isEmpty()) {
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientAuthState.welcome()), cx, this.welcomeY, 0xFF9AE6A0);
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
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(error), cx, this.errorY, errorColor);
        }
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t("unilogin.gui.label.passwordRules",
                Map.of("min", ClientAuthState.minLen(), "max", ClientAuthState.maxLen()))), cx, this.rulesY, 0xFF9090A0);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t("unilogin.gui.label.remainingAttempts",
                Map.of("attempts", ClientAuthState.remainingAttempts()))), cx, this.remainingY, 0xFFB0B0C0);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t("unilogin.gui.label.countdown",
                Map.of("seconds", ClientAuthState.remainingSeconds()))), cx, this.countdownY, 0xFFB0B0C0);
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
            this.passwordField.setFocused(!toConfirm);
            this.confirmField.setFocused(toConfirm);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void close() {
        if (this.allowClose) {
            super.close();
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
}
