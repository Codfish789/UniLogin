package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.crypto.CryptoUtil;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.NetworkHandler;
import io.github.codfish789.unilogin.protocol.Protocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Modal login / register screen (RUNTIME.md §10.2): password + confirm fields, show/hide toggle,
 * inline localized errors, remaining attempts, countdown, switch-to-chat and disconnect buttons.
 * Esc cannot close the screen; it may only be closed by switching to chat commands, disconnecting,
 * a successful auth result, MODE_STATE(guiOpen=0) or KICK/disconnect.
 */
public final class AuthScreen extends Screen {
    private int form;
    private EditBox passwordBox;
    private EditBox confirmBox;
    private Button submitButton;
    private Button showButton;
    private Button chatButton;
    private Button disconnectButton;
    private boolean showPassword;
    private String localErrorKey;
    private Map<String, String> localErrorParams = java.util.Collections.emptyMap();
    private String infoKey;
    private Integer localRemainingAttempts;

    private static final int PANEL_TOP_OFFSET = 120;

    public AuthScreen() {
        super(Component.literal("UniLogin"));
        this.form = ClientBootstrap.form;
        if (this.form != Protocol.FORM_REGISTER) {
            this.form = Protocol.FORM_LOGIN;
        }
    }

    int currentForm() {
        return form;
    }

    private int top() {
        return this.height / 2 - PANEL_TOP_OFFSET;
    }

    private int passFieldY() {
        return top() + 61;
    }

    private int confirmFieldY() {
        return top() + 98;
    }

    private static String username() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                return mc.player.getGameProfile().getName();
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return "";
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int top = top();
        passwordBox = new EditBox(this.font, cx - 100, passFieldY(), 178, 20, Component.literal(ClientBootstrap.t("unilogin.gui.field.password")));
        passwordBox.setMaxLength(128);
        passwordBox.setHint(Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.password")));
        addRenderableWidget(passwordBox);

        showButton = Button.builder(showLabel(), b -> toggleShowPassword())
                .bounds(cx + 82, passFieldY(), 62, 20).build();
        addRenderableWidget(showButton);

        confirmBox = null;
        if (form == Protocol.FORM_REGISTER) {
            confirmBox = new EditBox(this.font, cx - 100, confirmFieldY(), 200, 20, Component.literal(ClientBootstrap.t("unilogin.gui.field.confirmPassword")));
            confirmBox.setMaxLength(128);
            confirmBox.setHint(Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.confirmPassword")));
            addRenderableWidget(confirmBox);
        }
        applyFormatter();

        submitButton = Button.builder(Component.literal(ClientBootstrap.t(form == Protocol.FORM_REGISTER
                        ? "unilogin.gui.button.register" : "unilogin.gui.button.login")), b -> onSubmit())
                .bounds(cx - 100, top + 126, 200, 20).build();
        addRenderableWidget(submitButton);

        chatButton = Button.builder(Component.literal(ClientBootstrap.t("unilogin.gui.button.switchToChat")), b -> switchToChat())
                .bounds(cx - 100, top + 210, 200, 20).build();
        addRenderableWidget(chatButton);

        disconnectButton = Button.builder(Component.literal(ClientBootstrap.t("unilogin.gui.button.disconnect")), b -> disconnect())
                .bounds(cx - 100, top + 234, 200, 20).build();
        addRenderableWidget(disconnectButton);

        this.setInitialFocus(passwordBox);
    }

    private Component showLabel() {
        return Component.literal(ClientBootstrap.t(showPassword ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"));
    }

    private void applyFormatter() {
        if (showPassword) {
            passwordBox.setFormatter(null);
            if (confirmBox != null) {
                confirmBox.setFormatter(null);
            }
        } else {
            passwordBox.setFormatter(AuthScreen::mask);
            if (confirmBox != null) {
                confirmBox.setFormatter(AuthScreen::mask);
            }
        }
    }

    private static FormattedCharSequence mask(String text, int cursor) {
        return FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY);
    }

    private void toggleShowPassword() {
        showPassword = !showPassword;
        applyFormatter();
        if (showButton != null) {
            showButton.setMessage(showLabel());
        }
    }

    /** Server changed the form (LOGIN <-> REGISTER): switch widgets and clear entered passwords. */
    void updateForm(int newForm) {
        if (newForm != Protocol.FORM_LOGIN && newForm != Protocol.FORM_REGISTER) {
            return;
        }
        if (newForm == form && passwordBox != null) {
            return;
        }
        form = newForm;
        clearSecrets();
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = null;
        this.clearWidgets();
        this.init();
    }

    /** REGISTER succeeded but auto-login is disabled: switch to LOGIN and show the notice; wait for a new Challenge. */
    void onRegisteredOnly() {
        form = Protocol.FORM_LOGIN;
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = "unilogin.chat.register.successLoginRequired";
        clearSecrets();
        this.clearWidgets();
        this.init();
    }

    /** A server AUTH_RESULT failure arrived; clear password fields and switch form when required. */
    void onServerError(boolean formChanged) {
        clearSecrets();
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = null;
        if (formChanged) {
            clearWidgets();
            init();
        }
    }

    private void setLocalError(String key, Map<String, String> params) {
        localErrorKey = key;
        localErrorParams = params == null ? java.util.Collections.emptyMap() : params;
        infoKey = null;
    }

    private void clearSecrets() {
        showPassword = false;
        if (passwordBox != null) {
            passwordBox.setValue("");
        }
        if (confirmBox != null) {
            confirmBox.setValue("");
        }
    }

    private void onSubmit() {
        long now = System.currentTimeMillis();
        Messages.Challenge c = ClientBootstrap.challenge;
        if (!ClientBootstrap.canSubmit(now)) {
            if (ClientBootstrap.pendingRequestId != 0) {
                setLocalError("unilogin.error.in_flight", null);
            } else if (now < ClientBootstrap.retryUntil) {
                Map<String, String> p = new HashMap<>();
                p.put("millis", Long.toString(Math.max(1L, ClientBootstrap.retryUntil - now)));
                setLocalError("unilogin.error.rate_limited", p);
            } else if (c == null || now >= ClientBootstrap.challengeDeadlineAt) {
                setLocalError("unilogin.error.nonce_expired", null);
            } else {
                setLocalError("unilogin.error.invalid_state", null);
            }
            return;
        }
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = null;
        final String username = username();
        String password = passwordBox.getValue();
        String confirm = confirmBox != null ? confirmBox.getValue() : "";
        Map<String, String> policy = new HashMap<>();
        policy.put("min", Integer.toString(c.minPasswordLength));
        policy.put("max", Integer.toString(c.maxPasswordLength));
        try {
            if (password.isEmpty()) {
                setLocalError("unilogin.gui.error.emptyPassword", null);
                return;
            }
            if (form == Protocol.FORM_REGISTER) {
                if (confirm.isEmpty()) {
                    setLocalError("unilogin.gui.error.emptyConfirm", null);
                    return;
                }
                if (!password.equals(confirm)) {
                    setLocalError("unilogin.gui.error.confirmMismatch", null);
                    clearSecrets();
                    return;
                }
            }
            if (password.length() < c.minPasswordLength) {
                setLocalError("unilogin.error.password_too_short", policy);
                clearSecrets();
                return;
            }
            if (password.length() > c.maxPasswordLength) {
                setLocalError("unilogin.error.password_too_long", policy);
                clearSecrets();
                return;
            }
            boolean charsetOk = true;
            for (int i = 0; i < password.length(); i++) {
                if (Protocol.HARD_CHARSET.indexOf(password.charAt(i)) < 0) {
                    charsetOk = false;
                    break;
                }
            }
            if (charsetOk) {
                try {
                    if (!Pattern.compile(c.whitelistRegex).matcher(password).matches()) {
                        charsetOk = false;
                    }
                } catch (PatternSyntaxException e) {
                    charsetOk = false;
                }
            }
            if (!charsetOk) {
                setLocalError("unilogin.error.password_charset", policy);
                clearSecrets();
                return;
            }
            if (form == Protocol.FORM_REGISTER && !username.isEmpty() && password.equalsIgnoreCase(username)) {
                setLocalError("unilogin.error.password_equals_username", policy);
                clearSecrets();
                return;
            }

            byte[] aesKey = CryptoUtil.randomBytes(16);
            byte[] iv = CryptoUtil.randomBytes(12);
            long requestId;
            do {
                requestId = CryptoUtil.randomNonZeroLong();
            } while (requestId == 0L);
            int action = form == Protocol.FORM_REGISTER ? Protocol.ACTION_REGISTER : Protocol.ACTION_LOGIN;
            byte[] plaintext = Messages.AuthPlaintext.encodeRaw(c.nonce, requestId, action,
                    username.getBytes(StandardCharsets.UTF_8), password.getBytes(StandardCharsets.UTF_8));
            byte[] aad = CryptoUtil.aad(requestId);
            byte[] ciphertext = CryptoUtil.aesGcmEncrypt(aesKey, iv, aad, plaintext);
            byte[] rsaCiphertext = CryptoUtil.rsaOaepEncrypt(CryptoUtil.parseRsaPublicKey(c.rsaPublicKeyDer), aesKey);
            Messages.AuthSubmit submit = new Messages.AuthSubmit();
            submit.requestId = requestId;
            submit.rsaCiphertext = rsaCiphertext;
            submit.iv = iv;
            submit.ciphertext = ciphertext;
            byte[] appFrame = submit.encode();
            CryptoUtil.wipe(aesKey);
            CryptoUtil.wipe(plaintext);
            CryptoUtil.wipe(aad);
            clearSecrets();
            ClientBootstrap.pendingRequestId = requestId;
            ClientBootstrap.pendingAction = action;
            ClientBootstrap.pendingSince = now;
            ClientBootstrap.awaitingChallenge = false;
            ClientBootstrap.retryUntil = 0;
            ClientBootstrap.clearError();
            NetworkHandler.sendToServer(Protocol.C2S_AUTH_SUBMIT, appFrame);
        } catch (Throwable t) {
            setLocalError("unilogin.error.internal_error", null);
            clearSecrets();
        }
    }

    private void switchToChat() {
        ClientBootstrap.wantGui = false;
        ClientBootstrap.mode = Protocol.MODE_CHAT;
        ClientBootstrap.awaitingChallenge = false;
        ClientBootstrap.clearError();
        ClientConfig.get().lastUiMode = "CHAT";
        ClientConfig.get().save(ClientBootstrap.gameDir);
        clearSecrets();
        ClientBootstrap.closeAuthScreen();
        ClientBootstrap.sendModeSwitch(Protocol.MODE_CHAT);
    }

    private void disconnect() {
        clearSecrets();
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() != null) {
                mc.getConnection().getConnection().disconnect(Component.literal(ClientBootstrap.t("unilogin.gui.button.disconnect")));
            }
        } catch (Throwable ignored) {
            // ignore
        }
        ClientBootstrap.wantGui = false;
        ClientBootstrap.closeAuthScreen();
    }

    @Override
    public void tick() {
        super.tick();
        if (submitButton != null) {
            submitButton.active = ClientBootstrap.canSubmit(System.currentTimeMillis());
        }
        // reset local error when a fresh Challenge arrives
        if (ClientBootstrap.challenge != null && ClientBootstrap.pendingRequestId == 0 && !ClientBootstrap.awaitingChallenge
                && ClientBootstrap.errorKey == null && localErrorKey != null && infoKey == null) {
            // keep local validation errors until the user edits/submits again; only info resets
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 256 = GLFW_KEY_ESCAPE: modal, never closes the auth screen
        if (keyCode == 256) {
            return true;
        }
        if (keyCode == 257) { // ENTER
            onSubmit();
            return true;
        }
        if (keyCode == 258) { // TAB: cycle focus between password and confirm (or show toggle)
            if (confirmBox != null) {
                if (this.getFocused() == passwordBox) {
                    this.setFocused(confirmBox);
                } else {
                    this.setFocused(passwordBox);
                }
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
    public void removed() {
        clearSecrets();
        super.removed();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (ClientBootstrap.i18n == null) {
            return;
        }
        this.renderBackground(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
        int cx = this.width / 2;
        int top = top();
        long now = System.currentTimeMillis();
        Messages.Challenge c = ClientBootstrap.challenge;

        g.drawCenteredString(this.font, ClientBootstrap.t("unilogin.gui.title"), cx, top, 0xFFFFFF);
        g.drawCenteredString(this.font, ClientBootstrap.t(form == Protocol.FORM_REGISTER
                ? "unilogin.gui.subtitle.register" : "unilogin.gui.subtitle.login"), cx, top + 15, 0xB0B0B0);
        String welcome = c == null ? "" : c.welcome;
        if (welcome != null && !welcome.isEmpty()) {
            String[] lines = welcome.split("\n", 3);
            int wy = top + 28;
            for (String line : lines) {
                if (!line.isEmpty()) {
                    g.drawCenteredString(this.font, this.font.plainSubstrByWidth(line, Math.max(40, this.width - 40)), cx, wy, 0xE0E0A0);
                }
                wy += 10;
            }
        }
        g.drawString(this.font, ClientBootstrap.t("unilogin.gui.field.password"), cx - 100, passFieldY() - 10, 0xA0A0A0, false);
        if (form == Protocol.FORM_REGISTER) {
            g.drawString(this.font, ClientBootstrap.t("unilogin.gui.field.confirmPassword"), cx - 100, confirmFieldY() - 10, 0xA0A0A0, false);
        }

        // Inline error (server ResultCode or local validation) / info notice
        String errKey = localErrorKey != null ? localErrorKey : ClientBootstrap.errorKey;
        Map<String, String> errParams = localErrorKey != null ? localErrorParams : ClientBootstrap.errorParams;
        if (errKey != null) {
            String err = ClientBootstrap.t(errKey, errParams);
            int ex = cx;
            g.drawCenteredString(this.font, this.font.plainSubstrByWidth(err, Math.max(60, this.width - 20)), ex, top + 153, 0xFF5555);
        } else if (infoKey != null) {
            g.drawCenteredString(this.font, this.font.plainSubstrByWidth(ClientBootstrap.t(infoKey), Math.max(60, this.width - 20)), cx, top + 153, 0x55FF55);
        }

        if (c != null) {
            Map<String, String> p = new HashMap<>();
            p.put("min", Integer.toString(c.minPasswordLength));
            p.put("max", Integer.toString(c.maxPasswordLength));
            g.drawCenteredString(this.font, ClientBootstrap.t("unilogin.gui.label.passwordRules", p), cx, top + 170, 0x909090);
            p.put("attempts", Integer.toString(c.remainingAttempts));
            g.drawCenteredString(this.font, ClientBootstrap.t("unilogin.gui.label.remainingAttempts", p), cx, top + 181, 0xB0B0B0);
            long sec = Math.max(0L, (ClientBootstrap.challengeDeadlineAt - now + 999L) / 1000L);
            p.put("seconds", Long.toString(sec));
            g.drawCenteredString(this.font, ClientBootstrap.t("unilogin.gui.label.countdown", p), cx, top + 192, sec <= 10 ? 0xFFAA00 : 0xB0B0B0);
        }
    }
}
