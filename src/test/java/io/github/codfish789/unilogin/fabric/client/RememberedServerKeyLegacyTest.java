package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Security P1 (IDN): legacy/raw-Unicode remembered records still match via normalized key and decode. */
class RememberedServerKeyLegacyTest {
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
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private String read() throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    @Test
    void legacyUnicodeRecordMatchesByCanonicalIdnaKeyAndStillDecodes() throws Exception {
        String legacyServer = "\u0131.example.com";
        String enc = RememberedSecret.encode(legacyServer, "Steve", "legacy-pw");
        write("{\"configVersion\":1,\"keybind\":\"NONE\",\"rememberedServer\":\"" + legacyServer
                + "\",\"rememberedUsername\":\"Steve\",\"rememberedPassword\":\"" + enc + "\"}");
        ClientConfig.load();
        // Same Unicode host (any case) matches via normalize(rememberedServer) and decodes with the stored raw values.
        assertEquals("legacy-pw", ClientConfig.rememberedPasswordFor(legacyServer, "Steve"));
        assertEquals("legacy-pw", ClientConfig.rememberedPasswordFor("\u0131.EXAMPLE.COM", "steve"));
        // ASCII homograph must never match the legacy dotless-i record.
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "Steve"));
        // forgetIfMatches also uses normalized comparison, but only for the same normalized key.
        ClientConfig.forgetRememberedIfMatches("i.example.com", "Steve");
        assertEquals("legacy-pw", ClientConfig.rememberedPasswordFor(legacyServer, "Steve"));
        ClientConfig.forgetRememberedIfMatches("\u0131.example.com", "steve");
        assertNull(ClientConfig.rememberedPasswordFor(legacyServer, "Steve"));
    }

    @Test
    void sharpSSAndStrasseHomographsDoNotCrossAutofillButSameHostStillMatches() throws Exception {
        // fa\u00df.de vs fass.de: JDK IDNA2003 would fold both to fass.de, so the safe key is "u:fa\u00df.de".
        ClientConfig.rememberLogin("fa\u00df.de", "Steve", "pw-sharp");
        assertTrue(read().contains("\"rememberedServer\":\"u:fa\u00df.de\""), "raw u: key stored: " + read());
        assertEquals("pw-sharp", ClientConfig.rememberedPasswordFor("FA\u00df.DE", "Steve"), "same Unicode host matches");
        assertNull(ClientConfig.rememberedPasswordFor("fass.de", "Steve"), "ASCII fass.de must not autofill fa\u00df.de record");
        ClientConfig.rememberLogin("fass.de", "Steve", "pw-fass");
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Steve"), "fa\u00df.de must not autofill fass.de record");
        assertEquals("pw-fass", ClientConfig.rememberedPasswordFor("FASS.DE", "steve"));
        // stra\u00dfe.de vs strasse.de
        ClientConfig.rememberLogin("stra\u00dfe.de", "Steve", "pw-strasse-unicode");
        assertTrue(read().contains("\"rememberedServer\":\"u:stra\u00dfe.de\""), read());
        assertNull(ClientConfig.rememberedPasswordFor("strasse.de", "Steve"));
        assertEquals("pw-strasse-unicode", ClientConfig.rememberedPasswordFor("STRA\u00dfE.DE", "steve"));
        ClientConfig.rememberLogin("strasse.de", "Steve", "pw-strasse-ascii");
        assertNull(ClientConfig.rememberedPasswordFor("stra\u00dfe.de", "Steve"));
        // b\u00fccher.de round-trips cleanly to punycode and matches its Unicode and ASCII forms.
        ClientConfig.rememberLogin("b\u00fccher.de", "Steve", "pw-buch");
        assertTrue(read().contains("\"rememberedServer\":\"xn--bcher-kva.de\""), read());
        assertEquals("pw-buch", ClientConfig.rememberedPasswordFor("B\u00dcCHER.DE", "steve"));
        assertEquals("pw-buch", ClientConfig.rememberedPasswordFor("xn--bcher-kva.de", "Steve"));
        // dotless-i still does not collide with ASCII i.
        ClientConfig.rememberLogin("\u0131.example.com", "Steve", "pw-dotless");
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "Steve"));
        assertEquals("pw-dotless", ClientConfig.rememberedPasswordFor("\u0131.example.com", "Steve"));
    }
}
