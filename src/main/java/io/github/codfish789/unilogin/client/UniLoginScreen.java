package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.UiStyle;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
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
 * Modal UniLogin login/registration screen, unified UI style v1 (2026-12-27 pilot):
 * fixed 288x208 dark card with an aurora top bar and gradient heading, custom-painted inputs
 * (hidden vanilla borders), code-drawn eye toggles, primary/secondary/danger buttons, inline
 * error/notice rows, and a bottom status line (Time left + Login-only Attempts left).
 *
 * <p>All behavior from UX_STANDARD §2 is preserved: heading = localized form name only, per-field
 * independent eye toggles with tooltips, real server authDeadline countdown and remainingAttempts,
 * Enter submit, Tab field cycling, Esc modal, error clears passwords, rebuild/onServerForm, and
 * password fields are cleared on close/removed.</p>
 */
public final class UniLoginScreen extends Screen {
    private static final int INPUT_H = 20;
    private static final int EYE_SIZE = UiStyle.EYE_SIZE;
    private static final int CONTENT_W = UiStyle.CONTENT_W;

    private EditBox passwordBox;
    private EditBox confirmBox;
    private StyledButton submitButton;
    private StyledButton passwordEye;
    private StyledButton confirmEye;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    private String inlineError;
    private String inlineNotice;

    // layout (logical pixels), recomputed from the fixed 288x208 card in init/render
    private int cardX;
    private int cardY;
    private int contentX;
    private int eyeX;
    private int passLabelY;
    private int passBoxY;
    private int confirmLabelY;
    private int confirmBoxY;
    private int rulesY;
    private int infoY;
    private int submitY;
    private int secondaryY;
    private int statusY;
    private boolean showAttempts;

    public UniLoginScreen() {
        super(Component.empty());
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    private void computeLayout() {
        this.cardX = Math.round((this.width - UiStyle.CARD_W) / 2.0f);
        this.cardY = Math.round((this.height - UiStyle.CARD_H) / 2.0f);
        this.contentX = this.cardX + UiStyle.CONTENT_X_OFFSET;
        this.eyeX = this.contentX + UiStyle.INPUT_W + UiStyle.EYE_GAP;
        this.showAttempts = ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts);
        if (this.registerForm) {
            this.passLabelY = this.cardY + UiStyle.REL_REG_LABEL_1;
            this.passBoxY = this.cardY + UiStyle.REL_REG_INPUT_1;
            this.confirmLabelY = this.cardY + UiStyle.REL_REG_LABEL_2;
            this.confirmBoxY = this.cardY + UiStyle.REL_REG_INPUT_2;
            this.rulesY = this.cardY + UiStyle.REL_REG_RULES;
            this.infoY = this.rulesY; // Register: info replaces the rules line (rules hidden while info shows)
            this.submitY = this.cardY + UiStyle.REL_REG_PRIMARY;
            this.secondaryY = this.cardY + UiStyle.REL_REG_SECONDARY;
        } else {
            this.passLabelY = this.cardY + UiStyle.REL_LOGIN_LABEL;
            this.passBoxY = this.cardY + UiStyle.REL_LOGIN_INPUT;
            this.confirmLabelY = 0;
            this.confirmBoxY = 0;
            this.rulesY = 0;
            this.infoY = this.cardY + UiStyle.REL_LOGIN_INFO;
            this.submitY = this.cardY + UiStyle.REL_LOGIN_PRIMARY;
            this.secondaryY = this.cardY + UiStyle.REL_LOGIN_SECONDARY;
        }
        this.statusY = this.cardY + UiStyle.REL_STATUS;
    }

    @Override
    protected void init() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();

        this.passwordBox = new EditBox(this.font, this.contentX, this.passBoxY, UiStyle.INPUT_W, INPUT_H,
                Component.literal(ClientState.text("unilogin.gui.field.password")));
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setBordered(false);
        this.passwordBox.setTextColor(UiStyle.TEXT);
        this.passwordBox.setFormatter(this::maskedPassword);
        this.addRenderableWidget(this.passwordBox);

        this.passwordEye = eyeButton(this.eyeX, this.passBoxY, false, this.showPassword);
        this.addRenderableWidget(this.passwordEye);

        if (this.registerForm) {
            this.confirmBox = new EditBox(this.font, this.contentX, this.confirmBoxY, UiStyle.INPUT_W, INPUT_H,
                    Component.literal(ClientState.text("unilogin.gui.field.confirmPassword")));
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setBordered(false);
            this.confirmBox.setTextColor(UiStyle.TEXT);
            this.confirmBox.setFormatter(this::maskedConfirm);
            this.addRenderableWidget(this.confirmBox);
            this.confirmEye = eyeButton(this.eyeX, this.confirmBoxY, true, this.showConfirm);
            this.addRenderableWidget(this.confirmEye);
        } else {
            this.confirmBox = null;
            this.confirmEye = null;
        }

        String submitLabel = ClientState.text(this.registerForm
                ? "unilogin.gui.button.register" : "unilogin.gui.button.login");
        this.submitButton = new StyledButton(this.contentX, this.submitY, CONTENT_W, UiStyle.BUTTON_H,
                submitLabel, b -> this.attemptSubmit(), StyledButton.PRIMARY);
        this.addRenderableWidget(this.submitButton);

        String switchLabel = ClientState.text("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientState.text("unilogin.gui.button.disconnect");
        int[] widths = UiStyle.secondaryWidths(CONTENT_W, UiStyle.SECONDARY_GAP,
                this.font.width(switchLabel) + 16, this.font.width(disconnectLabel) + 16);
        StyledButton chatButton = new StyledButton(this.contentX, this.secondaryY, widths[0], UiStyle.BUTTON_H,
                switchLabel, b -> {
                    ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
                    this.onClose();
                }, StyledButton.SECONDARY);
        this.addRenderableWidget(chatButton);
        StyledButton disconnectButton = new StyledButton(
                this.contentX + widths[0] + UiStyle.SECONDARY_GAP, this.secondaryY, widths[1], UiStyle.BUTTON_H,
                disconnectLabel, b -> {
                    try {
                        if (this.minecraft != null && this.minecraft.getConnection() != null) {
                            this.minecraft.getConnection().getConnection().disconnect(
                                    Component.literal(ClientState.text("unilogin.gui.button.disconnect")));
                        }
                    } catch (Throwable ignored) {
                        // disconnect failure is not fatal
                    }
                }, StyledButton.DANGER);
        this.addRenderableWidget(disconnectButton);

        this.setInitialFocus(this.passwordBox);
    }

    private StyledButton eyeButton(int x, int y, boolean confirm, boolean shown) {
        StyledButton button = new StyledButton(x, y, EYE_SIZE, EYE_SIZE, "",
                b -> this.toggleVisibility(confirm), confirm ? StyledButton.EYE_CONFIRM : StyledButton.EYE_SHOW);
        button.setTooltip(Tooltip.create(Component.literal(ClientState.text(shown
                ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"))));
        return button;
    }

    /** Each password box toggles independently; the icon is code-drawn by {@link StyledButton}. */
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

    /** Drawing primitives ------------------------------------------------------ */

    private static void drawBorder(GuiGraphics g, int x, int y, int w, int h, int thickness, int argb) {
        g.fill(x, y, x + w, y + thickness, argb);
        g.fill(x, y + h - thickness, x + w, y + h, argb);
        g.fill(x, y + thickness, x + thickness, y + h - thickness, argb);
        g.fill(x + w - thickness, y + thickness, x + w, y + h - thickness, argb);
    }

    private static void drawInputFrame(GuiGraphics g, EditBox box, int x, int y) {
        g.fill(x, y, x + UiStyle.INPUT_W, y + INPUT_H, UiStyle.argb(0xFF, UiStyle.INPUT));
        int border = box != null && box.isFocused() ? UiStyle.INPUT_FOCUS : UiStyle.INPUT_BORDER;
        drawBorder(g, x, y, UiStyle.INPUT_W, INPUT_H, box != null && box.isFocused() ? 2 : 1,
                UiStyle.argb(0xFF, border));
    }

    private static final class Run {
        final String text;
        final int rgb;

        Run(String text, int rgb) {
            this.text = text;
            this.rgb = rgb;
        }
    }

    /** Splits a localized "label {value} suffix" line into muted/gold runs, without hardcoding English. */
    private static void addNumberSplit(List<Run> runs, String localized, int number, int labelRgb, int numberRgb) {
        String num = String.valueOf(number);
        int idx = localized.indexOf(num);
        if (idx < 0) {
            runs.add(new Run(localized, labelRgb));
            return;
        }
        if (idx > 0) {
            runs.add(new Run(localized.substring(0, idx), labelRgb));
        }
        runs.add(new Run(num, numberRgb));
        if (idx + num.length() < localized.length()) {
            runs.add(new Run(localized.substring(idx + num.length()), labelRgb));
        }
    }

    private void drawStatusLine(GuiGraphics g, int centerX, int y) {
        int seconds = ClientState.countdownSeconds();
        List<Run> runs = new ArrayList<>();
        addNumberSplit(runs, ClientState.text("unilogin.gui.label.countdown", "seconds", seconds),
                seconds, UiStyle.MUTED, UiStyle.GOLD);
        if (!this.registerForm && this.showAttempts) {
            runs.add(new Run("  \u00b7  ", UiStyle.LINE));
            int attempts = Math.max(0, ClientState.remainingAttempts);
            addNumberSplit(runs, ClientState.text("unilogin.gui.label.remainingAttempts", "attempts", attempts),
                    attempts, UiStyle.MUTED, UiStyle.GOLD);
        }
        int total = 0;
        for (Run r : runs) {
            total += this.font.width(r.text);
        }
        int x = centerX - total / 2;
        for (Run r : runs) {
            g.drawString(this.font, r.text, x, y, UiStyle.argb(0xFF, r.rgb), false);
            x += this.font.width(r.text);
        }
    }

    private void drawGradientTitle(GuiGraphics g, String text, int centerX, int topY) {
        int codePoints = text.codePointCount(0, text.length());
        int totalWidth = this.font.width(text) * 2;
        float startX = centerX - totalWidth / 2.0f;
        g.pose().pushPose();
        g.pose().translate(startX, topY, 0.0f);
        g.pose().scale(2.0f, 2.0f, 1.0f);
        int x = 0;
        int idx = 0;
        for (int off = 0; off < text.length(); ) {
            int cp = text.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            off += Character.charCount(cp);
            g.drawString(this.font, ch, x, 0, UiStyle.argb(0xFF, UiStyle.auroraRgb(idx, codePoints)), true);
            x += this.font.width(ch);
            idx++;
        }
        g.pose().popPose();
    }

    /** Centered single-line text; shrinks proportionally only when wider than {@code maxWidth}. */
    private void drawCenteredFit(GuiGraphics g, String text, int centerX, int y, int rgb, int maxWidth) {
        int w = this.font.width(text);
        float scale = w > maxWidth ? (float) maxWidth / (float) w : 1.0f;
        if (scale < 1.0f) {
            g.pose().pushPose();
            g.pose().translate(centerX - w * scale / 2.0f, y, 0.0f);
            g.pose().scale(scale, scale, 1.0f);
            g.drawString(this.font, text, 0, 0, UiStyle.argb(0xFF, rgb), false);
            g.pose().popPose();
        } else {
            g.drawString(this.font, text, centerX - w / 2, y, UiStyle.argb(0xFF, rgb), false);
        }
    }

    /** Code-drawn 20x20 eye (shown) / slashed eye (hidden); never a text label. */
    private static void drawEyeIcon(GuiGraphics g, int x, int y, boolean shown) {
        int fg = UiStyle.argb(0xFF, UiStyle.EYE_FG);
        // almond outline (relative to the 20x20 button)
        g.fill(x + 5, y + 6, x + 15, y + 7, fg);
        g.fill(x + 3, y + 7, x + 5, y + 9, fg);
        g.fill(x + 15, y + 7, x + 17, y + 9, fg);
        g.fill(x + 3, y + 11, x + 5, y + 13, fg);
        g.fill(x + 15, y + 11, x + 17, y + 13, fg);
        g.fill(x + 5, y + 13, x + 15, y + 14, fg);
        // pupil
        g.fill(x + 9, y + 8, x + 11, y + 12, fg);
        if (!shown) {
            int slash = UiStyle.argb(0xFF, UiStyle.EYE_SLASH);
            for (int i = 0; i < 12; i++) {
                g.fill(x + 4 + i, y + 15 - i, x + 6 + i, y + 17 - i, slash);
            }
        }
    }

    /**
     * Custom-painted button (no vanilla texture): primary cyan-bordered, secondary slate, danger
     * red and the two 20x20 eye toggles. All labels are drawn bold with the game font.
     */
    private final class StyledButton extends Button {
        static final int PRIMARY = 0;
        static final int SECONDARY = 1;
        static final int DANGER = 2;
        static final int EYE_SHOW = 3;
        static final int EYE_CONFIRM = 4;

        final int kind;

        StyledButton(int x, int y, int w, int h, String label, OnPress onPress, int kind) {
            super(x, y, w, h, Component.literal(label), onPress, DEFAULT_NARRATION);
            this.kind = kind;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean hover = this.isHoveredOrFocused() && this.active;
            if (this.kind == EYE_SHOW || this.kind == EYE_CONFIRM) {
                g.fill(this.getX(), this.getY(), this.getX() + this.getWidth(), this.getY() + this.getHeight(),
                        UiStyle.argb(0xFF, hover ? UiStyle.SECONDARY_HOVER : UiStyle.EYE_BG));
                drawBorder(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), 1,
                        UiStyle.argb(0xFF, hover ? UiStyle.CYAN : UiStyle.EYE_BORDER));
                drawEyeIcon(g, this.getX(), this.getY(),
                        this.kind == EYE_SHOW ? UniLoginScreen.this.showPassword : UniLoginScreen.this.showConfirm);
                return;
            }
            int bg;
            int border;
            int text;
            if (this.kind == PRIMARY) {
                bg = !this.active ? UiStyle.PRIMARY_DISABLED : (hover ? UiStyle.PRIMARY_HOVER : UiStyle.PRIMARY);
                border = UiStyle.PRIMARY_BORDER;
                text = !this.active ? UiStyle.MUTED : 0xFFFFFF;
            } else if (this.kind == DANGER) {
                bg = hover ? UiStyle.DANGER_HOVER : UiStyle.DANGER_BG;
                border = UiStyle.DANGER_BORDER;
                text = UiStyle.DANGER_TEXT;
            } else {
                bg = hover ? UiStyle.SECONDARY_HOVER : UiStyle.SECONDARY;
                border = UiStyle.SECONDARY_BORDER;
                text = UiStyle.SECONDARY_TEXT;
            }
            g.fill(this.getX(), this.getY(), this.getX() + this.getWidth(), this.getY() + this.getHeight(),
                    UiStyle.argb(0xFF, bg));
            drawBorder(g, this.getX(), this.getY(), this.getWidth(), this.getHeight(), 1, UiStyle.argb(0xFF, border));
            if (this.kind == PRIMARY && this.active) {
                // 20% cyan top highlight
                g.fill(this.getX() + 1, this.getY() + 1, this.getX() + this.getWidth() - 1, this.getY() + 2,
                        UiStyle.argb(0x33, UiStyle.PRIMARY_HIGHLIGHT));
            }
            Component label = Component.literal(this.getMessage().getString()).withStyle(ChatFormatting.BOLD);
            g.drawCenteredString(UniLoginScreen.this.font, label,
                    this.getX() + this.getWidth() / 2, this.getY() + (this.getHeight() - 8) / 2,
                    UiStyle.argb(0xFF, text));
        }
    }

    private String currentInfo() {
        if (this.inlineError != null) {
            return this.inlineError;
        }
        if (this.inlineNotice != null) {
            return this.inlineNotice;
        }
        if (ClientState.isPending()) {
            return ClientState.text("unilogin.chat.wait");
        }
        return null;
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
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();

        // Full-screen dark scrim (#050A14 -> #0B1424, ~90% opaque): hides dirt/world backgrounds.
        g.fillGradient(0, 0, this.width, this.height,
                UiStyle.argb(UiStyle.SCRIM_ALPHA, UiStyle.BG_TOP),
                UiStyle.argb(UiStyle.SCRIM_ALPHA, UiStyle.BG_BOTTOM));

        // Fixed 288x208 card with 1px border, top 2px aurora bar and a soft drop shadow.
        g.fill(this.cardX + 4, this.cardY + 5, this.cardX + UiStyle.CARD_W + 4, this.cardY + UiStyle.CARD_H + 5,
                0x66000000);
        g.fill(this.cardX, this.cardY, this.cardX + UiStyle.CARD_W, this.cardY + UiStyle.CARD_H,
                UiStyle.argb(0xFF, UiStyle.PANEL));
        drawBorder(g, this.cardX, this.cardY, UiStyle.CARD_W, UiStyle.CARD_H, 1,
                UiStyle.argb(0xFF, UiStyle.PANEL_BORDER));
        for (int i = 0; i < UiStyle.CARD_W; i++) {
            g.fill(this.cardX + i, this.cardY, this.cardX + i + 1, this.cardY + UiStyle.TOP_BAR_H,
                    UiStyle.argb(0xFF, UiStyle.auroraRgb(i, UiStyle.CARD_W - 1)));
        }

        int cx = this.cardX + UiStyle.CARD_W / 2;

        // Form name only (Register / Login), bold 2x aurora gradient; no product title/subtitle.
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        this.drawGradientTitle(g, heading, cx, this.cardY + UiStyle.REL_TITLE);
        g.fill(cx - UiStyle.DIVIDER_W / 2, this.cardY + UiStyle.REL_DIVIDER,
                cx + UiStyle.DIVIDER_W / 2, this.cardY + UiStyle.REL_DIVIDER + 1,
                UiStyle.argb(0xFF, UiStyle.LINE));

        // Labels (#94A3B8), left-aligned to the input edge.
        g.drawString(this.font, ClientState.text("unilogin.gui.field.password"), this.contentX, this.passLabelY,
                UiStyle.argb(0xFF, UiStyle.MUTED), false);
        if (this.registerForm) {
            g.drawString(this.font, ClientState.text("unilogin.gui.field.confirmPassword"), this.contentX,
                    this.confirmLabelY, UiStyle.argb(0xFF, UiStyle.MUTED), false);
        }

        // Input frames behind the borderless EditBoxes; focus gets a 2px cyan border.
        drawInputFrame(g, this.passwordBox, this.contentX, this.passBoxY);
        if (this.registerForm) {
            drawInputFrame(g, this.confirmBox, this.contentX, this.confirmBoxY);
        }

        // Placeholders (#64748B) are painted before widgets so the caret/text draw on top.
        if (this.passwordBox != null && this.passwordBox.getValue().isEmpty()) {
            g.drawString(this.font, ClientState.text("unilogin.gui.placeholder.password"),
                    this.contentX + 6, this.passBoxY + 6, UiStyle.argb(0xFF, UiStyle.SUBTLE), false);
        }
        if (this.registerForm && this.confirmBox != null && this.confirmBox.getValue().isEmpty()) {
            g.drawString(this.font, ClientState.text("unilogin.gui.placeholder.confirmPassword"),
                    this.contentX + 6, this.confirmBoxY + 6, UiStyle.argb(0xFF, UiStyle.SUBTLE), false);
        }

        // Register: rules line, replaced by info/error while one is present. Login: info below input.
        String info = this.currentInfo();
        int infoColor = this.inlineError != null ? UiStyle.RED
                : (this.inlineNotice != null || ClientState.isPending() ? UiStyle.AMBER : UiStyle.MUTED);
        if (this.registerForm) {
            if (info != null) {
                this.drawCenteredFit(g, info, cx, this.rulesY, infoColor, CONTENT_W);
            } else if (ClientState.challenge != null) {
                String rules = ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength,
                        "max", ClientState.challenge.maxPasswordLength);
                this.drawCenteredFit(g, rules, cx, this.rulesY, UiStyle.MUTED, CONTENT_W);
            }
        } else if (info != null) {
            this.drawCenteredFit(g, info, cx, this.infoY, infoColor, CONTENT_W);
        }

        // Time left at the card bottom; Attempts left on Login only (real server count).
        this.drawStatusLine(g, cx, this.statusY);

        // Widgets: borderless EditBoxes, custom-painted buttons and eye toggles (with tooltips).
        super.render(g, mouseX, mouseY, partialTick);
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
