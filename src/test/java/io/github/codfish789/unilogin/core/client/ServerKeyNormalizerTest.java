package io.github.codfish789.unilogin.core.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ServerKeyNormalizerTest {
    @Test
    public void hostnamesAreIdnaFoldedAndAsciiLowerCased() {
        assertEquals("i.example.com", ServerKeyNormalizer.normalize("I.Example.COM"));
        assertEquals("xn--cfa.example.com", ServerKeyNormalizer.normalize("\u0131.example.com"));
        assertNotEquals(ServerKeyNormalizer.normalize("i.example.com"),
                ServerKeyNormalizer.normalize("\u0131.example.com"),
                "i.example.com and dotless-i.example.com are distinct DNS names");
        assertEquals("xn--bcher-kva.example", ServerKeyNormalizer.normalize("B\u00dcCHER.example"));
        assertEquals("xn--bcher-kva.example:25565", ServerKeyNormalizer.normalize("b\u00fccher.example:25565"));
        assertEquals("play.example.com:25565", ServerKeyNormalizer.normalize("PLAY.Example.COM:25565"));
        assertEquals("local", ServerKeyNormalizer.normalize(" local "));
        assertEquals("", ServerKeyNormalizer.normalize(null));
        assertEquals("", ServerKeyNormalizer.normalize("   "));
        assertEquals("[::1]:25565", ServerKeyNormalizer.normalize("[::1]:25565"));
        assertEquals("::1", ServerKeyNormalizer.normalize("::1"));
        assertTrue(ServerKeyNormalizer.normalize("i.example.com").equals("i.example.com"));
        // IDNA2003 folds sharp-s to "ss"; distinct registrable names must never share a key.
        assertEquals("u:fa\u00df.de", ServerKeyNormalizer.normalize("fa\u00df.de"));
        assertEquals("u:fa\u00df.de", ServerKeyNormalizer.normalize("FA\u00df.DE"));
        assertEquals("fass.de", ServerKeyNormalizer.normalize("fass.de"));
        assertNotEquals(ServerKeyNormalizer.normalize("fa\u00df.de"), ServerKeyNormalizer.normalize("fass.de"));
        assertEquals("u:stra\u00dfe.de", ServerKeyNormalizer.normalize("stra\u00dfe.de"));
        assertEquals("strasse.de", ServerKeyNormalizer.normalize("strasse.de"));
        assertNotEquals(ServerKeyNormalizer.normalize("stra\u00dfe.de"), ServerKeyNormalizer.normalize("strasse.de"));
        assertEquals("u:fa\u00df.de:25565", ServerKeyNormalizer.normalize("FA\u00df.DE:25565"));
        assertEquals("fass.de:25565", ServerKeyNormalizer.normalize("FASS.DE:25565"));
        // Already-ASCII punycode is preserved as-is; successful IDNA round-trips still map to punycode.
        assertEquals("xn--bcher-kva.de", ServerKeyNormalizer.normalize("xn--bcher-kva.de"));
        assertEquals("xn--cfa.example.com", ServerKeyNormalizer.normalize("xn--cfa.example.com"));
        assertEquals("u:fa\u00df.de", ServerKeyNormalizer.normalize("u:fa\u00df.de"));
    }
}