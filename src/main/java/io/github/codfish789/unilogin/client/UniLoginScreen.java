package io.github.codfish789.unilogin.client;

import java.util.List;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import org.lwjgl.glfw.GLFW;

/**
 * Modal UniLogin login/registration screen. Dialog only: no game interaction, Esc cannot close it
 * (only the explicit switch-to-chat / disconnect buttons or server messages can).
 */
public final class UniLoginScreen extends Screen {
    private EditBox passwordBox;
    private EditBox confirmBox;
    private Button submitButton;
    private Button showButton;
    private boolean showPassword;
    private boolean registerForm;
    private String inlineError;
    private String inlineNotice;
    private int lastRenderedRemaining;

    public UniLoginScreen() {
        super(Component.literal("UniLogin"));
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    @Override
    protected void init() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        int cx = this.width / 2;
        int cy = this.height / 2;
        int boxW = 220;
        int left = cx - boxW / 2;
        int y0 = cy - 62;

        this.passwordBox = new EditBox(this.font, left, y0 + 12, boxW, 20, Component.literal(ClientState.text("unilogin.gui.field.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(true);
        this.passwordBox.setFormatter(this::masked);
        this.addRenderableWidget(this.passwordBox);

        if (this.registerForm) {
            this.confirmBox = new EditBox(this.font, left, y0 + 48, boxW, 20, Component.literal(ClientState.text("unilogin.gui.field.confirmPassword")));
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setBordered(true);
            this.confirmBox.setFormatter(this::masked);
            this.addRenderableWidget(this.confirmBox);
        } else {
            this.confirmBox = null;
        }

        int btnY = y0 + (this.registerForm ? 84 : 48);
        String submitLabel = ClientState.text(this.registerForm ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = Button.builder(Component.literal(submitLabel), b -> this.attemptSubmit())
                .bounds(left, btnY, 100, 20).build();
        this.addRenderableWidget(this.submitButton);

        String showLabel = ClientState.text(this.showPassword ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword");
        this.showButton = Button.builder(Component.literal(showLabel), b -> {
            this.showPassword = !this.showPassword;
            this.showButton.setMessage(Component.literal(ClientState.text(this.showPassword
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword")));
        }).bounds(left + 104, btnY, 116, 20).build();
        this.addRenderableWidget(this.showButton);

        int row2 = btnY + 26;
        Button chatButton = Button.builder(Component.literal(ClientState.text("unilogin.gui.button.switchToChat")), b -> {
            ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
            this.onClose();
        }).bounds(left, row2, boxW - 56, 20).build();
        this.addRenderableWidget(chatButton);
        Button disconnectButton = Button.builder(Component.literal(ClientState.text("unilogin.gui.button.disconnect")), b -> {
            try {
                if (this.minecraft != null && this.minecraft.getConnection() != null) {
                    this.minecraft.getConnection().getConnection().disconnect(
                            Component.literal(ClientState.text("unilogin.gui.button.disconnect")));
                }
            } catch (Throwable ignored) {
                // disconnect failure is not fatal
            }
        }).bounds(left + boxW - 50, row2, 50, 20).build();
        this.addRenderableWidget(disconnectButton);

        this.setInitialFocus(this.passwordBox);
    }

    private FormattedCharSequence masked(String text, int cursor) {
        if (this.showPassword) {
            return FormattedCharSequence.forward(text, net.minecraft.network.chat.Style.EMPTY);
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            sb.append('\u2022');
        }
        return FormattedCharSequence.forward(sb.toString(), net.minecraft.network.chat.Style.EMPTY);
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
            this.rebuildWidgets();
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
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 1.21.1 Screen.render renders the background, the widgets, then we must not repeat either;
        // the modal text below is intentionally drawn *under* the widgets (buttons cover long text).
        this.renderBackground(g, mouseX, mouseY, partialTick);
        int cx = this.width / 2;
        int top = this.height / 2 - 96;
        g.drawCenteredString(this.font, Component.literal(ClientState.text("unilogin.gui.title")), cx, top, 0xFFFFFF);
        String sub = ClientState.text(this.registerForm ? "unilogin.gui.subtitle.register" : "unilogin.gui.subtitle.login");
        g.drawCenteredString(this.font, Component.literal(sub), cx, top + 14, 0xFFFF88);
        if (ClientState.serverWelcome != null && !ClientState.serverWelcome.isEmpty()) {
            g.drawCenteredString(this.font, Component.literal(ClientState.serverWelcome), cx, top + 28,
                    ClientState.remainingAttempts <= 1 ? 0xFF5555 : 0xCCCCCC);
        }
        int boxW = 220;
        int left = cx - boxW / 2;
        int y0 = this.height / 2 - 62;
        g.drawString(this.font, ClientState.text("unilogin.gui.field.password"), left, y0 + 2, 0xAAAAAA, false);
        if (this.registerForm) {
            g.drawString(this.font, ClientState.text("unilogin.gui.field.confirmPassword"), left, y0 + 38, 0xAAAAAA, false);
            if (ClientState.challenge != null) {
                g.drawCenteredString(this.font, Component.literal(ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength, "max", ClientState.challenge.maxPasswordLength)),
                        cx, y0 + 70, 0x999999);
            }
        }
        int infoY = y0 + (this.registerForm ? 112 : 76);
        String countdown = ClientState.text("unilogin.gui.label.countdown", "seconds", ClientState.countdownSeconds());
        g.drawCenteredString(this.font, Component.literal(countdown), cx, infoY, 0xCCCCCC);
        String attempts = ClientState.text("unilogin.gui.label.remainingAttempts", "attempts", Math.max(0, ClientState.remainingAttempts));
        g.drawCenteredString(this.font, Component.literal(attempts), cx, infoY + 12, 0xCCCCCC);
        if (this.inlineError != null) {
            g.drawCenteredString(this.font, Component.literal(this.inlineError), cx, infoY + 28, 0xFF5555);
        } else if (this.inlineNotice != null) {
            g.drawCenteredString(this.font, Component.literal(this.inlineNotice), cx, infoY + 28, 0x55FF55);
        }
        if (ClientState.isPending()) {
            g.drawCenteredString(this.font, Component.literal(ClientState.text("unilogin.chat.wait")), cx, infoY + 44, 0xFFFF55);
        }
        // Render widgets on top of the informational text (1.21.1 Screen.render also redraws the
        // background, so iterate the public renderables list instead of calling super.render).
        for (net.minecraft.client.gui.components.Renderable renderable : this.renderables) {
            renderable.render(g, mouseX, mouseY, partialTick);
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
        if (this.minecraft != null) {
            this.rebuildWidgets();
        }
    }
}
