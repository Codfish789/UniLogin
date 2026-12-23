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

    public LoginScreen() {
        super(Text.literal(ClientLang.t("unilogin.gui.title")));
        this.shownForm = ClientAuthState.form;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int left = cx - FIELD_W / 2;
        this.passwordField = new TextFieldWidget(this.textRenderer, left, 120, FIELD_W, 20,
                Text.literal(ClientLang.t("unilogin.gui.placeholder.password")));
        this.passwordField.setMaxLength(128);
        this.passwordField.setText("");
        this.passwordField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.passwordField);

        this.confirmField = new TextFieldWidget(this.textRenderer, left, 144, FIELD_W, 20,
                Text.literal(ClientLang.t("unilogin.gui.placeholder.confirmPassword")));
        this.confirmField.setMaxLength(128);
        this.confirmField.setText("");
        this.confirmField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.confirmField);

        this.toggleButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.hidePassword")), b -> {
            this.masked = !this.masked;
            this.updateButtonLabels();
        }).dimensions(left, 170, FIELD_W, 20).build();
        this.toggleButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.showPassword"))));
        this.addDrawableChild(this.toggleButton);

        this.submitButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.login")), b -> this.onSubmit())
                .dimensions(left, 194, FIELD_W, 20).build();
        this.addDrawableChild(this.submitButton);

        this.chatButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.switchToChat")), b -> ClientAuthState.switchToChat())
                .dimensions(left, 218, FIELD_W, 20).build();
        this.chatButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.switchToChat"))));
        this.addDrawableChild(this.chatButton);

        this.disconnectButton = ButtonWidget.builder(Text.literal(ClientLang.t("unilogin.gui.button.disconnect")), b -> ClientAuthState.disconnectButton())
                .dimensions(left, 242, FIELD_W, 20).build();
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
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(title), cx, 34, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t(subtitleKey)), cx, 52, 0xFFB0B0C0);
        if (!ClientAuthState.welcome().isEmpty()) {
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientAuthState.welcome()), cx, 68, 0xFF9AE6A0);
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
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(error), cx, 86, errorColor);
        }
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t("unilogin.gui.label.passwordRules",
                Map.of("min", ClientAuthState.minLen(), "max", ClientAuthState.maxLen()))), cx, 102, 0xFF9090A0);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t("unilogin.gui.label.remainingAttempts",
                Map.of("attempts", ClientAuthState.remainingAttempts()))), cx, 274, 0xFFB0B0C0);
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(ClientLang.t("unilogin.gui.label.countdown",
                Map.of("seconds", ClientAuthState.remainingSeconds()))), cx, 288, 0xFFB0B0C0);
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
