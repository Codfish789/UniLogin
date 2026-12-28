package io.github.codfish789.unilogin.neoforge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * REMEMBER_PASSWORD_SPEC §1/§3.3/§6.2: client.json remember-password storage semantics, using the
 * package-private test storage override (no loader / Minecraft needed).
 */
class ClientConfigRememberTest {
    @TempDir
    Path tmp;
    private Path file;

    @BeforeEach
    void setUp() {
        file = tmp.resolve("config/unilogin/client.json");
        ClientConfig.useFileForTesting(file);
    }

    @AfterEach
    void tearDown() {
        ClientConfig.clearTestingOverride();
    }

    private static JsonObject read(Path f) throws Exception {
        return JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void legacyThreeKeyFileHasNoRecordAndRememberKeepsLastUiModeAndKeybind() throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"configVersion\":1,\"lastUiMode\":\"CHAT\",\"keybind\":\"K\"}", StandardCharsets.UTF_8);
        ClientConfig.useFileForTesting(file);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "old 3-key file has no record");
        assertEquals("CHAT", ClientConfig.lastUiMode());
        assertEquals("K", ClientConfig.keybind());

        ClientConfig.rememberLogin("Play.Example.COM", "Steve", "P@ssw0rd!");
        JsonObject o = read(file);
        assertEquals(1, o.get("configVersion").getAsInt());
        assertEquals("CHAT", o.get("lastUiMode").getAsString());
        assertEquals("K", o.get("keybind").getAsString());
        assertEquals("play.example.com", o.get("rememberedServer").getAsString(), "server key normalized to lower case");
        assertEquals("Steve", o.get("rememberedUsername").getAsString());
        String stored = o.get("rememberedPassword").getAsString();
        assertTrue(stored.startsWith("v1:"), "stored password is the v1 obfuscated form");
        assertFalse(stored.contains("P@ssw0rd!"), "stored password must not be plaintext");
        assertEquals("v1:uUakU45SmSCkgF+1+A==", stored, "stored value matches the shared vector");
        List<String> keys = new ArrayList<>(o.keySet());
        assertEquals(List.of("configVersion", "lastUiMode", "keybind", "rememberedServer", "rememberedUsername",
                "rememberedPassword"), keys, "remembered fields are appended after keybind");
    }

    @Test
    void reloadReturnsPasswordForMatchingServerAndUsernameOnly() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "P@ssw0rd!");
        ClientConfig.useFileForTesting(file); // simulate a fresh process re-reading client.json
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("PLAY.Example.COM", "steve"), "case-insensitive match");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("other.example.com", "Steve"), "wrong server");
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Alex"), "wrong username");
        assertNull(ClientConfig.rememberedPasswordFor(null, "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", null));
    }

    @Test
    void setLastUiModePreservesRememberedRecord() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "secret");
        ClientConfig.setLastUiMode("CHAT");
        JsonObject o = read(file);
        assertEquals("CHAT", o.get("lastUiMode").getAsString());
        assertTrue(o.get("rememberedPassword").getAsString().startsWith("v1:"));
        assertEquals("play.example.com", o.get("rememberedServer").getAsString());
        ClientConfig.setLastUiMode("GUI");
        assertEquals("secret", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "setLastUiMode must never drop the remembered record");
    }

    @Test
    void overwriteKeepsOnlyTheMostRecentRecord() throws Exception {
        ClientConfig.rememberLogin("a.example.com", "Steve", "one");
        ClientConfig.rememberLogin("b.example.com", "Alex", "two");
        ClientConfig.useFileForTesting(file);
        assertNull(ClientConfig.rememberedPasswordFor("a.example.com", "Steve"), "old record replaced");
        assertEquals("two", ClientConfig.rememberedPasswordFor("b.example.com", "Alex"));
        JsonObject o = read(file);
        assertEquals("b.example.com", o.get("rememberedServer").getAsString());
        assertEquals("Alex", o.get("rememberedUsername").getAsString());
    }

    @Test
    void forgetRemovesAllThreeFieldsAndForgetIfMatchesOnlyClearsMatchingRecord() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "P@ssw0rd!");
        ClientConfig.forgetRememberedIfMatches("other.example.com", "Steve");
        assertNotNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "non-matching forget must keep the record");
        JsonObject kept = read(file);
        assertTrue(kept.has("rememberedServer") && kept.has("rememberedUsername") && kept.has("rememberedPassword"));

        ClientConfig.forgetRememberedIfMatches("PLAY.Example.COM", "steve");
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        JsonObject cleared = read(file);
        assertFalse(cleared.has("rememberedServer") || cleared.has("rememberedUsername") || cleared.has("rememberedPassword"),
                "forget removes the three JSON keys, not empty strings");
        assertEquals(1, cleared.get("configVersion").getAsInt());
        assertEquals("NONE", cleared.get("keybind").getAsString());

        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        assertNotNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
        ClientConfig.forgetRemembered();
        JsonObject o = read(file);
        assertFalse(o.has("rememberedServer") || o.has("rememberedUsername") || o.has("rememberedPassword"));
        assertFalse(o.has("lastUiMode"), "no lastUiMode was ever set");
    }

    @Test
    void emptyPasswordOrServerForgetsInsteadOfStoringEmptyRecord() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "P@ssw0rd!");
        ClientConfig.rememberLogin("play.example.com", "Steve", "");
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertFalse(read(file).has("rememberedPassword"), "empty password is equivalent to forget");
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.rememberLogin("", "Alex", "hunter2");
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
        assertFalse(read(file).has("rememberedServer"));
    }

    @Test
    void corruptStoredValueReturnsNullWithoutThrowing() throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"play.example.com\","
                + "\"rememberedUsername\":\"Steve\",\"rememberedPassword\":\"v1:!!!notbase64\"}", StandardCharsets.UTF_8);
        ClientConfig.useFileForTesting(file);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "invalid base64 -> no record");

        ClientConfig.rememberLogin("play.example.com", "Steve", "P@ssw0rd!");
        JsonObject o = read(file);
        o.addProperty("rememberedPassword", "v1:uUakU45SmSCkgF+1+AB=="); // checksum no longer matches
        Files.writeString(file, o.toString(), StandardCharsets.UTF_8);
        ClientConfig.useFileForTesting(file);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "checksum mismatch -> no record");

        Files.writeString(file, "{\"configVersion\":1,\"rememberedServer\":123,\"rememberedUsername\":true,\"rememberedPassword\":[]}",
                StandardCharsets.UTF_8);
        ClientConfig.useFileForTesting(file);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "non-string fields -> no record");

        Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
        ClientConfig.useFileForTesting(file);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "broken JSON -> defaults");
        assertEquals("NONE", ClientConfig.keybind());
        assertNull(ClientConfig.lastUiMode());
    }

    @Test
    void serverKeysUseIDNANormalizationAndNeverCaseFoldHomographs() throws Exception {
        // ASCII i and dotless-i are distinct DNS names even though String.equalsIgnoreCase says equal.
        ClientConfig.rememberLogin("i.example.com", "Steve", "P@ssw0rd!");
        assertEquals("i.example.com", read(file).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("I.EXAMPLE.COM", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"),
                "dotless-i homograph must not match i.example.com");
        ClientConfig.forgetRememberedIfMatches("\u0131.example.com", "Steve");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "Steve"),
                "homograph forget must not delete the i.example.com record");

        ClientConfig.rememberLogin("\u0131.example.com", "Steve", "P@ssw0rd!");
        assertEquals("xn--cfa.example.com", read(file).get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("xn--cfa.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"));

        ClientConfig.rememberLogin("PLAY.Example.COM:25565", "Steve", "P@ssw0rd!");
        assertEquals("play.example.com:25565", read(file).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com:25565", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com:25566", "Steve"));

        ClientConfig.rememberLogin("i.example.com", "I", "P@ssw0rd!");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "i"));
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "\u0131"));
        ClientConfig.rememberLogin("i.example.com", "\u0131", "P@ssw0rd!");
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "I"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("i.example.com", "\u0131"));

        ClientConfig.rememberLogin("b\u00fccher.example.com", "Steve", "P@ssw0rd!");
        assertEquals("xn--bcher-kva.example.com", read(file).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("xn--bcher-kva.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("b\u00fccher.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("bucher.example.com", "Steve"));

        // IDNA2003 is lossy for sharp-s/eszett: fa\u00df.de and fass.de are distinct registrable names.
        ClientConfig.rememberLogin("fa\u00df.de", "Steve", "P@ssw0rd!");
        assertEquals("u:fa\u00df.de", read(file).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("u:fa\u00df.de", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("fass.de", "Steve"),
                "fa\u00df.de must not match fass.de after IDNA2003 folding");
        ClientConfig.forgetRememberedIfMatches("fass.de", "Steve");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"),
                "fass.de must not clear the fa\u00df.de record");
        ClientConfig.rememberLogin("fass.de", "Steve", "P@ssw0rd!");
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"));
        ClientConfig.rememberLogin("stra\u00dfe.de", "Steve", "P@ssw0rd!");
        assertEquals("u:stra\u00dfe.de", read(file).get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("strasse.de", "Steve"));
        ClientConfig.rememberLogin("strasse.de", "Steve", "P@ssw0rd!");
        assertNull(ClientConfig.rememberedPasswordFor("stra\u00dfe.de", "Steve"));
        ClientConfig.rememberLogin("fa\u00df.de:25565", "Steve", "P@ssw0rd!");
        assertEquals("u:fa\u00df.de:25565", read(file).get("rememberedServer").getAsString());
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("fa\u00df.de:25565", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("fass.de:25565", "Steve"));
    }

    @Test
    void saveFailureIsSilent() throws Exception {
        Path blocker = tmp.resolve("blocker");
        Files.writeString(blocker, "x", StandardCharsets.UTF_8);
        ClientConfig.useFileForTesting(blocker.resolve("unilogin/client.json"));
        assertDoesNotThrow(() -> ClientConfig.rememberLogin("play.example.com", "Steve", "P@ssw0rd!"));
        assertDoesNotThrow(ClientConfig::forgetRemembered);
    }
}
