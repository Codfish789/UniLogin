package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.RememberBox;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Modal authentication GUI in unified vanilla UI style v2 (2026-12-27):
 * native menu dirt background ({@link #renderBackgroundTexture} = 1.19.4's darkened
 * {@code options_background.png} dirt, same as vanilla menus), plain white 1x form-name heading,
 * white labels, vanilla-bordered black TextFieldWidgets with #808080 placeholders, vanilla grey
 * buttons (primary 240x20, measured secondary widths, 20x20 vanilla-grey eye buttons with a red
 * hidden slash), bottom status line (Time left; Login additionally Attempts left with grey labels /
 * gold numbers / grey dot) and non-overlapping inline info rows. No dark scrim, custom card,
 * gradient skin or hex colours.
 *
 * <p>This is the 1.19.4 {@code MatrixStack}/{@code DrawableHelper} port of the approved 1.20.1/
 * 1.20.2 vanilla pilot: 1.19.4 has no {@code DrawContext}, and {@code Screen.render} does not call
 * {@code renderBackground} itself, so {@link #render} calls it explicitly first. All behaviour from
 * the previous task-34 UI is retained: form-name-only heading, independent eye toggles + tooltips,
 * real authDeadline countdown, real remainingAttempts, Enter submit, Tab field cycling, Esc modal,
 * clearing inputs on failure/close, clearInputRequested, dynamic form switching and removed clearing.
 * Passwords live only in the text fields.</p>
 */
public final class LoginScreen extends Screen {
    private static final int INPUT_H = 20;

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
    private boolean registerForm;

    public LoginScreen() {
        super(Text.literal(ClientLang.t("unilogin.gui.title")));
        this.shownForm = ClientAuthState.form;
    }

    /** The screen title (used by narration/harness) is the current form name, not the product name. */
    @Override
    public Text getTitle() {
        return Text.literal(ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)));
    }

    @Override
    public Text getNarratedTitle() {
        return this.getTitle();
    }

    private void computeLayout() {
        this.top = Math.max(0, (this.height - VanillaUiLayout.REF_H) / 2);
        this.contentX = Math.round((this.width - VanillaUiLayout.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + VanillaUiLayout.INPUT_W + VanillaUiLayout.EYE_GAP;
        this.registerForm = ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
        this.showAttempts = ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts());
        this.headingY = this.top + VanillaUiLayout.HEADING_Y;
        if (this.registerForm) {
            this.passLabelY = this.top + VanillaUiLayout.REG_LABEL1_Y;
            this.passBoxY = this.top + VanillaUiLayout.REG_INPUT1_Y;
            this.confirmLabelY = this.top + VanillaUiLayout.REG_LABEL2_Y;
            this.confirmBoxY = this.top + VanillaUiLayout.REG_INPUT2_Y;
            this.rulesY = this.top + VanillaUiLayout.REG_RULES_Y;
            this.rememberY = 0; // Register: no remember checkbox
            this.infoY = this.rulesY; // Register: info/error replaces the rules line while present
            this.submitY = this.top + VanillaUiLayout.REG_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.REG_SECONDARY_Y;
        } else {
            this.passLabelY = this.top + VanillaUiLayout.LOGIN_LABEL_Y;
            this.passBoxY = this.top + VanillaUiLayout.LOGIN_INPUT_Y;
            this.confirmLabelY = 0;
            this.confirmBoxY = this.top + VanillaUiLayout.LOGIN_INPUT_Y; // hidden on the Login form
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
        // Window resize / GUI-scale change re-enters init(): keep what the player already typed
        // (or the autofilled password) instead of silently wiping the password fields. A real
        // form switch sets clearInputOnNextInit first, so switching forms still starts empty.
        String keepPassword = this.clearInputOnNextInit || this.passwordField == null ? "" : this.passwordField.getText();
        String keepConfirm = this.clearInputOnNextInit || this.confirmField == null ? "" : this.confirmField.getText();
        this.clearInputOnNextInit = false;
        computeLayout();
        this.passwordRevealed = false;
        this.confirmRevealed = false;

        this.passwordField = new TextFieldWidget(this.textRenderer, this.contentX, this.passBoxY,
                VanillaUiLayout.INPUT_W, INPUT_H, Text.literal(ClientLang.t("unilogin.gui.field.password")));
        this.passwordField.setMaxLength(128);
        this.passwordField.setText("");
        this.passwordField.setDrawsBackground(true);
        this.passwordField.setEditableColor(VanillaUiLayout.WHITE);
        this.passwordField.setRenderTextProvider(this::maskProvider);
        this.addDrawableChild(this.passwordField);
        this.passwordEye = new EyeButton(this.eyeX, this.passBoxY, VanillaUiLayout.EYE_SIZE, this.passwordRevealed, revealed -> {
            this.passwordRevealed = revealed;
        });
        this.addDrawableChild(this.passwordEye);

        this.confirmField = new TextFieldWidget(this.textRenderer, this.contentX, this.confirmBoxY,
                VanillaUiLayout.INPUT_W, INPUT_H, Text.literal(ClientLang.t("unilogin.gui.field.confirmPassword")));
        this.confirmField.setMaxLength(128);
        this.confirmField.setText("");
        this.confirmField.setDrawsBackground(true);
        this.confirmField.setEditableColor(VanillaUiLayout.WHITE);
        this.confirmField.setRenderTextProvider(this::confirmMaskProvider);
        this.addDrawableChild(this.confirmField);
        this.confirmEye = new EyeButton(this.eyeX, this.confirmBoxY, VanillaUiLayout.EYE_SIZE, this.confirmRevealed, revealed -> {
            this.confirmRevealed = revealed;
        });
        this.addDrawableChild(this.confirmEye);

        this.submitButton = ButtonWidget.builder(Text.literal(ClientLang.t(this.registerForm
                        ? "unilogin.gui.button.register" : "unilogin.gui.button.login")), b -> this.onSubmit())
                .dimensions(this.contentX, this.submitY, VanillaUiLayout.CONTENT_W, VanillaUiLayout.BUTTON_H).build();
        this.addDrawableChild(this.submitButton);

        String switchLabel = ClientLang.t("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientLang.t("unilogin.gui.button.disconnect");
        int[] widths = VanillaUiLayout.secondaryWidths(VanillaUiLayout.CONTENT_W, VanillaUiLayout.SECONDARY_GAP,
                this.textRenderer.getWidth(switchLabel) + 16, this.textRenderer.getWidth(disconnectLabel) + 16);
        this.chatButton = ButtonWidget.builder(Text.literal(switchLabel), b -> ClientAuthState.switchToChat())
                .dimensions(this.contentX, this.bottomY, widths[0], VanillaUiLayout.BUTTON_H).build();
        this.chatButton.setTooltip(Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.switchToChat"))));
        this.addDrawableChild(this.chatButton);
        this.disconnectButton = ButtonWidget.builder(Text.literal(disconnectLabel), b -> ClientAuthState.disconnectButton())
                .dimensions(this.contentX + widths[0] + VanillaUiLayout.SECONDARY_GAP, this.bottomY,
                        widths[1], VanillaUiLayout.BUTTON_H).build();
        this.disconnectButton.setTooltip(Tooltip.of(Text.literal(ClientLang.t("unilogin.gui.tooltip.disconnect"))));
        this.addDrawableChild(this.disconnectButton);

        this.passwordField.setFocused(true);
        this.shownForm = ClientAuthState.form;
        this.applyFormState();
        // REMEMBER_PASSWORD_SPEC §3.1: only on a fresh Login screen; fill a matching saved password
        // and tick the checkbox. Never refills after a failed login (same screen, cleared fields),
        // never overwrites user input (a screen is initialized once) and never touches focus.
        if (!this.rememberInitialized) {
            this.rememberInitialized = true;
            if (!this.registerForm) {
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
        if (this.registerForm && !keepConfirm.isEmpty()) {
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
        String out = revealed ? text : "\u2022".repeat(text.length());
        return Text.literal(out).asOrderedText();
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
        if (this.confirmField != null) {
            this.confirmField.setVisible(this.registerForm);
        }
        if (this.confirmEye != null) {
            this.confirmEye.visible = this.registerForm;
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
        ClientAuthState.submit(action, pw, confirm, !register && this.rememberChecked);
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
            // Rebuild with the new form's layout, placeholders and button labels; inputs start empty.
            // The checkbox is Login-only and starts unchecked after a form switch (no refill).
            this.rememberChecked = false;
            this.clearInputOnNextInit = true;
            this.clearAndInit();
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
                this.passwordField.setFocused(true);
            }
        }
        if (this.submitButton != null) {
            boolean pending = ClientAuthState.isPending();
            boolean cooling = System.currentTimeMillis() < ClientAuthState.retryAt;
            this.submitButton.setMessage(Text.literal(pending
                    ? ClientLang.t("unilogin.gui.error.submitting")
                    : ClientLang.t(this.registerForm ? "unilogin.gui.button.register" : "unilogin.gui.button.login")));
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

    /** Bottom status line: Time left + Attempts left on Login and Register, un-bold. */
    private void drawStatusLine(MatrixStack matrices, int y) {
        int seconds = ClientAuthState.remainingSeconds();
        List<Run> runs = new ArrayList<>();
        addNumberRuns(runs, ClientLang.t("unilogin.gui.label.countdown", Map.of("seconds", seconds)),
                seconds, VanillaUiLayout.GRAY);
        if (this.showAttempts) {
            runs.add(new Run("  \u00b7  ", VanillaUiLayout.DARK_GRAY));
            int attempts = Math.max(0, ClientAuthState.remainingAttempts());
            addNumberRuns(runs, ClientLang.t("unilogin.gui.label.remainingAttempts", Map.of("attempts", attempts)),
                    attempts, VanillaUiLayout.GRAY);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.textRenderer.getWidth(r.text);
        }
        int x = this.width / 2 - total / 2;
        for (Run r : runs) {
            this.textRenderer.drawWithShadow(matrices, Text.literal(r.text), (float) x, (float) y, r.color);
            x += this.textRenderer.getWidth(r.text);
        }
    }

    /** Centred single-line helper; shrinks only when wider than the 240 logical content width. */
    private void drawCenteredFit(MatrixStack matrices, String text, int centerX, int y, int color) {
        int w = this.textRenderer.getWidth(text);
        float scale = w > VanillaUiLayout.CONTENT_W ? (float) VanillaUiLayout.CONTENT_W / (float) w : 1.0f;
        if (scale < 1.0f) {
            matrices.push();
            matrices.translate(centerX - w * scale / 2.0f, y, 0.0f);
            matrices.scale(scale, scale, 1.0f);
            this.textRenderer.drawWithShadow(matrices, Text.literal(text), 0.0f, 0.0f, color);
            matrices.pop();
        } else {
            this.textRenderer.drawWithShadow(matrices, Text.literal(text), (float) (centerX - w / 2), (float) y, color);
        }
    }

    private static Map<String, Object> errorArgsWithAttempts() {
        Map<String, Object> args = new LinkedHashMap<>(ClientAuthState.errorArgs == null ? Map.of() : ClientAuthState.errorArgs);
        args.putIfAbsent("attempts", Math.max(0, ClientAuthState.remainingAttempts()));
        return args;
    }

    @Override
    public void renderBackground(MatrixStack matrices) {
        // 1.19.4's vanilla menu dirt background: options_background.png tiled at 0.25 shader colour
        // (the old classic darkened dirt). Never the in-world gradient/blur.
        this.renderBackgroundTexture(matrices);
    }

    @Override
    public void render(MatrixStack matrices, int mouseX, int mouseY, float delta) {
        this.computeLayout();
        // 1.19.4 Screen.render only renders drawables; the vanilla menu background is drawn here.
        this.renderBackground(matrices);
        super.render(matrices, mouseX, mouseY, delta);

        // Placeholders are drawn manually after the widgets render (no native setPlaceholder):
        // grey #808080, no shadow, shown whenever the field is empty (focused or not).
        if (this.passwordField != null && this.passwordField.getText().isEmpty()) {
            this.textRenderer.draw(matrices, Text.literal(ClientLang.t("unilogin.gui.placeholder.password")),
                    (float) (this.contentX + 4), (float) (this.passBoxY + 6), 0xFF808080);
        }
        if (this.registerForm && this.confirmField != null && this.confirmField.getText().isEmpty()) {
            this.textRenderer.draw(matrices, Text.literal(ClientLang.t("unilogin.gui.placeholder.confirmPassword")),
                    (float) (this.contentX + 4), (float) (this.confirmBoxY + 6), 0xFF808080);
        }

        // Heading: only the localized form name, white 1x, non-bold, with shadow.
        String heading = ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form));
        DrawableHelper.drawCenteredTextWithShadow(matrices, this.textRenderer, Text.literal(heading), this.width / 2,
                this.headingY, VanillaUiLayout.WHITE);

        // Labels: white with shadow, left-aligned to the input edge.
        this.textRenderer.drawWithShadow(matrices, Text.literal(ClientLang.t("unilogin.gui.field.password")),
                (float) this.contentX, (float) this.passLabelY, VanillaUiLayout.WHITE);
        if (this.registerForm) {
            this.textRenderer.drawWithShadow(matrices, Text.literal(ClientLang.t("unilogin.gui.field.confirmPassword")),
                    (float) this.contentX, (float) this.confirmLabelY, VanillaUiLayout.WHITE);
        }

        if (!this.registerForm) {
            this.drawRememberBox(matrices, mouseX, mouseY);
        }

        boolean pending = ClientAuthState.isPending();
        String info = null;
        int infoColor = VanillaUiLayout.GRAY;
        if (ClientAuthState.errorKey != null) {
            info = ClientLang.t(ClientViewPolicy.guiErrorKey(ClientAuthState.errorKey), errorArgsWithAttempts());
            infoColor = VanillaUiLayout.RED;
        } else if (ClientAuthState.noticeKey != null && System.currentTimeMillis() < ClientAuthState.noticeUntil) {
            info = ClientLang.t(ClientAuthState.noticeKey, Map.of());
            infoColor = VanillaUiLayout.NOTICE;
        } else if (!ClientAuthState.welcome().isEmpty()) {
            info = ClientAuthState.welcome();
            infoColor = VanillaUiLayout.SUCCESS;
        } else if (pending) {
            info = ClientLang.t("unilogin.gui.notice.waiting");
            infoColor = VanillaUiLayout.NOTICE;
        }
        if (this.registerForm) {
            if (info != null) {
                // Register: info/error occupies the rules row (rules hidden while info is present).
                this.drawCenteredFit(matrices, info, this.width / 2, this.rulesY, infoColor);
            } else {
                String rules = ClientLang.t("unilogin.gui.label.passwordRules", Map.of(
                        "min", ClientAuthState.minLen(), "max", ClientAuthState.maxLen()));
                this.drawCenteredFit(matrices, rules, this.width / 2, this.rulesY, VanillaUiLayout.RULES_GRAY);
            }
        } else if (info != null) {
            // Login: info sits below the remember row (124) and above the primary button (starts y=150).
            this.drawCenteredFit(matrices, info, this.width / 2, this.infoY, infoColor);
        }

        // Bottom status line (below the secondary button row; Time left + Attempts left on Login and Register).
        this.drawStatusLine(matrices, this.statusY);
    }

    /**
     * REMEMBER_PASSWORD_SPEC §4.2: Login-only 10x10 checkbox at (contentX, rememberY): grey #AAAAAA
     * border (white on hover), black interior, gold check (five 2px rectangles), label at
     * boxX+14/rememberY+1 with shadow (#FFFFFF when checked or hovered, else #AAAAAA).
     */
    private void drawRememberBox(MatrixStack matrices, int mouseX, int mouseY) {
        if (this.registerForm || this.textRenderer == null) {
            return;
        }
        int labelWidth = this.textRenderer.getWidth(ClientLang.t("unilogin.gui.checkbox.rememberPassword"));
        boolean hover = RememberBox.hit(mouseX, mouseY, this.contentX, this.rememberY, labelWidth);
        int border = 0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY);
        DrawableHelper.fill(matrices, this.contentX, this.rememberY, this.contentX + RememberBox.SIZE,
                this.rememberY + RememberBox.SIZE, border);
        DrawableHelper.fill(matrices, this.contentX + 1, this.rememberY + 1, this.contentX + RememberBox.SIZE - 1,
                this.rememberY + RememberBox.SIZE - 1, 0xFF000000);
        if (this.rememberChecked) {
            int gold = 0xFF000000 | VanillaUiLayout.GOLD;
            for (int[] r : RememberBox.CHECK_RECTS) {
                DrawableHelper.fill(matrices, this.contentX + r[0], this.rememberY + r[1],
                        this.contentX + r[2], this.rememberY + r[3], gold);
            }
        }
        int labelColor = (this.rememberChecked || hover) ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY;
        this.textRenderer.drawWithShadow(matrices, Text.literal(ClientLang.t("unilogin.gui.checkbox.rememberPassword")),
                (float) (this.contentX + RememberBox.LABEL_DX), (float) (this.rememberY + RememberBox.LABEL_DY), labelColor);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Vanilla widgets (text fields, eye buttons, buttons) get the click first; only an
        // unhandled left click inside the Login-only checkbox hit area toggles the remember state.
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button == 0 && !this.registerForm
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

    /**
     * 20x20 vanilla-grey eye button beside a password field. It uses the real vanilla
     * {@code PressableWidget} grey nine-sliced button texture (normal/hover/disabled states) and
     * overlays a code-drawn eye (light-grey almond outline and pupil; red diagonal slash while
     * hidden). Its {@code getMessage()} / tooltip / narration stay the localized "Show password" /
     * "Hide password" text, while NO label text is drawn. Each field has its own button/state.
     */
    static final class EyeButton extends ButtonWidget {
        private boolean revealed;
        private final Consumer<Boolean> onToggle;

        EyeButton(int x, int y, int size, boolean revealed, Consumer<Boolean> onToggle) {
            super(x, y, size, size, label(revealed), button -> { }, DEFAULT_NARRATION_SUPPLIER);
            this.revealed = revealed;
            this.onToggle = onToggle;
            this.refreshLabel();
        }

        private static Text label(boolean revealed) {
            return Text.literal(ClientLang.t(revealed
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"));
        }

        void setRevealed(boolean revealed) {
            this.revealed = revealed;
            this.refreshLabel();
        }

        boolean isRevealed() {
            return this.revealed;
        }

        private void refreshLabel() {
            Text text = label(this.revealed);
            this.setMessage(text);
            this.setTooltip(Tooltip.of(text));
        }

        @Override
        public void onPress() {
            this.revealed = !this.revealed;
            this.refreshLabel();
            if (this.onToggle != null) {
                this.onToggle.accept(this.revealed);
            }
        }

        @Override
        public void renderButton(MatrixStack matrices, int mouseX, int mouseY, float delta) {
            // Draw the real vanilla grey button (nine-sliced WIDGETS_TEXTURE, hover/disabled aware)
            // with an empty message so no label is drawn; getMessage()/tooltip stay intact.
            Text saved = this.getMessage();
            this.setMessage(Text.empty());
            try {
                super.renderButton(matrices, mouseX, mouseY, delta);
            } finally {
                this.setMessage(saved);
            }
            drawEye(matrices, this.getX(), this.getY(), this.revealed);
        }

        /** Code-drawn eye (light grey) / slashed eye (red slash) inside the vanilla grey button. */
        private static void drawEye(MatrixStack matrices, int x, int y, boolean shown) {
            int col = 0xFFD8D8D8;
            DrawableHelper.fill(matrices, x + 5, y + 7, x + 15, y + 8, col);
            DrawableHelper.fill(matrices, x + 3, y + 8, x + 5, y + 9, col);
            DrawableHelper.fill(matrices, x + 15, y + 8, x + 17, y + 9, col);
            DrawableHelper.fill(matrices, x + 3, y + 11, x + 5, y + 12, col);
            DrawableHelper.fill(matrices, x + 15, y + 11, x + 17, y + 12, col);
            DrawableHelper.fill(matrices, x + 5, y + 12, x + 15, y + 13, col);
            DrawableHelper.fill(matrices, x + 9, y + 8, x + 11, y + 12, shown ? 0xFFFFFFFF : 0xFFB0B0B0);
            if (!shown) {
                for (int i = 3; i <= 16; i++) {
                    DrawableHelper.fill(matrices, x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF5555);
                }
            }
        }
    }
}
