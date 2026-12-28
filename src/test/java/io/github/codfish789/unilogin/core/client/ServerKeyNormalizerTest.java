package io.github.codfish789.unilogin.core.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Security P1 (IDN): canonical remembered-server keys (IDNA ASCII + Locale.ROOT, ports/IPv6/sentinels). */
class ServerKeyNormalizerTest {

    @Test
    void lowerCasesAndIdnaNormalizesHostsButPreservesPort() {
        assertEquals("play.example.com:25565", ServerKeyNormalizer.normalize("Play.Example.Com:25565"));
        assertEquals("play.example.com", ServerKeyNormalizer.normalize("  PLAY.EXAMPLE.COM  "));
        assertEquals("xn--bcher-kva.example:25565", ServerKeyNormalizer.normalize("B\u00dcCHER.Example:25565"));
        assertEquals("xn--bcher-kva.example", ServerKeyNormalizer.normalize("b\u00fccher.example"));
    }

    @Test
    void dotlessIAndAsciiIAreDistinctHostsAfterNormalization() {
        assertEquals("i.example.com", ServerKeyNormalizer.normalize("i.example.com"));
        assertEquals("xn--cfa.example.com", ServerKeyNormalizer.normalize("\u0131.example.com"));
        assertNotEquals(ServerKeyNormalizer.normalize("i.example.com"),
                ServerKeyNormalizer.normalize("\u0131.example.com"));
        // Even the punycode form of the dotless-i host is a distinct canonical key.
        assertNotEquals(ServerKeyNormalizer.normalize("i.example.com"),
                ServerKeyNormalizer.normalize("xn--cfa.example.com"));
        assertEquals("xn--cfa.example.com:25565", ServerKeyNormalizer.normalize("\u0131.EXAMPLE.COM:25565"));
    }

    @Test
    void handlesSentinelsIpv6AndBlankInputsWithoutThrowing() {
        assertEquals("local", ServerKeyNormalizer.normalize(" LOCAL "));
        assertEquals("unknown", ServerKeyNormalizer.normalize("Unknown"));
        assertEquals("[2001:db8::1]:25565", ServerKeyNormalizer.normalize("[2001:DB8::1]:25565"));
        assertEquals("[fe80::1]", ServerKeyNormalizer.normalize("[FE80::1]"));
        assertEquals("2001:db8::1", ServerKeyNormalizer.normalize("2001:DB8::1"));
        assertEquals("", ServerKeyNormalizer.normalize(null));
        assertEquals("", ServerKeyNormalizer.normalize(""));
        assertEquals("", ServerKeyNormalizer.normalize("   "));
        // malformed input must never throw
        assertNotNull(ServerKeyNormalizer.normalize("bad\u0000host"));
        assertNotNull(ServerKeyNormalizer.normalize("..:25565"));
        assertNotNull(ServerKeyNormalizer.normalize("["));
    }

    @Test
    void idna2003LossyHostsUseOpaqueRawKeyAndNeverCollideWithAscii() {
        // IDN.toASCII (IDNA2003) maps sharp-s names to "ss"; that must not become the key.
        assertEquals("u:fa\u00df.de", ServerKeyNormalizer.normalize("fa\u00df.de"));
        assertEquals("u:fa\u00df.de", ServerKeyNormalizer.normalize("FA\u00df.DE"));
        assertEquals("fass.de", ServerKeyNormalizer.normalize("fass.de"));
        assertNotEquals(ServerKeyNormalizer.normalize("fa\u00df.de"), ServerKeyNormalizer.normalize("fass.de"));
        assertEquals("u:stra\u00dfe.de", ServerKeyNormalizer.normalize("stra\u00dfe.de"));
        assertEquals("strasse.de", ServerKeyNormalizer.normalize("strasse.de"));
        assertNotEquals(ServerKeyNormalizer.normalize("stra\u00dfe.de"), ServerKeyNormalizer.normalize("strasse.de"));
        // Port stays attached to the opaque key and the same Unicode host still matches.
        assertEquals("u:fa\u00df.de:25565", ServerKeyNormalizer.normalize("FA\u00df.DE:25565"));
        // IDNA2003 round-trips cleanly for these and stays punycode-ASCII.
        assertEquals("xn--bcher-kva.de", ServerKeyNormalizer.normalize("b\u00fccher.de"));
        assertEquals("xn--cfa.example.com", ServerKeyNormalizer.normalize("\u0131.example.com"));
        assertNotEquals(ServerKeyNormalizer.normalize("i.example.com"), ServerKeyNormalizer.normalize("\u0131.example.com"));
        // Already-ASCII punycode is kept as-is (not re-mapped through IDN).
        assertEquals("xn--bcher-kva.de", ServerKeyNormalizer.normalize("XN--BCHER-KVA.DE"));
    }
}
