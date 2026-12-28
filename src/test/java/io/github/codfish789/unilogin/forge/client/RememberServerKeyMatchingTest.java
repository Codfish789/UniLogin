package io.github.codfish789.unilogin.forge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** IDN/server-key matching, port normalization, and dotless-i username isolation via real storage. */
class RememberServerKeyMatchingTest {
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

    private JsonObject read(Path f) throws Exception {
        return JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void idnHomographsPortsAndDotlessIUsernamesNeverCrossMatch() throws Exception {
        ClientConfig.rememberLogin("i.example.com", "Steve", "P@ssw0rd!");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("I.EXAMPLE.COM", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"),
                "dotless-i server must not match i.example.com");
        ClientConfig.rememberLogin("\u0131.example.com", "Steve", "dotless-server-pass");
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "Steve"),
                "i.example.com must not match a dotless-i record");
        assertEquals("dotless-server-pass", ClientConfig.rememberedPasswordFor("\u0131.example.com", "steve"));
        ClientConfig.forgetRememberedIfMatches("\u0131.example.com", "Steve");
        assertNull(ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"),
                "forgetRememberedIfMatches uses normalized server key");

        ClientConfig.rememberLogin("PLAY.Example.COM:25565", "Alice", "port-pass");
        assertEquals("play.example.com:25565", read(file).get("rememberedServer").getAsString(),
                "stored server key is normalized host:port");
        assertEquals("port-pass", ClientConfig.rememberedPasswordFor("play.example.com:25565", "alice"));
        assertEquals("port-pass", ClientConfig.rememberedPasswordFor("PLAY.EXAMPLE.COM:25565", "ALICE"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com:25566", "Alice"),
                "different port is a different server key");

        ClientConfig.rememberLogin("play.example.com:25565", "\u0131lice", "dotless-user-pass");
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com:25565", "alice"),
                "dotless-i username must not match ASCII alice");
        assertEquals("dotless-user-pass", ClientConfig.rememberedPasswordFor("play.example.com:25565", "\u0131lice"));

        ClientConfig.rememberLogin("B\u00dcCHER.example:25565", "Alice", "idn-pass");
        assertEquals("xn--bcher-kva.example:25565", read(file).get("rememberedServer").getAsString(),
                "IDN host stored as ASCII punycode");
        assertEquals("idn-pass", ClientConfig.rememberedPasswordFor("xn--bcher-kva.example:25565", "Alice"));
        assertEquals("idn-pass", ClientConfig.rememberedPasswordFor("b\u00fccher.example:25565", "alice"));
        ClientConfig.forgetRememberedIfMatches("XN--BCHER-KVA.EXAMPLE:25565", "ALICE");
        assertNull(ClientConfig.rememberedPasswordFor("b\u00fccher.example:25565", "Alice"));
    }

    @Test
    void sharpSNamesNeverFoldToAsciiAndOpaqueKeysRoundTrip() throws Exception {
        ClientConfig.rememberLogin("fa\u00df.de", "Steve", "sharp-pass");
        assertEquals("u:fa\u00df.de", read(file).get("rememberedServer").getAsString(),
                "sharp-s host saved in opaque u: form");
        assertEquals("sharp-pass", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"));
        assertEquals("sharp-pass", ClientConfig.rememberedPasswordFor("FA\u00df.DE", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("fass.de", "Steve"),
                "faß.de record must not autofill for fass.de");
        ClientConfig.forgetRememberedIfMatches("fass.de", "Steve");
        assertEquals("sharp-pass", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"),
                "non-matching fass.de must not clear the faß.de record");
        ClientConfig.forgetRememberedIfMatches("FA\u00df.DE", "STEVE");
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"));

        ClientConfig.rememberLogin("stra\u00dfe.de:25565", "Alice", "strasse-pass");
        assertEquals("u:stra\u00dfe.de:25565", read(file).get("rememberedServer").getAsString(),
                "sharp-s host with port saved in opaque u: form");
        assertEquals("strasse-pass", ClientConfig.rememberedPasswordFor("stra\u00dfe.de:25565", "alice"));
        assertNull(ClientConfig.rememberedPasswordFor("strasse.de:25565", "Alice"),
                "straße.de record must not match strasse.de");
    }
}
