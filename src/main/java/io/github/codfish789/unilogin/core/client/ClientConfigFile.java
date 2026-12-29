package io.github.codfish789.unilogin.core.client;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;

/**
 * SEC-04: safe persistence for the client credential file (client.json).
 *
 * <p>Atomic unique temp file in the same directory, created owner-only (0600) on POSIX filesystems
 * and never written through a symlink (a symlinked target throws IOException before any write); the target is replaced with an atomic move when supported.
 * A symlinked target is refused. Windows/non-POSIX keeps the default ACL (best effort only).</p>
 */
public final class ClientConfigFile {
    private ClientConfigFile() {
    }

    /** Writes {@code json} to {@code target} atomically, validating parent dir and refusing symlinks. */
    public static void writePrivateAtomically(Path target, String json) throws IOException {
        Path abs = target.toAbsolutePath().normalize();
        Path dir = abs.getParent();
        Path targetDir;
        if (dir != null) {
            Files.createDirectories(dir);
            targetDir = dir.toRealPath();
        } else {
            targetDir = abs.toRealPath().getParent();
        }
        Path realTarget = targetDir == null ? abs : targetDir.resolve(abs.getFileName());
        if (Files.isSymbolicLink(abs) || Files.isSymbolicLink(realTarget)) {
            throw new IOException("refusing to write through symlink: " + abs);
        }
        Path tmp = null;
        try {
            if (targetDir != null) {
                try {
                    tmp = Files.createTempFile(targetDir, "client.json.", ".tmp",
                            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (RuntimeException unsupported) {
                    tmp = Files.createTempFile(targetDir, "client.json.", ".tmp");
                }
            } else {
                tmp = Files.createTempFile("client.json.", ".tmp");
            }
            java.util.Set<java.nio.file.OpenOption> options = new java.util.HashSet<java.nio.file.OpenOption>();
            options.add(StandardOpenOption.WRITE);
            options.add(StandardOpenOption.TRUNCATE_EXISTING);
            options.add(LinkOption.NOFOLLOW_LINKS);
            try (SeekableByteChannel ch = Files.newByteChannel(tmp, options)) {
                ByteBuffer buf = ByteBuffer.wrap(json.getBytes(StandardCharsets.UTF_8));
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
            }
            try {
                Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            } catch (Throwable ignored) {
                // non-POSIX filesystem (Windows): best effort only
            }
            if (Files.isSymbolicLink(realTarget)) {
                throw new IOException("refusing to replace symlink: " + realTarget);
            }
            try {
                Files.move(tmp, realTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(tmp, realTarget, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (Throwable ignored) {
                    // best effort cleanup
                }
            }
        }
    }
}
