package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.config.ConfigManager;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import io.github.codfish789.unilogin.i18n.I18n;
import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 1.6.4-specific adaptations on top of the shared pure-core tests: virtual UUID API
 * strategy (API.md 3.3), the single {@code unilogin} channel, Protocol 1 header bytes,
 * the 1.6.4 default config (UX_STANDARD keys, 60s timeout) and the 1.6.4 chat wording.
 */
public class Legacy164Test {

    @Test
    public void virtualUuidIsStableCaseInsensitiveAndNeverStored() {
        UUID a = UniLoginRuntime.virtualUuid("Steve");
        UUID b = UniLoginRuntime.virtualUuid("sTeVe");
        assertNotNull(a);
        assertEquals(a, b);
        UUID expected = UUID.nameUUIDFromBytes(
                "OfflinePlayer:steve".getBytes(StandardCharsets.UTF_8));
        assertEquals(expected, a);
        assertEquals(expected, UniLoginRuntime.virtualUuid("steve"));
        // deliberately NOT the mixed-case offline UUID: the per-account primary key is
        // the normalised lowercase username (API.md 3.3).
        assertNotEquals(UUID.nameUUIDFromBytes(
                "OfflinePlayer:Steve".getBytes(StandardCharsets.UTF_8)), a);
        // invalid/empty/too-long names give null, never throw
        assertNull(UniLoginRuntime.virtualUuid(null));
        assertNull(UniLoginRuntime.virtualUuid(""));
        assertNull(UniLoginRuntime.virtualUuid("bad name"));
        assertNull(UniLoginRuntime.virtualUuid("aVeryLongUserNameX"));
    }

    @Test
    public void channelIsUniloginOnly() {
        assertEquals("unilogin", NetworkChannel.CHANNEL);
        assertEquals(8, NetworkChannel.CHANNEL.length());
        assertFalse("unilogin:auth".equals(NetworkChannel.CHANNEL));
        assertEquals(32767, NetworkChannel.MAX_CUSTOM_PAYLOAD);
    }

    @Test
    public void wirePrefixIsDiscriminatorThenAppFrame() throws Exception {
        // S2C_MODE_STATE: [u8 type=0x02] || "ULGN" || u16be protocol=1 || u8 type=0x02 | fields
        Frames.ModeState msg = new Frames.ModeState(Frames.UI_CHAT, false,
                Frames.REASON_SERVER_DEFAULT, 60);
        byte[] wire = Frames.toWire(msg);
        // wire = 1-byte discriminator + appFrame (7-byte header + ModeState fields)
        assertEquals(Frames.MODE_STATE_LENGTH + 1, wire.length);
        assertEquals(13, wire.length);
        assertEquals((byte) Frames.S2C_MODE_STATE, wire[0]); // discriminator = messageType
        assertEquals('U', wire[1]);
        assertEquals('L', wire[2]);
        assertEquals('G', wire[3]);
        assertEquals('N', wire[4]);
        assertEquals(0, wire[5]);
        assertEquals(1, wire[6]); // protocolVersion u16be = 1
        assertEquals((byte) Frames.S2C_MODE_STATE, wire[7]); // appFrame messageType
        assertEquals(Frames.MAX_INBOUND_BYTES, 4096);
        // round-trip through the 1.6.4 adapter decoder
        Frames.FrameMessage decoded = Frames.decodeWire(wire);
        assertTrue(decoded instanceof Frames.ModeState);
        Frames.ModeState ms = (Frames.ModeState) decoded;
        assertEquals(Frames.UI_CHAT, ms.mode);
        assertEquals(false, ms.guiOpen);
        assertEquals(Frames.REASON_SERVER_DEFAULT, ms.reason);
        assertEquals(60, ms.remainingAuthTimeoutSeconds);
    }

    @Test
    public void defaultConfigCarries164UxKeysAndInvalidValuesFallBack() throws Exception {
        File dir = new File("build/test-db/legacy164-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        ConfigManager cm = new ConfigManager(dir);
        ConfigManager.ReloadResult r0 = cm.loadInitial();
        assertTrue(r0.ok);
        UniLoginConfig c = cm.get();
        assertEquals(60, c.protocol.authTimeoutSeconds); // contract default for 1.6.4
        assertEquals(10, c.protocol.chatReminderIntervalSeconds); // UX_STANDARD default
        assertEquals("title", c.protocol.chatReminderDisplay);
        assertEquals("lockdown", c.protocol.isolationMode);
        File cfg = new File(dir, "config/unilogin/config.json");
        assertTrue(cfg.isFile());

        String json = read(cfg);
        String broken = json.replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"bogus\"")
                .replace("\"isolationMode\": \"lockdown\"", "\"isolationMode\": \"bogus\"");
        assertTrue(broken.contains("\"chatReminderDisplay\": \"bogus\""));
        assertTrue(broken.contains("\"isolationMode\": \"bogus\""));
        write(cfg, broken);

        ConfigManager cm2 = new ConfigManager(dir);
        ConfigManager.ReloadResult r2 = cm2.loadInitial();
        assertTrue(r2.ok);
        assertTrue(r2.invalidKeys.contains("protocol.chatReminderDisplay"));
        assertTrue(r2.invalidKeys.contains("protocol.isolationMode"));
        assertEquals("title", cm2.get().protocol.chatReminderDisplay);
        assertEquals("lockdown", cm2.get().protocol.isolationMode);

        // charset / trim normalisation: uppercase and spaces are accepted.
        String upper = json.replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"  CHAT \"")
                .replace("\"isolationMode\": \"lockdown\"", "\"isolationMode\": \" Void \"");
        write(cfg, upper);
        ConfigManager cm3 = new ConfigManager(dir);
        assertTrue(cm3.loadInitial().ok);
        assertEquals("chat", cm3.get().protocol.chatReminderDisplay);
        assertEquals("void", cm3.get().protocol.isolationMode); // accepted, runtime falls back to lockdown with WARN
    }

    @Test
    public void guideWordingIsShortAndHasNoFakeClickableButton() {
        File dir = new File("build/test-db/legacy164-i18n-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", Collections.<String>emptySet());
        assertEquals(10, i18n.getLocales().size());
        // Retrofit 2026-12-25: 168 shared UX keys (incl. cmd.gui.disabled) + this branch's unsupported_1_6_4 note = 169.
        assertEquals(169, countKeys("/assets/unilogin/i18n/en_us.json"));
        for (String loc : I18n.BUILTIN_LOCALES) {
            assertEquals(loc, 169, countKeys("/assets/unilogin/i18n/" + loc + ".json"));
        }
        for (String loc : I18n.BUILTIN_LOCALES) {
            String g = i18n.raw(loc, "unilogin.chat.guide.login");
            assertNotNull(loc, g);
            assertFalse(loc + " guide must not keep raw button markup", g.contains("[["));
            assertFalse(loc + " guide must not keep unresolved guiButton", g.contains("{guiButton}"));
            String register = i18n.raw(loc, "unilogin.chat.guide.register");
            assertNotNull(register);
            assertFalse(loc + " register guide must not mention /login", register.contains("/login"));
            String reminder = i18n.raw(loc, "unilogin.chat.guide.reminder");
            assertTrue(loc + " reminder needs seconds", reminder.contains("{seconds}"));
        }
        // Vanilla UI style v2: guides keep & colour codes around args; compare the plain text.
        String enGuide = I18n.stripFormatting(i18n.raw("en_us", "unilogin.chat.guide.login"));
        assertTrue(enGuide, enGuide.contains("/login <password>."));
        assertFalse(enGuide.contains("UniLogin") && enGuide.contains("guiButton"));
        String enRegisterRaw = i18n.raw("en_us", "unilogin.chat.guide.register");
        assertTrue(enRegisterRaw, enRegisterRaw.contains("&a/register &7<password> <confirm>&e."));
        assertTrue(I18n.stripFormatting(i18n.raw("en_us", "unilogin.chat.logout.success")).contains("Logged out"));
        assertTrue(I18n.stripFormatting(i18n.raw("en_us", "unilogin.chat.guide.reminder"))
                .contains("/login <password>"));
        assertTrue(i18n.raw("en_us", "unilogin.cmd.gui.unavailable").contains("1.6.4"));
        assertNotNull(i18n.raw("en_us", "unilogin.error.unsupported_1_6_4"));
        // v2 palette: non-bold actionbar; stripFormatting removes & codes leaving the exact wording.
        assertEquals("剩余时间：{seconds} 秒 · 剩余次数：{attempts}",
                I18n.stripFormatting(i18n.raw("zh_cn", "unilogin.reminder.actionbar")));
    }

    @Test
    public void reminderKeysAreParityAndSubtitleIsCommandOnly() {
        File dir = new File("build/test-db/legacy164-rem-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", Collections.<String>emptySet());
        for (String loc : I18n.BUILTIN_LOCALES) {
            String tReg = i18n.raw(loc, "unilogin.reminder.title.register");
            String tLog = i18n.raw(loc, "unilogin.reminder.title.login");
            String sReg = i18n.raw(loc, "unilogin.reminder.subtitle.register");
            String sLog = i18n.raw(loc, "unilogin.reminder.subtitle.login");
            String bar = i18n.raw(loc, "unilogin.reminder.actionbar");
            assertNotNull(loc + " title.register", tReg);
            assertNotNull(loc + " title.login", tLog);
            assertTrue(loc + " title must not be UniLogin", !tReg.contains("UniLogin") && !tLog.contains("UniLogin"));
            assertTrue(loc + " register subtitle command", sReg.contains("/register"));
            assertTrue(loc + " login subtitle command", sLog.contains("/login"));
            assertFalse(loc + " subtitle must not carry seconds", sReg.contains("{seconds}") || sLog.contains("{seconds}"));
            assertFalse(loc + " subtitle must not carry attempts", sReg.contains("{attempts}") || sLog.contains("{attempts}"));
            assertTrue(loc + " actionbar seconds", bar.contains("{seconds}"));
            assertTrue(loc + " actionbar attempts", bar.contains("{attempts}"));
            // Vanilla UI v2 style parity: non-bold, gray labels (&7), gold numbers (&6),
            // dark-gray separator (&8); no legacy bold and no hex/gradient.
            assertTrue(loc + " actionbar gold seconds", bar.contains("&6{seconds}"));
            assertTrue(loc + " actionbar gold attempts", bar.contains("&6{attempts}"));
            assertTrue(loc + " actionbar gray label", bar.contains("&7"));
            assertTrue(loc + " actionbar separator", bar.contains("&8·"));
            assertFalse(loc + " actionbar must not be bold", bar.contains("&l"));
            assertFalse(loc + " actionbar must not use hex", bar.contains("#"));
            assertTrue(loc + " subtitle aqua command", sReg.contains("&b") && sLog.contains("&b"));
            assertTrue(loc + " subtitle gray args", sReg.contains("&7") && sLog.contains("&7"));
            assertFalse(loc + " subtitle must not be bold", sReg.contains("&l") || sLog.contains("&l"));
            assertFalse(loc + " subtitle must not use hex", sReg.contains("#") || sLog.contains("#"));
        }
        // zh_cn exact actionbar wording required by the checklist.
        assertEquals("剩余时间：{seconds} 秒 · 剩余次数：{attempts}",
                I18n.stripFormatting(i18n.raw("zh_cn", "unilogin.reminder.actionbar")));
    }

    @Test
    public void compactChatBlockCarriesTitleCommandTimeAndAttempts() {
        File dir = new File("build/test-db/legacy164-compact-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        I18n i18n = I18n.load(dir, "en_us", "config/unilogin/lang", Collections.<String>emptySet());
        String[] reg = LegacyReminder.compactLines(i18n, "en_us", Frames.FORM_REGISTER, 49, 3);
        assertEquals(2, reg.length);
        String r1 = stripSection(reg[0]);
        String r2 = stripSection(reg[1]);
        // Vanilla UI v2 prefix: the first line is a player-facing chat line -> [UniLogin] auto-added.
        assertTrue(r1, r1.startsWith("[UniLogin] [ Register ]"));
        assertTrue(r1, r1.contains("/register <password> <confirm>"));
        assertFalse(r1, r1.contains("49"));
        assertEquals("Time left: 49s · Attempts left: 3", r2);
        // v2 palette: whole title gold bold "[ Register ]"; subtitle command &b non-bold, args &7;
        // actionbar gold numbers non-bold + dark-gray separator.
        assertTrue(reg[0].contains("\u00a76\u00a7l[ Register ]"));
        assertFalse(reg[0].contains("\u00a7b\u00a7l"));
        assertTrue(reg[0].contains("\u00a7b/register"));
        assertTrue(reg[0].contains("\u00a77<password> <confirm>"));
        assertTrue(reg[1].contains("\u00a7649s"));
        assertFalse(reg[1].contains("\u00a7l"));
        assertTrue(reg[1].contains("\u00a78·"));

        String[] login = LegacyReminder.compactLines(i18n, "en_us", Frames.FORM_LOGIN, 1, 1);
        String l1 = stripSection(login[0]);
        assertTrue(l1, l1.startsWith("[UniLogin] [ Login ]"));
        assertTrue(l1, l1.contains("/login <password>"));
        assertFalse(l1, l1.contains("Attempts"));
        assertEquals("Time left: 1s · Attempts left: 1", stripSection(login[1]));

        // zh_cn: localized title, command and the exact Time/Attempts wording.
        String[] zh = LegacyReminder.compactLines(i18n, "zh_cn", Frames.FORM_REGISTER, 59, 2);
        assertTrue(stripSection(zh[0]), stripSection(zh[0]).startsWith("[UniLogin] [ 注册 ]"));
        assertTrue(stripSection(zh[0]), stripSection(zh[0]).contains("/register <密码> <确认密码>"));
        assertEquals("剩余时间：59 秒 · 剩余次数：2", stripSection(zh[1]));
        assertFalse(zh[1].contains("\u00a7l"));
    }

    private static String stripSection(String s) {
        return s.replaceAll("\u00a7.", "");
    }

    private static int countKeys(String resource) {
        java.io.InputStream in = Legacy164Test.class.getResourceAsStream(resource);
        assertNotNull("resource " + resource, in);
        java.util.Scanner sc = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A");
        String text = sc.hasNext() ? sc.next() : "";
        sc.close();
        int n = 0;
        int i = 0;
        while ((i = text.indexOf("\"unilogin.", i)) >= 0) {
            n++;
            i += 10;
        }
        return n;
    }

    private static String read(File f) throws Exception {
        Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8);
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
            return sb.toString();
        } finally {
            r.close();
        }
    }

    private static void write(File f, String s) throws Exception {
        Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8);
        try {
            w.write(s);
        } finally {
            w.close();
        }
    }
}
