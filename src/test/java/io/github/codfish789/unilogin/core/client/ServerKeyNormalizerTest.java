package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ServerKeyNormalizerTest {
    @Test
    void hostnamesAreIdnaFoldedAndAsciiLowerCased() {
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
        assertTrue(ServerKeyNormalizer.normalize("i.example.com").equals("i.example.com"));
    }
}
