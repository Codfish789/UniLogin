package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.vertex.PoseStack;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.util.FormattedCharSequence;

import org.lwjgl.glfw.GLFW;

/**
 * Modal UniLogin login/registration screen following UX_STANDARD §2 (AuthMe-style):
 * heading = form name only (Register / Login, never the product name or a first-time subtitle);
 * each password field has its own 20x20 code-drawn eye toggle (independent show/hide, tooltip,
 * no text button); Time left and Attempts left sit directly below the inputs and above the
 * primary button (Attempts on the Login form only, using the server's real remainingAttempts);
 * the countdown follows the overall server authDeadline (see ClientState).
 *
 * <p>1.18.2 adaptation: screens render through {@link PoseStack} and {@link GuiComponent};
 * {@code TextComponent}/{@code Component} factory methods and {@code Button.builder}/{@code Tooltip}
 * from 1.19+ do not exist here, so buttons are constructed directly and eye tooltips use the
 * 1.18.2 {@code Button.OnTooltip} callback.</p>
 */
public final class UniLoginScreen extends Screen {
    private static final int MAX_BOX_W = 220;
    private static final int EYE_SIZE = 20;

    private EditBox passwordBox;
    private EditBox confirmBox;
    private Button submitButton;
    private Button passwordEye;
    private Button confirmEye;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    private String inlineError;
    private String inlineNotice;

    // layout (logical pixels, recomputed in init/render so 854x480 @ guiScale2 fits)
    private int left;
    private int inputW;
    private int eyeX;
    private int headingY;
    private int passLabelY;
    private int passBoxY;
    private int confirmLabelY;
    private int confirmBoxY;
    private int rulesY;
    private int timeY;
    private int attemptsY;
    private int infoY;
    private int submitY;
    private int bottomY;
    private boolean showAttempts;

    public UniLoginScreen() {
        super(new TextComponent(""));
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    private static TextComponent text(String s) {
        return new TextComponent(s == null ? "" : s);
    }

    private void center(PoseStack g, String s, int cx, int y, int color) {
        GuiComponent.drawCenteredString(g, this.font, text(s), cx, y, color);
    }

    private void left(PoseStack g, String s, int x, int y, int color) {
        GuiComponent.drawString(g, this.font, text(s), x, y, color);
    }

    private static void fillRect(PoseStack g, int x1, int y1, int x2, int y2, int color) {
        GuiComponent.fill(g, x1, y1, x2, y2, color);
    }

    private void computeLayout() {
        int boxW = Math.min(MAX_BOX_W, Math.max(150, this.width - 24));
        this.left = this.width / 2 - boxW / 2;
        this.inputW = boxW - (EYE_SIZE + 4);
        this.eyeX = this.left + this.inputW + 4;
        this.showAttempts = ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts);

        int y = 0;
        int relHeading = y;
        y += 9 + 5;
        int relPassLabel = y;
        y += 9;
        int relPassBox = y;
        y += 20 + 3;
        int relConfirmLabel = y;
        int relConfirmBox = y;
        int relRules = y;
        if (this.registerForm) {
            y += 9;
            relConfirmBox = y;
            y += 20 + 1;
            relRules = y;
            y += 9 + 2;
        }
        int relTime = y;
        y += 10;
        int relAttempts = y;
        if (!this.registerForm && this.showAttempts) {
            y += 10;
        }
        int relInfo = y;
        y += 11;
        int relSubmit = y;
        y += 20 + 4;
        int relBottom = y;
        y += 20;
        int total = y;
        int top = (this.height - total) / 2;
        if (top < 4) {
            top = 4;
        }
        this.headingY = top + relHeading;
        this.passLabelY = top + relPassLabel;
        this.passBoxY = top + relPassBox;
        this.confirmLabelY = top + relConfirmLabel;
        this.confirmBoxY = top + relConfirmBox;
        this.rulesY = top + relRules;
        this.timeY = top + relTime;
        this.attemptsY = top + relAttempts;
        this.infoY = top + relInfo;
        this.submitY = top + relSubmit;
        this.bottomY = top + relBottom;
    }

    @Override
    protected void init() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();

        this.passwordBox = new EditBox(this.font, this.left, this.passBoxY, this.inputW, 20,
                text(ClientState.text("unilogin.gui.field.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(true);
        this.passwordBox.setFormatter(this::maskedPassword);
        this.addRenderableWidget(this.passwordBox);

        this.passwordEye = eyeButton(this.eyeX, this.passBoxY, false);
        this.addRenderableWidget(this.passwordEye);

        if (this.registerForm) {
            this.confirmBox = new EditBox(this.font, this.left, this.confirmBoxY, this.inputW, 20,
                    text(ClientState.text("unilogin.gui.field.confirmPassword")));
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setBordered(true);
            this.confirmBox.setFormatter(this::maskedConfirm);
            this.addRenderableWidget(this.confirmBox);
            this.confirmEye = eyeButton(this.eyeX, this.confirmBoxY, true);
            this.addRenderableWidget(this.confirmEye);
        } else {
            this.confirmBox = null;
            this.confirmEye = null;
        }

        String submitLabel = ClientState.text(this.registerForm ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = new Button(this.left, this.submitY, this.inputW + EYE_SIZE + 4, 20, text(submitLabel),
                b -> this.attemptSubmit());
        this.addRenderableWidget(this.submitButton);

        int bottomW = this.inputW + EYE_SIZE + 4;
        Button chatButton = new Button(this.left, this.bottomY, bottomW - 54, 20,
                text(ClientState.text("unilogin.gui.button.switchToChat")), b -> {
            ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
            this.onClose();
        });
        this.addRenderableWidget(chatButton);
        Button disconnectButton = new Button(this.left + bottomW - 50, this.bottomY, 50, 20,
                text(ClientState.text("unilogin.gui.button.disconnect")), b -> {
            try {
                if (this.minecraft != null && this.minecraft.getConnection() != null) {
                    this.minecraft.getConnection().getConnection().disconnect(
                            text(ClientState.text("unilogin.gui.button.disconnect")));
                }
            } catch (Throwable ignored) {
                // disconnect failure is not fatal
            }
        });
        this.addRenderableWidget(disconnectButton);

        // 1.18.2 has no Screen#setInitialFocus; EditBox#setFocus is public.
        this.passwordBox.setFocus(true);
    }

    private Button eyeButton(int x, int y, boolean confirm) {
        // 1.18.2 tooltips are provided by Button.OnTooltip (invoked automatically on hover/focus).
        return new Button(x, y, EYE_SIZE, EYE_SIZE, new TextComponent(""), b -> this.toggleVisibility(confirm),
                (button, poseStack, mouseX, mouseY) -> {
                    boolean shown = confirm ? this.showConfirm : this.showPassword;
                    this.renderTooltip(poseStack, text(ClientState.text(shown
                            ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")), mouseX, mouseY);
                });
    }

    /** Each password box toggles independently; icon is code-drawn in {@link #drawEye}. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.showConfirm = !this.showConfirm;
            if (this.confirmBox != null) {
                this.confirmBox.setHighlightPos(this.confirmBox.getValue().length());
            }
        } else {
            this.showPassword = !this.showPassword;
            if (this.passwordBox != null) {
                this.passwordBox.setHighlightPos(this.passwordBox.getValue().length());
            }
        }
    }

    private FormattedCharSequence maskedPassword(String text, int cursor) {
        return mask(text, this.showPassword);
    }

    private FormattedCharSequence maskedConfirm(String text, int cursor) {
        return mask(text, this.showConfirm);
    }

    private static FormattedCharSequence mask(String text, boolean shown) {
        if (shown) {
            return FormattedCharSequence.forward(text, Style.EMPTY);
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            sb.append('\u2022');
        }
        return FormattedCharSequence.forward(sb.toString(), Style.EMPTY);
    }

    /** Code-drawn 20x20 eye (shown) / slashed eye (hidden); never a text label. */
    private static void drawEye(PoseStack g, int x, int y, boolean shown) {
        int col = shown ? 0xE8E8E8 : 0xBDBDBD;
        // almond outline (relative to the 20x20 button)
        fillRect(g, x + 5, y + 7, x + 15, y + 8, col);
        fillRect(g, x + 3, y + 8, x + 5, y + 9, col);
        fillRect(g, x + 15, y + 8, x + 17, y + 9, col);
        fillRect(g, x + 3, y + 11, x + 5, y + 12, col);
        fillRect(g, x + 15, y + 11, x + 17, y + 12, col);
        fillRect(g, x + 5, y + 12, x + 15, y + 13, col);
        // pupil
        fillRect(g, x + 9, y + 8, x + 11, y + 12, shown ? 0x7FD4FF : 0x7A7A7A);
        for (int i = 0; i < 3; i++) {
            fillRect(g, x + 5 + i, y + 11, x + 9 + i, y + 12, col);
            fillRect(g, x + 6 + i, y + 12, x + 9 + i, y + 13, col);
        }
        if (!shown) {
            for (int i = 3; i <= 16; i++) {
                fillRect(g, x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFF6B6B);
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientState.phase == ClientState.Phase.AUTHENTICATED || ClientState.phase == ClientState.Phase.DISCONNECTED
                || ClientState.phase == ClientState.Phase.INCOMPATIBLE || ClientState.challenge == null) {
            this.onClose();
            return;
        }
        if ((ClientState.form == Protocol.FORM_REGISTER) != this.registerForm) {
            String keep = this.passwordBox == null ? "" : this.passwordBox.getValue();
            this.rebuildLayout();
            if (this.passwordBox != null) {
                this.passwordBox.setValue(keep);
            }
        }
        if (ClientState.errorKey != null) {
            String key = ClientState.errorKey;
            ClientState.errorKey = null;
            if ("unilogin.chat.protocolMismatch".equals(key)) {
                this.inlineError = ClientState.text("unilogin.gui.notice.protocolMismatch");
            } else if ("unilogin.gui.error.submitting".equals(key)) {
                this.inlineError = ClientState.text("unilogin.gui.notice.waiting");
            } else {
                this.inlineError = ClientState.text(key, "attempts", Math.max(0, ClientState.remainingAttempts));
            }
            if (this.passwordBox != null) {
                this.passwordBox.setValue("");
            }
            if (this.confirmBox != null) {
                this.confirmBox.setValue("");
            }
        }
        if (ClientState.noticeKey != null) {
            String key = ClientState.noticeKey;
            ClientState.noticeKey = null;
            this.inlineNotice = ClientState.text(key);
            this.inlineError = null;
        }
        if (this.submitButton != null) {
            boolean can = !ClientState.isPending() && System.currentTimeMillis() >= ClientState.retryUntil
                    && ClientState.countdownSeconds() > 0;
            this.submitButton.active = can;
        }
    }

    /** Rebuilds all widgets for the current form; 1.19.4+ has Screen#rebuildWidgets. */
    private void rebuildLayout() {
        if (this.minecraft != null) {
            this.init(this.minecraft, this.width, this.height);
        }
    }

    private void attemptSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        String pw = this.passwordBox.getValue();
        String confirm = this.confirmBox == null ? "" : this.confirmBox.getValue();
        String failure = ClientState.submit(this.registerForm, pw, confirm);
        if (failure != null) {
            this.inlineError = ClientState.text(failure);
            return;
        }
        this.inlineError = null;
        this.inlineNotice = null;
        this.passwordBox.setValue("");
        if (this.confirmBox != null) {
            this.confirmBox.setValue("");
        }
    }

    @Override
    public void render(PoseStack g, int mouseX, int mouseY, float partialTick) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        this.renderBackground(g);
        int cx = this.width / 2;

        // UX_STANDARD §2: heading is only the localized form name (Register / Login), no product
        // title and no "First time here?" subtitle.
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        center(g, heading, cx, this.headingY, 0xFFFFFF);

        left(g, ClientState.text("unilogin.gui.field.password"), this.left, this.passLabelY, 0xAAAAAA);
        if (this.registerForm) {
            left(g, ClientState.text("unilogin.gui.field.confirmPassword"), this.left, this.confirmLabelY, 0xAAAAAA);
            if (ClientState.challenge != null) {
                center(g, ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength, "max", ClientState.challenge.maxPasswordLength),
                        cx, this.rulesY, 0x999999);
            }
        }

        // Time left directly below the inputs and above the primary button.
        String countdown = ClientState.text("unilogin.gui.label.countdown", "seconds", ClientState.countdownSeconds());
        center(g, countdown, cx, this.timeY,
                ClientState.countdownSeconds() <= 10 ? 0xFF8888 : 0xCCCCCC);
        // Attempts left: LOGIN form only, real server count only (hidden for 0xFF/unknown/Register).
        if (!this.registerForm && this.showAttempts) {
            String attempts = ClientState.text("unilogin.gui.label.remainingAttempts", "attempts",
                    Math.max(0, ClientState.remainingAttempts));
            center(g, attempts, cx, this.attemptsY,
                    ClientState.remainingAttempts <= 1 ? 0xFF8888 : 0xCCCCCC);
        }

        String info = this.inlineError != null ? this.inlineError
                : (this.inlineNotice != null ? this.inlineNotice
                : (ClientState.isPending() ? ClientState.text("unilogin.chat.wait") : null));
        if (info != null) {
            center(g, info, cx, this.infoY,
                    this.inlineError != null ? 0xFF5555 : (this.inlineNotice != null ? 0x55FF55 : 0xFFFF55));
        }

        super.render(g, mouseX, mouseY, partialTick);

        // Eye icons drawn on top of their small buttons (code-drawn, never text).
        if (this.passwordEye != null) {
            drawEye(g, this.eyeX, this.passBoxY, this.showPassword);
        }
        if (this.registerForm && this.confirmEye != null) {
            drawEye(g, this.eyeX, this.confirmBoxY, this.showConfirm);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            return true; // modal: Esc must not close the auth screen
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            this.attemptSubmit();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            if (this.registerForm && this.passwordBox != null && this.confirmBox != null) {
                this.setFocused(this.getFocused() == this.passwordBox ? this.confirmBox : this.passwordBox);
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
    public void onClose() {
        if (this.passwordBox != null) {
            this.passwordBox.setValue("");
        }
        if (this.confirmBox != null) {
            this.confirmBox.setValue("");
        }
        super.onClose();
    }

    @Override
    public void removed() {
        if (this.passwordBox != null) {
            this.passwordBox.setValue("");
        }
        if (this.confirmBox != null) {
            this.confirmBox.setValue("");
        }
        super.removed();
    }

    /** Server changed the form while the screen is open (e.g. NOT_REGISTERED / rotated challenge). */
    public void onServerForm(int newForm) {
        ClientState.form = newForm;
        String keep = this.passwordBox == null ? "" : this.passwordBox.getValue();
        if (this.minecraft != null) {
            this.rebuildLayout();
            if (this.passwordBox != null) {
                this.passwordBox.setValue(keep);
            }
        }
    }
}
