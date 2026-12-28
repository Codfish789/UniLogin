package io.github.codfish789.unilogin.fabric.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * REMEMBER_PASSWORD_SPEC §1/§3.3/§6.2: ClientConfig client.json persistence of the optional
 * remembered record (temp directory via the package-visible fileOverride test hook):
 * obfuscated storage, reload, case-insensitive matching, legacy compatibility, field preservation,
 * forget/forgetIfMatches semantics and malformed-record robustness.
 */
class RememberedConfigTest {
    @TempDir
    Path tmp;

    private Path file;

    @BeforeEach
    void setUp() {
        file = tmp.resolve("config").resolve("unilogin").resolve("client.json");
        ClientConfig.fileOverride = file;
        ClientConfig.load();
    }

    private void write(String text) throws Exception {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private String read() throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static boolean hasKey(String json, String key) {
        return json.contains("\"" + key + "\"");
    }

    @Test
    void rememberLoginWritesObfuscatedRecordThenReloadsAndMatchesCaseInsensitively() throws Exception {
        ClientConfig.setLastUiMode(ClientConfig.MODE_GUI);
        ClientConfig.rememberLogin("Play.Example.COM", "Steve", "P@ssw0rd!");

        String text = read();
        assertTrue(text.contains("\"configVersion\":1"), "configVersion 1 kept: " + text);
        assertTrue(text.contains("\"lastUiMode\":\"GUI\""), "lastUiMode kept: " + text);
        assertTrue(text.contains("\"keybind\":\"NONE\""), "keybind kept: " + text);
        assertTrue(text.contains("\"rememberedServer\":\"play.example.com\""), "normalized lowercase server key: " + text);
        assertTrue(text.contains("\"rememberedUsername\":\"Steve\""), "username stored: " + text);
        assertTrue(text.contains("\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\""),
                "v1 obfuscated fixed vector for play.example.com/Steve/P@ssw0rd!: " + text);
        assertFalse(text.contains("P@ssw0rd!"), "plaintext password must never be written");
        // key order: configVersion, lastUiMode, keybind, rememberedServer, rememberedUsername, rememberedPassword
        int c = text.indexOf("configVersion");
        int m = text.indexOf("lastUiMode");
        int k = text.indexOf("keybind");
        int rs = text.indexOf("rememberedServer");
        int ru = text.indexOf("rememberedUsername");
        int rp = text.indexOf("rememberedPassword");
        assertTrue(c >= 0 && c < m && m < k && k < rs && rs < ru && ru < rp,
                "remembered fields follow keybind: " + text);

        // reload from disk
        ClientConfig.load();
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("PLAY.EXAMPLE.COM", "steve"), "case-insensitive");
        assertNull(ClientConfig.rememberedPasswordFor("other.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Alex"));
        assertNull(ClientConfig.rememberedPasswordFor(null, "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", null));

        // single record only: a new rememberLogin overwrites the previous server
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("LOCAL", "alex"));
        assertTrue(read().contains("\"rememberedServer\":\"local\""), "new single record: " + read());
    }

    @Test
    void legacyThreeKeyFileHasNoRecordAndExistingFieldsSurviveSaves() throws Exception {
        write("{\"configVersion\":1,\"lastUiMode\":\"CHAT\",\"keybind\":\"K\"}");
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "legacy file -> no record");
        assertEquals("CHAT", ClientConfig.lastUiMode());
        assertEquals("K", ClientConfig.keybind());

        // setLastUiMode goes through save(): legacy fields stay, remembered keys stay absent
        ClientConfig.setLastUiMode(ClientConfig.MODE_GUI);
        String afterMode = read();
        assertTrue(afterMode.contains("\"lastUiMode\":\"GUI\""), "lastUiMode updated: " + afterMode);
        assertTrue(afterMode.contains("\"keybind\":\"K\""), "keybind preserved: " + afterMode);
        assertFalse(hasKey(afterMode, "rememberedServer") || hasKey(afterMode, "rememberedUsername")
                || hasKey(afterMode, "rememberedPassword"), "no remembered fields when there is no record: " + afterMode);

        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        // setLastUiMode after rememberLogin must not drop the remembered record
        ClientConfig.setLastUiMode(ClientConfig.MODE_CHAT);
        String after = read();
        assertTrue(after.contains("\"lastUiMode\":\"CHAT\""), "lastUiMode updated: " + after);
        assertTrue(after.contains("\"keybind\":\"K\""), "keybind preserved: " + after);
        assertTrue(after.contains("\"rememberedServer\":\"local\""), "rememberedServer preserved: " + after);
        assertTrue(after.contains("\"rememberedUsername\":\"Alex\""), "rememberedUsername preserved: " + after);
        assertTrue(after.contains("\"rememberedPassword\":\"v1:rBmwgK2H8pxFeBg=\""), "rememberedPassword preserved: " + after);
        ClientConfig.load();
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("local", "Alex"));
    }

    @Test
    void forgetRememberedRemovesFieldsAndForgetIfMatchesOnlyClearsMatchingRecord() throws Exception {
        ClientConfig.setLastUiMode(ClientConfig.MODE_GUI);
        ClientConfig.rememberLogin("play.example.com", "Steve", "P@ssw0rd!");

        ClientConfig.forgetRememberedIfMatches("other.example.com", "Steve");
        ClientConfig.forgetRememberedIfMatches("play.example.com", "Alex");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "non-matching forget keeps the record");
        assertTrue(hasKey(read(), "rememberedPassword"));

        ClientConfig.forgetRememberedIfMatches("PLAY.EXAMPLE.COM", "steve");
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        String o = read();
        assertFalse(hasKey(o, "rememberedServer") || hasKey(o, "rememberedUsername") || hasKey(o, "rememberedPassword"),
                "forgetIfMatches removes the three JSON fields: " + o);
        assertTrue(o.contains("\"lastUiMode\":\"GUI\""), "lastUiMode preserved: " + o);
        assertTrue(o.contains("\"keybind\":\"NONE\""), "keybind preserved: " + o);

        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.forgetRemembered();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
        String o2 = read();
        assertFalse(hasKey(o2, "rememberedServer") || hasKey(o2, "rememberedUsername") || hasKey(o2, "rememberedPassword"),
                "forgetRemembered removes the three JSON fields: " + o2);
        assertTrue(o2.contains("\"configVersion\":1") && hasKey(o2, "lastUiMode") && hasKey(o2, "keybind"));
    }

    @Test
    void corruptOrMismatchedStoredValuesReturnNullWithoutThrowing() throws Exception {
        String[] bad = {
                "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\","
                        + "\"rememberedUsername\":\"Steve\",\"rememberedPassword\":\"v1:!!!!\"}",
                "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\","
                        + "\"rememberedUsername\":\"Steve\",\"rememberedPassword\":\"v1:AAAA\"}",
                "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\","
                        + "\"rememberedUsername\":\"Steve\",\"rememberedPassword\":\"v1:dGFtcGVy\"}",
                "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\","
                        + "\"rememberedUsername\":\"Steve\",\"rememberedPassword\":\"plaintext\"}",
                "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\"}",
                "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\","
                        + "\"rememberedUsername\":123,\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\"}",
        };
        for (String json : bad) {
            write(json);
            ClientConfig.load();
            assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                    "bad record must yield null: " + json);
        }
        // corrupt JSON: defaults, no throw; subsequent save/remember works again
        write("{not json");
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.load();
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("local", "Alex"));
        // a record for another server/user never matches and is never removed by a mismatched forget
        ClientConfig.forgetRememberedIfMatches("some.other.host", "Alex");
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("local", "Alex"));
    }

    @Test
    void emptyServerUsernameOrPasswordClearsTheRecord() throws Exception {
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.rememberLogin("local", "Alex", "");
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"), "empty password -> forget");
        assertFalse(hasKey(read(), "rememberedPassword"));
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.rememberLogin("", "Alex", "hunter2");
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"), "empty server -> forget");
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.rememberLogin("local", "", "hunter2");
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"), "empty username -> forget");
    }
}
