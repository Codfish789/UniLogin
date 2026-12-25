package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.text.TextComponentString;

import org.lwjgl.glfw.GLFW;

/**
 * Modal UniLogin login/registration screen following UX_STANDARD section 2 (AuthMe-style),
 * adapted to the Minecraft 1.13.2 {@code GuiScreen}/{@code GuiTextField} API (legacy MCP names,
 * {@code fontRenderer}, {@code drawRect}/{@code drawString}/{@code drawCenteredString}).
 *
 * <p>Heading = localized form name only (Register / Login / Set Password; never the product name
 * or the old "First time here?" subtitle). Each password field has its own 20x20 code-drawn eye
 * toggle (independent show/hide, Show/Hide tooltip, never a text button). Time left and Attempts
 * left sit directly below the inputs and above the primary button; Attempts only on Login using
 * the server's real {@code remainingAttempts}. Layout fits 854x480 at guiScale 2 (427x240 logical).
 * The countdown follows the overall server authDeadline via ClientState.</p>
 *
 * <p>Real 1.13.2 client rendering/interaction is UNVERIFIED on this branch (no 1.13.2 client
 * launched); the shared policy/ClientState and Themed layout are covered by unit/static checks and
 * the raw server probes (see docs/VERIFICATION.md).</p>
 */
public final class UniLoginScreen extends GuiScreen {
    private static final int MAX_BOX_W = 220;
    private static final int EYE_SIZE = 20;
    private static final int ROW_H = 20;

    private GuiTextField passwordBox;
    private GuiTextField confirmBox;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    private String inlineError;
    private String inlineNotice;

    // layout (logical pixels, recomputed on init/render so 854x480 @ guiScale2 fits)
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
        y += ROW_H + 3;
        int relConfirmLabel = y;
        int relConfirmBox = y;
        int relRules = y;
        if (this.registerForm) {
            y += 9;
            relConfirmBox = y;
            y += ROW_H + 1;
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
        y += ROW_H + 4;
        int relBottom = y;
        y += ROW_H;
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
    protected void initGui() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        this.rebuildFields("");
    }

    private void rebuildFields(String keepPassword) {
        this.passwordBox = new GuiTextField(0, this.fontRenderer, this.left, this.passBoxY, this.inputW, ROW_H);
        this.passwordBox.setMaxStringLength(128);
        this.passwordBox.setEnableBackgroundDrawing(true);
        this.passwordBox.setTextFormatter((text, cursor) -> mask(text, this.showPassword));
        this.passwordBox.setFocused(true);
        if (keepPassword != null && !keepPassword.isEmpty()) {
            this.passwordBox.setText(keepPassword);
            this.passwordBox.setCursorPosition(keepPassword.length());
        }
        if (this.registerForm) {
            this.confirmBox = new GuiTextField(1, this.fontRenderer, this.left, this.confirmBoxY, this.inputW, ROW_H);
            this.confirmBox.setMaxStringLength(128);
            this.confirmBox.setEnableBackgroundDrawing(true);
            this.confirmBox.setTextFormatter((text, cursor) -> mask(text, this.showConfirm));
            this.confirmBox.setFocused(false);
        } else {
            this.confirmBox = null;
        }
    }

    /** Each password box toggles independently; the eye is code-drawn by {@link #drawEye}. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.showConfirm = !this.showConfirm;
            if (this.confirmBox != null) {
                this.confirmBox.setCursorPosition(this.confirmBox.getText().length());
            }
        } else {
            this.showPassword = !this.showPassword;
            if (this.passwordBox != null) {
                this.passwordBox.setCursorPosition(this.passwordBox.getText().length());
            }
        }
    }

    /** 1.13.2 GuiTextField text formatter (BiFunction&lt;String,Integer,String&gt;). */
    private static String mask(String text, boolean shown) {
        if (shown) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    /** Code-drawn 20x20 eye (shown) / slashed eye (hidden); never a text label. */
    private static void drawEye(int x, int y, boolean shown) {
        int col = shown ? 0xFFE8E8E8 : 0xFFBDBDBD;
        fill(x + 5, y + 7, x + 15, y + 8, col);
        fill(x + 3, y + 8, x + 5, y + 9, col);
        fill(x + 15, y + 8, x + 17, y + 9, col);
        fill(x + 3, y + 11, x + 5, y + 12, col);
        fill(x + 15, y + 11, x + 17, y + 12, col);
        fill(x + 5, y + 12, x + 15, y + 13, col);
        fill(x + 9, y + 8, x + 11, y + 12, shown ? 0xFF7FD4FF : 0xFF7A7A7A);
        if (!shown) {
            for (int i = 3; i <= 16; i++) {
                fill(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), 0xFFFF6B6B);
            }
        }
    }

    private static void fill(int x1, int y1, int x2, int y2, int argb) {
        GuiScreen.drawRect(x1, y1, x2, y2, argb);
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientState.phase == ClientState.Phase.AUTHENTICATED || ClientState.phase == ClientState.Phase.DISCONNECTED
                || ClientState.phase == ClientState.Phase.INCOMPATIBLE || ClientState.challenge == null) {
            this.onGuiClosed();
            if (this.mc != null) {
                this.mc.displayGuiScreen(null);
            }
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
                this.passwordBox.setText("");
            }
            if (this.confirmBox != null) {
                this.confirmBox.setText("");
            }
        }
        if (ClientState.noticeKey != null) {
            String key = ClientState.noticeKey;
            ClientState.noticeKey = null;
            this.inlineNotice = ClientState.text(key);
            this.inlineError = null;
        }
    }

    private void attemptSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        String pw = this.passwordBox.getText();
        String confirm = this.confirmBox == null ? "" : this.confirmBox.getText();
        String failure = ClientState.submit(this.registerForm, pw, confirm);
        if (failure != null) {
            this.inlineError = ClientState.text(failure);
            return;
        }
        this.inlineError = null;
        this.inlineNotice = null;
        this.passwordBox.setText("");
        if (this.confirmBox != null) {
            this.confirmBox.setText("");
        }
    }

    private void rebuildKeepingPassword() {
        if (this.mc == null) {
            return;
        }
        String keep = this.passwordBox == null ? "" : this.passwordBox.getText();
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        this.rebuildFields(keep);
    }

    private boolean canSubmit() {
        return !ClientState.isPending() && System.currentTimeMillis() >= ClientState.retryUntil
                && ClientState.countdownSeconds() > 0;
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        this.drawDefaultBackground();
        int cx = this.width / 2;
        int btnW = this.inputW + EYE_SIZE + 4;

        // Heading = localized form name only (Register / Login / Set Password).
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        this.drawCenteredString(this.fontRenderer, heading, cx, this.headingY, 0xFFFFFF);

        this.drawString(this.fontRenderer, ClientState.text("unilogin.gui.field.password"), this.left,
                this.passLabelY, 0xAAAAAA);
        if (this.registerForm) {
            this.drawString(this.fontRenderer, ClientState.text("unilogin.gui.field.confirmPassword"), this.left,
                    this.confirmLabelY, 0xAAAAAA);
            if (ClientState.challenge != null) {
                this.drawCenteredString(this.fontRenderer, ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength,
                        "max", ClientState.challenge.maxPasswordLength), cx, this.rulesY, 0x999999);
            }
        }

        // Time left directly below the inputs and above the primary button.
        this.drawCenteredString(this.fontRenderer,
                ClientState.text("unilogin.gui.label.countdown", "seconds", ClientState.countdownSeconds()),
                cx, this.timeY, ClientState.countdownSeconds() <= 10 ? 0xFFFF8888 : 0xFFCCCCCC);
        // Attempts left: LOGIN form only, real server count only (hidden for 0xFF/unknown/Register).
        if (!this.registerForm && this.showAttempts) {
            this.drawCenteredString(this.fontRenderer,
                    ClientState.text("unilogin.gui.label.remainingAttempts", "attempts",
                            Math.max(0, ClientState.remainingAttempts)),
                    cx, this.attemptsY, ClientState.remainingAttempts <= 1 ? 0xFFFF8888 : 0xFFCCCCCC);
        }

        String info = this.inlineError != null ? this.inlineError
                : (this.inlineNotice != null ? this.inlineNotice
                : (ClientState.isPending() ? ClientState.text("unilogin.chat.wait") : null));
        if (info != null) {
            this.drawCenteredString(this.fontRenderer, info, cx, this.infoY,
                    this.inlineError != null ? 0xFFFF5555 : (this.inlineNotice != null ? 0xFF55FF55 : 0xFFFFFF55));
        }

        // Text fields.
        if (this.passwordBox != null) {
            this.passwordBox.drawTextField(mouseX, mouseY, partialTicks);
        }
        if (this.registerForm && this.confirmBox != null) {
            this.confirmBox.drawTextField(mouseX, mouseY, partialTicks);
        }

        // Eye buttons (small 20x20, code-drawn icon on a subtle background).
        boolean hovPassEye = inside(mouseX, mouseY, this.eyeX, this.passBoxY, EYE_SIZE, EYE_SIZE);
        fill(this.eyeX, this.passBoxY, this.eyeX + EYE_SIZE, this.passBoxY + EYE_SIZE,
                hovPassEye ? 0xFF3A3F4B : 0xFF23262E);
        drawEye(this.eyeX, this.passBoxY, this.showPassword);
        boolean hovConfirmEye = false;
        if (this.registerForm) {
            hovConfirmEye = inside(mouseX, mouseY, this.eyeX, this.confirmBoxY, EYE_SIZE, EYE_SIZE);
            fill(this.eyeX, this.confirmBoxY, this.eyeX + EYE_SIZE, this.confirmBoxY + EYE_SIZE,
                    hovConfirmEye ? 0xFF3A3F4B : 0xFF23262E);
            drawEye(this.eyeX, this.confirmBoxY, this.showConfirm);
        }

        // Primary button.
        boolean hovSubmit = inside(mouseX, mouseY, this.left, this.submitY, btnW, ROW_H);
        boolean can = this.canSubmit();
        fill(this.left, this.submitY, this.left + btnW, this.submitY + ROW_H,
                !can ? 0xFF2A2D33 : (hovSubmit ? 0xFF2F6F9F : 0xFF234E70));
        String submitLabel = ClientState.text(this.registerForm ? "unilogin.gui.button.register"
                : "unilogin.gui.button.login");
        this.drawCenteredString(this.fontRenderer, submitLabel, cx, this.submitY + 6,
                can ? 0xFFFFFFFF : 0xFF777777);

        // Bottom row: switch to chat commands + disconnect.
        int chatW = Math.max(40, btnW - 54);
        boolean hovChat = inside(mouseX, mouseY, this.left, this.bottomY, chatW, ROW_H);
        fill(this.left, this.bottomY, this.left + chatW, this.bottomY + ROW_H,
                hovChat ? 0xFF3A3F4B : 0xFF2A2E36);
        this.drawCenteredString(this.fontRenderer, ClientState.text("unilogin.gui.button.switchToChat"),
                this.left + chatW / 2, this.bottomY + 6, 0xFFDDDDDD);
        int discX = this.left + btnW - 50;
        boolean hovDisc = inside(mouseX, mouseY, discX, this.bottomY, 50, ROW_H);
        fill(discX, this.bottomY, discX + 50, this.bottomY + ROW_H, hovDisc ? 0xFF5A2A2A : 0xFF3A2525);
        this.drawCenteredString(this.fontRenderer, ClientState.text("unilogin.gui.button.disconnect"),
                discX + 25, this.bottomY + 6, 0xFFDDDDDD);

        // Tooltips last, above everything.
        if (hovPassEye) {
            this.drawHoveringText(ClientState.text(this.showPassword
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
        } else if (hovConfirmEye) {
            this.drawHoveringText(ClientState.text(this.showConfirm
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int mx = (int) mouseX;
        int my = (int) mouseY;
        if (button == 0) {
            if (inside(mx, my, this.eyeX, this.passBoxY, EYE_SIZE, EYE_SIZE)) {
                this.toggleVisibility(false);
                return true;
            }
            if (this.registerForm && inside(mx, my, this.eyeX, this.confirmBoxY, EYE_SIZE, EYE_SIZE)) {
                this.toggleVisibility(true);
                return true;
            }
            int btnW = this.inputW + EYE_SIZE + 4;
            if (inside(mx, my, this.left, this.submitY, btnW, ROW_H)) {
                this.attemptSubmit();
                return true;
            }
            int chatW = Math.max(40, btnW - 54);
            if (inside(mx, my, this.left, this.bottomY, chatW, ROW_H)) {
                ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
                this.onGuiClosed();
                if (this.mc != null) {
                    this.mc.displayGuiScreen(null);
                }
                return true;
            }
            int discX = this.left + btnW - 50;
            if (inside(mx, my, discX, this.bottomY, 50, ROW_H)) {
                try {
                    if (this.mc != null && this.mc.getConnection() != null) {
                        this.mc.getConnection().getNetworkManager().closeChannel(new TextComponentString(
                                ClientState.text("unilogin.gui.button.disconnect")));
                    }
                } catch (Throwable ignored) {
                    // disconnect failure is not fatal
                }
                return true;
            }
        }
        // Focus + text-field clicks (selection/cursor) on either box.
        boolean inPass = inside(mx, my, this.left, this.passBoxY, this.inputW, ROW_H);
        boolean inConfirm = this.registerForm
                && inside(mx, my, this.left, this.confirmBoxY, this.inputW, ROW_H);
        if (inPass && this.passwordBox != null) {
            this.passwordBox.setFocused(true);
            if (this.confirmBox != null) {
                this.confirmBox.setFocused(false);
            }
            this.passwordBox.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (inConfirm && this.confirmBox != null) {
            this.confirmBox.setFocused(true);
            if (this.passwordBox != null) {
                this.passwordBox.setFocused(false);
            }
            this.confirmBox.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
                boolean toConfirm = this.passwordBox.isFocused();
                this.passwordBox.setFocused(!toConfirm);
                this.confirmBox.setFocused(toConfirm);
                return true;
            }
        }
        GuiTextField focused = null;
        if (this.passwordBox != null && this.passwordBox.isFocused()) {
            focused = this.passwordBox;
        } else if (this.confirmBox != null && this.confirmBox.isFocused()) {
            focused = this.confirmBox;
        }
        if (focused != null && focused.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char typedChar, int modifiers) {
        try {
            if (this.passwordBox != null && this.passwordBox.isFocused()) {
                if (this.passwordBox.charTyped(typedChar, modifiers)) {
                    return true;
                }
            } else if (this.confirmBox != null && this.confirmBox.isFocused()) {
                if (this.confirmBox.charTyped(typedChar, modifiers)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // never break GUI input
        }
        return super.charTyped(typedChar, modifiers);
    }

    @Override
    public boolean allowCloseWithEscape() {
        return false;
    }

    @Override
    public void onGuiClosed() {
        this.clearSecrets();
        super.onGuiClosed();
    }

    private void clearSecrets() {
        if (this.passwordBox != null) {
            this.passwordBox.setText("");
        }
        if (this.confirmBox != null) {
            this.confirmBox.setText("");
        }
    }

    /** Server changed the form while the screen is open (e.g. NOT_REGISTERED / rotated challenge). */
    public void onServerForm(int newForm) {
        ClientState.form = newForm;
        if (this.mc != null) {
            this.rebuildKeepingPassword();
        }
    }
}
