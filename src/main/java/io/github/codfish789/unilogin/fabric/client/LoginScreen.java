package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.RememberBox;
import io.github.codfish789.unilogin.core.client.UiTheme;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.LiteralText;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Modal authentication GUI (LOGIN / REGISTER), Vanilla UI style v2 (approved 2026-12-27).
 *
 * <p>Vanilla dirt menu background, white 1x form-name heading (no product name/subtitle), white
 * labels, native {@code TextFieldWidget}s (216x20), 20x20 vanilla grey eye buttons, native grey
 * {@code ButtonWidget}s (primary 240x20; secondary measured 158 + 4 + 78), and the bottom status
 * line (Time left / Attempts left, numbers gold, labels #AAAAAA, non-bold). Inline errors/notices
 * replace the rules row (Register) or sit between input and primary button (Login). All existing
 * behaviour (Enter submit, Tab cycling, Esc modal, independent eye toggles, password clearing,
 * form switching, focus/close handling) is preserved.</p>
 */
public final class LoginScreen extends Screen {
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
    // REMEMBER_PASSWORD_SPEC §3.1/§4.2: Login-only checkbox state; autofill happens once per screen.
    private boolean rememberChecked;
    private boolean rememberInitialized;
    /** Set by tick() before rebuilding for a real form switch so init() starts with empty inputs. */
    private boolean clearInputOnNextInit;

    private int contentX;
    private int offset;
    private int titleY;
    private int passLabelY;
    private int passFieldY;
    private int confirmLabelY;
    private int confirmFieldY;
    private int rulesY;
    private int rememberY;
    private int infoY;
    private int submitY;
    private int secondaryY;
    private int statusY;
    private int eyeX;
    private int chatW;
    private int discW;
    private int discX;

    public LoginScreen() {
        super(new LiteralText(ClientLang.t("unilogin.gui.title")));
        this.shownForm = ClientAuthState.form;
    }

    /** The screen title (used by narration/harness) is the current form name, not the product name. */
    @Override
    public Text getTitle() {
        return new LiteralText(ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)));
    }

    private boolean isRegister() {
        return ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
    }

    private void computeLayout() {
        this.offset = UiTheme.verticalOffset(this.height);
        this.contentX = (this.width - UiTheme.CONTENT_W) / 2;
        this.eyeX = this.contentX + UiTheme.INPUT_W + UiTheme.EYE_GAP;
        this.titleY = this.offset + UiTheme.TITLE_Y;
        if (isRegister()) {
            this.passLabelY = this.offset + UiTheme.REGISTER_LABEL1_Y;
            this.passFieldY = this.offset + UiTheme.REGISTER_INPUT1_Y;
            this.confirmLabelY = this.offset + UiTheme.REGISTER_LABEL2_Y;
            this.confirmFieldY = this.offset + UiTheme.REGISTER_INPUT2_Y;
            this.rulesY = this.offset + UiTheme.REGISTER_RULES_Y;
            this.rememberY = 0; // Register: no remember checkbox
            this.infoY = this.rulesY;
            this.submitY = this.offset + UiTheme.REGISTER_PRIMARY_Y;
            this.secondaryY = this.offset + UiTheme.REGISTER_SECONDARY_Y;
        } else {
            this.passLabelY = this.offset + UiTheme.LOGIN_LABEL_Y;
            this.passFieldY = this.offset + UiTheme.LOGIN_INPUT_Y;
            this.confirmLabelY = 0;
            this.confirmFieldY = 0;
            this.rulesY = 0;
            this.rememberY = this.offset + UiTheme.LOGIN_REMEMBER_Y;
            this.infoY = this.offset + UiTheme.LOGIN_INFO_Y;
            this.submitY = this.offset + UiTheme.LOGIN_PRIMARY_Y;
            this.secondaryY = this.offset + UiTheme.LOGIN_SECONDARY_Y;
        }
        this.statusY = this.offset + UiTheme.STATUS_Y;
        int switchW = this.textRenderer.getWidth(ClientLang.t("unilogin.gui.button.switchToChat"));
        int discW0 = this.textRenderer.getWidth(ClientLang.t("unilogin.gui.button.disconnect"));
        int[] widths = UiTheme.secondaryWidths(UiTheme.CONTENT_W, UiTheme.SECONDARY_GAP, switchW, discW0);
        this.chatW = widths[0];
        this.discW = widths[1];
        this.discX = this.contentX + this.chatW + UiTheme.SECONDARY_GAP;
    }

    @Override
    protected void init() {
        // Window resize / GUI-scale change re-enters init(): keep what the player already typed
        // (or the autofilled password) instead of silently wiping the password fields. A real
        // form switch sets clearInputOnNextInit first, so switching forms still starts empty.
        String keepPassword = this.clearInputOnNextInit || this.passwordField == null ? "" : this.passwordField.getText();
        String keepConfirm = this.clearInputOnNextInit || this.confirmField == null ? "" : this.confirmField.getText();
        this.clearInputOnNextInit = false;
        computeLayout();
        this.passwordRevealed = false;
        this.confirmRevealed = false;
        this.passwordField = new TextFieldWidget(this.textRenderer, contentX, passFieldY, UiTheme.INPUT_W, UiTheme.INPUT_H,
                new LiteralText(""));
        this.passwordField.setMaxLength(128);
        this.passwordField.setText("");
        this.passwordField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.passwordField);
        this.passwordEye = new EyeButton(eyeX, passFieldY, UiTheme.EYE_SIZE, false, revealed -> {
            this.passwordRevealed = revealed;
        });
        this.addDrawableChild(this.passwordEye);

        this.confirmField = new TextFieldWidget(this.textRenderer, contentX, confirmFieldY, UiTheme.INPUT_W, UiTheme.INPUT_H,
                new LiteralText(""));
        this.confirmField.setMaxLength(128);
        this.confirmField.setText("");
        this.confirmField.setRenderTextProvider(this::confirmMaskProvider);
        this.addDrawableChild(this.confirmField);
        this.confirmEye = new EyeButton(eyeX, confirmFieldY, UiTheme.EYE_SIZE, false, revealed -> {
            this.confirmRevealed = revealed;
        });
        this.addDrawableChild(this.confirmEye);

        this.submitButton = new ButtonWidget(contentX, submitY, UiTheme.CONTENT_W, UiTheme.BUTTON_H,
                new LiteralText(ClientLang.t("unilogin.gui.button.login")), b -> this.onSubmit());
        this.addDrawableChild(this.submitButton);

        this.chatButton = new ButtonWidget(contentX, secondaryY, chatW, UiTheme.BUTTON_H,
                new LiteralText(ClientLang.t("unilogin.gui.button.switchToChat")), b -> ClientAuthState.switchToChat());
        this.addDrawableChild(this.chatButton);

        this.disconnectButton = new ButtonWidget(discX, secondaryY, discW, UiTheme.BUTTON_H,
                new LiteralText(ClientLang.t("unilogin.gui.button.disconnect")), b -> ClientAuthState.disconnectButton());
        this.addDrawableChild(this.disconnectButton);

        this.passwordField.setTextFieldFocused(true);
        this.shownForm = ClientAuthState.form;
        this.applyFormState();
        // REMEMBER_PASSWORD_SPEC §3.1: only on a fresh Login screen; fill a matching saved password
        // and tick the checkbox. Never refills after a failed login (same screen, cleared fields),
        // never overwrites user input (a screen is initialized once) and never touches focus.
        if (!this.rememberInitialized) {
            this.rememberInitialized = true;
            if (!this.isRegister()) {
                String saved = ClientConfig.rememberedPasswordFor(ClientAuthState.rememberServerKey(),
                        ClientAuthState.rememberUsername());
                if (ClientAuthState.suppressRememberAutofill) {
                    saved = null;
                }
                if (saved != null && !saved.isEmpty()) {
                    this.passwordField.setText(saved);
                    this.rememberChecked = true;
                    // Autofill must survive the stale clearInputRequested flag set by
                    // onChallenge()/onResult() on REAUTH, /login gui and first join; consume it now
                    // so the next tick does not wipe the filled password.
                    ClientAuthState.consumeClearInput();
                } else {
                    this.rememberChecked = false;
                }
            } else {
                this.rememberChecked = false;
            }
        }
        // Resize / GUI-scale change re-enters init(): restore the text captured at the top. A
        // real form switch set the keep values empty, so it still starts with empty inputs;
        // the once-per-screen autofill guard above is untouched (non-first init never refills).
        if (!keepPassword.isEmpty()) {
            this.passwordField.setText(keepPassword);
            this.passwordField.setCursorToEnd();
        }
        if (this.isRegister() && !keepConfirm.isEmpty()) {
            this.confirmField.setText(keepConfirm);
            this.confirmField.setCursorToEnd();
        }
    }

    private OrderedText maskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.passwordRevealed);
    }

    private OrderedText confirmMaskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.confirmRevealed);
    }

    private static OrderedText maskedText(String text, boolean revealed) {
        String out = revealed ? text : io.github.codfish789.unilogin.core.util.J8.repeat("\u2022", text.length());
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
        boolean register = this.isRegister();
        if (this.confirmField != null) {
            this.confirmField.setVisible(register);
        }
        if (this.confirmEye != null) {
            this.confirmEye.visible = register;
        }
    }

    private void onSubmit() {
        if (this.passwordField == null) {
            return;
        }
        boolean register = this.isRegister();
        String pw = this.passwordField.getText();
        String confirm = register && this.confirmField != null ? this.confirmField.getText() : "";
        int action = register ? ProtocolConstants.ACTION_REGISTER : ProtocolConstants.ACTION_LOGIN;
        ClientAuthState.submit(action, pw, confirm, !register && this.rememberChecked);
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
            // The checkbox is Login-only and starts unchecked after a form switch (no refill).
            this.rememberChecked = false;
            this.passwordRevealed = false;
            this.confirmRevealed = false;
            // Rebuild the widgets with the new form's layout, placeholders and button labels; inputs
            // start empty. The once-per-screen autofill guard stays armed, so no refill happens here.
            this.clearInputOnNextInit = true;
            this.init(this.client, this.width, this.height);
            return;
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
            boolean register = this.isRegister();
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
            if (this.chatButton != null) {
                this.chatButton.active = !pending;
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

    /** Centred single-line fit: never wider than the 240 logical content width; shadowed (pilot drawCenteredFit). */
    private void drawCenteredFit(MatrixStack matrices, String text, int y, int color) {
        int w = this.textRenderer.getWidth(text);
        float scale = w > UiTheme.CONTENT_W ? (float) UiTheme.CONTENT_W / (float) w : 1.0f;
        if (scale < 1.0f) {
            matrices.push();
            matrices.translate(this.width / 2.0f - w * scale / 2.0f, (float) y, 0.0f);
            matrices.scale(scale, scale, 1.0f);
            this.textRenderer.drawWithShadow(matrices, text, 0.0f, 0.0f, color);
            matrices.pop();
        } else {
            this.textRenderer.drawWithShadow(matrices, text, (float) ((this.width - w) / 2), (float) y, color);
        }
    }

    /** One coloured run of the bottom status line. */
    private static final class Run {
        final String text;
        final int color;

        Run(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    private static void addValueRuns(List<Run> out, String template, String marker, String value, int labelColor) {
        int at = template == null ? -1 : template.indexOf(marker);
        if (at < 0) {
            if (template != null && !template.isEmpty()) {
                out.add(new Run(template, labelColor));
            }
            return;
        }
        String before = template.substring(0, at);
        String after = template.substring(at + marker.length());
        if (!before.isEmpty()) {
            out.add(new Run(before, labelColor));
        }
        out.add(new Run(value, 0xFF000000 | UiTheme.GOLD));
        if (!after.isEmpty()) {
            out.add(new Run(after, labelColor));
        }
    }

    private int runWidth(List<Run> runs) {
        int w = 0;
        for (Run r : runs) {
            w += this.textRenderer.getWidth(r.text);
        }
        return w;
    }

    /** Bottom status line: Login = countdown + attempts; Register = countdown only. */
    private void drawStatusLine(MatrixStack matrices) {
        List<Run> runs = new ArrayList<>();
        int muted = 0xFF000000 | UiTheme.MUTED;
        addValueRuns(runs,
                ClientLang.t("unilogin.gui.label.countdown", io.github.codfish789.unilogin.core.util.J8.map("seconds", "{}")),
                "{}", Integer.toString(ClientAuthState.remainingSeconds()), muted);
        if (ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts())) {
            runs.add(new Run("  \u00b7  ", 0xFF000000 | UiTheme.SEPARATOR));
            addValueRuns(runs,
                    ClientLang.t("unilogin.gui.label.remainingAttempts", io.github.codfish789.unilogin.core.util.J8.map("attempts", "{}")),
                    "{}", Integer.toString(ClientAuthState.remainingAttempts()), muted);
        }
        int x = this.width / 2 - this.runWidth(runs) / 2;
        for (Run r : runs) {
            this.textRenderer.drawWithShadow(matrices, r.text, (float) x, (float) this.statusY, r.color);
            x += this.textRenderer.getWidth(r.text);
        }
    }

    @Override
    public void render(MatrixStack matrices, int mouseX, int mouseY, float delta) {
        // Vanilla dirt menu background (original texture, no dark scrim / card / aurora).
        this.renderBackgroundTexture(0);
        int cx = this.width / 2;
        // Form-name heading only: white 1x, non-bold, shadowed; no product title or subtitle.
        drawCenteredTrimmed(matrices, ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)), this.titleY,
                0xFF000000 | UiTheme.WHITE);
        this.textRenderer.drawWithShadow(matrices, ClientLang.t("unilogin.gui.field.password"),
                (float) this.contentX, (float) this.passLabelY, 0xFF000000 | UiTheme.WHITE);
        if (this.isRegister()) {
            this.textRenderer.drawWithShadow(matrices, ClientLang.t("unilogin.gui.field.confirmPassword"),
                    (float) this.contentX, (float) this.confirmLabelY, 0xFF000000 | UiTheme.WHITE);
        }
        if (!this.isRegister()) {
            this.drawRememberBox(matrices, mouseX, mouseY);
        }

        // Inline error / notice / pending (non-overlapping row).
        String error = null;
        int errorColor = 0xFF000000 | UiTheme.ERROR;
        if (ClientAuthState.errorKey != null) {
            error = ClientLang.t(ClientViewPolicy.guiErrorKey(ClientAuthState.errorKey), ClientAuthState.errorArgs);
        } else if (ClientAuthState.noticeKey != null && System.currentTimeMillis() < ClientAuthState.noticeUntil) {
            error = ClientLang.t(ClientAuthState.noticeKey, io.github.codfish789.unilogin.core.util.J8.map());
            errorColor = 0xFF000000 | UiTheme.SUCCESS;
        } else if (!ClientAuthState.welcome().isEmpty()) {
            error = ClientAuthState.welcome();
            errorColor = 0xFF000000 | UiTheme.SUCCESS;
        } else if (ClientAuthState.isPending()) {
            error = ClientLang.t("unilogin.chat.wait");
            errorColor = 0xFF000000 | UiTheme.NOTICE;
        }
        if (error != null) {
            drawCenteredFit(matrices, error, this.infoY, errorColor);
        } else if (this.isRegister()) {
            drawCenteredFit(matrices, ClientLang.t("unilogin.gui.label.passwordRules",
                    io.github.codfish789.unilogin.core.util.J8.map("min", ClientAuthState.minLen(), "max", ClientAuthState.maxLen())),
                    this.rulesY, 0xFF000000 | UiTheme.MUTED);
        }

        // Native text fields + buttons (vanilla widgets render themselves).
        super.render(matrices, mouseX, mouseY, delta);

        // Manual grey placeholders (native suggestion text removed): grey #808080, no shadow,
        // shown whenever the field is empty (focused or not); never appended after typed text.
        if (this.passwordField.getText().isEmpty()) {
            this.textRenderer.draw(matrices, ClientLang.t("unilogin.gui.placeholder.password"),
                    (float) (this.contentX + 4), (float) (this.passFieldY + 6), 0xFF808080);
        }
        if (this.isRegister() && this.confirmField.getText().isEmpty()) {
            this.textRenderer.draw(matrices, ClientLang.t("unilogin.gui.placeholder.confirmPassword"),
                    (float) (this.contentX + 4), (float) (this.confirmFieldY + 6), 0xFF808080);
        }

        // Bottom status line (Time left / Attempts left), the last row of the card.
        drawStatusLine(matrices);

        // Lightweight tooltips for icon/action controls (1.16.5 has no Tooltip API).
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

    /**
     * REMEMBER_PASSWORD_SPEC §4.2: Login-only 10x10 checkbox at (contentX, rememberY): grey #AAAAAA
     * border (white on hover), black interior, gold check (five 2px rectangles), label at
     * boxX+14/rememberY+1 with shadow (#FFFFFF when checked or hovered, else #AAAAAA).
     */
    private void drawRememberBox(MatrixStack matrices, int mouseX, int mouseY) {
        if (this.isRegister() || this.textRenderer == null) {
            return;
        }
        int labelWidth = this.textRenderer.getWidth(ClientLang.t("unilogin.gui.checkbox.rememberPassword"));
        boolean hover = RememberBox.hit(mouseX, mouseY, this.contentX, this.rememberY, labelWidth);
        int border = 0xFF000000 | (hover ? UiTheme.WHITE : UiTheme.MUTED);
        fill(matrices, this.contentX, this.rememberY, this.contentX + RememberBox.SIZE,
                this.rememberY + RememberBox.SIZE, border);
        fill(matrices, this.contentX + 1, this.rememberY + 1, this.contentX + RememberBox.SIZE - 1,
                this.rememberY + RememberBox.SIZE - 1, 0xFF000000);
        if (this.rememberChecked) {
            int gold = 0xFF000000 | UiTheme.GOLD;
            for (int[] r : RememberBox.CHECK_RECTS) {
                fill(matrices, this.contentX + r[0], this.rememberY + r[1],
                        this.contentX + r[2], this.rememberY + r[3], gold);
            }
        }
        int labelColor = (this.rememberChecked || hover) ? UiTheme.WHITE : UiTheme.MUTED;
        this.textRenderer.drawWithShadow(matrices, ClientLang.t("unilogin.gui.checkbox.rememberPassword"),
                (float) (this.contentX + RememberBox.LABEL_DX), (float) (this.rememberY + RememberBox.LABEL_DY),
                0xFF000000 | labelColor);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Vanilla widgets (text fields, eye buttons, buttons) get the click first; only an
        // unhandled left click inside the Login-only checkbox hit area toggles the remember state.
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0 && !this.isRegister()
                && RememberBox.hit((int) mouseX, (int) mouseY, this.contentX, this.rememberY,
                        this.textRenderer.getWidth(ClientLang.t("unilogin.gui.checkbox.rememberPassword")))) {
            this.rememberChecked = !this.rememberChecked;
            return true;
        }
        return false;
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
     * Small 20x20 vanilla grey eye button beside a password field. Its {@code getMessage()} carries
     * the localized "Show password" / "Hide password" text (tooltip/narration/harness), but
     * {@code renderButton} draws ONLY the eye icon on the vanilla grey button (no text).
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
            int x = this.x;
            int y = this.y;
            int w = this.width;
            int h = this.height;
            boolean hover = this.active && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
            int top = !this.active ? 0xFF9A9A9A : (hover ? 0xFFBBBBD8 : 0xFFB8B8B8);
            int mid = !this.active ? 0xFF888888 : (hover ? 0xFF9FA0CC : 0xFFA0A0A0);
            int low = !this.active ? 0xFF777777 : (hover ? 0xFF7E80B8 : 0xFF8A8A8A);
            fill(matrices, x, y, x + w, y + h, 0xFF000000);
            fill(matrices, x + 1, y + 1, x + w - 1, y + 2, top);
            fill(matrices, x + 1, y + 2, x + w - 1, y + h - 2, mid);
            fill(matrices, x + 1, y + h - 2, x + w - 1, y + h - 1, low);
            int icon = 0xFF000000 | UiTheme.EYE_LIGHT;
            drawEye(matrices, x, y, w, h, icon, !this.revealed);
            if (!this.revealed) {
                int red = 0xFF000000 | UiTheme.EYE_RED;
                for (int i = 3; i <= w - 4; i++) {
                    int yy = y + h - 4 - (i - 3);
                    fill(matrices, x + i, yy, x + i + 1, yy + 1, red);
                }
            }
        }

        /** Code-drawn light-grey vanilla eye; hidden state adds the red slash. */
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
        }
    }
}
