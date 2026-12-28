package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import org.lwjgl.glfw.GLFW;

/**
 * Modal UniLogin login/registration screen in unified vanilla UI style v2 (2026-12-27):
 * native dirt background (Screen.renderBackground), plain white 1x heading, white labels,
 * vanilla-bordered EditBoxes with #808080 placeholders, vanilla grey buttons (primary full
 * content width 240, measured secondary widths, 20x20 grey eye buttons), a bottom status line
 * (Time left + Attempts left on Login and Register with grey labels/gold numbers/grey dot),
 * and non-overlapping inline info rows. No custom dark card, scrim, gradient skin or hex colours.
 *
 * <p>All behavior from UX_STANDARD §2 is retained: form-name-only heading, independent eye
 * toggles + tooltips, real authDeadline countdown, real remainingAttempts, Enter submit, Tab
 * field cycling, Esc modal, error clears passwords, rebuildWidgets/onServerForm, close clears.</p>
 */
public final class UniLoginScreen extends Screen {
    private EditBox passwordBox;
    private EditBox confirmBox;
    private Button submitButton;
    private Button chatButton;
    private Button passwordEye;
    private Button confirmEye;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    private boolean rememberChecked;
    /** One-shot guard: autofill only on the first init() of this screen instance (not resize/rebuild/form switch). */
    private boolean rememberAutofillDone;
    private String inlineError;
    private String inlineNotice;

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

    public UniLoginScreen() {
        super(Component.empty());
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    private void computeLayout() {
        this.top = Math.max(0, (this.height - VanillaUiLayout.REF_H) / 2);
        this.contentX = Math.round((this.width - VanillaUiLayout.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + VanillaUiLayout.INPUT_W + VanillaUiLayout.EYE_GAP;
        this.showAttempts = ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts);
        this.headingY = this.top + VanillaUiLayout.HEADING_Y;
        if (this.registerForm) {
            this.passLabelY = this.top + VanillaUiLayout.REG_LABEL1_Y;
            this.passBoxY = this.top + VanillaUiLayout.REG_INPUT1_Y;
            this.confirmLabelY = this.top + VanillaUiLayout.REG_LABEL2_Y;
            this.confirmBoxY = this.top + VanillaUiLayout.REG_INPUT2_Y;
            this.rulesY = this.top + VanillaUiLayout.REG_RULES_Y;
            this.rememberY = 0;
            this.infoY = this.rulesY; // Register: info/error replaces the rules line while present
            this.submitY = this.top + VanillaUiLayout.REG_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.REG_SECONDARY_Y;
        } else {
            this.passLabelY = this.top + VanillaUiLayout.LOGIN_LABEL_Y;
            this.passBoxY = this.top + VanillaUiLayout.LOGIN_INPUT_Y;
            this.confirmLabelY = 0;
            this.confirmBoxY = 0;
            this.rulesY = 0;
            this.rememberY = this.top + VanillaUiLayout.LOGIN_REMEMBER_Y;
            this.infoY = this.top + VanillaUiLayout.LOGIN_INFO_Y;
            this.submitY = this.top + VanillaUiLayout.LOGIN_PRIMARY_Y;
            this.bottomY = this.top + VanillaUiLayout.LOGIN_SECONDARY_Y;
        }
        this.statusY = this.top + VanillaUiLayout.STATUS_Y;
    }

    private static int minLen() {
        return ClientState.challenge == null ? 6 : ClientState.challenge.minPasswordLength;
    }

    private static int maxLen() {
        return ClientState.challenge == null ? 64 : ClientState.challenge.maxPasswordLength;
    }

    /**
     * Fills every placeholder an auth/GUI error template may carry (never leaks {min}/{max}/
     * {attempts}/{limit}/{millis}/{minutes}). {limit} stays 3 because the protocol does not send
     * the configured registration.maxAccountsPerIp to the client; {millis} and {minutes} use the
     * values the server announced with the last AuthResult.
     */
    private static String errorText(String key) {
        long millis = Math.max(1L, ClientState.retryUntil - System.currentTimeMillis());
        long minutes = Math.max(1L, (ClientState.banRemainingMs + 59_999L) / 60_000L);
        return ClientState.text(key, "min", minLen(), "max", maxLen(),
                "attempts", Math.max(0, ClientState.remainingAttempts), "limit", 3,
                "millis", millis, "minutes", minutes);
    }

    @Override
    protected void init() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        // P3: resize/rebuild re-enters init(); keep what the player already typed instead of
        // silently wiping the password fields (autofill still only runs on the first init).
        String keepPassword = this.passwordBox == null ? "" : this.passwordBox.getValue();
        String keepConfirm = this.confirmBox == null ? "" : this.confirmBox.getValue();
        boolean firstInit = !this.rememberAutofillDone;
        this.rememberAutofillDone = true;
        if (this.registerForm) {
            // Register never participates in remember state; switching to Register always clears it.
            this.rememberChecked = false;
        } else if (firstInit) {
            // First Login init starts unchecked; autofill below may tick it when a record matches.
            this.rememberChecked = false;
        }

        this.passwordBox = new EditBox(this.font, this.contentX, this.passBoxY, VanillaUiLayout.INPUT_W, 20,
                Component.literal(ClientState.text("unilogin.gui.field.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(true);
        this.passwordBox.setTextColor(VanillaUiLayout.WHITE);
        this.passwordBox.setFormatter(this::maskedPassword);
        this.addRenderableWidget(this.passwordBox);
        if (!keepPassword.isEmpty()) {
            this.passwordBox.setValue(keepPassword);
        }

        // Remember password: autofill only on the first init() of a newly created LOGIN screen.
        // Resize/rebuild (including form switch) must not overwrite user input or re-fill after errors.
        if (firstInit && !this.registerForm) {
            String remembered = ClientConfig.rememberedPasswordFor(
                    ClientConfig.currentServerKey(), ClientConfig.currentUsername());
            if (remembered != null && !remembered.isEmpty()) {
                this.passwordBox.setValue(remembered);
                this.rememberChecked = true;
            }
        }

        this.passwordEye = eyeButton(this.eyeX, this.passBoxY, false, this.showPassword);
        this.addRenderableWidget(this.passwordEye);

        if (this.registerForm) {
            this.confirmBox = new EditBox(this.font, this.contentX, this.confirmBoxY, VanillaUiLayout.INPUT_W, 20,
                    Component.literal(ClientState.text("unilogin.gui.field.confirmPassword")));
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setBordered(true);
            this.confirmBox.setTextColor(VanillaUiLayout.WHITE);
            this.confirmBox.setFormatter(this::maskedConfirm);
            this.addRenderableWidget(this.confirmBox);
            if (!keepConfirm.isEmpty()) {
                this.confirmBox.setValue(keepConfirm);
            }
            this.confirmEye = eyeButton(this.eyeX, this.confirmBoxY, true, this.showConfirm);
            this.addRenderableWidget(this.confirmEye);
        } else {
            this.confirmBox = null;
            this.confirmEye = null;
        }

        String submitLabel = ClientState.text(this.registerForm
                ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = Button.builder(Component.literal(submitLabel), b -> this.attemptSubmit())
                .bounds(this.contentX, this.submitY, VanillaUiLayout.CONTENT_W, VanillaUiLayout.BUTTON_H).build();
        this.addRenderableWidget(this.submitButton);

        String switchLabel = ClientState.text("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientState.text("unilogin.gui.button.disconnect");
        int[] widths = VanillaUiLayout.secondaryWidths(VanillaUiLayout.CONTENT_W, VanillaUiLayout.SECONDARY_GAP,
                this.font.width(switchLabel) + 16, this.font.width(disconnectLabel) + 16);
        this.chatButton = Button.builder(Component.literal(switchLabel), b -> {
            ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
            this.onClose();
        }).bounds(this.contentX, this.bottomY, widths[0], VanillaUiLayout.BUTTON_H).build();
        this.addRenderableWidget(this.chatButton);
        Button disconnectButton = Button.builder(Component.literal(disconnectLabel), b -> {
            try {
                if (this.minecraft != null && this.minecraft.getConnection() != null) {
                    this.minecraft.getConnection().getConnection().disconnect(
                            Component.literal(ClientState.text("unilogin.gui.button.disconnect")));
                }
            } catch (Throwable ignored) {
                // disconnect failure is not fatal
            }
        }).bounds(this.contentX + widths[0] + VanillaUiLayout.SECONDARY_GAP, this.bottomY,
                widths[1], VanillaUiLayout.BUTTON_H).build();
        this.addRenderableWidget(disconnectButton);

        this.setInitialFocus(this.passwordBox);
    }

    private Button eyeButton(int x, int y, boolean confirm, boolean shown) {
        return Button.builder(Component.empty(), b -> this.toggleVisibility(confirm))
                .bounds(x, y, VanillaUiLayout.EYE_SIZE, VanillaUiLayout.EYE_SIZE)
                .tooltip(Tooltip.create(Component.literal(ClientState.text(shown
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))))
                .build();
    }

    /** Each password box toggles independently; the icon is code-drawn over a vanilla grey button. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.showConfirm = !this.showConfirm;
            if (this.confirmEye != null) {
                this.confirmEye.setTooltip(Tooltip.create(Component.literal(ClientState.text(this.showConfirm
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))));
            }
            if (this.confirmBox != null) {
                this.confirmBox.setHighlightPos(this.confirmBox.getValue().length());
            }
        } else {
            this.showPassword = !this.showPassword;
            if (this.passwordEye != null) {
                this.passwordEye.setTooltip(Tooltip.create(Component.literal(ClientState.text(this.showPassword
                        ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))));
            }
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

    /** Bottom status line: Time left + Attempts left (both forms, when the server sent a usable count), un-bold. */
    private void drawStatusLine(GuiGraphics g, int y) {
        int seconds = ClientState.countdownSeconds();
        List<Run> runs = new ArrayList<>();
        addNumberRuns(runs, ClientState.text("unilogin.gui.label.countdown", "seconds", seconds),
                seconds, VanillaUiLayout.GRAY);
        if (this.showAttempts) {
            runs.add(new Run("  \u00b7  ", VanillaUiLayout.DARK_GRAY));
            int attempts = Math.max(0, ClientState.remainingAttempts);
            addNumberRuns(runs, ClientState.text("unilogin.gui.label.remainingAttempts", "attempts", attempts),
                    attempts, VanillaUiLayout.GRAY);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.font.width(r.text);
        }
        int x = this.width / 2 - total / 2;
        for (Run r : runs) {
            g.drawString(this.font, r.text, x, y, r.color, true);
            x += this.font.width(r.text);
        }
    }

    /** Centred single-line helper; shrinks only when wider than the 240 logical content width. */
    private void drawCenteredFit(GuiGraphics g, String text, int centerX, int y, int color) {
        int w = this.font.width(text);
        float scale = w > VanillaUiLayout.CONTENT_W ? (float) VanillaUiLayout.CONTENT_W / (float) w : 1.0f;
        if (scale < 1.0f) {
            g.pose().pushPose();
            g.pose().translate(centerX - w * scale / 2.0f, y, 0.0f);
            g.pose().scale(scale, scale, 1.0f);
            g.drawString(this.font, text, 0, 0, color, true);
            g.pose().popPose();
        } else {
            g.drawString(this.font, text, centerX - w / 2, y, color, true);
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
                this.inlineError = errorText(key);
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
        if (this.chatButton != null) {
            // P1: switching to chat while a login request is in flight would orphan its AuthResult.
            this.chatButton.active = !ClientState.isPending();
        }
    }

    private void attemptSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        String pw = this.passwordBox.getValue();
        String confirm = this.confirmBox == null ? "" : this.confirmBox.getValue();
        String failure = ClientState.submit(this.registerForm, pw, confirm,
                !this.registerForm && this.rememberChecked);
        if (failure != null) {
            this.inlineError = errorText(failure);
            return;
        }
        this.inlineError = null;
        this.inlineNotice = null;
        this.passwordBox.setValue("");
        if (this.confirmBox != null) {
            this.confirmBox.setValue("");
        }
    }

    /** The dirt menu background is drawn explicitly at the start of render() (1.20.5+). */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Intentionally empty: see the explicit renderMenuBackgroundTexture call in render().
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        // Vanilla dirt menu background (pilot v2 look). 1.20.5+ Screen.MENU_BACKGROUND is only a
        // 16x16 black alpha layer, not dirt, so tile the real block dirt texture instead (vanilla
        // renderMenuBackgroundTexture tiles in 32x32 blocks) and darken it the same way 1.20.1's
        // renderDirtBackground did. 2026-12-28 dirt-tone unification: the 1.20.5+ dirt texture is
        // brighter than 1.20.1's, so 0.40 produced avg RGB 53.5/38.4/26.8 (lum 41.5) instead of the
        // pilot's ~33/24/16 (lum 25.8). 0.25 matches the pilot (same factor as 1.20.6-Fabric).
        // Screen.render() calls renderBackground() first, which would draw the in-world blurred
        // menu background over our labels; the override below makes that call a no-op.
        net.minecraft.resources.ResourceLocation dirt = net.minecraft.resources.ResourceLocation
                .fromNamespaceAndPath("minecraft", "textures/block/dirt.png");
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(0.25F, 0.25F, 0.25F, 1.0F);
        try {
            net.minecraft.client.gui.screens.Screen.renderMenuBackgroundTexture(g, dirt, 0, 0, 0.0F, 0.0F,
                    this.width, this.height);
        } finally {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }

        // Heading: only the localized form name, white 1x, non-bold, with shadow.
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        g.drawCenteredString(this.font, Component.literal(heading), this.width / 2, this.headingY,
                VanillaUiLayout.WHITE);

        // Labels: white with shadow, left-aligned to the input edge.
        g.drawString(this.font, ClientState.text("unilogin.gui.field.password"), this.contentX, this.passLabelY,
                VanillaUiLayout.WHITE, true);
        if (this.registerForm) {
            g.drawString(this.font, ClientState.text("unilogin.gui.field.confirmPassword"), this.contentX,
                    this.confirmLabelY, VanillaUiLayout.WHITE, true);
        }

        String info = this.inlineError != null ? this.inlineError
                : (this.inlineNotice != null ? this.inlineNotice
                : (ClientState.isPending() ? ClientState.text("unilogin.gui.notice.waiting") : null));
        int infoColor = this.inlineError != null ? VanillaUiLayout.RED
                : (this.inlineNotice != null || ClientState.isPending() ? VanillaUiLayout.NOTICE
                : VanillaUiLayout.GRAY);
        if (this.registerForm) {
            if (info != null) {
                // Register: info/error occupies the rules row (rules hidden while info is present).
                this.drawCenteredFit(g, info, this.width / 2, this.rulesY, infoColor);
            } else if (ClientState.challenge != null) {
                String rules = ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength,
                        "max", ClientState.challenge.maxPasswordLength);
                this.drawCenteredFit(g, rules, this.width / 2, this.rulesY, VanillaUiLayout.RULES_GRAY);
            }
        } else if (info != null) {
            // Login: info sits between the remember row (ends y=136+) and primary button (starts y=150).
            this.drawCenteredFit(g, info, this.width / 2, this.infoY, infoColor);
        }

        super.render(g, mouseX, mouseY, partialTick);

        if (!this.registerForm) {
            this.drawRememberCheckbox(g, mouseX, mouseY);
        }

        // Manual grey placeholders: drawn above the EditBox black field after super.render so they
        // are visible on both focused and unfocused empty fields, and never append to typed text.
        if (this.passwordBox != null && this.passwordBox.getValue().isEmpty()) {
            g.drawString(this.font, ClientState.text("unilogin.gui.placeholder.password"),
                    this.contentX + 4, this.passBoxY + 6, VanillaUiLayout.HINT, false);
        }
        if (this.registerForm && this.confirmBox != null && this.confirmBox.getValue().isEmpty()) {
            g.drawString(this.font, ClientState.text("unilogin.gui.placeholder.confirmPassword"),
                    this.contentX + 4, this.confirmBoxY + 6, VanillaUiLayout.HINT, false);
        }

        // Bottom status line (below the secondary button row; Time left + Attempts left on Login and Register).
        this.drawStatusLine(g, this.statusY);

        // Eye icons drawn on top of their 20x20 vanilla grey buttons (code-drawn, never text).
        if (this.passwordEye != null) {
            drawEye(g, this.eyeX, this.passBoxY, this.showPassword);
        }
        if (this.registerForm && this.confirmEye != null) {
            drawEye(g, this.eyeX, this.confirmBoxY, this.showConfirm);
        }
    }

    /** Draws the login-only remember-password checkbox (10x10, vanilla grey border, gold check). */
    private void drawRememberCheckbox(GuiGraphics g, int mouseX, int mouseY) {
        if (this.registerForm) {
            return;
        }
        String label = ClientState.text("unilogin.gui.checkbox.rememberPassword");
        int boxX = this.contentX;
        int y = this.rememberY;
        boolean hover = VanillaUiLayout.rememberHit(mouseX, mouseY, boxX, y, this.font.width(label));
        int border = 0xFF000000 | (hover ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY);
        g.fill(boxX, y, boxX + VanillaUiLayout.REMEMBER_BOX_SIZE, y + VanillaUiLayout.REMEMBER_BOX_SIZE, border);
        g.fill(boxX + 1, y + 1, boxX + 9, y + 9, 0xFF000000);
        if (this.rememberChecked) {
            int gold = 0xFF000000 | VanillaUiLayout.GOLD;
            int[] rects = VanillaUiLayout.rememberCheckRects(boxX, y);
            for (int i = 0; i + 3 < rects.length; i += 4) {
                g.fill(rects[i], rects[i + 1], rects[i + 2], rects[i + 3], gold);
            }
        }
        g.drawString(this.font, label, boxX + VanillaUiLayout.REMEMBER_LABEL_DX, y + 1,
                (this.rememberChecked || hover) ? VanillaUiLayout.WHITE : VanillaUiLayout.RULES_GRAY, true);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !this.registerForm) {
            String label = ClientState.text("unilogin.gui.checkbox.rememberPassword");
            int textW = this.font.width(label);
            if (VanillaUiLayout.rememberHit((int) Math.floor(mouseX), (int) Math.floor(mouseY),
                    this.contentX, this.rememberY, textW)) {
                this.rememberChecked = !this.rememberChecked;
                return true;
            }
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
            this.rebuildWidgets();
            if (this.passwordBox != null) {
                this.passwordBox.setValue(keep);
            }
        }
    }
}
