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
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import org.lwjgl.glfw.GLFW;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Modal authentication GUI (LOGIN / REGISTER), AuthMe-style rework per the unified UX standard §2:
 * <ul>
 *   <li>the heading is the localized form name (Register / Login); no product name, no subtitle;</li>
 *   <li>each password field owns a small code-drawn eye icon button right next to it (independent
 *       toggle per field; localized Show/Hide password tooltip/message; no full-width text button);</li>
 *   <li>Time left (overall authDeadline, never reset by Challenge rotation) and Attempts left
 *       (LOGIN form only, real server count, hidden for 0xFF/unknown) sit directly below the input
 *       rows and above the action buttons;</li>
 *   <li>adaptive layout fits the 854x480 (guiScale 2 -> 427x240 logical) small window without
 *       clipping or overlap while keeping the airy layout on 1280x720.</li>
 * </ul>
 *
 * <p>Server-authoritative: local validation never decrements attempts and never persists any
 * password. Esc cannot close the screen; it may only be closed by switching to chat commands,
 * disconnecting, a successful auth result, MODE_STATE(guiOpen=0) or KICK/disconnect.</p>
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
    private boolean allowClose;
    private String localErrorKey;
    private Map<String, String> localErrorParams = java.util.Collections.emptyMap();
    private String infoKey;
    private int shownForm;

    // Adaptive layout computed from height/width in init(): 854x480 @ scale 2 is a 427x240 logical
    // screen and must contain every control; tall windows get the airy AuthMe-style layout.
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
        super(Component.literal(ClientBootstrap.t("unilogin.gui.title")));
        this.form = ClientBootstrap.form == Protocol.FORM_REGISTER ? Protocol.FORM_REGISTER : Protocol.FORM_LOGIN;
        this.shownForm = this.form;
    }

    int currentForm() {
        return form;
    }

    /** The screen title is the current form name, not the product name. */
    @Override
    public Component getTitle() {
        return Component.literal(ClientBootstrap.t(ClientViewPolicy.headingKey(form)));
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
            passwordY = top + 70;
            confirmY = top + 94;
            statusTimeY = top + 122;
            statusAttemptsY = top + 136;
            submitY = top + 164;
            chatY = top + 190;
            disconnectY = top + 216;
        } else if (h >= 240) {
            // compact block designed for 240 logical px (ends at ~209); centred vertically
            int top = Math.max(2, (h - 180) / 2);
            titleY = top;
            welcomeY = top + 11;
            errorY = top + 21;
            rulesY = top + 32;
            passwordY = top + 45;
            confirmY = top + 67;
            statusTimeY = top + 91;
            statusAttemptsY = top + 102;
            submitY = top + 115;
            chatY = top + 137;
            disconnectY = top + 159;
        } else {
            // very small logical heights: proportionally fit the 240 design
            double s = Math.max(0.55, h / 240.0);
            titleY = (int) Math.round(9 * s);
            welcomeY = (int) Math.round(20 * s);
            errorY = (int) Math.round(30 * s);
            rulesY = (int) Math.round(41 * s);
            passwordY = (int) Math.round(54 * s);
            confirmY = (int) Math.round(76 * s);
            statusTimeY = (int) Math.round(100 * s);
            statusAttemptsY = (int) Math.round(111 * s);
            submitY = (int) Math.round(124 * s);
            chatY = (int) Math.round(146 * s);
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
                Component.literal(ClientBootstrap.t("unilogin.gui.field.password")));
        passwordBox.setMaxLength(128);
        passwordBox.setHint(Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.password")));
        passwordBox.setFormatter((text, cursor) -> mask(text, this.passwordRevealed));
        addRenderableWidget(passwordBox);
        passwordEye = new EyeButton(eyeX, passwordY + eyeYOffset, this.layoutEyeSize, false, revealed -> this.passwordRevealed = revealed);
        addRenderableWidget(passwordEye);

        confirmBox = new EditBox(this.font, left, confirmY, this.layoutInputW, this.layoutWidgetH,
                Component.literal(ClientBootstrap.t("unilogin.gui.field.confirmPassword")));
        confirmBox.setMaxLength(128);
        confirmBox.setHint(Component.literal(ClientBootstrap.t("unilogin.gui.placeholder.confirmPassword")));
        confirmBox.setFormatter((text, cursor) -> mask(text, this.confirmRevealed));
        addRenderableWidget(confirmBox);
        confirmEye = new EyeButton(eyeX, confirmY + eyeYOffset, this.layoutEyeSize, false, revealed -> this.confirmRevealed = revealed);
        addRenderableWidget(confirmEye);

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

        this.shownForm = this.form;
        applyFormState();
        this.setInitialFocus(passwordBox);
    }

    private static FormattedCharSequence mask(String text, boolean revealed) {
        String out = revealed ? text : "\u2022".repeat(text == null ? 0 : text.length());
        return FormattedCharSequence.forward(out, net.minecraft.network.chat.Style.EMPTY);
    }

    private void resetRevealState() {
        passwordRevealed = false;
        confirmRevealed = false;
        if (passwordEye != null) {
            passwordEye.setRevealed(false);
        }
        if (confirmEye != null) {
            confirmEye.setRevealed(false);
        }
    }

    private void applyFormState() {
        boolean register = form == Protocol.FORM_REGISTER;
        if (confirmBox != null) {
            confirmBox.setVisible(register);
        }
        if (confirmEye != null) {
            confirmEye.visible = register;
        }
    }

    private void syncFormFromState() {
        int target = ClientBootstrap.form == Protocol.FORM_REGISTER ? Protocol.FORM_REGISTER : Protocol.FORM_LOGIN;
        if (target == form) {
            return;
        }
        form = target;
        shownForm = target;
        clearSecrets();
        resetRevealState();
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = null;
        applyFormState();
        if (passwordBox != null) {
            this.setInitialFocus(passwordBox);
        }
    }

    /** Server changed the form (LOGIN <-> REGISTER) explicitly: switch widgets and clear secrets. */
    void updateForm(int newForm) {
        if (newForm != Protocol.FORM_LOGIN && newForm != Protocol.FORM_REGISTER) {
            return;
        }
        ClientBootstrap.form = newForm;
        syncFormFromState();
    }

    /** REGISTER succeeded but auto-login is disabled: switch to LOGIN and show the notice; wait for a new Challenge. */
    void onRegisteredOnly() {
        form = Protocol.FORM_LOGIN;
        ClientBootstrap.form = Protocol.FORM_LOGIN;
        shownForm = form;
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = "unilogin.chat.register.successLoginRequired";
        clearSecrets();
        resetRevealState();
        applyFormState();
        if (passwordBox != null) {
            this.setInitialFocus(passwordBox);
        }
    }

    /** A server AUTH_RESULT failure arrived; clear password fields and switch form when required. */
    void onServerError(boolean formChanged) {
        clearSecrets();
        resetRevealState();
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = null;
        if (formChanged || ClientBootstrap.form != form) {
            form = ClientBootstrap.form == Protocol.FORM_REGISTER ? Protocol.FORM_REGISTER : Protocol.FORM_LOGIN;
            shownForm = form;
            applyFormState();
        }
        if (passwordBox != null) {
            this.setInitialFocus(passwordBox);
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
        if (passwordEye != null) {
            passwordEye.setRevealed(false);
        }
        if (confirmEye != null) {
            confirmEye.setRevealed(false);
        }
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
            } else if (c == null || now >= ClientBootstrap.authDeadlineAt || now >= ClientBootstrap.challengeDeadlineAt) {
                setLocalError("unilogin.error.nonce_expired", null);
            } else {
                setLocalError("unilogin.error.invalid_state", null);
            }
            clearSecrets();
            return;
        }
        localErrorKey = null;
        localErrorParams = java.util.Collections.emptyMap();
        infoKey = null;
        final String username = username();
        String password = passwordBox != null ? passwordBox.getValue() : "";
        String confirm = confirmBox != null && form == Protocol.FORM_REGISTER ? confirmBox.getValue() : "";
        Map<String, String> policy = new HashMap<>();
        policy.put("min", Integer.toString(c.minPasswordLength));
        policy.put("max", Integer.toString(c.maxPasswordLength));
        try {
            if (password.isEmpty()) {
                setLocalError("unilogin.gui.error.emptyPassword", null);
                clearSecrets();
                return;
            }
            if (form == Protocol.FORM_REGISTER) {
                if (confirm.isEmpty()) {
                    setLocalError("unilogin.gui.error.emptyConfirm", null);
                    clearSecrets();
                    return;
                }
                if (!password.equals(confirm)) {
                    setLocalError("unilogin.error.confirm_mismatch", policy);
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
        if (ClientBootstrap.authenticated || ClientBootstrap.kickPending || ClientBootstrap.incompatible
                || !ClientBootstrap.helloSent || ClientBootstrap.mode == Protocol.MODE_CHAT) {
            closeInternal();
            return;
        }
        syncFormFromState();
        long now = System.currentTimeMillis();
        boolean pending = ClientBootstrap.pendingRequestId != 0;
        boolean cooling = now < ClientBootstrap.retryUntil;
        if (submitButton != null) {
            boolean register = form == Protocol.FORM_REGISTER;
            submitButton.setMessage(Component.literal(ClientBootstrap.t(pending
                    ? "unilogin.gui.error.submitting"
                    : (register ? "unilogin.gui.button.register" : "unilogin.gui.button.login"))));
            submitButton.active = !pending && !cooling;
        }
        if (passwordEye != null) {
            passwordEye.active = !pending;
        }
        if (confirmEye != null) {
            confirmEye.active = !pending;
        }
    }

    private void closeInternal() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true; // modal: Esc never closes the authentication GUI
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            onSubmit();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB && form == Protocol.FORM_REGISTER
                && passwordBox != null && confirmBox != null) {
            boolean toConfirm = this.getFocused() == passwordBox;
            this.setFocused(toConfirm ? confirmBox : passwordBox);
            return true;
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

    private void drawCenteredTrimmed(GuiGraphics g, String text, int y, int color) {
        if (text == null) {
            return;
        }
        int maxW = Math.max(40, this.width - 16);
        String out = this.font.width(text) > maxW ? this.font.plainSubstrByWidth(text, maxW) : text;
        g.drawCenteredString(this.font, out, this.width / 2, y, color);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (ClientBootstrap.i18n == null) {
            return;
        }
        g.fill(0, 0, this.width, this.height, 0xD0101018);
        super.render(g, mouseX, mouseY, partialTick);
        Messages.Challenge c = ClientBootstrap.challenge;
        // Heading = localized form name only (Register / Login); no product title, no subtitle.
        drawCenteredTrimmed(g, ClientBootstrap.t(ClientViewPolicy.headingKey(form)), this.titleY, 0xFFFFFFFF);
        String welcome = c == null ? "" : c.welcome;
        if (welcome != null && !welcome.isEmpty()) {
            String line = welcome.replace('\n', ' ');
            drawCenteredTrimmed(g, line, this.welcomeY, 0xFF9AE6A0);
        }
        // Inline error (server ResultCode or local validation) / info notice.
        String errKey = localErrorKey != null ? localErrorKey : ClientBootstrap.errorKey;
        Map<String, String> errParams = localErrorKey != null ? localErrorParams : ClientBootstrap.errorParams;
        if (errKey != null) {
            drawCenteredTrimmed(g, ClientBootstrap.t(errKey, errParams), this.errorY, 0xFFFF6060);
        } else if (infoKey != null) {
            drawCenteredTrimmed(g, ClientBootstrap.t(infoKey), this.errorY, 0xFF55FF55);
        }
        if (c != null) {
            Map<String, String> p = new HashMap<>();
            p.put("min", Integer.toString(c.minPasswordLength));
            p.put("max", Integer.toString(c.maxPasswordLength));
            drawCenteredTrimmed(g, ClientBootstrap.t("unilogin.gui.label.passwordRules", p), this.rulesY, 0xFF9090A0);
            // Status rows sit directly below the input rows and above the action buttons.
            p.put("seconds", Integer.toString(ClientBootstrap.remainingSeconds()));
            drawCenteredTrimmed(g, ClientBootstrap.t("unilogin.gui.label.countdown", p), this.statusTimeY, 0xFFB0B0C0);
            if (ClientViewPolicy.showAttempts(form, ClientBootstrap.remainingAttempts)) {
                p.put("attempts", Integer.toString(ClientBootstrap.remainingAttempts));
                drawCenteredTrimmed(g, ClientBootstrap.t("unilogin.gui.label.remainingAttempts", p), this.statusAttemptsY, 0xFFB0B0C0);
            }
        }
    }

    /**
     * Small square eye-icon button beside a password field. Its message / tooltip / narration stay
     * the localized Show password / Hide password text so accessibility and harnesses can locate it
     * and read state, while {@link #renderWidget} draws ONLY the eye icon (no text). Each field owns
     * its button and state independently.
     */
    static final class EyeButton extends Button {
        private boolean revealed;
        private final Consumer<Boolean> onToggle;

        EyeButton(int x, int y, int size, boolean revealed, Consumer<Boolean> onToggle) {
            super(x, y, size, size, label(revealed), button -> { }, DEFAULT_NARRATION);
            this.revealed = revealed;
            this.onToggle = onToggle;
            refreshLabel();
        }

        private static Component label(boolean revealed) {
            return Component.literal(ClientBootstrap.t(revealed
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"));
        }

        void setRevealed(boolean revealed) {
            this.revealed = revealed;
            refreshLabel();
        }

        boolean isRevealed() {
            return this.revealed;
        }

        private void refreshLabel() {
            Component text = label(this.revealed);
            this.setMessage(text);
            this.setTooltip(Tooltip.create(text));
        }

        @Override
        public void onPress() {
            this.revealed = !this.revealed;
            refreshLabel();
            if (this.onToggle != null) {
                this.onToggle.accept(this.revealed);
            }
        }

        @Override
        protected void renderWidget(GuiGraphics context, int mouseX, int mouseY, float delta) {
            boolean hover = this.active && mouseX >= this.getX() && mouseX < this.getX() + this.getWidth()
                    && mouseY >= this.getY() && mouseY < this.getY() + this.getHeight();
            int bg = !this.active ? 0xFF24242C : (hover ? 0xFF4A4A5A : 0xFF2E2E38);
            int border = !this.active ? 0xFF44444E : (hover ? 0xFFB0B0D0 : 0xFF6E6E82);
            int icon = !this.active ? 0xFF6E6E78 : 0xFFE8E8F0;
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            context.fill(x, y, x + w, y + h, bg);
            context.fill(x, y, x + w, y + 1, border);
            context.fill(x, y + h - 1, x + w, y + h, border);
            context.fill(x, y, x + 1, y + h, border);
            context.fill(x + w - 1, y, x + w, y + h, border);
            drawEye(context, x, y, w, h, icon, this.revealed);
        }

        /** Code-drawn eye: almond outline + pupil; revealed state adds a diagonal slash. */
        private static void drawEye(GuiGraphics context, int x, int y, int w, int h, int color, boolean slashed) {
            int cx = x + w / 2;
            int cy = y + h / 2;
            int hw = Math.max(4, Math.min(6, w / 2 - 3));
            int hh = Math.max(2, Math.min(3, h / 2 - 6));
            for (int dx = -hw; dx <= hw; dx++) {
                int dy = (int) Math.round(hh * (1.0 - (double) (dx * dx) / (double) (hw * hw)));
                context.fill(cx + dx, cy - dy, cx + dx + 1, cy - dy + 1, color);
                context.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, color);
            }
            context.fill(cx - 1, cy - 1, cx + 2, cy + 2, color); // pupil
            if (slashed) {
                for (int i = -hw; i <= hw; i++) {
                    context.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, color);
                }
            }
        }
    }
}
