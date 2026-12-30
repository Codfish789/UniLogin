package io.github.codfish789.unilogin.util;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BundledLibsTest {
    @Test
    public void cachedLibraryMustMatchEveryByteOfNestedResource() throws Exception {
        Path cache = Files.createTempFile("unilogin-libs-test-", ".jar");
        try {
            byte[] bundled = new byte[65539];
            bundled[bundled.length - 1] = 7;
            Files.write(cache, bundled);
            assertTrue(BundledLibs.matchesBundle(cache.toFile(), bundled));
            byte[] altered = bundled.clone();
            altered[altered.length - 1] = 6;
            Files.write(cache, altered);
            assertFalse(BundledLibs.matchesBundle(cache.toFile(), bundled));
            Files.write(cache, new byte[0]);
            assertFalse(BundledLibs.matchesBundle(cache.toFile(), bundled));
        } finally {
            Files.deleteIfExists(cache);
        }
    }
}
