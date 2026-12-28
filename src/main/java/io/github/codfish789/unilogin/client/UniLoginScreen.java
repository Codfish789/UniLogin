package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.UiTheme;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.text.TextComponentString;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Modal UniLogin login/registration screen following the approved vanilla UI style v2
 * (VANILLA_PILOT_BRIEF + v2-01..v2-03, 2026-12-27), adapted to Minecraft 1.13.2
 * {@code GuiScreen}/{@code GuiTextField} and native {@link GuiButton} widgets.
 *
 * <p>Vanilla look: original dirt background via {@code drawDefaultBackground()}, white 1x title
 * and labels with shadow, native grey buttons and native black-backed text fields, 20x20 grey eye
 * buttons with a code-drawn eye/red slash, measured secondary buttons and a bottom status line.
 * No dark scrim, panels, aurora, custom button colours or custom focus border are used.</p>
 *
 * <p>All pre-existing behaviour is preserved: Enter submits, Tab switches fields, Esc is modal,
 * eye toggles are independent, inline error/notice handling, form rebuild on server form
 * changes, countdown from ClientState, no password persistence and clearing on close.</p>
 */
public final class UniLoginScreen extends GuiScreen {
    private GuiTextField passwordBox;
    private GuiTextField confirmBox;
    private VanillaButton passwordEye;
    private VanillaButton confirmEye;
    private VanillaButton submitButton;
    private VanillaButton chatButton;
    private VanillaButton disconnectButton;
    private boolean showPassword;
    private boolean showConfirm;
    private boolean registerForm;
    private boolean rememberChecked;
    private boolean rememberAutofillDone;
    private String inlineError;
    private String inlineNotice;

    // logical layout (427x240 base, vertically centred in taller canvases)
    private int offsetY;
    private int contentX;
    private int eyeX;
    private int titleY;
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

    public UniLoginScreen() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
    }

    /** Concrete native-looking grey button (GuiButton is abstract in 1.13.2). */
    private static final class VanillaButton extends GuiButton {
        VanillaButton(int id, int x, int y, int width, int height, String text) {
            super(id, x, y, width, height, text);
        }
    }

    // ------------------------------------------------------------------ layout

    private void computeLayout() {
        int w = Math.max(1, this.width);
        int h = Math.max(1, this.height);
        this.offsetY = UiTheme.verticalOffset(h);
        this.contentX = Math.round((w - UiTheme.CONTENT_W) / 2.0f);
        this.eyeX = this.contentX + UiTheme.INPUT_W + UiTheme.EYE_GAP;
        this.titleY = this.offsetY + UiTheme.TITLE_Y;
        this.statusY = this.offsetY + UiTheme.STATUS_Y;
        if (this.registerForm) {
            this.passLabelY = this.offsetY + UiTheme.REGISTER_LABEL1_Y;
            this.passBoxY = this.offsetY + UiTheme.REGISTER_INPUT1_Y;
            this.confirmLabelY = this.offsetY + UiTheme.REGISTER_LABEL2_Y;
            this.confirmBoxY = this.offsetY + UiTheme.REGISTER_INPUT2_Y;
            this.rulesY = this.offsetY + UiTheme.REGISTER_RULES_Y;
            this.rememberY = 0;
            this.infoY = this.rulesY;
            this.submitY = this.offsetY + UiTheme.REGISTER_PRIMARY_Y;
            this.secondaryY = this.offsetY + UiTheme.REGISTER_SECONDARY_Y;
        } else {
            this.passLabelY = this.offsetY + UiTheme.LOGIN_LABEL_Y;
            this.passBoxY = this.offsetY + UiTheme.LOGIN_INPUT_Y;
            this.confirmLabelY = this.offsetY + UiTheme.REGISTER_LABEL2_Y;
            this.confirmBoxY = this.offsetY + UiTheme.REGISTER_INPUT2_Y;
            this.rulesY = this.offsetY + UiTheme.REGISTER_RULES_Y;
            this.rememberY = this.offsetY + UiTheme.LOGIN_REMEMBER_Y;
            this.infoY = this.offsetY + UiTheme.LOGIN_INFO_Y;
            this.submitY = this.offsetY + UiTheme.LOGIN_PRIMARY_Y;
            this.secondaryY = this.offsetY + UiTheme.LOGIN_SECONDARY_Y;
        }
    }

    @Override
    protected void initGui() {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();
        // initGui() also runs on window resize / GUI-scale change: keep anything already typed
        // (both boxes) instead of clearing it. The autofill guard still prevents a second read
        // of the saved record on non-first init.
        String keepPw = this.passwordBox == null ? "" : this.passwordBox.getText();
        String keepCf = this.confirmBox == null ? "" : this.confirmBox.getText();
        this.rebuildFields(keepPw);
        if (this.registerForm && this.confirmBox != null && keepCf != null && !keepCf.isEmpty()) {
            this.confirmBox.setText(keepCf);
            this.confirmBox.setCursorPosition(keepCf.length());
        }
        boolean firstInit = !this.rememberAutofillDone;
        this.rememberAutofillDone = true;
        if (firstInit && !this.registerForm) {
            String saved = ClientConfig.rememberedPasswordFor(ClientConfig.currentServerKey(),
                    ClientConfig.currentUsername());
            if (saved != null && !saved.isEmpty()) {
                this.passwordBox.setText(saved);
                this.passwordBox.setCursorPosition(saved.length());
                this.rememberChecked = true;
            }
            this.rememberAutofillDone = true;
        }
        if (this.registerForm) {
            this.rememberChecked = false;
        }
    }

    private void rebuildFields(String keepPassword) {
        this.passwordBox = new GuiTextField(0, this.fontRenderer, this.contentX, this.passBoxY,
                UiTheme.INPUT_W, UiTheme.INPUT_H);
        this.passwordBox.setMaxStringLength(128);
        // Native GuiTextField look: black fill, light-grey border, no custom focus border.
        this.passwordBox.setEnableBackgroundDrawing(true);
        this.passwordBox.setTextColor(UiTheme.WHITE);
        this.passwordBox.setTextFormatter((text, cursor) -> mask(text, this.showPassword));
        this.passwordBox.setFocused(true);
        if (keepPassword != null && !keepPassword.isEmpty()) {
            this.passwordBox.setText(keepPassword);
            this.passwordBox.setCursorPosition(keepPassword.length());
        }
        if (this.registerForm) {
            this.confirmBox = new GuiTextField(1, this.fontRenderer, this.contentX, this.confirmBoxY,
                    UiTheme.INPUT_W, UiTheme.INPUT_H);
            this.confirmBox.setMaxStringLength(128);
            this.confirmBox.setEnableBackgroundDrawing(true);
            this.confirmBox.setTextColor(UiTheme.WHITE);
            this.confirmBox.setTextFormatter((text, cursor) -> mask(text, this.showConfirm));
            this.confirmBox.setFocused(false);
        } else {
            this.confirmBox = null;
        }
        this.rebuildButtons();
    }

    private void rebuildButtons() {
        int[] widths = this.secondaryWidths();
        int discX = this.contentX + widths[0] + UiTheme.SECONDARY_GAP;
        this.passwordEye = new VanillaButton(2, this.eyeX, this.passBoxY, UiTheme.EYE_SIZE,
                UiTheme.EYE_SIZE, "");
        this.confirmEye = this.registerForm ? new VanillaButton(3, this.eyeX, this.confirmBoxY,
                UiTheme.EYE_SIZE, UiTheme.EYE_SIZE, "") : null;
        this.submitButton = new VanillaButton(0, this.contentX, this.submitY, UiTheme.CONTENT_W,
                UiTheme.BUTTON_H, "");
        this.chatButton = new VanillaButton(1, this.contentX, this.secondaryY, widths[0],
                UiTheme.BUTTON_H, "");
        this.disconnectButton = new VanillaButton(2, discX, this.secondaryY, widths[1],
                UiTheme.BUTTON_H, "");
    }

    /** Each password box toggles independently; the eye is code-drawn on the vanilla button. */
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

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Light-grey code-drawn eye on the 20x20 vanilla grey button; red slash when hidden. */
    private void drawEye(int x, int y, boolean shown) {
        int col = 0xFF000000 | UiTheme.EYE_LIGHT;
        // almond outline + pupil (kept inside the 1px button border)
        GuiScreen.drawRect(x + 5, y + 7, x + 15, y + 8, col);
        GuiScreen.drawRect(x + 3, y + 8, x + 5, y + 9, col);
        GuiScreen.drawRect(x + 15, y + 8, x + 17, y + 9, col);
        GuiScreen.drawRect(x + 3, y + 11, x + 5, y + 12, col);
        GuiScreen.drawRect(x + 15, y + 11, x + 17, y + 12, col);
        GuiScreen.drawRect(x + 5, y + 12, x + 15, y + 13, col);
        GuiScreen.drawRect(x + 9, y + 8, x + 11, y + 12, col);
        if (!shown) {
            int red = 0xFF000000 | UiTheme.EYE_RED;
            for (int i = 3; i <= 16; i++) {
                GuiScreen.drawRect(x + i, y + 16 - (i - 3), x + i + 1, y + 17 - (i - 3), red);
            }
        }
    }

    private void drawCenteredShadow(String text, int cx, int top, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int w = this.fontRenderer.getStringWidth(text);
        this.fontRenderer.drawStringWithShadow(text, cx - w / 2, top, color);
    }

    /** Centred text; shrinks only if wider than maxWidth (never wraps/clips). */
    private void drawFittedCentered(String text, int cx, int top, int maxWidth, int color, boolean shadow) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int w = this.fontRenderer.getStringWidth(text);
        if (w <= maxWidth) {
            if (shadow) {
                this.fontRenderer.drawStringWithShadow(text, cx - w / 2, top, color);
            } else {
                this.drawCenteredString(this.fontRenderer, text, cx, top, color);
            }
            return;
        }
        float scale = maxWidth / (float) w;
        float startX = cx - (w * scale) / 2.0f;
        GlStateManager.pushMatrix();
        GlStateManager.translated(startX, top, 0.0D);
        GlStateManager.scaled(scale, scale, 1.0D);
        if (shadow) {
            this.fontRenderer.drawStringWithShadow(text, 0.0f, 0.0f, color);
        } else {
            this.fontRenderer.drawString(text, 0.0f, 0.0f, color);
        }
        GlStateManager.popMatrix();
        GlStateManager.resetColor();
    }

    private static final class Run {
        final String text;
        final int color;

        Run(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    private void drawRunsCentered(int cx, int top, List<Run> runs) {
        int total = 0;
        for (Run r : runs) {
            total += this.fontRenderer.getStringWidth(r.text);
        }
        int x = cx - total / 2;
        for (Run r : runs) {
            this.fontRenderer.drawString(r.text, x, top, r.color);
            x += this.fontRenderer.getStringWidth(r.text);
        }
    }

    /** Bottom status line: localized labels (grey), numbers (gold), separator (dark grey). */
    private void drawStatusLine() {
        List<Run> runs = new ArrayList<Run>();
        appendPlaceholderRuns(runs, "unilogin.gui.label.countdown", "seconds",
                String.valueOf(ClientState.countdownSeconds()));
        if (ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts)) {
            String loc = ClientState.locale();
            boolean compact = loc != null && (loc.startsWith("zh") || loc.startsWith("ja"));
            runs.add(new Run(compact ? " \u00b7 " : "  \u00b7  ", 0xFF000000 | UiTheme.SEPARATOR));
            appendPlaceholderRuns(runs, "unilogin.gui.label.remainingAttempts", "attempts",
                    String.valueOf(Math.max(0, ClientState.remainingAttempts)));
        }
        this.drawRunsCentered(this.contentX + UiTheme.CONTENT_W / 2, this.statusY, runs);
    }

    /** Split localized template at one placeholder so only the number is gold; no English literals. */
    private static void appendPlaceholderRuns(List<Run> out, String key, String placeholder, String value) {
        String marker = "\u0001";
        String templ = ClientState.text(key, placeholder, marker);
        int at = templ.indexOf(marker);
        if (at < 0) {
            out.add(new Run(templ, 0xFF000000 | UiTheme.MUTED));
            return;
        }
        out.add(new Run(templ.substring(0, at), 0xFF000000 | UiTheme.MUTED));
        out.add(new Run(value, 0xFF000000 | UiTheme.GOLD));
        out.add(new Run(templ.substring(at + marker.length()), 0xFF000000 | UiTheme.MUTED));
    }

    /** Returns {switchW, disconnectW} measured from the current localized labels. */
    private int[] secondaryWidths() {
        String switchLabel = ClientState.text("unilogin.gui.button.switchToChat");
        String disconnectLabel = ClientState.text("unilogin.gui.button.disconnect");
        return UiTheme.secondaryWidths(UiTheme.CONTENT_W, UiTheme.SECONDARY_GAP,
                this.fontRenderer.getStringWidth(switchLabel),
                this.fontRenderer.getStringWidth(disconnectLabel));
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

    // ------------------------------------------------------------------ state / input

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
    }

    private void attemptSubmit() {
        if (this.passwordBox == null) {
            return;
        }
        String pw = this.passwordBox.getText();
        String confirm = this.confirmBox == null ? "" : this.confirmBox.getText();
        String failure = ClientState.submit(this.registerForm, pw, confirm, this.rememberChecked);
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
        if (this.mc == null) {
            return;
        }
        String keep = this.passwordBox == null ? "" : this.passwordBox.getText();
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        if (this.registerForm) {
            this.rememberChecked = false;
        }
        this.computeLayout();
        this.rebuildFields(keep);
    }

    private boolean canSubmit() {
        return !ClientState.isPending() && System.currentTimeMillis() >= ClientState.retryUntil
                && ClientState.countdownSeconds() > 0;
    }

    private String infoText() {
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

    private int infoColor() {
        if (this.inlineError != null) {
            return 0xFF000000 | UiTheme.ERROR;
        }
        if (this.inlineNotice != null) {
            return 0xFF000000 | UiTheme.SUCCESS;
        }
        return 0xFF000000 | UiTheme.NOTICE;
    }

    // ------------------------------------------------------------------ render

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        this.registerForm = ClientState.form == Protocol.FORM_REGISTER;
        this.computeLayout();

        // Vanilla dirt menu background (no scrim/panel/custom theme). In-world 1.13.2
        // drawDefaultBackground() darkens the world; drawBackground(0) paints the vanilla dirt
        // tiled menu texture like the approved v2 mockup. Calling both keeps the original
        // screen's default background plus the vanilla dirt menu surface.
        this.drawDefaultBackground();
        this.drawBackground(0);
        int cx = this.contentX + UiTheme.CONTENT_W / 2;

        // White 1x non-bold title with shadow (form name only).
        String heading = ClientState.text(ClientViewPolicy.headingKey(ClientState.form));
        this.drawCenteredShadow(heading, this.width / 2, this.titleY, 0xFF000000 | UiTheme.WHITE);

        // White labels with shadow, left-aligned to the input edge.
        this.fontRenderer.drawStringWithShadow(ClientState.text("unilogin.gui.field.password"),
                this.contentX, this.passLabelY, 0xFF000000 | UiTheme.WHITE);
        if (this.registerForm) {
            this.fontRenderer.drawStringWithShadow(ClientState.text("unilogin.gui.field.confirmPassword"),
                    this.contentX, this.confirmLabelY, 0xFF000000 | UiTheme.WHITE);
        } else {
            this.drawRememberCheckbox(mouseX, mouseY);
        }

        // Manual #808080 placeholders (no shadow), drawn after the field; empty-only.
        if (this.passwordBox != null) {
            this.passwordBox.drawTextField(mouseX, mouseY, partialTicks);
            if (this.passwordBox.getText().isEmpty()) {
                this.fontRenderer.drawString(ClientState.text("unilogin.gui.placeholder.password"),
                        this.contentX + 4, this.passBoxY + 6, 0xFF000000 | UiTheme.PLACEHOLDER);
            }
        }
        if (this.registerForm && this.confirmBox != null) {
            this.confirmBox.drawTextField(mouseX, mouseY, partialTicks);
            if (this.confirmBox.getText().isEmpty()) {
                this.fontRenderer.drawString(ClientState.text("unilogin.gui.placeholder.confirmPassword"),
                        this.contentX + 4, this.confirmBoxY + 6, 0xFF000000 | UiTheme.PLACEHOLDER);
            }
        }

        // Vanilla grey 20x20 eye buttons with code-drawn eye/red slash on top.
        this.passwordEye.x = this.eyeX;
        this.passwordEye.y = this.passBoxY;
        this.passwordEye.render(mouseX, mouseY, partialTicks);
        this.drawEye(this.eyeX, this.passBoxY, this.showPassword);
        boolean hovConfirmEye = false;
        if (this.registerForm && this.confirmEye != null) {
            this.confirmEye.x = this.eyeX;
            this.confirmEye.y = this.confirmBoxY;
            this.confirmEye.render(mouseX, mouseY, partialTicks);
            this.drawEye(this.eyeX, this.confirmBoxY, this.showConfirm);
        }

        // Rules line (register, when no info replaces it) OR inline error/notice/pending line.
        String info = this.infoText();
        int infoColor = this.infoColor();
        if (this.registerForm) {
            if (info != null) {
                this.drawFittedCentered(info, cx, this.infoY, UiTheme.CONTENT_W, infoColor, true);
            } else if (ClientState.challenge != null) {
                String rules = ClientState.text("unilogin.gui.label.passwordRules",
                        "min", ClientState.challenge.minPasswordLength,
                        "max", ClientState.challenge.maxPasswordLength);
                this.drawFittedCentered(rules, cx, this.rulesY, UiTheme.CONTENT_W,
                        0xFF000000 | UiTheme.MUTED, true);
            }
        } else if (info != null) {
            this.drawFittedCentered(info, cx, this.infoY, UiTheme.CONTENT_W, infoColor, true);
        }

        // Native grey buttons (vanilla texture/bevel/hover/disabled + white shadowed labels).
        int[] widths = this.secondaryWidths();
        int switchW = widths[0];
        int disconnectW = widths[1];
        int disconnectX = this.contentX + switchW + UiTheme.SECONDARY_GAP;
        String submitLabel = ClientState.text(this.registerForm ? "unilogin.gui.button.register"
                : "unilogin.gui.button.login");
        this.submitButton.x = this.contentX;
        this.submitButton.y = this.submitY;
        this.submitButton.width = UiTheme.CONTENT_W;
        this.submitButton.height = UiTheme.BUTTON_H;
        this.submitButton.displayString = submitLabel;
        this.submitButton.enabled = this.canSubmit();
        this.submitButton.render(mouseX, mouseY, partialTicks);
        this.chatButton.x = this.contentX;
        this.chatButton.y = this.secondaryY;
        this.chatButton.width = switchW;
        this.chatButton.height = UiTheme.BUTTON_H;
        this.chatButton.displayString = ClientState.text("unilogin.gui.button.switchToChat");
        // While an AuthSubmit is in flight, switching to CHAT is rejected (sendModeSwitch guards
        // it) and closing the GUI here would strand the player; keep the button disabled.
        this.chatButton.enabled = !ClientState.isPending() && ClientState.phase != ClientState.Phase.SUBMITTING;
        this.chatButton.render(mouseX, mouseY, partialTicks);
        this.disconnectButton.x = disconnectX;
        this.disconnectButton.y = this.secondaryY;
        this.disconnectButton.width = disconnectW;
        this.disconnectButton.height = UiTheme.BUTTON_H;
        this.disconnectButton.displayString = ClientState.text("unilogin.gui.button.disconnect");
        this.disconnectButton.enabled = true;
        this.disconnectButton.render(mouseX, mouseY, partialTicks);

        // Bottom status line inside the screen (below secondary row, near the bottom edge).
        this.drawStatusLine();

        // Tooltips last (native hover text).
        boolean hovPassEye = inside(mouseX, mouseY, this.eyeX, this.passBoxY, UiTheme.EYE_SIZE, UiTheme.EYE_SIZE);
        if (hovPassEye) {
            this.drawHoveringText(ClientState.text(this.showPassword
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
        } else if (this.registerForm && inside(mouseX, mouseY, this.eyeX, this.confirmBoxY,
                UiTheme.EYE_SIZE, UiTheme.EYE_SIZE)) {
            hovConfirmEye = true;
            this.drawHoveringText(ClientState.text(this.showConfirm
                    ? "unilogin.gui.button.hidePassword" : "unilogin.gui.button.showPassword"), mouseX, mouseY);
        }
    }

    /** Login-only remember-password checkbox: vanilla 10x10 box, gold tick, shadowed label. */
    private void drawRememberCheckbox(int mouseX, int mouseY) {
        if (this.registerForm || this.passwordBox == null || this.rememberY <= 0) {
            return;
        }
        String label = ClientState.text("unilogin.gui.checkbox.rememberPassword");
        int boxX = this.contentX;
        int y = this.rememberY;
        boolean hover = UiTheme.rememberHit(mouseX, mouseY, boxX, y, this.fontRenderer.getStringWidth(label));
        int border = 0xFF000000 | (hover ? UiTheme.WHITE : UiTheme.RULES_GRAY);
        GuiScreen.drawRect(boxX, y, boxX + 10, y + 10, border);
        GuiScreen.drawRect(boxX + 1, y + 1, boxX + 9, y + 9, 0xFF000000);
        if (this.rememberChecked) {
            int gold = 0xFF000000 | UiTheme.GOLD;
            GuiScreen.drawRect(boxX + 2, y + 5, boxX + 4, y + 7, gold);
            GuiScreen.drawRect(boxX + 3, y + 6, boxX + 5, y + 8, gold);
            GuiScreen.drawRect(boxX + 5, y + 4, boxX + 7, y + 6, gold);
            GuiScreen.drawRect(boxX + 6, y + 3, boxX + 8, y + 5, gold);
            GuiScreen.drawRect(boxX + 7, y + 2, boxX + 9, y + 4, gold);
        }
        this.fontRenderer.drawStringWithShadow(label, boxX + 14, y + 1,
                0xFF000000 | UiTheme.rememberTextColor(this.rememberChecked, hover));
    }

    // ------------------------------------------------------------------ mouse / keyboard

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int mx = (int) mouseX;
        int my = (int) mouseY;
        this.computeLayout();
        if (!this.registerForm && button == 0 && this.rememberY > 0) {
            String label = ClientState.text("unilogin.gui.checkbox.rememberPassword");
            if (UiTheme.rememberHit(mx, my, this.contentX, this.rememberY,
                    this.fontRenderer.getStringWidth(label))) {
                this.rememberChecked = !this.rememberChecked;
                return true;
            }
        }
        if (button == 0) {
            if (inside(mx, my, this.eyeX, this.passBoxY, UiTheme.EYE_SIZE, UiTheme.EYE_SIZE)) {
                this.toggleVisibility(false);
                return true;
            }
            if (this.registerForm && inside(mx, my, this.eyeX, this.confirmBoxY,
                    UiTheme.EYE_SIZE, UiTheme.EYE_SIZE)) {
                this.toggleVisibility(true);
                return true;
            }
            if (inside(mx, my, this.contentX, this.submitY, UiTheme.CONTENT_W, UiTheme.BUTTON_H)) {
                this.attemptSubmit();
                return true;
            }
            int[] widths = this.secondaryWidths();
            int switchW = widths[0];
            int disconnectX = this.contentX + switchW + UiTheme.SECONDARY_GAP;
            if (inside(mx, my, this.contentX, this.secondaryY, switchW, UiTheme.BUTTON_H)) {
                if (!ClientState.isPending() && ClientState.phase != ClientState.Phase.SUBMITTING) {
                    ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
                    this.onGuiClosed();
                    if (this.mc != null) {
                        this.mc.displayGuiScreen(null);
                    }
                }
                return true;
            }
            if (inside(mx, my, disconnectX, this.secondaryY, widths[1], UiTheme.BUTTON_H)) {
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
        // Focus + text-field clicks (selection/cursor) on either native box.
        boolean inPass = inside(mx, my, this.contentX, this.passBoxY, UiTheme.INPUT_W, UiTheme.INPUT_H);
        boolean inConfirm = this.registerForm
                && inside(mx, my, this.contentX, this.confirmBoxY, UiTheme.INPUT_W, UiTheme.INPUT_H);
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
