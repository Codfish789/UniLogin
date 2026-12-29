package io.github.codfish789.unilogin.core.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashSet;
import java.util.Set;

/**
 * SEC-04 / M-04: safe persistence & reading for the client credential file (client.json).
 *
 * <p>Writes use an atomic unique temp file in the same directory created owner-only (0600) on
 * POSIX filesystems and refuse symlink targets before any write. Reads refuse symlink targets
 * and enforce a strict 64 KiB cap.</p>
 */
public final class ClientConfigFile {

    public static final int MAX_CONFIG_BYTES = 65536;

    private ClientConfigFile() {
    }

    /** Reads {@code target} safely, refusing symlinks and files larger than 64 KiB (M-04). */
    public static String readPrivate(Path target) throws IOException {
        Path abs = target.toAbsolutePath();
        if (Files.isSymbolicLink(abs)) {
            throw new IOException("refusing to read through symlink: " + abs);
        }
        if (!Files.isRegularFile(abs, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("not a regular file: " + abs);
        }
        SeekableByteChannel ch;
        try {
            Set<OpenOption> opts = new HashSet<OpenOption>();
            opts.add(StandardOpenOption.READ);
            opts.add(LinkOption.NOFOLLOW_LINKS);
            ch = Files.newByteChannel(abs, opts);
        } catch (UnsupportedOperationException fallback) {
            if (Files.isSymbolicLink(abs)) {
                throw new IOException("refusing to read through symlink: " + abs);
            }
            ch = Files.newByteChannel(abs, StandardOpenOption.READ);
        }
        try {
            if (ch.size() > MAX_CONFIG_BYTES) {
                throw new IOException("client.json exceeds maximum allowed size (" + MAX_CONFIG_BYTES + " bytes)");
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream(2048);
            ByteBuffer buf = ByteBuffer.allocate(2048);
            int total = 0;
            while (ch.read(buf) > 0) {
                buf.flip();
                total += buf.remaining();
                if (total > MAX_CONFIG_BYTES) {
                    throw new IOException("client.json exceeds maximum allowed size (" + MAX_CONFIG_BYTES + " bytes)");
                }
                byte[] chunk = new byte[buf.remaining()];
                buf.get(chunk);
                bos.write(chunk);
                buf.clear();
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            ch.close();
        }
    }

    /** Writes {@code json} to {@code target} atomically, refusing symlink targets. */
    public static void writePrivateAtomically(Path target, String json) throws IOException {
        Path abs = target.toAbsolutePath();
        Path dir = abs.getParent();
        if (dir != null) {
            Files.createDirectories(dir);
        }
        if (Files.isSymbolicLink(abs)) {
            throw new IOException("refusing to write through symlink: " + abs);
        }
        Path tmp = null;
        try {
            if (dir != null) {
                try {
                    tmp = Files.createTempFile(dir, "client.json.", ".tmp",
                            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (RuntimeException unsupported) {
                    tmp = Files.createTempFile(dir, "client.json.", ".tmp");
                }
            } else {
                tmp = Files.createTempFile("client.json.", ".tmp");
            }
            Set<OpenOption> options = new HashSet<OpenOption>();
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
                Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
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
