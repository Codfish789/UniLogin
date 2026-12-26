package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.codfish789.unilogin.core.client.UiStyle;
import io.github.codfish789.unilogin.core.i18n.I18n;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import org.junit.jupiter.api.Test;

/**
 * Unified UI style v1 pilot: HUD weight/palette templates and the gradient-prefix/palette
 * Component builder used by ForgeBridge.chat. Pure i18n template + Components checks (real-client
 * rendering is captured separately in the pilot screenshots).
 */
class UiChatComponentsTest {
    private static final I18n TEXT = new I18n("en_us", null, null);

    private static String plain(String loc, String key, Object... args) {
        return I18n.stripFormatting(TEXT.text(loc, key, args));
    }

    private static String chatLine(String loc, String key, Object... args) {
        String prefix = TEXT.text(loc, "unilogin.chat.prefix");
        String button = TEXT.text(loc, "unilogin.chat.button.gui");
        List<Object> all = new ArrayList<>();
        for (Object a : args) {
            all.add(a);
        }
        all.add("prefix");
        all.add(prefix);
        all.add("guiButton");
        all.add(button);
        return TEXT.text(loc, key, all.toArray());
    }

    @Test
    void allLocalesHaveNonBoldHudTemplatesWithApprovedPalette() {
        for (String loc : I18n.BUILTIN) {
            Map<String, String> m = TEXT.snapshot(loc);
            String subR = m.get("unilogin.reminder.subtitle.register");
            String subL = m.get("unilogin.reminder.subtitle.login");
            String bar = m.get("unilogin.reminder.actionbar");
            for (String s : new String[]{subR, subL, bar}) {
                assertFalse(s.contains("&l"), loc + " HUD template must not be bold: " + s);
            }
            assertTrue(subR.startsWith("&#67E8F9/register &#94A3B8"), loc + " subtitle register palette: " + subR);
            assertTrue(subL.startsWith("&#67E8F9/login &#94A3B8"), loc + " subtitle login palette: " + subL);
            assertTrue(bar.contains("&#94A3B8") && bar.contains("&#FBBF24") && bar.contains("&#475569"),
                    loc + " actionbar labels/numbers/separator palette: " + bar);
            assertTrue(bar.contains("{seconds}") && bar.contains("{attempts}"), loc + " actionbar placeholders");
        }
        assertEquals("Time left: 60s  ·  Attempts left: 3",
                plain("en_us", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("剩余时间：60 秒  ·  剩余次数：3",
                plain("zh_cn", "unilogin.reminder.actionbar", "seconds", 60, "attempts", 3));
        assertEquals("/register <password> <confirm>", plain("en_us", "unilogin.reminder.subtitle.register"));
        assertEquals("/login <password>", plain("en_us", "unilogin.reminder.subtitle.login"));
        assertEquals("/register <密码> <确认密码>", plain("zh_cn", "unilogin.reminder.subtitle.register"));
        assertEquals("/login <密码>", plain("zh_cn", "unilogin.reminder.subtitle.login"));
    }

    @Test
    void coreChatCopyMatchesApprovedEnAndZhSamples() {
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] 尚未注册，请使用 /register <密码> <确认密码>。",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.register")));
        assertEquals("[UniLogin] Please log in: /login <password>.  [Window login]",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] 请登录：/login <密码>。 [窗口登录]",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.login")));
        assertEquals("[UniLogin] Not registered yet (42s left). Use /register <password> <confirm>.",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("[UniLogin] 仍未注册（剩余 42 秒），请使用 /register <密码> <确认密码>。",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", 42)));
        assertEquals("Incorrect password. 2 attempts left.",
                plain("en_us", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("密码错误，还可尝试 2 次。", plain("zh_cn", "unilogin.error.invalid_password", "attempts", 2));
        assertEquals("[UniLogin] Login successful. Welcome back!",
                I18n.stripFormatting(chatLine("en_us", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] 登录成功，欢迎回来！",
                I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.login.success")));
        assertEquals("[UniLogin] Logged out.", I18n.stripFormatting(chatLine("en_us", "unilogin.chat.logout.success")));
        assertEquals("[UniLogin] 已登出。", I18n.stripFormatting(chatLine("zh_cn", "unilogin.chat.logout.success")));
    }

    @Test
    void stripFormattingRemovesHexTokensAndClickableBrackets() {
        assertEquals("foo 2 <bar>", I18n.stripFormatting("&#F87171foo&#FBBF24 2&#94A3B8 <bar>"));
        assertEquals("B", I18n.stripFormatting("[[B|/login gui]]"));
        assertEquals("[Window login]", I18n.stripFormatting("&#67E8F9[[[Window login]|/login gui]]&#F8FAFC"));
        assertEquals("[窗口登录]", I18n.stripFormatting("&#67E8F9[[[窗口登录]|/login gui]]&#F8FAFC"));
    }

    @Test
    void gradientPrefixIsPerCharacterAuroraAndTextUsesPalette() {
        String raw = "[UniLogin] Not registered. Use &#67E8F9/register &#94A3B8<password> <confirm>&#F8FAFC.";
        Component c = Components.fromLegacy(raw);
        assertEquals("[UniLogin] Not registered. Use /register <password> <confirm>.", c.getString());
        List<Component> leaves = leaves(c);
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            Component leaf = leaves.get(i);
            prefix.append(leaf.getString());
            assertEquals(UiStyle.auroraRgb(i, 10), colorOf(leaf), "prefix char " + i + " leaf=[" + leaf.getString() + "] aurora colour");
        }
        assertEquals("[UniLogin]", prefix.toString());
        assertEquals(UiStyle.TEXT, colorOf(leaves.get(10)), "space after prefix is neutral");
        assertTrue(findLeaf(leaves, "/register").getString().contains("/register"));
        assertEquals(UiStyle.CYAN, colorOf(findLeaf(leaves, "/register")), "commands are cyan #67E8F9");
        assertEquals(UiStyle.MUTED, colorOf(findLeaf(leaves, "<password>")), "args are slate #94A3B8");
        Component last = leaves.get(leaves.size() - 1);
        assertTrue(last.getString().endsWith("."));
        assertEquals(UiStyle.TEXT, colorOf(last), "neutral body #F8FAFC");
        assertTrue(Components.hasChatPrefix("[UniLogin] x"));
        assertTrue(Components.hasChatPrefix("&8[&bUniLogin&8]&r x"));
        assertFalse(Components.hasChatPrefix("hello"));
        assertEquals("[UniLogin] Hi", Components.fromLegacy("&8[&bUniLogin&8]&r &aHi").getString(),
                "legacy prefixed strings use the same gradient prefix");
    }

    @Test
    void errorRunsAreRedWithGoldNumberAndClickableIsPreserved() {
        String msg = "[UniLogin] " + TEXT.text("en_us", "unilogin.error.invalid_password", "attempts", 2);
        Component err = Components.fromLegacy(msg);
        assertEquals("[UniLogin] Incorrect password. 2 attempts left.", err.getString());
        List<Component> leaves = leaves(err);
        assertEquals(UiStyle.RED, colorOf(findLeaf(leaves, "Incorrect password.")), "error body red");
        assertEquals(UiStyle.GOLD, colorOf(findLeaf(leaves, "2")), "attempt number gold");
        Component tail = null;
        for (Component leaf : leaves) {
            if (leaf.getString().contains("attempts left")) {
                tail = leaf;
            }
        }
        assertNotNull(tail);
        assertEquals(UiStyle.RED, colorOf(tail), "error colour restored after the number");

        String login = I18n.stripFormatting(chatLine("en_us", "unilogin.chat.guide.login"));
        Component guide = Components.fromLegacy(chatLine("en_us", "unilogin.chat.guide.login"));
        assertEquals(login, guide.getString());
        ClickEvent ev = findClick(guide);
        assertNotNull(ev, "[Window login] must stay clickable");
        assertEquals(ClickEvent.Action.RUN_COMMAND, ev.getAction());
        assertEquals("/login gui", ev.getValue());
        assertEquals("[Window login]", findLeaf(leaves(guide), "[Window login]").getString());
        assertEquals(UiStyle.CYAN, colorOf(findLeaf(leaves(guide), "[Window login]")));
    }

    @Test
    void sourcePinsCoverGradientPrefixBoldTitleAndCoreCopy() throws Exception {
        for (String loc : I18n.BUILTIN) {
            assertEquals("[UniLogin] ", TEXT.snapshot(loc).get("unilogin.chat.prefix"),
                    loc + " chat.prefix i18n value is the unified plain prefix (styled by Components)");
        }
        String components = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/Components.java")), StandardCharsets.UTF_8);
        assertTrue(components.contains("gradientPrefix()") && components.contains("UiStyle.auroraRgb(idx, len)"),
                "prefix uses per-character aurora gradient");
        assertTrue(components.contains("ClickEvent.Action.RUN_COMMAND"), "clickable [Window login] retained");
        String bridge = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java")), StandardCharsets.UTF_8);
        assertTrue(bridge.contains("Components.hasChatPrefix(raw) ? raw : Components.CHAT_PREFIX + raw"),
                "ForgeBridge.chat adds the gradient prefix to every message");
        assertTrue(bridge.contains("String full = \"[\" + \" \" + (text == null ? \"\" : text) + \" \" + \"]\""),
                "HUD title gradient spans the full [ Register ] / [ Login ] string including brackets");
        assertTrue(bridge.contains(".withBold(true)"), "HUD title stays bold");
        assertTrue(bridge.contains("ClientboundSetSubtitleTextPacket(") && bridge.contains("Components.fromLegacy"),
                "subtitle goes through the hex-palette Components path");
    }

    private static int colorOf(Component c) {
        TextColor tc = c.getStyle().getColor();
        assertNotNull(tc, "leaf must carry explicit palette colour: " + c.getString());
        return tc.getValue();
    }

    private static Component findLeaf(List<Component> leaves, String needle) {
        for (Component c : leaves) {
            if (c.getString().contains(needle)) {
                return c;
            }
        }
        throw new AssertionError("no leaf containing " + needle + " in " + leaves);
    }

    private static List<Component> leaves(Component c) {
        List<Component> out = new ArrayList<>();
        collect(c, out);
        return out;
    }

    private static void collect(Component c, List<Component> out) {
        if (c.getSiblings().isEmpty()) {
            if (!c.getString().isEmpty()) {
                out.add(c);
            }
            return;
        }
        for (Component child : c.getSiblings()) {
            collect(child, out);
        }
    }

    private static ClickEvent findClick(Component c) {
        ClickEvent ev = c.getStyle().getClickEvent();
        if (ev != null) {
            return ev;
        }
        for (Component child : c.getSiblings()) {
            ev = findClick(child);
            if (ev != null) {
                return ev;
            }
        }
        return null;
    }
}
