package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.crypto.CryptoUtil;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.NetworkHandler;
import io.github.codfish789.unilogin.protocol.Protocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Modal login / register screen (UX_STANDARD §2, AuthMe-style): heading is only the localized form
 * name (Register / Login), each password input has its own small eye-icon button, and the Time
 * left / Attempts left status rows sit directly below the inputs and above the primary button.
 * Esc cannot close the screen; it may only be closed by switching to chat commands, disconnecting,
 * a successful auth result, MODE_STATE(guiOpen=0) or KICK/disconnect.
 */
public final class AuthScreen extends Screen {
    private static final int FIELD_W = 220;
    private static final int EYE_GAP = 2;

    private int form;
    private EditBox passwordBox;
    private EditBox confirmBox;
    private EyeButton passwordEye;
    private EyeButton confirmEye;
    private Button submitButton;
    private Button chatButton;
    private Button disconnectButton;
    private boolean passwordRevealed;
    private boolean confirmRevealed;
    private String localErrorKey;
    private Map<String, String> localErrorParams = java.util.Collections.emptyMap();
    private String infoKey;
    private int shownForm;

    // Adaptive layout: 854x480 at guiScale 2 is 427x240 logical and must contain every control;
    // tall windows (1280x720 -> 640x360) get the airy layout. Mirrors the verified Fabric reference.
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

    public AuthScreen() {
        super(Component.literal("UniLogin"));
        this.form = ClientBootstrap.form;
        if (this.form != Protocol.FORM_REGISTER) {
            this.form = Protocol.FORM_LOGIN;
        }
        this.shownForm = this.form;
    }

    @Override
    public Component getTitle() {
        return Component.literal(ClientBootstrap.t(ClientViewPolicy.headingKey(this.form)));
    }

    int currentForm() {
        return form;
    }

    private void computeLayout() {
        int h = this.height;
        this.layoutFieldW = Math.min(FIELD_W, Math.max(120, this.width - 24));
        this.layoutWidgetH = h >= 240 ? 20 : Math.max(12, (int) Math.round(20 * Math.max(0.55, h / 240.0)));
        this.layoutEyeSize = this.layoutWidgetH;
        this.layoutInputW = Math.max(60, this.layoutFieldW - this.layoutEyeSize - EYE_GAP);
        if (h >= 300) {
            int top = Math.max(24, (h - 244) / 2);
            titleY = top; welcomeY = top + 18; errorY = top + 36; rulesY = top + 54;
            passwordY = top + 70; confirmY = top + 94;
            statusTimeY = top + 122; statusAttemptsY = top + 136;
            submitY = top + 164; chatY = top + 190; disconnectY = top + 216;
        } else if (h >= 240) {
            int top = Math.max(2, (h - 180) / 2);
            titleY = top; welcomeY = top + 11; errorY = top + 21; rulesY = top + 32;
            passwordY = top + 45; confirmY = top + 67;
            statusTimeY = top + 91; statusAttemptsY = top + 102;
            submitY = top + 115; chatY = top + 137; disconnectY = top + 159;
        } else {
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

        passwordBox = new EditBox(this.font, left, passwordY, this.layoutInputW, this.layoutWidgetH,
                Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.password")));
        passwordBox.setMaxLength(128);
        passwordBox.setHint(Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.password")));
        // 1.21.11: EditBox formatters are append-only (no setFormatter/removal); the formatter
        // consults the live revealed flag, so toggling the eye button changes masking immediately.
        passwordBox.addFormatter((text, cursor) -> passwordRevealed
                ? null : FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
        addRenderableWidget(passwordBox);
        passwordEye = new EyeButton(eyeX, passwordY + eyeYOffset, this.layoutEyeSize, false, revealed -> {
            this.passwordRevealed = revealed;
            applyFormatter();
        });
        addRenderableWidget(passwordEye);

        confirmBox = null;
        confirmEye = null;
        if (form == Protocol.FORM_REGISTER) {
            confirmBox = new EditBox(this.font, left, confirmY, this.layoutInputW, this.layoutWidgetH,
                    Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.confirmPassword")));
            confirmBox.setMaxLength(128);
            confirmBox.setHint(Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.confirmPassword")));
            confirmBox.addFormatter((text, cursor) -> confirmRevealed
                    ? null : FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY));
            addRenderableWidget(confirmBox);
            confirmEye = new EyeButton(eyeX, confirmY + eyeYOffset, this.layoutEyeSize, false, revealed -> {
                this.confirmRevealed = revealed;
                applyFormatter();
            });
            addRenderableWidget(confirmEye);
        }
        applyFormatter();

        submitButton = Button.builder(Component.literal(ClientBootstrap.t(form == Protocol.FORM_REGISTER
                        ? "unilogin.gui.button.register" : "unilogin.gui.button.login")), b -> onSubmit())
                .bounds(left, submitY, this.layoutFieldW, this.layoutWidgetH).build();
        addRenderableWidget(submitButton);

        chatButton = Button.builder(Component.literal(ClientBootstrap.t("unilogin.gui.button.switchToChat")), b -> switchToChat())
                .bounds(left, chatY, this.layoutFieldW, this.layoutWidgetH)
                .tooltip(Tooltip.create(Component.literal(ClientBootstrap.t("unilogin.gui.tooltip.switchToChat")))).build();
        addRenderableWidget(chatButton);

        disconnectButton = Button.builder(Component.literal(ClientBootstrap.t("unilogin.gui.button.disconnect")), b -> disconnect())
                .bounds(left, disconnectY, this.layoutFieldW, this.layoutWidgetH)
                .tooltip(Tooltip.create(Component.literal(ClientBootstrap.t("unilogin.gui.tooltip.disconnect")))).build();
        addRenderableWidget(disconnectButton);

        this.setInitialFocus(passwordBox);
        this.shownForm = this.form;
    }

    /** Applies the per-field mask formatter: revealed field shows plain text, masked shows '*'. */
    private void applyFormatter() {
        // 1.21.11: masking formatters were registered once in init() and read the live revealed
        // flags; there is no per-field setter/removal in the new EditBox API. Repaint by re-rendering.
        if (passwordBox != null) {
            passwordBox.setValue(passwordBox.getValue());
        }
        if (confirmBox != null) {
            confirmBox.setValue(confirmBox.getValue());
        }
    }

    private static FormattedCharSequence mask(String text, int cursor) {
        return FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY);
    }

    /** Server changed the form (LOGIN <-> REGISTER): rebuild widgets and clear entered passwords. */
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
        passwordRevealed = false;
        confirmRevealed = false;
        if (passwordBox != null) {
            passwordBox.setValue("");
        }
        if (confirmBox != null) {
            confirmBox.setValue("");
        }
        if (passwordEye != null) {
            passwordEye.setRevealed(false);
        }
        if (confirmEye != null) {
            confirmEye.setRevealed(false);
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
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        // 256 = GLFW_KEY_ESCAPE: modal, never closes the auth screen
        if (keyCode == 256) {
            return true;
        }
        if (keyCode == 257 || keyCode == 335) { // ENTER / KP_ENTER
            onSubmit();
            return true;
        }
        if (keyCode == 258) { // TAB: cycle focus between password and confirm
            if (confirmBox != null) {
                if (this.getFocused() == passwordBox) {
                    this.setFocused(confirmBox);
                } else {
                    this.setFocused(passwordBox);
                }
                return true;
            }
        }
        return super.keyPressed(event);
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

    private void drawCenteredTrimmed(GuiGraphics g, String text, int y, int color) {
        int maxW = Math.max(40, this.width - 16);
        String out = this.font.width(text) > maxW ? this.font.plainSubstrByWidth(text, maxW) : text;
        g.drawCenteredString(this.font, out, this.width / 2, y, color);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (ClientBootstrap.i18n == null) {
            return;
        }
        // dark backdrop, then widgets, then labels (labels never overlap the widgets)
        g.fill(0, 0, this.width, this.height, 0xD0101018);
        super.render(g, mouseX, mouseY, partialTick);
        long now = System.currentTimeMillis();
        Messages.Challenge c = ClientBootstrap.challenge;

        // Form-name heading only: no product title, no subtitle (UX_STANDARD §2).
        drawCenteredTrimmed(g, ClientBootstrap.t(ClientViewPolicy.headingKey(form)), titleY, 0xFFFFFFFF);
        String welcome = c == null ? "" : c.welcome;
        if (welcome != null && !welcome.isEmpty()) {
            drawCenteredTrimmed(g, welcome.replace('\n', ' '), welcomeY, 0xFF9AE6A0);
        }

        // Inline error (server ResultCode or local validation) / info notice
        String errKey = localErrorKey != null ? localErrorKey : ClientBootstrap.errorKey;
        Map<String, String> errParams = localErrorKey != null ? localErrorParams : ClientBootstrap.errorParams;
        if (errKey != null) {
            drawCenteredTrimmed(g, ClientBootstrap.t(errKey, errParams), errorY, 0xFF6060);
        } else if (infoKey != null) {
            drawCenteredTrimmed(g, ClientBootstrap.t(infoKey), errorY, 0xFF9AE6A0);
        }

        Map<String, String> p = new HashMap<>();
        if (c != null) {
            p.put("min", Integer.toString(c.minPasswordLength));
            p.put("max", Integer.toString(c.maxPasswordLength));
            drawCenteredTrimmed(g, ClientBootstrap.t("unilogin.gui.label.passwordRules", p), rulesY, 0xFF9090A0);
        }

        // Status rows directly below the input rows and above the primary button.
        long deadline = ClientBootstrap.challengeDeadlineAt;
        long sec = deadline <= 0 ? 0 : Math.max(0L, (deadline - now + 999L) / 1000L);
        if (deadline <= 0 && c != null) {
            sec = c.authTimeoutSeconds;
        }
        p.put("seconds", Long.toString(sec));
        drawCenteredTrimmed(g, ClientBootstrap.t("unilogin.gui.label.countdown", p), statusTimeY, 0xFFB0B0C0);
        // Attempts left: LOGIN form only, real server-provided count only (0xFF/unknown hidden).
        int attempts = ClientBootstrap.remainingAttempts;
        if (ClientViewPolicy.showAttempts(form, attempts)) {
            p.put("attempts", Integer.toString(attempts));
            drawCenteredTrimmed(g, ClientBootstrap.t("unilogin.gui.label.remainingAttempts", p), statusAttemptsY, 0xFFB0B0C0);
        }
    }

    private static String username() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                return mc.player.getGameProfile().name();
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return "";
    }

    /**
     * Small square eye-icon button beside a password field. Its message / tooltip / narration stay
     * the localized "Show password"/"Hide password" text, but it draws ONLY a code-drawn eye icon
     * (an almond outline + pupil; a diagonal slash when revealed). Each field has its own button.
     */
    static final class EyeButton extends Button {
        private boolean revealed;
        private final Consumer<Boolean> onToggle;

        EyeButton(int x, int y, int size, boolean revealed, Consumer<Boolean> onToggle) {
            super(x, y, size, size, label(revealed), button -> { }, Button.DEFAULT_NARRATION);
            this.revealed = revealed;
            this.onToggle = onToggle;
            refreshLabel();
        }

        private static Component label(boolean revealed) {
            return Component.literal(ClientBootstrap.t(revealed ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"));
        }

        void setRevealed(boolean revealed) {
            this.revealed = revealed;
            refreshLabel();
        }

        private void refreshLabel() {
            Component text = label(this.revealed);
            this.setMessage(text);
            this.setTooltip(Tooltip.create(text));
        }

        @Override
        public void onPress(InputWithModifiers input) {
            this.revealed = !this.revealed;
            refreshLabel();
            if (this.onToggle != null) {
                this.onToggle.accept(this.revealed);
            }
        }

        @Override
        protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean hover = this.active && mouseX >= this.getX() && mouseX < this.getX() + this.getWidth()
                    && mouseY >= this.getY() && mouseY < this.getY() + this.getHeight();
            int bg = !this.active ? 0xFF24242C : (hover ? 0xFF4A4A5A : 0xFF2E2E38);
            int border = !this.active ? 0xFF44444E : (hover ? 0xFFB0B0D0 : 0xFF6E6E82);
            int icon = !this.active ? 0xFF6E6E78 : 0xFFE8E8F0;
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            g.fill(x, y, x + w, y + h, bg);
            g.fill(x, y, x + w, y + 1, border);
            g.fill(x, y + h - 1, x + w, y + h, border);
            g.fill(x, y, x + 1, y + h, border);
            g.fill(x + w - 1, y, x + w, y + h, border);
            drawEye(g, x, y, w, h, icon, this.revealed);
        }

        /** Code-drawn eye: almond outline + pupil; revealed state adds a diagonal slash. */
        private static void drawEye(GuiGraphics g, int x, int y, int w, int h, int color, boolean slashed) {
            int cx = x + w / 2;
            int cy = y + h / 2;
            int hw = Math.max(4, Math.min(6, w / 2 - 3));
            int hh = Math.max(2, Math.min(3, h / 2 - 6));
            for (int dx = -hw; dx <= hw; dx++) {
                int dy = (int) Math.round(hh * (1.0 - (double) (dx * dx) / (double) (hw * hw)));
                g.fill(cx + dx, cy - dy, cx + dx + 1, cy - dy + 1, color);
                g.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
            }
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, color); // pupil
            if (slashed) {
                for (int i = -hw; i <= hw; i++) {
                    g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, color);
                }
            }
        }
    }
}
