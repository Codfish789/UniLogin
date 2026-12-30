package io.github.codfish789.unilogin.core.client;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** SEC-04: client credential persistence must be atomic, symlink-safe and owner-only on POSIX. */
public class ClientConfigFileTest {
    private static void deleteRecursively(Path p) throws Exception {
        if (p == null || !Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            java.io.File[] children = p.toFile().listFiles();
            if (children != null) {
                for (java.io.File c : children) {
                    deleteRecursively(c.toPath());
                }
            }
        }
        Files.deleteIfExists(p);
    }

    @Test
    public void writesJsonAndLeavesNoTempFileBehind() throws Exception {
        Path tmp = Files.createTempDirectory("unilogin-ccf-");
        try {
            Path dir = tmp.resolve("config/unilogin");
            Path target = dir.resolve("client.json");
            Files.createDirectories(dir);
            Files.write(target, "old".getBytes(StandardCharsets.UTF_8));
            String json = "{\"configVersion\":1,\"rememberedPassword\":\"v1:abc\"}\n";
            ClientConfigFile.writePrivateAtomically(target, json);
            assertEquals(json, new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
            String[] names = dir.toFile().list();
            assertEquals(1, names == null ? 0 : names.length);
            assertEquals("client.json", names[0]);
        } finally {
            deleteRecursively(tmp);
        }
    }

    @Test
    public void refusesToWriteThroughSymlink() throws Exception {
        Path tmp = Files.createTempDirectory("unilogin-ccf-sym-");
        try {
            Path dir = tmp.resolve("symlink-case");
            Files.createDirectories(dir);
            Path victim = dir.resolve("victim.txt");
            Files.write(victim, "victim".getBytes(StandardCharsets.UTF_8));
            Path target = dir.resolve("client.json");
            try {
                Files.createSymbolicLink(target, victim);
            } catch (UnsupportedOperationException | java.io.IOException | SecurityException e) {
                assumeTrue("symlinks unsupported here: " + e, false);
            }
            boolean refused = false;
            try {
                ClientConfigFile.writePrivateAtomically(target, "{\"attacker\":true}");
            } catch (java.io.IOException expected) {
                refused = true;
            }
            assertTrue(refused);
            assertTrue(Files.isSymbolicLink(target));
            assertEquals("victim", new String(Files.readAllBytes(victim), StandardCharsets.UTF_8));
        } finally {
            deleteRecursively(tmp);
        }
    }

    @Test
    public void usesOwnerOnlyPosixPermissionsWhenSupported() throws Exception {
        Path tmp = Files.createTempDirectory("unilogin-ccf-perm-");
        try {
            assumeTrue("not a POSIX filesystem", Files.getFileStore(tmp).supportsFileAttributeView("posix"));
            Path target = tmp.resolve("config/unilogin/client.json");
            ClientConfigFile.writePrivateAtomically(target, "{}\n");
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)));
        } finally {
            deleteRecursively(tmp);
        }
    }

    @Test
    public void clientConfigUsesTheSafeWriter() throws Exception {
        Path src = Paths.get("src/main/java/io/github/codfish789/unilogin/client/ClientRuntime.java");
        assumeTrue("run from project dir: " + src, Files.isRegularFile(src));
        String code = new String(Files.readAllBytes(src), StandardCharsets.UTF_8);
        assertTrue(code.contains("ClientConfigFile.writePrivateAtomically"));
        assertFalse(code.contains("resolveSibling(\"client.json.tmp\")"));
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
}
