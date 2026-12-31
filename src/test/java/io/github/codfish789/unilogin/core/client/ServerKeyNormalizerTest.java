package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** REMEMBER_PASSWORD security hardening: canonical server keys must never fold distinct hosts. */
class ServerKeyNormalizerTest {
    @Test
    void asciiHostsPunycodePortsAndSentinelKeysAreCanonical() {
        assertEquals("", ServerKeyNormalizer.normalize(null));
        assertEquals("", ServerKeyNormalizer.normalize("   "));
        assertEquals("play.example.com", ServerKeyNormalizer.normalize("PLAY.Example.COM"));
        assertEquals("play.example.com:25565", ServerKeyNormalizer.normalize(" PLAY.Example.COM:25565 "));
        assertEquals("xn--bcher-kva.de", ServerKeyNormalizer.normalize("b\u00fccher.de"));
        assertEquals("xn--cfa.example.com", ServerKeyNormalizer.normalize("\u0131.example.com"));
        assertEquals("local", ServerKeyNormalizer.normalize("LOCAL"));
        assertEquals("unknown", ServerKeyNormalizer.normalize("unknown"));
        assertEquals("127.0.0.1:25565", ServerKeyNormalizer.normalize("127.0.0.1:25565"));
    }

    @Test
    void idna2003LossyHostsUseOpaqueRawKeysAndNeverCollideWithAsciiOrOtherHosts() {
        // Java IDN implements IDNA2003: faß.de -> fass.de and straße.de -> strasse.de.
        assertEquals("u:fa\u00df.de", ServerKeyNormalizer.normalize("fa\u00df.de"));
        assertEquals("fass.de", ServerKeyNormalizer.normalize("fass.de"));
        assertNotEquals(ServerKeyNormalizer.normalize("fa\u00df.de"), ServerKeyNormalizer.normalize("fass.de"));
        assertEquals("u:stra\u00dfe.de", ServerKeyNormalizer.normalize("stra\u00dfe.de"));
        assertEquals("strasse.de", ServerKeyNormalizer.normalize("strasse.de"));
        assertNotEquals(ServerKeyNormalizer.normalize("stra\u00dfe.de"), ServerKeyNormalizer.normalize("strasse.de"));
        // Port is retained after the opaque host key.
        assertEquals("u:fa\u00df.de:25565", ServerKeyNormalizer.normalize("fa\u00df.de:25565"));
        // ASCII i and dotless-i are distinct hosts; the non-folded one canonicalizes to IDNA punycode.
        assertNotEquals(ServerKeyNormalizer.normalize("i.example.com"), ServerKeyNormalizer.normalize("\u0131.example.com"));
        // A literal u: raw key is accepted as its own key (stored-record round trip is stable).
        assertEquals(ServerKeyNormalizer.normalize("fa\u00df.de"), ServerKeyNormalizer.normalize("u:fa\u00df.de"));
        assertEquals(ServerKeyNormalizer.normalize("fa\u00df.de:25565"),
                ServerKeyNormalizer.normalize("u:fa\u00df.de:25565"));
        assertFalse(ServerKeyNormalizer.normalize("fa\u00df.de").equals(ServerKeyNormalizer.normalize("fass.de")));
    }

    @Test
    void ipv6AndInvalidHostsNeverThrowAndStayLowercase() {
        assertEquals("[::1]:25565", ServerKeyNormalizer.normalize("[::1]:25565"));
        assertEquals("[2001:db8::a]:25565", ServerKeyNormalizer.normalize("[2001:DB8::A]:25565"));
        assertEquals("::1", ServerKeyNormalizer.normalize("::1"));
        assertEquals("::1", ServerKeyNormalizer.normalize("::1"));
        assertEquals("", ServerKeyNormalizer.normalize(" "));
    }
}
