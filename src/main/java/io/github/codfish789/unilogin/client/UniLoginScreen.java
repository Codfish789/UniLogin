package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.matrix.MatrixStack;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.IReorderingProcessor;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.Style;

import org.lwjgl.glfw.GLFW;

/**
 * Modal UniLogin login/registration screen following UX_STANDARD §2 (AuthMe-style), adapted to
 * the 1.16.5 Screen/TextFieldWidget/Button API:
 * heading = form name only (Register / Login, never the product name or a first-time subtitle);
 * each password field has its own 20x20 code-drawn eye toggle (independent show/hide, tooltip,
 * no text button); Time left and Attempts left sit directly below the inputs and above the
 * primary button (Attempts on the Login form only, using the server's real remainingAttempts);
 * the countdown follows the overall server authDeadline (see ClientState).
 */
public final class UniLoginScreen extends Screen {
    private static final int MAX_BOX_W = 220;
    private static final int EYE_SIZE = 20;

    private TextFieldWidget passwordBox;
    private TextFieldWidget confirmBox;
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
        super(new StringTextComponent(""));
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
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

        this.passwordBox = new TextFieldWidget(this.font, this.left, this.passBoxY, this.inputW, 20,
                new StringTextComponent(ClientState.text("unilogin.gui.field.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(true);
        this.passwordBox.setFormatter(this::maskedPassword);
        this.addButton(this.passwordBox);

        this.passwordEye = eyeButton(this.eyeX, this.passBoxY, false, this.showPassword);
        this.addButton(this.passwordEye);

        if (this.registerForm) {
            this.confirmBox = new TextFieldWidget(this.font, this.left, this.confirmBoxY, this.inputW, 20,
                    new StringTextComponent(ClientState.text("unilogin.gui.field.confirmPassword")));
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setBordered(true);
            this.confirmBox.setFormatter(this::maskedConfirm);
            this.addButton(this.confirmBox);
            this.confirmEye = eyeButton(this.eyeX, this.confirmBoxY, true, this.showConfirm);
            this.addButton(this.confirmEye);
        } else {
            this.confirmBox = null;
            this.confirmEye = null;
        }

        String submitLabel = ClientState.text(this.registerForm ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = new Button(this.left, this.submitY, this.inputW + EYE_SIZE + 4, 20,
                new StringTextComponent(submitLabel), b -> this.attemptSubmit());
        this.addButton(this.submitButton);

        int bottomW = this.inputW + EYE_SIZE + 4;
        Button chatButton = new Button(this.left, this.bottomY, bottomW - 54, 20,
                new StringTextComponent(ClientState.text("unilogin.gui.button.switchToChat")), b -> {
            ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
            this.onClose();
        });
        this.addButton(chatButton);
        Button disconnectButton = new Button(this.left + bottomW - 50, this.bottomY, 50, 20,
                new StringTextComponent(ClientState.text("unilogin.gui.button.disconnect")), b -> {
            try {
                if (this.minecraft != null && this.minecraft.getConnection() != null) {
                    this.minecraft.getConnection().getConnection().disconnect(
                            new StringTextComponent(ClientState.text("unilogin.gui.button.disconnect")));
                }
            } catch (Throwable ignored) {
                // disconnect failure is not fatal
            }
        });
        this.addButton(disconnectButton);

        this.setFocused(this.passwordBox);
        this.passwordBox.setFocus(true);
    }

    private Button eyeButton(int x, int y, boolean confirm, boolean shown) {
        return new Button(x, y, EYE_SIZE, EYE_SIZE, new StringTextComponent(""), b -> this.toggleVisibility(confirm));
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

    private IReorderingProcessor maskedPassword(String text, int cursor) {
        return mask(text, this.showPassword);
    }

    private IReorderingProcessor maskedConfirm(String text, int cursor) {
        return mask(text, this.showConfirm);
    }

    private static IReorderingProcessor mask(String text, boolean shown) {
        if (shown) {
            return IReorderingProcessor.forward(text, Style.EMPTY);
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            sb.append('\u2022');
        }
        return IReorderingProcessor.forward(sb.toString(), Style.EMPTY);
    }

    /** Code-drawn 20x20 eye (shown) / slashed eye (hidden); never a text label. */
    private static void drawEye(MatrixStack matrix, int x, int y, boolean shown) {
        int col = shown ? 0xFFE8E8E8 : 0xFFBDBDBD;
        // almond outline (relative to the 20x20 button)
        fill(matrix, x + 5, y + 7, x + 15, y + 8, col);
        fill(matrix, x + 3, y + 8, x + 5, y + 9, col);
        fill(matrix, x + 15, y + 8, x + 17, y + 9, col);
        fill(matrix, x + 3, y + 11, x + 5, y + 12, col);
        fill(matrix, x + 15, y + 11, x + 17, y + 12, col);
        fill(matrix, x + 5, y + 12, x + 15, y + 13, col);
        // pupil
        fill(matrix, x + 9, y + 8, x + 11, y + 12, shown ? 0xFF7FD4FF : 0xFF7A7A7A);
        if (!shown) {
            for (int i = 3; i <= 16; i++) {
                fill(matrix, x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF6B6B);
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
            this.rebuildKeepingPassword();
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

    private void rebuildKeepingPassword() {
        if (this.minecraft == null) {
            return;
        }
        String keep = this.passwordBox == null ? "" : this.passwordBox.getValue();
        this.init(this.minecraft, this.width, this.height);
        if (this.passwordBox != null) {
            this.passwordBox.setValue(keep);
            this.passwordBox.setCursorPosition(keep.length());
        }
    }

    @Override
    public void render(MatrixStack matrix, int mouseX, int mouseY, float partialTick) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        this.renderBackground(matrix);
        int cx = this.width / 2;

        // UX_STANDARD §2: heading is only the localized form name (Register / Login), no product
        // title and no "First time here?" subtitle.
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        drawCenteredString(matrix, this.font, new StringTextComponent(heading), cx, this.headingY, 0xFFFFFF);

        drawString(matrix, this.font, ClientState.text("unilogin.gui.field.password"), this.left, this.passLabelY, 0xAAAAAA);
        if (this.registerForm) {
            drawString(matrix, this.font, ClientState.text("unilogin.gui.field.confirmPassword"), this.left,
                    this.confirmLabelY, 0xAAAAAA);
            if (ClientState.challenge != null) {
                drawCenteredString(matrix, this.font, new StringTextComponent(ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength, "max", ClientState.challenge.maxPasswordLength)),
                        cx, this.rulesY, 0x999999);
            }
        }

        // Time left directly below the inputs and above the primary button.
        String countdown = ClientState.text("unilogin.gui.label.countdown", "seconds", ClientState.countdownSeconds());
        drawCenteredString(matrix, this.font, new StringTextComponent(countdown), cx, this.timeY,
                ClientState.countdownSeconds() <= 10 ? 0xFFFF8888 : 0xFFCCCCCC);
        // Attempts left: LOGIN form only, real server count only (hidden for 0xFF/unknown/Register).
        if (!this.registerForm && this.showAttempts) {
            String attempts = ClientState.text("unilogin.gui.label.remainingAttempts", "attempts",
                    Math.max(0, ClientState.remainingAttempts));
            drawCenteredString(matrix, this.font, new StringTextComponent(attempts), cx, this.attemptsY,
                    ClientState.remainingAttempts <= 1 ? 0xFFFF8888 : 0xFFCCCCCC);
        }

        String info = this.inlineError != null ? this.inlineError
                : (this.inlineNotice != null ? this.inlineNotice
                : (ClientState.isPending() ? ClientState.text("unilogin.chat.wait") : null));
        if (info != null) {
            drawCenteredString(matrix, this.font, new StringTextComponent(info), cx, this.infoY,
                    this.inlineError != null ? 0xFFFF5555 : (this.inlineNotice != null ? 0xFF55FF55 : 0xFFFFFF55));
        }

        super.render(matrix, mouseX, mouseY, partialTick);

        // Eye icons drawn on top of their small buttons (code-drawn, never text).
        if (this.passwordEye != null) {
            drawEye(matrix, this.eyeX, this.passBoxY, this.showPassword);
            if (this.passwordEye.isMouseOver(mouseX, mouseY)) {
                this.renderTooltip(matrix, new StringTextComponent(ClientState.text(this.showPassword
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")), mouseX, mouseY);
            }
        }
        if (this.registerForm && this.confirmEye != null) {
            drawEye(matrix, this.eyeX, this.confirmBoxY, this.showConfirm);
            if (this.confirmEye.isMouseOver(mouseX, mouseY)) {
                this.renderTooltip(matrix, new StringTextComponent(ClientState.text(this.showConfirm
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")), mouseX, mouseY);
            }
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
                boolean toConfirm = this.getFocused() == this.passwordBox;
                this.setFocused(toConfirm ? this.confirmBox : this.passwordBox);
                this.passwordBox.setFocus(!toConfirm);
                this.confirmBox.setFocus(toConfirm);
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
        clearSecrets();
        super.onClose();
    }

    @Override
    public void removed() {
        clearSecrets();
        super.removed();
    }

    private void clearSecrets() {
        if (this.passwordBox != null) {
            this.passwordBox.setValue("");
        }
        if (this.confirmBox != null) {
            this.confirmBox.setValue("");
        }
    }

    /** Server changed the form while the screen is open (e.g. NOT_REGISTERED / rotated challenge). */
    public void onServerForm(int newForm) {
        ClientState.form = newForm;
        if (this.minecraft != null) {
            this.rebuildKeepingPassword();
        }
    }
}
