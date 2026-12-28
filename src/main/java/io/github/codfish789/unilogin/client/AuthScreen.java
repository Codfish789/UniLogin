package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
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
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Modal UniLogin login/registration screen in unified vanilla UI style v2 (2026-12-27; 1.21.x):
 * native dirt menu background (tiled textures/block/dirt.png via renderMenuBackgroundTexture +
 * flat 0xC0000000 darkening; MENU_BACKGROUND is only a 16x16 dim layer, not dirt), plain white 1x
 * heading, white labels,
 * vanilla-bordered EditBoxes with #808080 placeholders, vanilla grey buttons (primary full
 * content width 240, measured secondary widths, 20x20 eye buttons), a bottom status line
 * (Time left; Login additionally shows Attempts left with grey labels/gold numbers/grey dot),
 * and non-overlapping inline info rows. No custom dark card, scrim, gradient skin or hex colours.
 *
 * <p>All behavior from UX_STANDARD §2 is retained: form-name-only heading, independent eye
 * toggles + tooltips, real authDeadline countdown, real remainingAttempts, Enter submit, Tab
 * field cycling, Esc modal, error clears passwords, rebuild/onServerForm, close clears.</p>
 */
public final class AuthScreen extends Screen {
    private static final Identifier DIRT_TEXTURE = Identifier.withDefaultNamespace("textures/block/dirt.png");
    private EditBox passwordBox;
    private EditBox confirmBox;
    private Button submitButton;
    private Button passwordEye;
    private Button confirmEye;
    private Button chatButton;
    private Button disconnectButton;
    private boolean passwordRevealed;
    private boolean confirmRevealed;
    private int form;
    private String localErrorKey;
    private Map<String, String> localErrorParams = java.util.Collections.emptyMap();
    private String infoKey;
    private int shownForm;

    // layout (logical pixels); reference rows are 427x240 and vertically centred on larger canvases
    private int top;
    private int contentX;
    private int eyeX;
    private int headingY;
    private int welcomeY;
    private int passLabelY;
    private int passBoxY;
    private int confirmLabelY;
    private int confirmBoxY;
    private int rulesY;
    private int infoY;
    private int submitY;
    private int bottomY;
    private int statusY;
    private boolean showAttempts;
    private int rememberY;
    private boolean rememberChecked;
    /** Autofill only when this screen instance is first initialised (never after errors/form rebuilds). */
    private boolean autofillPending = true;

    public AuthScreen() {
        super(Component.literal("UniLogin"));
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
        this.top = Math.max(0, (this.height - VanillaUiLayout.REF_H) / 2);
        this.contentX = Math.round((this.width - VanillaUiLayout.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + VanillaUiLayout.INPUT_W + VanillaUiLayout.EYE_GAP;
        this.showAttempts = ClientViewPolicy.showAttempts(form, ClientBootstrap.remainingAttempts);
        this.headingY = this.top + VanillaUiLayout.HEADING_Y;
        this.welcomeY = this.headingY + 14;
        if (form == Protocol.FORM_REGISTER) {
            this.passLabelY = this.top + VanillaUiLayout.REG_LABEL1_Y;
            this.passBoxY = this.top + VanillaUiLayout.REG_INPUT1_Y;
            this.confirmLabelY = this.top + VanillaUiLayout.REG_LABEL2_Y;
            this.confirmBoxY = this.top + VanillaUiLayout.REG_INPUT2_Y;
            this.rulesY = this.top + VanillaUiLayout.REG_RULES_Y;
            this.infoY = this.rulesY; // Register: info/error replaces the rules line while present
            this.submitY = this.top + VanillaUiLayout.REG_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.REG_SECONDARY_Y;
            this.rememberY = 0;
        } else {
            this.passLabelY = this.top + VanillaUiLayout.LOGIN_LABEL_Y;
            this.passBoxY = this.top + VanillaUiLayout.LOGIN_INPUT_Y;
            this.confirmLabelY = 0;
            this.confirmBoxY = 0;
            this.rulesY = 0;
            this.infoY = this.top + VanillaUiLayout.LOGIN_INFO_Y;
            this.submitY = this.top + VanillaUiLayout.LOGIN_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.LOGIN_SECONDARY_Y;
            this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;
        }
        this.statusY = this.top + VanillaUiLayout.STATUS_Y;
    }

    @Override
    protected void init() {
        computeLayout();
        // Resize / GUI-scale changes re-enter init(): keep what the player already typed.
        // Form switches and error resets call clearSecrets() before init(), so those paths
        // still rebuild empty; remember autofill remains first-init-only below.
        String keepPassword = this.passwordBox == null ? "" : this.passwordBox.getValue();
        String keepConfirm = this.confirmBox == null ? "" : this.confirmBox.getValue();
        this.passwordRevealed = false;
        this.confirmRevealed = false;

        this.passwordBox = new EditBox(this.font, this.contentX, this.passBoxY, VanillaUiLayout.INPUT_W, 20,
                Component.literal(ClientBootstrap.t("unilogin.gui.field.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(true);
        this.passwordBox.setTextColor(0xFF000000 | VanillaUiLayout.WHITE);
        // 1.21.11: EditBox formatters are append-only (no setFormatter/removal); the formatter
        // consults the live revealed flag, so toggling the eye button changes masking immediately.
        this.passwordBox.addFormatter((text, cursor) -> this.passwordRevealed ? null : mask(text, false));
        this.addRenderableWidget(this.passwordBox);
        if (!keepPassword.isEmpty()) {
            this.passwordBox.setValue(keepPassword);
            this.passwordBox.setCursorPosition(keepPassword.length());
            this.passwordBox.setHighlightPos(keepPassword.length());
        }

        this.passwordEye = eyeButton(this.eyeX, this.passBoxY, false, this.passwordRevealed);
        this.addRenderableWidget(this.passwordEye);

        if (form == Protocol.FORM_REGISTER) {
            this.confirmBox = new EditBox(this.font, this.contentX, this.confirmBoxY, VanillaUiLayout.INPUT_W, 20,
                    Component.literal(ClientBootstrap.t("unilogin.gui.field.confirmPassword")));
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setBordered(true);
            this.confirmBox.setTextColor(0xFF000000 | VanillaUiLayout.WHITE);
            this.confirmBox.addFormatter((text, cursor) -> this.confirmRevealed ? null : mask(text, false));
            this.addRenderableWidget(this.confirmBox);
            if (!keepConfirm.isEmpty()) {
                this.confirmBox.setValue(keepConfirm);
                this.confirmBox.setCursorPosition(keepConfirm.length());
                this.confirmBox.setHighlightPos(keepConfirm.length());
            }
            this.confirmEye = eyeButton(this.eyeX, this.confirmBoxY, true, this.confirmRevealed);
            this.addRenderableWidget(this.confirmEye);
        } else {
            this.confirmBox = null;
            this.confirmEye = null;
        }

        String submitLabel = ClientBootstrap.t(form == Protocol.FORM_REGISTER
                ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = Button.builder(Component.literal(submitLabel), b -> onSubmit())
                .bounds(this.contentX, this.submitY, VanillaUiLayout.CONTENT_W, VanillaUiLayout.BUTTON_H).build();
        this.addRenderableWidget(this.submitButton);

        String switchLabel = ClientBootstrap.t("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientBootstrap.t("unilogin.gui.button.disconnect");
        int[] widths = VanillaUiLayout.secondaryWidths(VanillaUiLayout.CONTENT_W, VanillaUiLayout.SECONDARY_GAP,
                this.font.width(switchLabel) + 16, this.font.width(disconnectLabel) + 16);
        this.chatButton = Button.builder(Component.literal(switchLabel), b -> switchToChat())
                .bounds(this.contentX, this.bottomY, widths[0], VanillaUiLayout.BUTTON_H)
                .tooltip(Tooltip.create(Component.literal(ClientBootstrap.t("unilogin.gui.tooltip.switchToChat")))).build();
        this.addRenderableWidget(this.chatButton);
        this.disconnectButton = Button.builder(Component.literal(disconnectLabel), b -> disconnect())
                .bounds(this.contentX + widths[0] + VanillaUiLayout.SECONDARY_GAP, this.bottomY,
                        widths[1], VanillaUiLayout.BUTTON_H)
                .tooltip(Tooltip.create(Component.literal(ClientBootstrap.t("unilogin.gui.tooltip.disconnect")))).build();
        this.addRenderableWidget(this.disconnectButton);

        this.setInitialFocus(this.passwordBox);
        // Only the very first init of this screen may autofill; Register always resets the checkbox,
        // so Login -> Register -> Login cannot carry a stale checked state back to Login.
        boolean firstInit = this.autofillPending;
        this.autofillPending = false;
        if (form != Protocol.FORM_LOGIN) {
            this.rememberChecked = false;
        } else if (firstInit) {
            String saved = ClientConfig.rememberedPasswordFor(currentServerKey(), accountUsername());
            if (saved != null && !saved.isEmpty()) {
                if (this.passwordBox.getValue().length() == 0) {
                    this.passwordBox.setValue(saved);
                }
                this.rememberChecked = true;
            } else {
                this.rememberChecked = false;
            }
        }
        this.shownForm = this.form;
    }

    private Button eyeButton(int x, int y, boolean confirm, boolean shown) {
        return Button.builder(Component.empty(), b -> toggleVisibility(confirm))
                .bounds(x, y, VanillaUiLayout.EYE_SIZE, VanillaUiLayout.EYE_SIZE)
                .tooltip(Tooltip.create(Component.literal(ClientBootstrap.t(shown
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))))
                .build();
    }

    /** Each password box toggles independently; the icon is code-drawn over a vanilla grey button. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.confirmRevealed = !this.confirmRevealed;
            if (this.confirmEye != null) {
                this.confirmEye.setTooltip(Tooltip.create(Component.literal(ClientBootstrap.t(this.confirmRevealed
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))));
            }
            if (this.confirmBox != null) {
                this.confirmBox.setHighlightPos(this.confirmBox.getValue().length());
            }
        } else {
            this.passwordRevealed = !this.passwordRevealed;
            if (this.passwordEye != null) {
                this.passwordEye.setTooltip(Tooltip.create(Component.literal(ClientBootstrap.t(this.passwordRevealed
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))));
            }
            if (this.passwordBox != null) {
                this.passwordBox.setHighlightPos(this.passwordBox.getValue().length());
            }
        }
        applyFormatter();
    }

    /** Re-renders the fields after a reveal toggle (1.21.11 formatters read the live flags). */
    private void applyFormatter() {
        if (this.passwordBox != null) {
            this.passwordBox.setValue(this.passwordBox.getValue());
        }
        if (this.confirmBox != null) {
            this.confirmBox.setValue(this.confirmBox.getValue());
        }
    }

    private FormattedCharSequence maskedPassword(String text, int cursor) {
        return mask(text, this.passwordRevealed);
    }

    private FormattedCharSequence maskedConfirm(String text, int cursor) {
        return mask(text, this.confirmRevealed);
    }

    private static FormattedCharSequence mask(String text, boolean shown) {
        if (shown) {
            return FormattedCharSequence.forward(text, Style.EMPTY);
        }
        StringBuilder sb = new StringBuilder(text == null ? 0 : text.length());
        for (int i = 0; i < (text == null ? 0 : text.length()); i++) {
            sb.append('\u2022');
        }
        return FormattedCharSequence.forward(sb.toString(), Style.EMPTY);
    }

    /** Code-drawn 20x20 eye (light grey) / slashed eye (red slash) inside the vanilla grey button. */
    private static void drawEye(GuiGraphics g, int x, int y, boolean shown) {
        int col = 0xFFD8D8D8;
        g.fill(x + 5, y + 7, x + 15, y + 8, col);
        g.fill(x + 3, y + 8, x + 5, y + 9, col);
        g.fill(x + 15, y + 8, x + 17, y + 9, col);
        g.fill(x + 3, y + 11, x + 5, y + 12, col);
        g.fill(x + 15, y + 11, x + 17, y + 12, col);
        g.fill(x + 5, y + 12, x + 15, y + 13, col);
        g.fill(x + 9, y + 8, x + 11, y + 12, shown ? 0xFFFFFFFF : 0xFFB0B0B0);
        if (!shown) {
            for (int i = 3; i <= 16; i++) {
                g.fill(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF5555);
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

    private int countdownSeconds() {
        long deadline = ClientBootstrap.challengeDeadlineAt;
        if (deadline <= 0) {
            Messages.Challenge c = ClientBootstrap.challenge;
            return c == null ? 0 : c.authTimeoutSeconds;
        }
        return (int) Math.max(0L, (deadline - System.currentTimeMillis() + 999L) / 1000L);
    }

    /** Bottom status line: Time left (Register) / Time left + Attempts left (Login), un-bold. */
    private void drawStatusLine(GuiGraphics g, int y) {
        int seconds = countdownSeconds();
        List<Run> runs = new ArrayList<>();
        Map<String, String> secParams = new HashMap<>();
        secParams.put("seconds", Integer.toString(seconds));
        addNumberRuns(runs, ClientBootstrap.t("unilogin.gui.label.countdown", secParams), seconds, VanillaUiLayout.GRAY);
        if (this.showAttempts) {
            runs.add(new Run("  \u00b7  ", VanillaUiLayout.DARK_GRAY));
            int attempts = Math.max(0, ClientBootstrap.remainingAttempts);
            Map<String, String> attParams = new HashMap<>();
            attParams.put("attempts", Integer.toString(attempts));
            addNumberRuns(runs, ClientBootstrap.t("unilogin.gui.label.remainingAttempts", attParams), attempts,
                    VanillaUiLayout.GRAY);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.font.width(r.text);
        }
        int x = this.width / 2 - total / 2;
        for (Run r : runs) {
            g.drawString(this.font, r.text, x, y, 0xFF000000 | r.color, true);
            x += this.font.width(r.text);
        }
    }

    /** Centred single-line helper; trims only when wider than the 240 logical content width. */
        /** Centred single-line helper; scales down (never trims) to the 240 logical content width. */
    private void drawCenteredFit(GuiGraphics g, String text, int centerX, int y, int color) {
        if (text == null) {
            return;
        }
        int w = this.font.width(text);
        float scale = VanillaUiLayout.fitScale(w);
        if (scale < 1.0f) {
            g.pose().pushMatrix();
            g.pose().translate(centerX - w * scale / 2.0f, y);
            g.pose().scale(scale, scale);
            g.drawString(this.font, text, 0, 0, 0xFF000000 | color, true);
            g.pose().popMatrix();
        } else {
            g.drawString(this.font, text, centerX - w / 2, y, 0xFF000000 | color, true);
        }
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
        applyFormatter();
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
        // Local pre-checks start a fresh attempt: any stale pending remember data is discarded.
        ClientBootstrap.clearPendingRemember();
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
            if (form == Protocol.FORM_LOGIN) {
                ClientBootstrap.setPendingRemember(rememberChecked, currentServerKey(), accountUsername(), password);
            } else {
                ClientBootstrap.clearPendingRemember();
            }
            ClientBootstrap.pendingSince = now;
            ClientBootstrap.awaitingChallenge = false;
            ClientBootstrap.retryUntil = 0;
            ClientBootstrap.clearError();
            NetworkHandler.sendToServer(Protocol.C2S_AUTH_SUBMIT, appFrame);
        } catch (Throwable t) {
            // The submit was never sent: do not leave canSubmit() blocked on a phantom pending request.
            ClientBootstrap.pendingRequestId = 0;
            ClientBootstrap.pendingAction = 0;
            ClientBootstrap.pendingSince = 0;
            setLocalError("unilogin.error.internal_error", null);
            ClientBootstrap.clearPendingRemember();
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
        if (ClientBootstrap.authenticated || ClientBootstrap.kickPending || ClientBootstrap.incompatible
                || !ClientBootstrap.helloSent || ClientBootstrap.mode == Protocol.MODE_CHAT) {
            if (this.minecraft != null) {
                this.minecraft.setScreen(null);
            }
            return;
        }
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
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (form == Protocol.FORM_LOGIN && event.button() == 0
                && isRememberHovered(event.x(), event.y())) {
            rememberChecked = !rememberChecked;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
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
        ClientBootstrap.clearPendingRemember();
        clearSecrets();
        super.removed();
    }

    /**
     * Vanilla UI v2: tile the real dirt block texture and darken it. 1.21.1 {@code Screen.render}
     * calls this through {@code super.render}; 1.21.11 calls it from the screen wrapper before
     * {@code render}. 1.21.x {@code Screen.MENU_BACKGROUND} is only a 16x16 black alpha=64 dim
     * layer, so it cannot be used for the approved brown-dirt background.
     */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Vanilla UI v2: 1.20.6+/1.21.x Screen.MENU_BACKGROUND is a 16x16 black alpha=64 dim layer,
        // not dirt. Tile the real dirt block texture (same 32px tiling as the 1.20.1 pilot dirt background)
        // and apply a flat 0xC0000000 darkening (aligned with Fabric/26.4.1).
        Screen.renderMenuBackgroundTexture(g, DIRT_TEXTURE, 0, 0, 0.0F, 0.0F, this.width, this.height);
        g.fill(0, 0, this.width, this.height, 0xC0000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (ClientBootstrap.i18n == null) {
            return;
        }
        this.computeLayout();
        // Widgets first: in 1.21.1 super.render() also triggers renderBackground() (dirt); in
        // 1.21.11 the background was already drawn from renderBackground() before render().
        super.render(g, mouseX, mouseY, partialTick);

        // Vanilla UI text spec: draw input placeholders manually. Native EditBox hint/suggestion
        // hides while focused and appends the suggestion after typed text; a manual grey draw after
        // the widgets keeps one consistent placeholder (shown whenever empty, focused or not).
        if (this.passwordBox != null && this.passwordBox.getValue().isEmpty()) {
            g.drawString(this.font, ClientBootstrap.t("unilogin.gui.placeholder.password"),
                    this.contentX + 4, this.passBoxY + 6, 0xFF000000 | VanillaUiLayout.HINT, false);
        }
        if (form == Protocol.FORM_REGISTER && this.confirmBox != null && this.confirmBox.getValue().isEmpty()) {
            g.drawString(this.font, ClientBootstrap.t("unilogin.gui.placeholder.confirmPassword"),
                    this.contentX + 4, this.confirmBoxY + 6, 0xFF000000 | VanillaUiLayout.HINT, false);
        }

        // Heading: only the localized form name, white 1x, non-bold, with shadow.
        String heading = ClientBootstrap.t(ClientViewPolicy.headingKey(form));
        g.drawCenteredString(this.font, Component.literal(heading), this.width / 2, this.headingY,
                0xFF000000 | VanillaUiLayout.WHITE);

        // Server announcement / welcome from the Challenge: plain green line under the form heading,
        // scaled down to the content width for long announcements (restores the v2 regression).
        Messages.Challenge challenge = ClientBootstrap.challenge;
        String welcome = challenge == null ? "" : challenge.welcome;
        if (welcome != null && !welcome.isEmpty()) {
            this.drawCenteredFit(g, welcome.replace('\n', ' '), this.width / 2, this.welcomeY,
                    VanillaUiLayout.SUCCESS);
        }

        // Labels: white with shadow, left-aligned to the input edge.
        g.drawString(this.font, ClientBootstrap.t("unilogin.gui.field.password"), this.contentX, this.passLabelY,
                0xFF000000 | VanillaUiLayout.WHITE, true);
        if (form == Protocol.FORM_REGISTER) {
            g.drawString(this.font, ClientBootstrap.t("unilogin.gui.field.confirmPassword"), this.contentX,
                    this.confirmLabelY, 0xFF000000 | VanillaUiLayout.WHITE, true);
        }
        if (form == Protocol.FORM_LOGIN) {
            renderRememberCheckbox(g, mouseX, mouseY);
        }

        // Inline error (server ResultCode or local validation) / info notice (non-overlapping rows).
        String errKey = localErrorKey != null ? localErrorKey : ClientBootstrap.errorKey;
        Map<String, String> errParams = localErrorKey != null ? localErrorParams : ClientBootstrap.errorParams;
        // The protocol never carries registration.maxAccountsPerIp: render the numeric-free GUI
        // template instead of a fabricated {limit}. Server chat keeps unilogin.error.register_ip_limit.
        if ("unilogin.error.register_ip_limit".equals(errKey)) {
            errKey = "unilogin.gui.error.register_ip_limit";
        }
        String info = errKey != null ? ClientBootstrap.t(errKey, errParams)
                : (infoKey != null ? ClientBootstrap.t(infoKey) : null);
        // 1.21.11 GuiGraphics.drawString skips zero-alpha colours; text colours need opaque ARGB.
        int infoColor = 0xFF000000 | (errKey != null ? VanillaUiLayout.RED
                : (infoKey != null ? VanillaUiLayout.SUCCESS : VanillaUiLayout.YELLOW));
        Messages.Challenge c = ClientBootstrap.challenge;
        if (form == Protocol.FORM_REGISTER) {
            if (info != null) {
                // Register: info/error occupies the rules row (rules hidden while info is present).
                this.drawCenteredFit(g, info, this.width / 2, this.rulesY, infoColor);
            } else if (c != null) {
                Map<String, String> p = new HashMap<>();
                p.put("min", Integer.toString(c.minPasswordLength));
                p.put("max", Integer.toString(c.maxPasswordLength));
                this.drawCenteredFit(g, ClientBootstrap.t("unilogin.gui.label.passwordRules", p),
                        this.width / 2, this.rulesY, VanillaUiLayout.RULES_GRAY);
            }
        } else if (info != null) {
            // Login: info sits below the remember row (y=124) and before the primary button (y=150).
            this.drawCenteredFit(g, info, this.width / 2, this.infoY, infoColor);
        }

        // Bottom status line (below the secondary button row; Time left + Login-only Attempts left).
        this.drawStatusLine(g, this.statusY);

        // Eye icons drawn on top of their 20x20 vanilla grey buttons (code-drawn, never text).
        if (this.passwordEye != null) {
            drawEye(g, this.eyeX, this.passBoxY, this.passwordRevealed);
        }
        if (form == Protocol.FORM_REGISTER && this.confirmEye != null) {
            drawEye(g, this.eyeX, this.confirmBoxY, this.confirmRevealed);
        }
    }

    /** Remember-password checkbox: LOGIN form only, 10x10 box + gold 5-rect check + shadowed label. */
    private void renderRememberCheckbox(GuiGraphics g, int mouseX, int mouseY) {
        if (form != Protocol.FORM_LOGIN) {
            return;
        }
        int boxX = this.contentX;
        int rememberY = this.rememberY;
        boolean hover = isRememberHovered(mouseX, mouseY);
        g.fill(boxX, rememberY, boxX + 10, rememberY + 10,
                0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY));
        g.fill(boxX + 1, rememberY + 1, boxX + 9, rememberY + 9, 0xFF000000);
        if (rememberChecked) {
            int gold = 0xFF000000 | VanillaUiLayout.GOLD;
            g.fill(boxX + 2, rememberY + 5, boxX + 4, rememberY + 7, gold);
            g.fill(boxX + 3, rememberY + 6, boxX + 5, rememberY + 8, gold);
            g.fill(boxX + 5, rememberY + 4, boxX + 7, rememberY + 6, gold);
            g.fill(boxX + 6, rememberY + 3, boxX + 8, rememberY + 5, gold);
            g.fill(boxX + 7, rememberY + 2, boxX + 9, rememberY + 4, gold);
        }
        String label = ClientBootstrap.t("unilogin.gui.checkbox.rememberPassword");
        int labelColor = (rememberChecked || hover) ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY;
        g.drawString(this.font, label, boxX + VanillaUiLayout.REMEMBER_LABEL_X, rememberY + 1,
                0xFF000000 | labelColor, true);
    }

    private boolean isRememberHovered(double mouseX, double mouseY) {
        if (form != Protocol.FORM_LOGIN || this.passwordBox == null) {
            return false;
        }
        String label = ClientBootstrap.t("unilogin.gui.checkbox.rememberPassword");
        return VanillaUiLayout.rememberHitTest(this.contentX, this.rememberY,
                this.font.width(label), mouseX, mouseY);
    }

    /** Lower-cased current server address; singleplayer/integrated -> "local", unknown -> "unknown". */
    private static String currentServerKey() {
        try {
            Minecraft mc = Minecraft.getInstance();
            ServerData server = mc.getCurrentServer();
            if (server != null) {
                String address = server.ip;
                if (address == null || address.isEmpty()) {
                    address = server.name;
                }
                if (address != null && !address.isEmpty()) {
                    return address.trim().toLowerCase(java.util.Locale.ROOT);
                }
            }
            if (mc.isLocalServer() || mc.getSingleplayerServer() != null) {
                return "local";
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return "unknown";
    }

    /** Current account (session) username, used for both autofill matching and save snapshots. */
    private static String accountUsername() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getUser() != null && mc.getUser().getName() != null) {
                return mc.getUser().getName();
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return username();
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
}
