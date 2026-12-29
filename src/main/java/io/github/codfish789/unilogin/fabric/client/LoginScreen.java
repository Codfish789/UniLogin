package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.TextAlignment;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Modal authentication GUI (LOGIN / REGISTER) in unified <b>vanilla UI style v2</b> (2026-12-27):
 * native dirt menu background ({@code extractMenuBackground}), plain white 1x non-bold form-name
 * heading with shadow, white labels, vanilla-bordered EditBoxes with #808080 placeholders,
 * 20x20 vanilla grey eye buttons (light-grey eye, red slash when hidden), vanilla grey buttons
 * (primary 240x20, measured secondary widths), and a bottom status line (Time left; Login also
 * shows Attempts left with grey labels / gold numbers / dark-grey dot). No dark scrim, card,
 * gradient skin or custom hex colours.
 *
 * <p>Behavior is unchanged: the server stays authoritative for every decision; Esc cannot close
 * the screen; the only exits are the explicit switch-to-chat button, Disconnect, authentication
 * success, MODE_STATE(guiOpen=0), KICK or connection loss; independent per-field eye toggles;
 * Enter submit / Tab field cycling; error clears inputs; rebuildWidgets/onServerForm; close
 * clears password state. The only persisted data is the optional obfuscated remember-password
 * record, written only after a ticked successful GUI login; the LOGIN form autofills a matching
 * record into the password field (with the checkbox ticked) but never auto-submits.
 */
public final class LoginScreen extends Screen {
    /** Real vanilla dirt block texture (tiled); the 26.4.1 MENU_BACKGROUND textures are only
     * 16x16 black alpha=64 darkeners, not dirt. */
    private static final Identifier DIRT_BACKGROUND = Identifier.withDefaultNamespace("textures/block/dirt.png");

    private EditBox passwordField;
    private EditBox confirmField;
    private Button passwordEye;
    private Button confirmEye;
    private Button submitButton;
    private Button chatButton;
    private Button disconnectButton;
    private boolean passwordRevealed;
    private boolean confirmRevealed;
    /** REMEMBER_PASSWORD: LOGIN form only; toggled by clicking the checkbox row, ticked by autofill. */
    private boolean rememberChecked;
    /** REMEMBER_PASSWORD §3.1: autofill runs only on the first init() of this screen instance; resize/rebuild never refill. */
    private boolean rememberInitialized;
    private boolean allowClose;
    private int shownForm;

    // Layout in logical pixels (427x240 reference canvas, vertically centred on taller canvases).
    private int top;
    private int contentX;
    private int eyeX;
    private int headingY;
    private int welcomeY;
    private int label1Y;
    private int input1Y;
    private int label2Y;
    private int input2Y;
    private int rulesY;
    private int rememberY;
    private int infoY;
    private int submitY;
    private int bottomY;
    private int statusY;
    private boolean registerLayout;

    public LoginScreen() {
        super(Component.literal(ClientLang.t("unilogin.gui.title")));
        this.shownForm = ClientAuthState.form;
    }

    /** The screen title (used by narration/harness) is the current form name, not the product name. */
    @Override
    public Component getTitle() {
        return Component.literal(ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)));
    }

    private boolean isRegister() {
        return ClientAuthState.form == ProtocolConstants.FORM_REGISTER;
    }

    /** Computes the vanilla v2 layout that always fits the current logical screen height. */
    private void computeLayout() {
        this.registerLayout = isRegister();
        this.top = Math.max(0, (this.height - VanillaUiLayout.REF_H) / 2);
        this.contentX = Math.round((this.width - VanillaUiLayout.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + VanillaUiLayout.INPUT_W + VanillaUiLayout.EYE_GAP;
        this.headingY = this.top + VanillaUiLayout.HEADING_Y;
        this.welcomeY = this.headingY + 14;
        this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;
        if (this.registerLayout) {
            this.label1Y = this.top + VanillaUiLayout.REG_LABEL1_Y;
            this.input1Y = this.top + VanillaUiLayout.REG_INPUT1_Y;
            this.label2Y = this.top + VanillaUiLayout.REG_LABEL2_Y;
            this.input2Y = this.top + VanillaUiLayout.REG_INPUT2_Y;
            this.rulesY = this.top + VanillaUiLayout.REG_RULES_Y;
            this.infoY = this.rulesY;
            this.submitY = this.top + VanillaUiLayout.REG_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.REG_SECONDARY_Y;
        } else {
            this.label1Y = this.top + VanillaUiLayout.LOGIN_LABEL_Y;
            this.input1Y = this.top + VanillaUiLayout.LOGIN_INPUT_Y;
            this.label2Y = 0;
            this.input2Y = 0;
            this.rulesY = 0;
            this.infoY = this.top + VanillaUiLayout.LOGIN_INFO_Y;
            this.submitY = this.top + VanillaUiLayout.LOGIN_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.LOGIN_SECONDARY_Y;
        }
        this.statusY = this.top + VanillaUiLayout.STATUS_Y;
    }

    @Override
    protected void init() {
        // Window resize / GUI-scale change re-enters init(): keep typed/autofilled text. A form
        // switch clears the old fields in tick() before rebuildWidgets(), so it still starts empty.
        String keepPassword = this.passwordField == null ? "" : this.passwordField.getValue();
        String keepConfirm = this.confirmField == null ? "" : this.confirmField.getValue();
        this.computeLayout();
        this.passwordRevealed = false;
        this.confirmRevealed = false;

        String placeholder1 = ClientLang.t("unilogin.gui.placeholder.password");
        this.passwordField = new EditBox(this.font, this.contentX, this.input1Y,
                VanillaUiLayout.INPUT_W, VanillaUiLayout.BUTTON_H, Component.literal(placeholder1));
        this.passwordField.setBordered(true);
        // 26.4.1 EditBox text colors are ARGB: opaque white is required, a bare RGB 0xFFFFFF is alpha 0 (invisible).
        this.passwordField.setTextColor(0xFFFFFFFF);
        this.passwordField.setMaxLength(128);
        this.passwordField.setValue("");
        this.passwordField.addFormatter(this::maskProvider);
        this.addRenderableWidget(this.passwordField);
        this.passwordEye = eyeButton(this.eyeX, this.input1Y, false);
        this.addRenderableWidget(this.passwordEye);

        String placeholder2 = ClientLang.t("unilogin.gui.placeholder.confirmPassword");
        this.confirmField = new EditBox(this.font, this.contentX, this.input2Y,
                VanillaUiLayout.INPUT_W, VanillaUiLayout.BUTTON_H, Component.literal(placeholder2));
        this.confirmField.setBordered(true);
        // Opaque ARGB white for the EditBox text (see passwordField above).
        this.confirmField.setTextColor(0xFFFFFFFF);
        this.confirmField.setMaxLength(128);
        this.confirmField.setValue("");
        this.confirmField.addFormatter(this::confirmMaskProvider);
        this.addRenderableWidget(this.confirmField);
        this.confirmEye = eyeButton(this.eyeX, this.input2Y, true);
        this.addRenderableWidget(this.confirmEye);
        // Restore the input captured before the rebuild (empty on first init and form switch).
        if (!keepPassword.isEmpty()) {
            this.passwordField.setValue(keepPassword);
            this.passwordField.moveCursorToEnd(false);
        }
        if (!keepConfirm.isEmpty()) {
            this.confirmField.setValue(keepConfirm);
            this.confirmField.moveCursorToEnd(false);
        }

        String submitLabel = ClientLang.t(this.registerLayout
                ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = Button.builder(Component.literal(submitLabel), b -> this.onSubmit())
                .bounds(this.contentX, this.submitY, VanillaUiLayout.CONTENT_W, VanillaUiLayout.BUTTON_H).build();
        this.addRenderableWidget(this.submitButton);

        String switchLabel = ClientLang.t("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientLang.t("unilogin.gui.button.disconnect");
        int[] widths = VanillaUiLayout.secondaryWidths(VanillaUiLayout.CONTENT_W, VanillaUiLayout.SECONDARY_GAP,
                this.font.width(switchLabel) + 16, this.font.width(disconnectLabel) + 16);
        this.chatButton = Button.builder(Component.literal(switchLabel), b -> ClientAuthState.switchToChat())
                .bounds(this.contentX, this.bottomY, widths[0], VanillaUiLayout.BUTTON_H).build();
        this.chatButton.setTooltip(Tooltip.create(Component.literal(ClientLang.t("unilogin.gui.tooltip.switchToChat"))));
        this.addRenderableWidget(this.chatButton);

        this.disconnectButton = Button.builder(Component.literal(disconnectLabel), b -> ClientAuthState.disconnectButton())
                .bounds(this.contentX + widths[0] + VanillaUiLayout.SECONDARY_GAP, this.bottomY,
                        widths[1], VanillaUiLayout.BUTTON_H).build();
        this.disconnectButton.setTooltip(Tooltip.create(Component.literal(ClientLang.t("unilogin.gui.tooltip.disconnect"))));
        this.addRenderableWidget(this.disconnectButton);

        this.passwordField.setFocused(true);
        this.shownForm = ClientAuthState.form;
        this.applyFormState();

        // REMEMBER_PASSWORD §3.1: autofill is once per screen instance. The first init() of a LOGIN
        // form looks up a matching record, fills the password, ticks the checkbox and consumes the
        // pending clear-input flag (set by REAUTH / /login gui / a fresh Challenge; without consuming
        // it the next tick would wipe the just-filled field). Every later init() (window resize,
        // rebuildWidgets, form change) must never look up or refill: the user may have edited the
        // field, and a non-invalid-password failure keeps the record but must not auto-fill it
        // again. A Register init never autofills and always clears the checkbox; a non-first LOGIN
        // init keeps the user's current checkbox state (resize does not reset it), so switching
        // Login -> Register -> Login stays unchecked and empty. init() rebuilds fresh (empty)
        // fields, nothing is ever auto-submitted, and focus stays on the password field.
        boolean firstInit = !this.rememberInitialized;
        this.rememberInitialized = true;
        if (this.registerLayout) {
            this.rememberChecked = false;
        } else if (firstInit) {
            this.rememberChecked = false;
            if (!ClientAuthState.isAutofillSuppressed()) {
                String saved = ClientConfig.rememberedPasswordFor(ClientAuthState.currentServerKey(),
                        ClientAuthState.rememberUsername());
                if (saved != null && !saved.isEmpty()) {
                    this.passwordField.setValue(saved);
                    this.rememberChecked = true;
                    ClientAuthState.consumeClearInput();
                }
            }
        }
    }

    private Button eyeButton(int x, int y, boolean confirm) {
        Button button = Button.builder(Component.empty(), b -> this.toggleVisibility(confirm))
                .bounds(x, y, VanillaUiLayout.EYE_SIZE, VanillaUiLayout.EYE_SIZE)
                .tooltip(Tooltip.create(Component.literal(eyeLabel(confirm)))).build();
        return button;
    }

    private String eyeLabel(boolean confirm) {
        boolean revealed = confirm ? this.confirmRevealed : this.passwordRevealed;
        return ClientLang.t(revealed ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword");
    }

    /** Each password box toggles independently; the eye glyph is drawn over a vanilla grey button. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.confirmRevealed = !this.confirmRevealed;
            if (this.confirmEye != null) {
                this.confirmEye.setTooltip(Tooltip.create(Component.literal(eyeLabel(true))));
            }
        } else {
            this.passwordRevealed = !this.passwordRevealed;
            if (this.passwordEye != null) {
                this.passwordEye.setTooltip(Tooltip.create(Component.literal(eyeLabel(false))));
            }
        }
    }

    private FormattedCharSequence maskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.passwordRevealed);
    }

    private FormattedCharSequence confirmMaskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.confirmRevealed);
    }

    private static FormattedCharSequence maskedText(String text, boolean revealed) {
        String out = revealed ? text : "\u2022".repeat(text.length());
        return Component.literal(out).getVisualOrderText();
    }

    private void resetRevealState() {
        this.passwordRevealed = false;
        this.confirmRevealed = false;
        if (this.passwordEye != null) {
            this.passwordEye.setTooltip(Tooltip.create(Component.literal(eyeLabel(false))));
        }
        if (this.confirmEye != null) {
            this.confirmEye.setTooltip(Tooltip.create(Component.literal(eyeLabel(true))));
        }
    }

    private void applyFormState() {
        boolean register = isRegister();
        if (this.confirmField != null) {
            this.confirmField.setVisible(register);
        }
        if (this.confirmEye != null) {
            this.confirmEye.setVisible(register);
        }
    }

    private void onSubmit() {
        if (this.passwordField == null) {
            return;
        }
        boolean register = isRegister();
        String pw = this.passwordField.getValue();
        String confirm = register && this.confirmField != null ? this.confirmField.getValue() : "";
        int action = register ? ProtocolConstants.ACTION_REGISTER : ProtocolConstants.ACTION_LOGIN;
        ClientAuthState.submit(action, pw, confirm, !register && this.rememberChecked);
        // Password material never lingers in the widgets after a submit attempt or local rejection.
        this.passwordField.setValue("");
        if (this.confirmField != null) {
            this.confirmField.setValue("");
        }
        this.passwordField.setFocused(true);
        ClientAuthState.consumeClearInput();
    }

    /**
     * REMEMBER_PASSWORD §4.2: only the checkbox row toggles; every other click (password/confirm
     * fields, eye buttons, primary/secondary buttons) is handed to super unchanged. The checkbox is
     * pure drawing + hit-testing, never a focusable widget, so Tab/Enter/Esc and field focus stay
     * exactly as before. Register ignores the hit area completely.
     */
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!isRegister() && event.isLeftMouse() && this.isRememberHit(event.x(), event.y())) {
            this.rememberChecked = !this.rememberChecked;
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private boolean isRememberHit(double mouseX, double mouseY) {
        if (isRegister() || this.font == null) {
            return false;
        }
        String label = ClientLang.t("unilogin.gui.checkbox.rememberPassword");
        return VanillaUiLayout.rememberHit(mouseX, mouseY, this.contentX, this.rememberY, this.font.width(label));
    }

    private boolean isRememberHovered() {
        if (isRegister() || this.minecraft == null || this.minecraft.mouseHandler == null) {
            return false;
        }
        try {
            return this.isRememberHit(
                    this.minecraft.mouseHandler.getScaledXPos(this.minecraft.getWindow()),
                    this.minecraft.mouseHandler.getScaledYPos(this.minecraft.getWindow()));
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientAuthState.authenticated || ClientAuthState.kickPending || ClientAuthState.incompatible || !ClientAuthState.helloSent) {
            this.forceClose();
            return;
        }
        if (ClientAuthState.form != this.shownForm) {
            // form changed while open (e.g. NOT_REGISTERED / rotated challenge): rebuild for the
            // new form's vanilla v2 layout; inputs are cleared exactly as before.
            this.shownForm = ClientAuthState.form;
            if (this.passwordField != null) {
                this.passwordField.setValue("");
            }
            if (this.confirmField != null) {
                this.confirmField.setValue("");
            }
            this.resetRevealState();
            this.rebuildWidgets();
            return;
        }
        if (ClientAuthState.clearInputRequested) {
            ClientAuthState.consumeClearInput();
            if (this.passwordField != null) {
                this.passwordField.setValue("");
            }
            if (this.confirmField != null) {
                this.confirmField.setValue("");
            }
            if (this.passwordField != null) {
                this.passwordField.setFocused(true);
            }
        }
        if (this.submitButton != null) {
            boolean register = isRegister();
            boolean pending = ClientAuthState.isPending();
            boolean cooling = System.currentTimeMillis() < ClientAuthState.retryAt;
            this.submitButton.setMessage(Component.literal(pending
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
                // Switching to chat while a submit is in flight would abandon the matching AuthResult;
                // keep the button disabled until the request resolves.
                this.chatButton.active = !pending;
            }
        }
    }

    private static Component colored(String text, int color) {
        return Component.literal(text).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color)));
    }

    /**
     * 26.4.1 uses the "extract" GUI pipeline: screen text is submitted through the extractor's
     * ActiveTextCollector ({@code context.textRenderer()}), exactly like vanilla screens
     * (DeathScreen/Button). Direct context.text(...) calls are not collected into the frame.
     */
    private void drawCentered(ActiveTextCollector tr, String text, int y, int color) {
        tr.accept(TextAlignment.CENTER, this.width / 2, y, colored(text, color));
    }

    /** Centred single-line helper; trims only when wider than the 240 logical content width. */
    private void drawCenteredFit(ActiveTextCollector tr, String text, int y, int color) {
        int w = this.font.width(text);
        if (w > VanillaUiLayout.CONTENT_W) {
            // Shrink to fit the 240 logical content width on one line instead of truncating.
            // ActiveTextCollector.Parameters.withScale scales around the origin (which pushes the
            // line off-centre); withPose lets us scale about the top-centre anchor so the line
            // stays centred at the same top y: translate(cx,y) * scale(s) * translate(-cx,-y).
            float scale = (float) VanillaUiLayout.CONTENT_W / (float) w;
            float cx = this.width / 2.0f;
            Matrix3x2f m = new Matrix3x2f().translate(cx, y).scale(scale).translate(-cx, -y);
            tr.accept(TextAlignment.CENTER, this.width / 2, y, tr.defaultParameters().withPose(m),
                    colored(text, color));
        } else {
            this.drawCentered(tr, text, y, color);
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

    /** Bottom status line: Time left + Attempts left on Login and Register, non-bold. */
    private void drawStatusLine(ActiveTextCollector tr, int y) {
        int seconds = ClientAuthState.remainingSeconds();
        List<Run> runs = new ArrayList<>();
        addNumberRuns(runs, ClientLang.t("unilogin.gui.label.countdown", Map.of("seconds", seconds)),
                seconds, VanillaUiLayout.GRAY);
        if (ClientViewPolicy.showAttempts(ClientAuthState.form, ClientAuthState.remainingAttempts())) {
            runs.add(new Run("  \u00b7  ", VanillaUiLayout.DARK_GRAY));
            int attempts = Math.max(0, ClientAuthState.remainingAttempts());
            addNumberRuns(runs, ClientLang.t("unilogin.gui.label.remainingAttempts", Map.of("attempts", attempts)),
                    attempts, VanillaUiLayout.GRAY);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.font.width(r.text);
        }
        int x = this.width / 2 - total / 2;
        for (Run r : runs) {
            tr.accept(x, y, colored(r.text, r.color));
            x += this.font.width(r.text);
        }
    }

    /** Code-drawn 20x20 eye inside the vanilla grey button: light grey; red slash when hidden. */
    private static void drawEye(GuiGraphicsExtractor context, int x, int y, boolean revealed) {
        int col = 0xFFD8D8D8;
        context.fill(x + 5, y + 7, x + 15, y + 8, col);
        context.fill(x + 3, y + 8, x + 5, y + 9, col);
        context.fill(x + 15, y + 8, x + 17, y + 9, col);
        context.fill(x + 3, y + 11, x + 5, y + 12, col);
        context.fill(x + 15, y + 11, x + 17, y + 12, col);
        context.fill(x + 5, y + 12, x + 15, y + 13, col);
        context.fill(x + 9, y + 8, x + 11, y + 12, revealed ? 0xFFFFFFFF : 0xFFB0B0B0);
        if (!revealed) {
            for (int i = 3; i <= 16; i++) {
                context.fill(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF5555);
            }
        }
    }

    /**
     * Always draw the real vanilla menu dirt texture as the background. The default
     * Screen.extractBackground would draw the darker in-world gradient while a world is loaded;
     * the approved v2 sample uses the actual dirt menu texture (MENU_BACKGROUND).
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
        // Vanilla dirt menu texture, tiled, plus the classic 75% black overlay (0xC0000000) that
        // mimics the old menu shader. Approved v2 sample: visible brown tiling, not near-black.
        extractMenuBackgroundTexture(context, DIRT_BACKGROUND, 0, 0, 0.0f, 0.0f, this.width, this.height);
        context.fill(0, 0, this.width, this.height, 0xC0000000);
    }
    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        this.computeLayout();
        super.extractRenderState(context);
        ActiveTextCollector tr = context.textRenderer();

        // Heading: only the localized form name, white 1x, non-bold, with shadow.
        this.drawCentered(tr, ClientLang.t(ClientViewPolicy.headingKey(ClientAuthState.form)),
                this.headingY, VanillaUiLayout.WHITE);
        if (!ClientAuthState.welcome().isEmpty()) {
            // Scale long server announcements down to the content width instead of clipping them.
            this.drawCenteredFit(tr, ClientAuthState.welcome(), this.welcomeY, VanillaUiLayout.SUCCESS);
        }

        // Labels: white with shadow, left-aligned to the input edge.
        tr.accept(TextAlignment.LEFT, this.contentX, this.label1Y,
                colored(ClientLang.t("unilogin.gui.field.password"), VanillaUiLayout.WHITE));
        if (this.registerLayout) {
            tr.accept(TextAlignment.LEFT, this.contentX, this.label2Y,
                    colored(ClientLang.t("unilogin.gui.field.confirmPassword"), VanillaUiLayout.WHITE));
        }

        // Manual grey placeholders (#808080, no shadow) drawn after the field widgets: shown only
        // while the field is empty (focused or not) and never appended after typed text. Native
        // setHint/setSuggestion were removed because Mojmap suggestion becomes a suffix when typing.
        if (this.passwordField != null && this.passwordField.getValue().isEmpty()) {
            tr.accept(this.contentX + 4, this.input1Y + 6,
                    colored(ClientLang.t("unilogin.gui.placeholder.password"), VanillaUiLayout.HINT));
        }
        if (this.registerLayout && this.confirmField != null && this.confirmField.getValue().isEmpty()) {
            tr.accept(this.contentX + 4, this.input2Y + 6,
                    colored(ClientLang.t("unilogin.gui.placeholder.confirmPassword"), VanillaUiLayout.HINT));
        }

        // REMEMBER_PASSWORD §4.2: remember-password checkbox (LOGIN form only; 10x10 vanilla box,
        // gold 5-rect tick when checked, shadowed label at boxX+14/rememberY+1, hover = white).
        // The whole row (box + label + 4px pad) is the hit area; Register never draws it.
        if (!this.registerLayout) {
            boolean rememberHover = this.isRememberHovered();
            int boxColor = 0xFF000000 | (rememberHover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY);
            context.fill(this.contentX, this.rememberY, this.contentX + 10, this.rememberY + 10, boxColor);
            context.fill(this.contentX + 1, this.rememberY + 1, this.contentX + 9, this.rememberY + 9, 0xFF000000);
            if (this.rememberChecked) {
                int tick = 0xFF000000 | VanillaUiLayout.GOLD;
                context.fill(this.contentX + 2, this.rememberY + 5, this.contentX + 4, this.rememberY + 7, tick);
                context.fill(this.contentX + 3, this.rememberY + 6, this.contentX + 5, this.rememberY + 8, tick);
                context.fill(this.contentX + 5, this.rememberY + 4, this.contentX + 7, this.rememberY + 6, tick);
                context.fill(this.contentX + 6, this.rememberY + 3, this.contentX + 8, this.rememberY + 5, tick);
                context.fill(this.contentX + 7, this.rememberY + 2, this.contentX + 9, this.rememberY + 4, tick);
            }
            tr.accept(TextAlignment.LEFT, this.contentX + 14, this.rememberY + 1,
                    colored(ClientLang.t("unilogin.gui.checkbox.rememberPassword"),
                            this.rememberChecked || rememberHover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY));
        }

        String info = null;
        int infoColor = VanillaUiLayout.RED;
        if (ClientAuthState.errorKey != null) {
            info = ClientLang.t(ClientViewPolicy.guiErrorKey(ClientAuthState.errorKey), ClientAuthState.errorArgs);
            infoColor = VanillaUiLayout.RED;
        } else if (ClientAuthState.noticeKey != null && System.currentTimeMillis() < ClientAuthState.noticeUntil) {
            info = ClientLang.t(ClientAuthState.noticeKey, Map.of());
            infoColor = VanillaUiLayout.NOTICE;
        }
        if (this.registerLayout) {
            if (info != null) {
                // Register: info/error occupies the rules row (rules hidden while info is present).
                this.drawCenteredFit(tr, info, this.rulesY, infoColor);
            } else {
                String rules = ClientLang.t("unilogin.gui.label.passwordRules",
                        Map.of("min", ClientAuthState.minLen(), "max", ClientAuthState.maxLen()));
                this.drawCenteredFit(tr, rules, this.rulesY, VanillaUiLayout.RULES_GRAY);
            }
        } else if (info != null) {
            // Login: info sits between the remember row (124..134) and primary button (starts y=150).
            this.drawCenteredFit(tr, info, this.infoY, infoColor);
        }


        // Bottom status line (below the secondary button row; Time left + Attempts left on Login and Register).
        this.drawStatusLine(tr, this.statusY);

        // Eye icons drawn on top of their 20x20 vanilla grey buttons (code-drawn, never text).
        if (this.passwordEye != null) {
            drawEye(context, this.eyeX, this.input1Y, this.passwordRevealed);
        }
        if (this.registerLayout && this.confirmEye != null) {
            drawEye(context, this.eyeX, this.input2Y, this.confirmRevealed);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        if (input.isEscape()) {
            return true; // modal: Esc never closes the authentication GUI
        }
        if (input.isConfirmation()) {
            this.onSubmit();
            return true;
        }
        if (input.isCycleFocus() && isRegister()
                && this.passwordField != null && this.confirmField != null) {
            boolean toConfirm = this.passwordField.isFocused();
            this.passwordField.setFocused(!toConfirm);
            this.confirmField.setFocused(toConfirm);
            return true;
        }
        return super.keyPressed(input);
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
            this.passwordField.setValue("");
        }
        if (this.confirmField != null) {
            this.confirmField.setValue("");
        }
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        }
    }

    @Override
    public void removed() {
        if (this.passwordField != null) {
            this.passwordField.setValue("");
        }
        if (this.confirmField != null) {
            this.confirmField.setValue("");
        }
        super.removed();
    }
}
