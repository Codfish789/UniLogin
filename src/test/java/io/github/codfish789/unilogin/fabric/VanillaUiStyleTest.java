package io.github.codfish789.unilogin.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

import io.github.codfish789.unilogin.core.client.UiTheme;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Vanilla UI style v2 rollout (1.16.5/1.17.1 Fabric): approved layout metrics, measured secondary
 * button widths, original dirt/white/grey palette (no dark theme/aurora), default 60s/3, HUD title
 * gold bold (no gradient) and the legacy {@code &8[&bUniLogin&8]&r } chat prefix.
 */
class VanillaUiStyleTest {
    @TempDir
    Path tmp;

    private static String src(String rel) throws Exception {
        Path p = Paths.get(rel);
        if (!Files.isRegularFile(p)) {
            p = Paths.get("1.16.5-Fabric", rel);
            if (!Files.isRegularFile(p)) {
                p = Paths.get("1.17.1-Fabric", rel);
            }
        }
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void approvedVanillaLayoutMetricsArePinned() {
        assertEquals(22, UiTheme.TITLE_Y);
        assertEquals(62, UiTheme.REGISTER_LABEL1_Y);
        assertEquals(72, UiTheme.REGISTER_INPUT1_Y);
        assertEquals(97, UiTheme.REGISTER_LABEL2_Y);
        assertEquals(107, UiTheme.REGISTER_INPUT2_Y);
        assertEquals(131, UiTheme.REGISTER_RULES_Y);
        assertEquals(154, UiTheme.REGISTER_PRIMARY_Y);
        assertEquals(182, UiTheme.REGISTER_SECONDARY_Y);
        assertEquals(88, UiTheme.LOGIN_LABEL_Y);
        assertEquals(98, UiTheme.LOGIN_INPUT_Y);
        assertEquals(124, UiTheme.LOGIN_REMEMBER_Y);
        assertEquals(138, UiTheme.LOGIN_INFO_Y);
        assertEquals(150, UiTheme.LOGIN_PRIMARY_Y);
        assertEquals(178, UiTheme.LOGIN_SECONDARY_Y);
        assertEquals(207, UiTheme.STATUS_Y);
        assertEquals(0, UiTheme.verticalOffset(240));
        assertEquals(60, UiTheme.verticalOffset(360));
        assertEquals(240, UiTheme.CONTENT_W);
        assertEquals(216, UiTheme.INPUT_W);
        assertEquals(20, UiTheme.INPUT_H);
        assertEquals(20, UiTheme.EYE_SIZE);
        assertEquals(20, UiTheme.BUTTON_H);
        assertEquals(0xFFAA00, UiTheme.GOLD);
        assertEquals(0xAAAAAA, UiTheme.MUTED);
        assertEquals(0x555555, UiTheme.SEPARATOR);
        assertEquals(0x808080, UiTheme.PLACEHOLDER);
    }

    @Test
    void secondaryButtonsUseMeasuredWidthPlusPaddingWithoutClipping() {
        int[] target = UiTheme.secondaryWidths(240, 4, 100, 45);
        assertEquals(158, target[0], "switch sample target");
        assertEquals(78, target[1], "disconnect sample target");
        assertEquals(240, target[0] + 4 + target[1]);

        int[] measured = UiTheme.secondaryWidths(240, 4, 130, 70);
        assertTrue(measured[0] >= 130 + 16, "switch >= text width + 16");
        assertTrue(measured[1] >= 70 + 16, "disconnect >= text width + 16");
        assertEquals(240, measured[0] + 4 + measured[1]);

        int[] overflow = UiTheme.secondaryWidths(240, 4, 150, 100);
        assertEquals(166, overflow[0]);
        assertEquals(116, overflow[1]);
        assertTrue(overflow[0] + 4 + overflow[1] > 240, "overflow explicitly reported, not clipped");
    }

    @Test
    void guiSourceIsVanillaAndHasNoDarkThemeAurora() throws Exception {
        String screen = src("src/main/java/io/github/codfish789/unilogin/fabric/client/LoginScreen.java");
        assertTrue(screen.contains("renderBackgroundTexture(0)"), "vanilla dirt menu background");
        assertTrue(screen.contains("UiTheme.STATUS_Y"), "bottom status line pinned");
        assertTrue(screen.contains("UiTheme.secondaryWidths"), "measured secondary button widths");
        assertTrue(screen.contains("new ButtonWidget("), "native grey ButtonWidgets");
        assertTrue(screen.contains("new TextFieldWidget("), "native TextFieldWidgets");
        // Manual grey placeholders (native suggestion text removed): #808080, no shadow, x+4, only while empty.
        assertFalse(screen.contains("new LiteralText(ClientLang.t(\"unilogin.gui.placeholder"),
                "no native suggestion placeholder text in the field constructors");
        assertTrue(screen.contains("this.textRenderer.draw(matrices, ClientLang.t(\"unilogin.gui.placeholder.password\")")
                        && screen.contains("this.textRenderer.draw(matrices, ClientLang.t(\"unilogin.gui.placeholder.confirmPassword\")"),
                "placeholders drawn without shadow");
        assertTrue(screen.contains("this.contentX + 4") && screen.contains("this.passFieldY + 6")
                        && screen.contains("this.confirmFieldY + 6") && screen.contains("getText().isEmpty()")
                        && screen.contains("0xFF808080"),
                "manual #808080 placeholders at contentX+4, boxY+6, while the field is empty");
        // rules/errors use fitted shadowed scaling (max 240 logical px, never truncated).
        assertTrue(screen.contains("private void drawCenteredFit(") && screen.contains("UiTheme.CONTENT_W / (float) w")
                        && screen.contains("this.textRenderer.drawWithShadow(matrices, text, 0.0f, 0.0f, color)"),
                "fitted shadowed rules/errors");
        assertTrue(screen.contains("drawCenteredFit(matrices, error, this.infoY, errorColor)")
                        && screen.contains("drawCenteredFit(matrices, ClientLang.t(\"unilogin.gui.label.passwordRules\""),
                "error and rules use drawCenteredFit");
        assertFalse(screen.contains("drawCenteredTrimmed(matrices, error")
                        || screen.contains("drawCenteredTrimmed(matrices, ClientLang.t(\"unilogin.gui.label.passwordRules\""),
                "no trimmed error/rules");
        for (String banned : new String[]{"0xD0101018", "0xFF24242C", "0xFF4A4A5A", "0xFF2E2E38",
                "0xFF9AE6A0", "0xFF9090A0", "drawGradientRect", "gradient"}) {
            assertFalse(screen.contains(banned), "vanilla v2 screen must not use dark-theme token: " + banned);
        }
    }

    @Test
    void defaultsAre60SecondsAnd3Attempts() {
        UniLoginConfig c = UniLoginConfig.defaults();
        assertEquals(60, c.protocol.authTimeoutSeconds, "default auth timeout 60s (UI shows the real value)");
        assertEquals(3, c.auth.maxFailuresPerConnection, "default attempts 3");
    }

    @Test
    void i18nVanillaPaletteAndLegacyPrefixArePinned() {
        I18n i18n = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
        for (String loc : I18n.BUILTIN_LOCALES) {
            assertEquals("&8[&bUniLogin&8]&r ", i18n.builtinDictionary(loc).get("unilogin.chat.prefix"),
                    loc + " keeps the original vanilla prefix (no gradient/hex)");
            assertFalse(i18n.builtinDictionary(loc).get("unilogin.reminder.subtitle.register").contains("&l"),
                    loc + " subtitle not bold");
            assertFalse(i18n.builtinDictionary(loc).get("unilogin.reminder.subtitle.login").contains("&l"),
                    loc + " subtitle not bold");
            String bar = i18n.format(loc, "unilogin.reminder.actionbar",
                    io.github.codfish789.unilogin.core.util.J8.map("seconds", 60, "attempts", 3));
            assertFalse(bar.contains("&l"), loc + " actionbar not bold");
            assertFalse(bar.contains("#"), loc + " no hex colors: " + bar);
            assertTrue(bar.contains("60") && bar.contains("3"), loc + " actionbar numbers: " + bar);
            String inv = i18n.format(loc, "unilogin.error.invalid_password",
                    io.github.codfish789.unilogin.core.util.J8.map("attempts", 2));
            assertTrue(inv.contains("2"), loc + " invalid_password gets attempts: " + inv);
            assertFalse(inv.contains("{prefix}") || inv.contains("{attempts}"), loc + " rendered error leaked placeholder: " + inv);
        }
        assertEquals("{prefix}&eNot registered. Use &a/register &7<password> <confirm>&e.",
                i18n.builtinDictionary("en_us").get("unilogin.chat.guide.register"));
        assertEquals("{prefix}&ePlease log in: &a/login &7<password>&e. {guiButton}",
                i18n.builtinDictionary("en_us").get("unilogin.chat.guide.login"));
        assertEquals("&cIncorrect password. &62&c attempts left.",
                i18n.format("en_us", "unilogin.error.invalid_password",
                        io.github.codfish789.unilogin.core.util.J8.map("attempts", 2)));
        assertEquals("{prefix}&aLogin successful. Welcome back!", i18n.builtinDictionary("en_us").get("unilogin.chat.login.success"));
        assertEquals("{prefix}&e请登录：&a/login &7<密码>&e。 {guiButton}", i18n.builtinDictionary("zh_cn").get("unilogin.chat.guide.login"));
        assertEquals("&c密码错误，还可尝试 &62&c 次。",
                i18n.format("zh_cn", "unilogin.error.invalid_password",
                        io.github.codfish789.unilogin.core.util.J8.map("attempts", 2)));
    }

    @Test
    void invalidPasswordErrorArgsCarryRealRemainingAttempts() throws Exception {
        Class<?> state = Class.forName("io.github.codfish789.unilogin.fabric.client.ClientAuthState");
        Field pendingRequestId = state.getDeclaredField("pendingRequestId");
        pendingRequestId.setAccessible(true);
        Method onResult = state.getDeclaredMethod("onResult", Messages.AuthResult.class);
        onResult.setAccessible(true);
        Field errorArgsField = state.getDeclaredField("errorArgs");
        errorArgsField.setAccessible(true);

        // code 1 == ERR_INVALID_PASSWORD; a non-zero pendingRequestId makes the result current.
        pendingRequestId.setLong(null, 4242L);
        onResult.invoke(null, new Messages.AuthResult(1, 4242L, 1, 2, 0, 0, 0));
        @SuppressWarnings("unchecked")
        Map<String, Object> args = (Map<String, Object>) errorArgsField.get(null);
        assertEquals(2, args.get("attempts"), "invalid_password errorArgs must carry the real remaining attempts");
        I18n i18n = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
        String shown = i18n.format("en_us", "unilogin.error.invalid_password", args);
        assertTrue(shown.contains("2") && shown.contains("attempts left"), "inline error uses the real attempts: " + shown);
        assertFalse(shown.contains("{attempts}"), "inline error must not leak the literal placeholder: " + shown);

        // Exhausted attempts stay 0 rather than going negative.
        pendingRequestId.setLong(null, 4343L);
        onResult.invoke(null, new Messages.AuthResult(1, 4343L, 1, 0, 0, 0, 0));
        @SuppressWarnings("unchecked")
        Map<String, Object> zeroArgs = (Map<String, Object>) errorArgsField.get(null);
        assertEquals(0, zeroArgs.get("attempts"), "0 remaining attempts must be exposed as 0 in errorArgs");
    }

    @Test
    void hudTitleIsSingleGoldBoldNoGradient() throws Exception {
        String server = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        int a = server.indexOf("private Text reminderTitleComponent(AuthSession s, ServerPlayerEntity p, boolean register) {");
        assertTrue(a > 0, "reminderTitleComponent present");
        int b = server.indexOf("private Text reminderSubtitleComponent", a);
        String body = server.substring(a, b);
        assertTrue(body.contains("TextColor.fromRgb(0xFFAA00)") && body.contains("withBold(true)"),
                "title is gold bold single colour: " + body);
        assertFalse(body.contains("gradientRgb") || body.contains("TITLE_OPEN_BRACKET_RGB"),
                "title must not use the aurora gradient any more");
    }

    @Test
    void chatPrefixIsAutoAddedOnceAndNeverForConsole() {
        assertEquals("&8[&bUniLogin&8]&r &cIncorrect password. &62&c attempts left.",
                ChatFx.withChatPrefix("&cIncorrect password. &62&c attempts left."));
        String prefixed = "&8[&bUniLogin&8]&r &ePlease log in: &a/login &7<password>&e.";
        assertEquals(prefixed, ChatFx.withChatPrefix(prefixed), "existing prefix is not duplicated");
        assertEquals("", ChatFx.withChatPrefix(""));
        assertEquals("&8[&bUniLogin&8]&r &aOK", ChatFx.withChatPrefix("&aOK"));
    }
}
