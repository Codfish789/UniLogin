package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.platform.GlStateManager;
import java.util.ArrayList;
import java.util.List;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.RememberBox;
import io.github.codfish789.unilogin.core.client.UiTheme;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;

import org.lwjgl.glfw.GLFW;

/**
 * Modal UniLogin login/registration screen, Vanilla UI style v2 (approved 2026-12-27):
 * <ul>
 *   <li>vanilla dirt menu background ({@code renderDirtBackground(0)}), no dark scrim or card;</li>
 *   <li>heading = localized form name only, white 1x non-bold with shadow; white labels;</li>
 *   <li>native {@code TextFieldWidget} black boxes (216x20) + 20x20 native eye buttons with a
 *       code-drawn eye/red slash overlay;</li>
 *   <li>native {@code ButtonWidget} vanilla textured buttons: primary 240x20, secondary row
 *       Switch-to-chat (measured, target 158) + 4 gap + Disconnect (78), never clipped;</li>
 *   <li>bottom status line (Time left / Attempts left) above the screen bottom; attempts only on
 *       Login with a real server count; numbers gold, labels #AAAAAA, separator #555555;</li>
 *   <li>inline error/notice replace the rules row (Register) or sit between input and primary
 *       button (Login) — never overlapping other rows.</li>
 * </ul>
 * All behaviour (Enter submit, Tab cycling, Esc modal, independent eye toggles, password clearing,
 * onServerForm, validation, 854x480 fit) is preserved.
 */
public final class GuiUniLogin extends Screen {
    private static final int ROW_H = UiTheme.BUTTON_H;

    private TextFieldWidget passwordBox;
    private TextFieldWidget confirmBox;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    // REMEMBER_PASSWORD_SPEC §3.1/§4.2: Login-only checkbox state; autofill happens once per screen.
    private boolean rememberChecked;
    private boolean rememberInitialized;
    private String inlineError;
    private String inlineNotice;

    private int contentX;
    private int offset;
    private int headingY;
    private int passLabelY;
    private int passBoxY;
    private int confirmLabelY;
    private int confirmBoxY;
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
    private ButtonWidget passwordEye;
    private ButtonWidget confirmEye;
    private ButtonWidget submitButton;
    private ButtonWidget chatButton;
    private ButtonWidget disconnectButton;

    public GuiUniLogin() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    private void computeLayout() {
        this.offset = UiTheme.verticalOffset(this.height);
        this.contentX = (this.width - UiTheme.CONTENT_W) / 2;
        this.eyeX = this.contentX + UiTheme.INPUT_W + UiTheme.EYE_GAP;
        this.headingY = this.offset + UiTheme.TITLE_Y;
        if (this.registerForm) {
            this.passLabelY = this.offset + UiTheme.REGISTER_LABEL1_Y;
            this.passBoxY = this.offset + UiTheme.REGISTER_INPUT1_Y;
            this.confirmLabelY = this.offset + UiTheme.REGISTER_LABEL2_Y;
            this.confirmBoxY = this.offset + UiTheme.REGISTER_INPUT2_Y;
            this.rulesY = this.offset + UiTheme.REGISTER_RULES_Y;
            this.rememberY = 0; // Register: no remember checkbox
            this.infoY = this.rulesY;
            this.submitY = this.offset + UiTheme.REGISTER_PRIMARY_Y;
            this.secondaryY = this.offset + UiTheme.REGISTER_SECONDARY_Y;
        } else {
            this.passLabelY = this.offset + UiTheme.LOGIN_LABEL_Y;
            this.passBoxY = this.offset + UiTheme.LOGIN_INPUT_Y;
            this.confirmLabelY = 0;
            this.confirmBoxY = 0;
            this.rulesY = 0;
            this.rememberY = this.offset + UiTheme.LOGIN_REMEMBER_Y;
            this.infoY = this.offset + UiTheme.LOGIN_INFO_Y;
            this.submitY = this.offset + UiTheme.LOGIN_PRIMARY_Y;
            this.secondaryY = this.offset + UiTheme.LOGIN_SECONDARY_Y;
        }
        this.statusY = this.offset + UiTheme.STATUS_Y;
        int switchTextWidth = this.textRenderer.getStringWidth(ClientState.text("unilogin.gui.button.switchToChat"));
        int discTextWidth = this.textRenderer.getStringWidth(ClientState.text("unilogin.gui.button.disconnect"));
        int[] widths = UiTheme.secondaryWidths(UiTheme.CONTENT_W, UiTheme.SECONDARY_GAP, switchTextWidth, discTextWidth);
        this.chatW = widths[0];
        this.discW = widths[1];
        this.discX = this.contentX + this.chatW + UiTheme.SECONDARY_GAP;
    }

    private boolean showAttempts() {
        return ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts);
    }

    @Override
    protected void init() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        // init() also runs on window resize / GUI-scale change: keep anything already typed
        // (both boxes) instead of clearing it. The autofill guard below still prevents a second
        // read of the saved record on non-first init.
        String keepPw = this.passwordBox == null ? "" : this.passwordBox.getText();
        String keepCf = this.confirmBox == null ? "" : this.confirmBox.getText();
        this.rebuildFields(keepPw);
        if (this.registerForm && this.confirmBox != null && keepCf != null && !keepCf.isEmpty()) {
            this.confirmBox.setText(keepCf);
            this.confirmBox.setCursor(keepCf.length());
        }
        // REMEMBER_PASSWORD_SPEC §3.1: only on a fresh Login screen; fill a matching saved password
        // and tick the checkbox. Never refills after a failed login (same screen, cleared fields),
        // never overwrites user input (a screen is initialized once) and never touches focus.
        if (!this.rememberInitialized) {
            this.rememberInitialized = true;
            if (!this.registerForm && this.passwordBox != null) {
                String saved = ClientConfig.rememberedPasswordFor(ClientState.rememberServerKey(),
                        ClientState.rememberUsername());
                if (ClientState.suppressRememberAutofill) {
                    saved = null;
                }
                if (saved != null && !saved.isEmpty()) {
                    this.passwordBox.setText(saved);
                    this.passwordBox.setCursor(saved.length());
                    this.rememberChecked = true;
                } else {
                    this.rememberChecked = false;
                }
            } else {
                this.rememberChecked = false;
            }
        }
        this.rebuildButtons();
    }

    private void rebuildFields(String keepPassword) {
        this.passwordBox = new TextFieldWidget(0, this.textRenderer, this.contentX, this.passBoxY, UiTheme.INPUT_W, ROW_H);
        this.passwordBox.setMaxLength(128);
        this.passwordBox.setHasBorder(true);
        this.passwordBox.method_18388((text, cursor) -> mask(text, this.showPassword));
        this.passwordBox.setFocused(true);
        if (keepPassword != null && !keepPassword.isEmpty()) {
            this.passwordBox.setText(keepPassword);
            this.passwordBox.setCursor(keepPassword.length());
        }
        if (this.registerForm) {
            this.confirmBox = new TextFieldWidget(1, this.textRenderer, this.contentX, this.confirmBoxY, UiTheme.INPUT_W, ROW_H);
            this.confirmBox.setMaxLength(128);
            this.confirmBox.setHasBorder(true);
            this.confirmBox.method_18388((text, cursor) -> mask(text, this.showConfirm));
            this.confirmBox.setFocused(false);
        } else {
            this.confirmBox = null;
        }
    }

    /** Each password box toggles independently; the eye/red slash is drawn on a native eye button. */
    private void toggleVisibility(boolean confirm) {
        if (confirm) {
            this.showConfirm = !this.showConfirm;
            if (this.confirmBox != null) {
                this.confirmBox.setCursor(this.confirmBox.getText().length());
            }
        } else {
            this.showPassword = !this.showPassword;
            if (this.passwordBox != null) {
                this.passwordBox.setCursor(this.passwordBox.getText().length());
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

    /**
     * 1.13.2 Yarn {@code ButtonWidget} is abstract (GuiButton); subclass only to attach the press
     * action. Vanilla renders the textured normal/hover/disabled states and handles clicks/sounds.
     */
    private static final class NativeButton extends ButtonWidget {
        private final Runnable action;

        NativeButton(int x, int y, int width, int height, String message, Runnable action) {
            super(0, x, y, width, height, message);
            this.action = action;
        }

        @Override
        public void method_18374(double mouseX, double mouseY) {
            this.action.run();
        }
    }

    /** Native textured buttons: primary, secondary row, and the two 20x20 eye buttons. */
    private void rebuildButtons() {
        this.passwordEye = this.addButton(new NativeButton(this.eyeX, this.passBoxY, UiTheme.EYE_SIZE,
                UiTheme.EYE_SIZE, "", () -> this.toggleVisibility(false)));
        this.confirmEye = this.addButton(new NativeButton(this.eyeX, this.confirmBoxY, UiTheme.EYE_SIZE,
                UiTheme.EYE_SIZE, "", () -> this.toggleVisibility(true)));
        this.submitButton = this.addButton(new NativeButton(this.contentX, this.submitY, UiTheme.CONTENT_W,
                ROW_H, "", () -> this.attemptSubmit()));
        this.chatButton = this.addButton(new NativeButton(this.contentX, this.secondaryY, this.chatW,
                ROW_H, "", () -> this.switchToChat()));
        this.disconnectButton = this.addButton(new NativeButton(this.discX, this.secondaryY, this.discW,
                ROW_H, "", () -> this.disconnect()));
        this.updateButtons();
    }

    /** Keeps native buttons in sync with the current form, labels and submit disabled state. */
    private void updateButtons() {
        if (this.passwordEye == null) {
            return;
        }
        this.passwordEye.x = this.eyeX;
        this.passwordEye.y = this.passBoxY;
        this.confirmEye.x = this.eyeX;
        this.confirmEye.y = this.confirmBoxY;
        this.confirmEye.visible = this.registerForm;
        this.submitButton.x = this.contentX;
        this.submitButton.y = this.submitY;
        this.submitButton.message = ClientState.text(this.registerForm ? "unilogin.gui.button.register"
                : "unilogin.gui.button.login");
        this.submitButton.active = this.canSubmit();
        this.chatButton.x = this.contentX;
        this.chatButton.y = this.secondaryY;
        this.chatButton.message = ClientState.text("unilogin.gui.button.switchToChat");
        // While an AuthSubmit is in flight, switching to CHAT is rejected (sendModeSwitch guards
        // it) and closing the GUI here would strand the player; keep the button disabled.
        this.chatButton.active = !ClientState.isPending() && ClientState.phase != ClientState.Phase.SUBMITTING;
        this.disconnectButton.x = this.discX;
        this.disconnectButton.y = this.secondaryY;
        this.disconnectButton.message = ClientState.text("unilogin.gui.button.disconnect");
    }

    private void switchToChat() {
        if (ClientState.isPending() || ClientState.phase == ClientState.Phase.SUBMITTING) {
            return;
        }
        ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
        this.removed();
        if (this.client != null) {
            this.client.setScreen(null);
        }
    }

    private void disconnect() {
        try {
            if (this.client != null && this.client.getNetworkHandler() != null) {
                this.client.getNetworkHandler().getClientConnection().disconnect(new net.minecraft.text.LiteralText(
                        ClientState.text("unilogin.gui.button.disconnect")));
            }
        } catch (Throwable ignored) {
            // disconnect failure is not fatal
        }
    }

    /** Light-grey vanilla eye; hidden state gets a red slash (no custom cyan/teal). */
    private static void drawEye(int x, int y, boolean shown) {
        int col = 0xFF000000 | UiTheme.EYE_LIGHT;
        fill(x + 5, y + 7, x + 15, y + 8, col);
        fill(x + 3, y + 8, x + 5, y + 9, col);
        fill(x + 15, y + 8, x + 17, y + 9, col);
        fill(x + 3, y + 11, x + 5, y + 12, col);
        fill(x + 15, y + 11, x + 17, y + 12, col);
        fill(x + 5, y + 12, x + 15, y + 13, col);
        fill(x + 9, y + 8, x + 11, y + 12, col);
        if (!shown) {
            int red = 0xFF000000 | UiTheme.EYE_RED;
            for (int i = 3; i <= 16; i++) {
                fill(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), red);
            }
        }
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** One coloured run of a bottom status line. */
    private static final class Run {
        final String text;
        final int color;

        Run(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    /**
     * Splits a localized template like "Time left: {seconds}s" into label/number/label runs so the
     * placeholder value is gold and the label is muted — no hard-coded English, works for all 10
     * locales (zh_cn "剩余时间：{seconds} 秒" etc.).
     */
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
            w += this.textRenderer.getStringWidth(r.text);
        }
        return w;
    }

    private void drawRunsCentered(List<Run> runs) {
        int x = this.width / 2 - this.runWidth(runs) / 2;
        for (Run r : runs) {
            this.textRenderer.drawWithShadow(r.text, x, this.statusY, r.color);
            x += this.textRenderer.getStringWidth(r.text);
        }
    }

    /** Bottom status line: Login = "Time left: 60s  ·  Attempts left: 3"; Register = countdown only. */
    private void drawStatusLine() {
        List<Run> runs = new ArrayList<>();
        int muted = 0xFF000000 | UiTheme.MUTED;
        addValueRuns(runs,
                ClientState.text("unilogin.gui.label.countdown", "seconds", "{}"),
                "{}", Integer.toString(ClientState.countdownSeconds()), muted);
        if (this.showAttempts()) {
            runs.add(new Run("  \u00b7  ", 0xFF000000 | UiTheme.SEPARATOR));
            addValueRuns(runs,
                    ClientState.text("unilogin.gui.label.remainingAttempts", "attempts", "{}"),
                    "{}", Integer.toString(Math.max(0, ClientState.remainingAttempts)), muted);
        }
        this.drawRunsCentered(runs);
    }

    @Override
    public void tick() {
        super.tick();
        if (ClientState.phase == ClientState.Phase.AUTHENTICATED || ClientState.phase == ClientState.Phase.DISCONNECTED
                || ClientState.phase == ClientState.Phase.INCOMPATIBLE || ClientState.challenge == null) {
            this.removed();
            if (this.client != null) {
                this.client.setScreen(null);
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
                this.inlineError = errorText(key);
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
            this.inlineNotice = errorText(key);
            this.inlineError = null;
        }
        if (this.inlineError != null && this.inlineNotice == null && ClientState.errorKey == null
                && ClientState.isPending()) {
            // keep the submitted error visible; pending text only when there is no error
        }
    }

    private void attemptSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        String pw = this.passwordBox.getText();
        String confirm = this.confirmBox == null ? "" : this.confirmBox.getText();
        String failure = ClientState.submit(this.registerForm, pw, confirm, !this.registerForm && this.rememberChecked);
        if (failure != null) {
            this.inlineError = errorText(failure);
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
        if (this.client == null) {
            return;
        }
        String keep = this.passwordBox == null ? "" : this.passwordBox.getText();
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        // The checkbox is Login-only and starts unchecked after a form switch (no refill).
        this.rememberChecked = false;
        this.computeLayout();
        this.rebuildFields(keep);
        this.updateButtons();
    }

    private boolean canSubmit() {
        return !ClientState.isPending() && System.currentTimeMillis() >= ClientState.retryUntil
                && ClientState.countdownSeconds() > 0;
    }

    private static int minLen() {
        return ClientState.challenge == null ? 6 : ClientState.challenge.minPasswordLength;
    }

    private static int maxLen() {
        return ClientState.challenge == null ? 64 : ClientState.challenge.maxPasswordLength;
    }

    /**
     * Fills every placeholder a GUI/auth error template may carry. The server sends only the
     * error code (and attempts/retry/ban fields), so min/max come from the live Challenge and
     * {millis}/{minutes} from the last AuthResult. {limit} (registration.maxAccountsPerIp) is
     * server-only and not on the wire: the GUI uses a template without a fabricated limit.
     */
    private static String errorText(String key) {
        if ("unilogin.error.register_ip_limit".equals(key)) {
            key = "unilogin.gui.error.register_ip_limit";
        }
        long millis = Math.max(0L, ClientState.retryUntil - System.currentTimeMillis());
        long minutes = Math.max(1L, (ClientState.banRemainingMs + 59999L) / 60000L);
        return ClientState.text(key, "min", minLen(), "max", maxLen(),
                "attempts", Math.max(0, ClientState.remainingAttempts),
                "millis", millis, "minutes", minutes);
    }

    /** Centred single-line fit: shrinks uniformly when wider than the 240 logical content width; shadowed. */
    private void drawCenteredFit(String text, int centerX, int y, int color) {
        int w = this.textRenderer.getStringWidth(text);
        float scale = w > UiTheme.CONTENT_W ? (float) UiTheme.CONTENT_W / (float) w : 1.0f;
        if (scale < 1.0f) {
            GlStateManager.pushMatrix();
            GlStateManager.translate((float) (centerX - w * scale / 2.0f), (float) y, 0.0f);
            GlStateManager.scale(scale, scale, 1.0f);
            this.textRenderer.drawWithShadow(text, 0.0f, 0.0f, color);
            GlStateManager.popMatrix();
        } else {
            this.drawCenteredString(this.textRenderer, text, centerX, y, color);
        }
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        this.updateButtons();
        this.renderDirtBackground(0);
        super.render(mouseX, mouseY, partialTicks);
        int cx = this.width / 2;

        // Heading: localized form name only, white 1x, non-bold, shadowed.
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        this.drawCenteredString(this.textRenderer, heading, cx, this.headingY,
                0xFF000000 | UiTheme.WHITE);

        this.textRenderer.drawWithShadow(ClientState.text("unilogin.gui.field.password"), this.contentX,
                this.passLabelY, 0xFF000000 | UiTheme.WHITE);
        if (this.registerForm) {
            this.textRenderer.drawWithShadow(ClientState.text("unilogin.gui.field.confirmPassword"), this.contentX,
                    this.confirmLabelY, 0xFF000000 | UiTheme.WHITE);
        }

        if (!this.registerForm) {
            this.drawRememberBox(mouseX, mouseY);
        }

        // Inline error / notice / pending (non-overlapping row).
        String info = this.inlineError != null ? this.inlineError
                : (this.inlineNotice != null ? this.inlineNotice
                : (ClientState.isPending() ? ClientState.text("unilogin.chat.wait") : null));
        int infoColor = this.inlineError != null ? (0xFF000000 | UiTheme.ERROR)
                : (this.inlineNotice != null ? (0xFF000000 | UiTheme.SUCCESS)
                : (0xFF000000 | UiTheme.NOTICE));
        if (info != null) {
            this.drawCenteredFit(info, cx, this.infoY, infoColor);
        } else if (this.registerForm && ClientState.challenge != null) {
            this.drawCenteredFit(ClientState.text("unilogin.gui.label.passwordRules",
                    "min", ClientState.challenge.minPasswordLength,
                    "max", ClientState.challenge.maxPasswordLength), cx, this.rulesY,
                    0xFF000000 | UiTheme.MUTED);
        }

        // Native text fields (black box, vanilla grey border) + manual grey placeholders:
        // #808080, no shadow, shown whenever the field is empty (focused or not), never appended.
        if (this.passwordBox != null) {
            this.passwordBox.method_18385(mouseX, mouseY, partialTicks);
            if (this.passwordBox.getText().isEmpty()) {
                this.textRenderer.method_18355(ClientState.text("unilogin.gui.placeholder.password"),
                        this.contentX + 4, this.passBoxY + 6, 0xFF000000 | UiTheme.PLACEHOLDER);
            }
        }
        if (this.registerForm && this.confirmBox != null) {
            this.confirmBox.method_18385(mouseX, mouseY, partialTicks);
            if (this.confirmBox.getText().isEmpty()) {
                this.textRenderer.method_18355(ClientState.text("unilogin.gui.placeholder.confirmPassword"),
                        this.contentX + 4, this.confirmBoxY + 6, 0xFF000000 | UiTheme.PLACEHOLDER);
            }
        }

        // Code-drawn eye/red slash overlay on the native 20x20 eye ButtonWidgets; super.render has
        // already drawn the vanilla textured buttons, so the icon stays above the button texture.
        drawEye(this.eyeX, this.passBoxY, this.showPassword);
        if (this.registerForm) {
            drawEye(this.eyeX, this.confirmBoxY, this.showConfirm);
        }

        // Bottom status line (Time left / Attempts left), last row of the card.
        drawStatusLine();

        // Tooltips last, above everything.
        if (this.passwordEye != null && this.passwordEye.isHovered()) {
            this.renderTooltip(ClientState.text(this.showPassword
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
        } else if (this.confirmEye != null && this.confirmEye.visible && this.confirmEye.isHovered()) {
            this.renderTooltip(ClientState.text(this.showConfirm
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
        }
    }

    /**
     * REMEMBER_PASSWORD_SPEC §4.2: Login-only 10x10 checkbox at (contentX, rememberY): grey #AAAAAA
     * border (white on hover), black interior, gold check (five 2px rectangles), label at
     * boxX+14/rememberY+1 with shadow (#FFFFFF when checked or hovered, else #AAAAAA).
     */
    private void drawRememberBox(int mouseX, int mouseY) {
        if (this.registerForm || this.textRenderer == null) {
            return;
        }
        int labelWidth = this.textRenderer.getStringWidth(ClientState.text("unilogin.gui.checkbox.rememberPassword"));
        boolean hover = RememberBox.hit(mouseX, mouseY, this.contentX, this.rememberY, labelWidth);
        int border = 0xFF000000 | (hover ? UiTheme.WHITE : UiTheme.MUTED);
        fill(this.contentX, this.rememberY, this.contentX + RememberBox.SIZE, this.rememberY + RememberBox.SIZE, border);
        fill(this.contentX + 1, this.rememberY + 1, this.contentX + RememberBox.SIZE - 1,
                this.rememberY + RememberBox.SIZE - 1, 0xFF000000);
        if (this.rememberChecked) {
            int gold = 0xFF000000 | UiTheme.GOLD;
            for (int[] r : RememberBox.CHECK_RECTS) {
                fill(this.contentX + r[0], this.rememberY + r[1], this.contentX + r[2], this.rememberY + r[3], gold);
            }
        }
        int labelColor = (this.rememberChecked || hover) ? UiTheme.WHITE : UiTheme.MUTED;
        this.textRenderer.drawWithShadow(ClientState.text("unilogin.gui.checkbox.rememberPassword"),
                this.contentX + RememberBox.LABEL_DX, this.rememberY + RememberBox.LABEL_DY, 0xFF000000 | labelColor);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int mx = (int) mouseX;
        int my = (int) mouseY;
        // Focus + text-field clicks (selection/cursor) on either box.
        boolean inPass = inside(mx, my, this.contentX, this.passBoxY, UiTheme.INPUT_W, ROW_H);
        boolean inConfirm = this.registerForm
                && inside(mx, my, this.contentX, this.confirmBoxY, UiTheme.INPUT_W, ROW_H);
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
        // Native ButtonWidget hits (eye/submit/secondary) are routed by super.mouseClicked below;
        // an unhandled left click inside the Login-only checkbox hit area toggles the remember
        // state and consumes the click.
        if (button == 0 && !this.registerForm
                && RememberBox.hit(mx, my, this.contentX, this.rememberY,
                        this.textRenderer.getStringWidth(ClientState.text("unilogin.gui.checkbox.rememberPassword")))) {
            this.rememberChecked = !this.rememberChecked;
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
        TextFieldWidget focused = null;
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
    public void removed() {
        this.clearSecrets();
        super.removed();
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
        if (this.client != null) {
            this.rebuildKeepingPassword();
        }
    }
}
