package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** client.json remembered-password storage, matching, legacy compatibility and corruption handling. */
class ClientConfigRememberTest {
    @TempDir
    Path tmp;

    private Path file;

    @BeforeEach
    void setUp() throws Exception {
        file = tmp.resolve("config/unilogin/client.json");
        Files.createDirectories(file.getParent());
        Files.write(file, "{\"configVersion\":1,\"lastUiMode\":\"AUTO\",\"keybind\":\"NONE\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.setFileForTests(file);
        ClientConfig.load();
    }

    @AfterEach
    void tearDown() {
        ClientConfig.clearFileForTests();
    }

    private JsonObject json() throws Exception {
        return new JsonParser().parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void rememberLoginPersistsObfuscatedRecordAndReloadsCaseInsensitively() throws Exception {
        ClientConfig.rememberLogin("Play.Example.COM", "Steve", "P@ssw0rd!");
        JsonObject o = json();
        assertEquals(1, o.get("configVersion").getAsInt());
        assertEquals("AUTO", o.get("lastUiMode").getAsString());
        assertEquals("NONE", o.get("keybind").getAsString());
        assertEquals("play.example.com", o.get("rememberedServer").getAsString());
        assertEquals("Steve", o.get("rememberedUsername").getAsString());
        String encoded = o.get("rememberedPassword").getAsString();
        assertTrue(encoded.startsWith("v1:"), "password is obfuscated with v1 prefix: " + encoded);
        assertFalse(encoded.contains("P@ssw0rd!"), "stored blob must not contain the plaintext password");
        assertEquals(Arrays.asList("configVersion", "lastUiMode", "keybind", "rememberedServer",
                "rememberedUsername", "rememberedPassword"), new ArrayList<>(o.keySet()),
                "remembered fields are appended after keybind");

        ClientConfig.load();
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("PLAY.EXAMPLE.COM", "steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "STEVE"));
        assertNull(ClientConfig.rememberedPasswordFor("other.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Alex"));
        assertNull(ClientConfig.rememberedPasswordFor("", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", ""));
    }

    @Test
    void legacyThreeKeyFileHasNoRecordAndExistingFieldsSurviveSaveAndSetUiMode() throws Exception {
        Files.write(file, "{\"configVersion\":1,\"lastUiMode\":\"CHAT\",\"keybind\":\"K\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "legacy file has no record");

        ClientConfig.rememberLogin("play.example.com", "Steve", "pw-123");
        JsonObject saved = json();
        assertEquals("CHAT", saved.get("lastUiMode").getAsString());
        assertEquals("K", saved.get("keybind").getAsString());
        assertTrue(saved.has("rememberedServer"));

        ClientConfig.setUiMode("GUI");
        JsonObject afterUi = json();
        assertEquals("GUI", afterUi.get("lastUiMode").getAsString());
        assertEquals("K", afterUi.get("keybind").getAsString());
        assertEquals("play.example.com", afterUi.get("rememberedServer").getAsString());
        assertEquals("pw-123", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
    }

    @Test
    void forgetRememberedIfMatchesOnlyClearsTheMatchingRecord() throws Exception {
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.forgetRememberedIfMatches("other.server", "Alex");
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("local", "Alex"), "non-matching server keeps record");
        ClientConfig.forgetRememberedIfMatches("local", "Steve");
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("local", "Alex"), "non-matching user keeps record");
        ClientConfig.forgetRememberedIfMatches("LOCAL", "alex");
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
        JsonObject o = json();
        assertFalse(o.has("rememberedServer") || o.has("rememberedUsername") || o.has("rememberedPassword"));
        assertEquals("AUTO", o.get("lastUiMode").getAsString());
        assertEquals("NONE", o.get("keybind").getAsString());

        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.forgetRemembered();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
        assertFalse(json().has("rememberedPassword"));
    }

    @Test
    void corruptAndNonStringStoredRecordsReturnNullWithoutThrowing() throws Exception {
        Files.write(file, ("{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\","
                + "\"rememberedServer\":\"local\",\"rememberedUsername\":\"Alex\","
                + "\"rememberedPassword\":\"v1:not-base64!!\"}\n").getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));

        Files.write(file, ("{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\","
                + "\"rememberedServer\":42,\"rememberedUsername\":[],\"rememberedPassword\":false}\n")
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));

        Files.write(file, "{not-json".getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));

        // A valid in-memory record is dropped when a later load sees a legacy file without the fields.
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        assertEquals("hunter2", ClientConfig.rememberedPasswordFor("local", "Alex"));
        Files.write(file, "{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
    }

    @Test
    void onlyTheLatestRecordIsKeptAndEmptyRememberClearsIt() throws Exception {
        ClientConfig.rememberLogin("one.example.com", "Alice", "first-pass");
        ClientConfig.rememberLogin("two.example.com", "Bob", "second-pass");
        assertNull(ClientConfig.rememberedPasswordFor("one.example.com", "Alice"));
        assertEquals("second-pass", ClientConfig.rememberedPasswordFor("two.example.com", "Bob"));
        assertEquals("two.example.com", json().get("rememberedServer").getAsString());

        ClientConfig.rememberLogin("two.example.com", "Bob", "");
        assertNull(ClientConfig.rememberedPasswordFor("two.example.com", "Bob"));
        assertFalse(json().has("rememberedServer"));
    }
}
