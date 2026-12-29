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

    /** Maximum accepted client.json size (64 KiB). */
    public static final int MAX_CONFIG_BYTES = 64 * 1024;

    /**
     * Reads {@code target} safely as UTF-8, refusing symlinks (both parent directory and target)
     * and files exceeding {@code maxBytes}. Returns {@code null} when the file does not exist.
     */
    public static String readBoundedRegularFile(Path target, int maxBytes) throws IOException {
        Path abs = target.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(abs)) {
            throw new IOException("refusing to read symlink: " + abs);
        }
        Path dir = abs.getParent();
        if (dir == null || !Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.isSymbolicLink(dir)) {
            throw new IOException("refusing to read through symlinked directory: " + dir);
        }
        Path realDir = dir.toRealPath();
        Path realTarget = realDir.resolve(abs.getFileName());
        if (!Files.exists(realTarget, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.isSymbolicLink(realTarget) || !Files.isRegularFile(realTarget, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("refusing to read non-regular or symlinked file: " + realTarget);
        }
        long size = Files.size(realTarget);
        if (size > maxBytes) {
            throw new IOException("client config exceeds size limit (" + size + " > " + maxBytes + ")");
        }
        java.util.Set<java.nio.file.OpenOption> options = new java.util.HashSet<java.nio.file.OpenOption>();
        options.add(StandardOpenOption.READ);
        options.add(LinkOption.NOFOLLOW_LINKS);
        try (SeekableByteChannel ch = Files.newByteChannel(realTarget, options)) {
            if (ch.size() > maxBytes) {
                throw new IOException("client config exceeds size limit");
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((int) Math.min(size, maxBytes));
            ByteBuffer buf = ByteBuffer.allocate(4096);
            int total = 0;
            while (true) {
                buf.clear();
                int n = ch.read(buf);
                if (n < 0) {
                    break;
                }
                total += n;
                if (total > maxBytes) {
                    throw new IOException("client config exceeded size limit during read");
                }
                out.write(buf.array(), 0, n);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    /** Writes {@code json} to {@code target} atomically, refusing symlink targets and validating parent real path. */
    public static void writePrivateAtomically(Path target, String json) throws IOException {
        Path abs = target.toAbsolutePath().normalize();
        Path dir = abs.getParent();
        Path realTarget = abs;
        Path realDir = dir;
        if (dir != null) {
            if (Files.exists(dir, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(dir)) {
                throw new IOException("refusing to write through symlinked directory: " + dir);
            }
            Files.createDirectories(dir);
            if (Files.isSymbolicLink(dir)) {
                throw new IOException("refusing to write through symlinked directory: " + dir);
            }
            realDir = dir.toRealPath();
            realTarget = realDir.resolve(abs.getFileName());
        }
        if (Files.isSymbolicLink(abs) || Files.isSymbolicLink(realTarget)) {
            throw new IOException("refusing to write through symlink: " + abs);
        }
        Path tmp = null;
        try {
            if (realDir != null) {
                try {
                    tmp = Files.createTempFile(realDir, "client.json.", ".tmp",
                            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (RuntimeException unsupported) {
                    tmp = Files.createTempFile(realDir, "client.json.", ".tmp");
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
