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
        String enGuide = i18n.raw("en_us", "unilogin.chat.guide.login");
        assertTrue(enGuide.contains("/login <password>"));
        assertFalse(enGuide.contains("UniLogin") && enGuide.contains("guiButton"));
        assertTrue(i18n.raw("en_us", "unilogin.chat.guide.register").contains("/register <password> <confirm>"));
        assertTrue(i18n.raw("en_us", "unilogin.chat.logout.success").contains("Logged out"));
        assertTrue(i18n.raw("en_us", "unilogin.chat.guide.reminder").contains("/login <password>"));
        assertTrue(i18n.raw("en_us", "unilogin.cmd.gui.unavailable").contains("1.6.4"));
        assertNotNull(i18n.raw("en_us", "unilogin.error.unsupported_1_6_4"));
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
