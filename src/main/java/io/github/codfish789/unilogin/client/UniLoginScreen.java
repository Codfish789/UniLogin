package io.github.codfish789.unilogin.client;

import java.util.function.Consumer;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import org.lwjgl.glfw.GLFW;

/**
 * Modal authentication GUI (LOGIN / REGISTER), UX_STANDARD.md §2. It is a thin view over
 * {@link ClientState}: the server is authoritative for every decision. Esc cannot close the screen;
 * the only exits are the explicit switch-to-chat button, Disconnect, authentication success, kick or
 * connection loss. Password inputs live only in the edit boxes and are cleared on submit/close;
 * nothing is persisted.
 *
 * <ul>
 *   <li>heading is the localized form name (Register / Login), no product name or subtitle;</li>
 *   <li>each password field has its own small eye icon button right next to it (no text on the
 *       button; tooltip/message carry the localized Show/Hide password label);</li>
 *   <li>Time left (overall authDeadline) and Attempts left (server-provided, LOGIN form only) sit
 *       directly below the input rows and above the action buttons;</li>
 *   <li>layout is computed from the logical height: 854x480 at gui scale 2 (427x240 logical) fits
 *       every control on screen; tall windows get the airy AuthMe-style layout.</li>
 * </ul>
 */
public final class UniLoginScreen extends Screen {
    private static final int FIELD_W = 220;
    private static final int EYE_GAP = 2;

    private EditBox passwordBox;
    private EditBox confirmBox;
    private EyeButton passwordEye;
    private EyeButton confirmEye;
    private Button submitButton;
    private Button chatButton;
    private Button disconnectButton;
    private boolean passwordRevealed;
    private boolean confirmRevealed;
    private int shownForm;
    private String inlineError;
    private String inlineNotice;

    // Adaptive layout (computed in init from this.width / this.height).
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

    public UniLoginScreen() {
        super(Component.literal(ClientState.text("unilogin.gui.title")));
        this.shownForm = ClientState.form;
    }

    /** The screen title (narration) is the current form name, never the product name. */
    @Override
    public Component getTitle() {
        return Component.literal(ClientState.text(ClientViewPolicy.headingKey(ClientState.form)));
    }

    private static int minLen() {
        return ClientState.challenge == null ? 6 : ClientState.challenge.minPasswordLength;
    }

    private static int maxLen() {
        return ClientState.challenge == null ? 64 : ClientState.challenge.maxPasswordLength;
    }

    private void computeLayout() {
        int h = this.height;
        this.layoutFieldW = Math.min(FIELD_W, Math.max(120, this.width - 24));
        this.layoutWidgetH = h >= 240 ? 20 : Math.max(12, (int) Math.round(20 * Math.max(0.55, h / 240.0)));
        this.layoutEyeSize = this.layoutWidgetH;
        this.layoutInputW = Math.max(60, this.layoutFieldW - this.layoutEyeSize - EYE_GAP);
        if (h >= 300) {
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

        this.passwordBox = new EditBox(this.font, left, passwordY, this.layoutInputW, this.layoutWidgetH,
                Component.literal(ClientState.text("unilogin.gui.placeholder.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(true);
        this.passwordBox.setValue("");
        this.passwordBox.setFormatter(this::maskProvider);
        this.addRenderableWidget(this.passwordBox);
        this.passwordEye = new EyeButton(eyeX, passwordY + eyeYOffset, this.layoutEyeSize, false,
                revealed -> this.passwordRevealed = revealed);
        this.addRenderableWidget(this.passwordEye);

        this.confirmBox = new EditBox(this.font, left, confirmY, this.layoutInputW, this.layoutWidgetH,
                Component.literal(ClientState.text("unilogin.gui.placeholder.confirmPassword")));
        this.confirmBox.setMaxLength(128);
        this.confirmBox.setBordered(true);
        this.confirmBox.setValue("");
        this.confirmBox.setFormatter(this::confirmMaskProvider);
        this.addRenderableWidget(this.confirmBox);
        this.confirmEye = new EyeButton(eyeX, confirmY + eyeYOffset, this.layoutEyeSize, false,
                revealed -> this.confirmRevealed = revealed);
        this.addRenderableWidget(this.confirmEye);

        this.submitButton = Button.builder(Component.literal(ClientState.text("unilogin.gui.button.login")),
                b -> this.onSubmit()).bounds(left, submitY, this.layoutFieldW, this.layoutWidgetH).build();
        this.addRenderableWidget(this.submitButton);

        this.chatButton = Button.builder(Component.literal(ClientState.text("unilogin.gui.button.switchToChat")),
                b -> ClientState.switchToChat()).bounds(left, chatY, this.layoutFieldW, this.layoutWidgetH).build();
        this.chatButton.setTooltip(Tooltip.create(Component.literal(
                ClientState.text("unilogin.gui.tooltip.switchToChat"))));
        this.addRenderableWidget(this.chatButton);

        this.disconnectButton = Button.builder(Component.literal(ClientState.text("unilogin.gui.button.disconnect")),
                b -> ClientState.disconnectFromServer()).bounds(left, disconnectY, this.layoutFieldW,
                this.layoutWidgetH).build();
        this.disconnectButton.setTooltip(Tooltip.create(Component.literal(
                ClientState.text("unilogin.gui.tooltip.disconnect"))));
        this.addRenderableWidget(this.disconnectButton);

        this.setInitialFocus(this.passwordBox);
        this.shownForm = ClientState.form;
        this.applyFormState();
    }

    private FormattedCharSequence maskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.passwordRevealed);
    }

    private FormattedCharSequence confirmMaskProvider(String text, int firstCharacterIndex) {
        return maskedText(text, this.confirmRevealed);
    }

    private static FormattedCharSequence maskedText(String text, boolean revealed) {
        String out = revealed ? text : "\u2022".repeat(text.length());
        return FormattedCharSequence.forward(out, Style.EMPTY);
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
        boolean register = ClientState.form == Protocol.FORM_REGISTER;
        if (this.confirmBox != null) {
            this.confirmBox.setVisible(register);
            this.confirmBox.active = register;
        }
        if (this.confirmEye != null) {
            this.confirmEye.visible = register;
        }
    }

    private void clearInputs() {
        if (this.passwordBox != null) {
            this.passwordBox.setValue("");
        }
        if (this.confirmBox != null) {
            this.confirmBox.setValue("");
        }
    }

    private void onSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        boolean register = ClientState.form == Protocol.FORM_REGISTER;
        String pw = this.passwordBox.getValue();
        String confirm = register && this.confirmBox != null ? this.confirmBox.getValue() : "";
        String failure = ClientState.submit(register, pw, confirm);
        if (failure != null) {
            // Local validation only (empty/mismatch/too long): never consumes a server attempt.
            this.inlineError = ClientState.text(failure, "min", minLen(), "max", maxLen(),
                    "attempts", Math.max(0, ClientState.remainingAttempts), "limit", 3);
            this.inlineNotice = null;
        } else {
            this.inlineError = null;
            this.inlineNotice = null;
        }
        // Password material never lingers in the widgets after a submit attempt or local rejection.
        clearInputs();
        if (this.passwordBox != null) {
            this.setInitialFocus(this.passwordBox);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientState.phase == ClientState.Phase.AUTHENTICATED || ClientState.phase == ClientState.Phase.DISCONNECTED
                || ClientState.phase == ClientState.Phase.INCOMPATIBLE || ClientState.challenge == null) {
            this.forceClose();
            return;
        }
        if (ClientState.form != this.shownForm) {
            this.shownForm = ClientState.form;
            clearInputs();
            this.resetRevealState();
            this.inlineError = null;
            this.applyFormState();
            if (this.passwordBox != null) {
                this.setInitialFocus(this.passwordBox);
            }
        }
        if (ClientState.errorKey != null) {
            String key = ClientState.errorKey;
            ClientState.errorKey = null;
            this.inlineError = ClientState.text(key, "min", minLen(), "max", maxLen(),
                    "attempts", Math.max(0, ClientState.remainingAttempts), "limit", 3);
            this.inlineNotice = null;
            clearInputs();
        }
        if (ClientState.noticeKey != null) {
            String key = ClientState.noticeKey;
            ClientState.noticeKey = null;
            this.inlineNotice = ClientState.text(key);
            this.inlineError = null;
        }
        if (this.submitButton != null) {
            boolean register = ClientState.form == Protocol.FORM_REGISTER;
            boolean pending = ClientState.isPending();
            boolean cooling = System.currentTimeMillis() < ClientState.retryUntil;
            boolean expired = ClientState.countdownSeconds() <= 0;
            this.submitButton.setMessage(Component.literal(ClientState.text(pending
                    ? "unilogin.gui.error.submitting"
                    : (register ? "unilogin.gui.button.register" : "unilogin.gui.button.login"))));
            this.submitButton.active = !pending && !cooling && !expired;
            if (this.passwordEye != null) {
                this.passwordEye.active = !pending;
            }
            if (this.confirmEye != null) {
                this.confirmEye.active = !pending;
            }
        }
    }

    private void drawCenteredTrimmed(GuiGraphics g, String text, int y, int color) {
        int maxW = Math.max(40, this.width - 16);
        String out = this.font.width(text) > maxW ? this.font.plainSubstrByWidth(text, maxW) : text;
        g.drawCenteredString(this.font, Component.literal(out), this.width / 2, y, color);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Dark backdrop, then the modal text, then widgets (labels never overlap controls; long
        // informational lines sit beneath the buttons in z-order like the reference screen).
        this.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(0, 0, this.width, this.height, 0xD0101018);
        int cx = this.width / 2;
        boolean register = ClientState.form == Protocol.FORM_REGISTER;

        // Heading only: form name (Register / Login). No product title, no "first time" subtitle.
        drawCenteredTrimmed(g, ClientState.text(ClientViewPolicy.headingKey(ClientState.form)), this.titleY, 0xFFFFFFFF);
        if (ClientState.serverWelcome != null && !ClientState.serverWelcome.isEmpty()) {
            drawCenteredTrimmed(g, ClientState.serverWelcome, this.welcomeY, 0xFF9AE6A0);
        }
        String error = this.inlineError;
        int errorColor = 0xFFFF6060;
        if (error == null && this.inlineNotice != null) {
            error = this.inlineNotice;
            errorColor = 0xFF9AE6A0;
        }
        if (error != null) {
            drawCenteredTrimmed(g, error, this.errorY, errorColor);
        }
        // Password rules are informational only; keep them compact and trimmed on small screens.
        drawCenteredTrimmed(g, ClientState.text("unilogin.gui.label.passwordRules",
                "min", minLen(), "max", maxLen()), this.rulesY, 0xFF9090A0);

        // Status rows: directly below the input rows, above the primary action button.
        drawCenteredTrimmed(g, ClientState.text("unilogin.gui.label.countdown",
                "seconds", ClientState.countdownSeconds()), this.statusTimeY, 0xFFB0B0C0);
        if (ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts)) {
            drawCenteredTrimmed(g, ClientState.text("unilogin.gui.label.remainingAttempts",
                    "attempts", ClientState.remainingAttempts), this.statusAttemptsY, 0xFFB0B0C0);
        } else if (ClientState.isPending()) {
            drawCenteredTrimmed(g, ClientState.text("unilogin.chat.wait"), this.statusAttemptsY, 0xFFFFE066);
        }
        // Render the widgets on top of the background/text; Screen.render would draw the
        // background a second time, so iterate the public renderables list directly.
        for (Renderable renderable : this.renderables) {
            renderable.render(g, mouseX, mouseY, partialTick);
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
        if (keyCode == GLFW.GLFW_KEY_TAB && ClientState.form == Protocol.FORM_REGISTER
                && this.passwordBox != null && this.confirmBox != null) {
            boolean toConfirm = this.passwordBox.isFocused();
            this.passwordBox.setFocused(!toConfirm);
            this.confirmBox.setFocused(toConfirm);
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

    /** Internal close path: authentication success, mode switch, kick or disconnect. */
    private void forceClose() {
        clearInputs();
        this.passwordRevealed = false;
        this.confirmRevealed = false;
        if (this.minecraft != null) {
            this.minecraft.setScreen(null);
        }
    }

    @Override
    public void removed() {
        clearInputs();
        super.removed();
    }

    /** Server changed the form while the screen is open (e.g. NOT_REGISTERED / rotated challenge). */
    public void onServerForm(int newForm) {
        ClientState.form = newForm;
    }

    /**
     * Small square eye-icon button beside a password field. Its message/tooltip/narration stay the
     * localized Show/Hide password text (accessible name), but renderWidget draws ONLY the eye icon:
     * almond outline + pupil, with a diagonal slash while revealed. Clicking toggles this field only.
     */
    static final class EyeButton extends Button {
        private boolean revealed;
        private final Consumer<Boolean> onToggle;

        EyeButton(int x, int y, int size, boolean revealed, Consumer<Boolean> onToggle) {
            super(x, y, size, size, label(revealed), b -> {
            }, DEFAULT_NARRATION);
            this.revealed = revealed;
            this.onToggle = onToggle;
            this.refreshLabel();
        }

        private static Component label(boolean revealed) {
            return Component.literal(ClientState.text(revealed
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
            Component text = label(this.revealed);
            this.setMessage(text);
            this.setTooltip(Tooltip.create(text));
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
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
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

        @Override
        public void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput out) {
            this.defaultButtonNarrationText(out);
        }
    }
}
