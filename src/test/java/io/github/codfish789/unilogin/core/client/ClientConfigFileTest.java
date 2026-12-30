package io.github.codfish789.unilogin.core.client;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SEC-04: client credential persistence must be atomic, symlink-safe and owner-only on POSIX. */
class ClientConfigFileTest {
    @TempDir
    Path tmp;

    @Test
    void writesJsonAndLeavesNoTempFileBehind() throws Exception {
        Path dir = tmp.resolve("config/unilogin");
        Path target = dir.resolve("client.json");
        Files.createDirectories(dir);
        Files.write(target, "old".getBytes(StandardCharsets.UTF_8));
        String json = "{\"configVersion\":1,\"rememberedPassword\":\"v1:abc\"}\n";
        ClientConfigFile.writePrivateAtomically(target, json);
        assertEquals(json, new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        String[] names = dir.toFile().list();
        assertEquals(1, names == null ? 0 : names.length, "no leftover temp files");
        assertEquals("client.json", names[0]);
    }

    @Test
    void refusesToWriteThroughSymlink() throws Exception {
        Path dir = tmp.resolve("symlink-case");
        Files.createDirectories(dir);
        Path victim = dir.resolve("victim.txt");
        Files.write(victim, "victim".getBytes(StandardCharsets.UTF_8));
        Path target = dir.resolve("client.json");
        try {
            Files.createSymbolicLink(target, victim);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unsupported here: " + e);
        }
        boolean refused = false;
        try {
            ClientConfigFile.writePrivateAtomically(target, "{\"attacker\":true}");
        } catch (java.io.IOException expected) {
            refused = true;
        }
        assertTrue(refused, "symlink target must be refused");
        assertTrue(Files.isSymbolicLink(target), "symlink target is left in place");
        assertEquals("victim", new String(Files.readAllBytes(victim), StandardCharsets.UTF_8),
                "symlink target must never be overwritten");
    }

    @Test
    void usesOwnerOnlyPosixPermissionsWhenSupported() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.getFileStore(tmp).supportsFileAttributeView("posix"), "not a POSIX filesystem");
        Path target = tmp.resolve("config/unilogin/client.json");
        ClientConfigFile.writePrivateAtomically(target, "{}\n");
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)));
    }

    @Test
    void clientConfigUsesTheSafeWriter() throws Exception {
        Path src = Paths.get("src/main/java/io/github/codfish789/unilogin/fabric/client/ClientConfig.java");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(src), "run from project dir: " + src);
        String code = new String(Files.readAllBytes(src), StandardCharsets.UTF_8);
        assertTrue(code.contains("ClientConfigFile.writePrivateAtomically"), "save() must use the safe writer");
        assertFalse(code.contains("resolveSibling(\"client.json.tmp\")"), "no fixed-name temp file");
    }

    @Test
    public void privateConfigHonorsByteLimitAndKeepsPreviousValueOnFailure() throws Exception {
        Path dir = Files.createTempDirectory("unilogin-private");
        Path target = dir.resolve("client.json");
        try {
            String full = new String(new char[ClientConfigFile.MAX_CONFIG_BYTES / 2]).replace('\0', '\u00e9');
            ClientConfigFile.writePrivateAtomically(target, full);
            assertEquals(full, ClientConfigFile.readBoundedRegularFile(target, ClientConfigFile.MAX_CONFIG_BYTES));
            boolean rejected = false;
            try {
                ClientConfigFile.writePrivateAtomically(target, full + "!");
            } catch (java.io.IOException expected) {
                rejected = true;
            }
            assertTrue(rejected);
            assertEquals(full, ClientConfigFile.readBoundedRegularFile(target, ClientConfigFile.MAX_CONFIG_BYTES));
            Files.write(target, new byte[ClientConfigFile.MAX_CONFIG_BYTES + 1]);
            rejected = false;
            try {
                ClientConfigFile.readBoundedRegularFile(target, ClientConfigFile.MAX_CONFIG_BYTES);
            } catch (java.io.IOException expected) {
                rejected = true;
            }
            assertTrue(rejected);
            ClientConfigFile.writePrivateAtomically(target, "{}");
            if (!Files.getFileStore(target).supportsFileAttributeView("posix")) {
                java.nio.file.attribute.AclFileAttributeView view = Files.getFileAttributeView(
                        target, java.nio.file.attribute.AclFileAttributeView.class);
                assertEquals(1, view.getAcl().size());
                assertEquals(view.getOwner(), view.getAcl().get(0).principal());
                assertEquals(java.nio.file.attribute.AclEntryType.ALLOW, view.getAcl().get(0).type());
            }
        } finally {
            Files.deleteIfExists(target);
            Files.deleteIfExists(dir);
        }
    }

    @Test
    void unresolvedAddressesNeverIdentifyRememberedCredentials() {
        assertFalse(ServerKeyNormalizer.isKnown(null));
        assertFalse(ServerKeyNormalizer.isKnown("   "));
        assertFalse(ServerKeyNormalizer.isKnown(" UnKnOwN "));
        assertFalse(ServerKeyNormalizer.isKnown("<unknown>"));
        assertTrue(ServerKeyNormalizer.isKnown("local"));
        assertTrue(ServerKeyNormalizer.isKnown("unknown.example.org:25565"));
        assertTrue(ServerKeyNormalizer.isKnown("[::1]:25565"));
    }
}
