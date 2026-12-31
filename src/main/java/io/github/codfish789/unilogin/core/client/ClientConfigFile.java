package io.github.codfish789.unilogin.core.client;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Collections;
import java.util.EnumSet;

/** Owner-only persistence for client.json, which may contain a reversible remembered password. */
public final class ClientConfigFile {
    public static final int MAX_CONFIG_BYTES = 64 * 1024;

    private ClientConfigFile() {
    }

    private static Path checkedPath(Path target, boolean create) throws IOException {
        Path file = target.toAbsolutePath().normalize();
        Path dir = file.getParent();
        if (dir == null || Files.isSymbolicLink(dir) || Files.isSymbolicLink(file)) {
            throw new IOException("unsafe client config path");
        }
        Path config = dir.getParent();
        if (config != null && Files.isSymbolicLink(config)) {
            throw new IOException("symlinked config directory");
        }
        if (create) {
            Files.createDirectories(dir);
        }
        Path realDir = dir.toRealPath();
        // A launcher can place the game under a symlink, but config and unilogin must stay under it.
        if (config != null && config.getParent() != null) {
            Path expected = config.getParent().toRealPath().resolve(config.getFileName()).resolve(dir.getFileName());
            if (!realDir.equals(expected)) {
                throw new IOException("redirected client config directory");
            }
        }
        Path checked = realDir.resolve(file.getFileName());
        if (Files.exists(checked, LinkOption.NOFOLLOW_LINKS)
                && !Files.isRegularFile(checked, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("client config must be a regular file");
        }
        return checked;
    }

    public static String readPrivate(Path file) throws IOException {
        String value = readBoundedRegularFile(file, MAX_CONFIG_BYTES);
        if (value == null) {
            throw new java.nio.file.NoSuchFileException(file.toString());
        }
        return value;
    }

    /** Reject an oversized file even if it grows between the size check and the read. */
    public static String readBoundedRegularFile(Path target, int maxBytes) throws IOException {
        if (maxBytes < 0 || maxBytes > MAX_CONFIG_BYTES) {
            throw new IllegalArgumentException("invalid client config size limit");
        }
        if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        Path file = checkedPath(target, false);
        try (SeekableByteChannel in = Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (in.size() > maxBytes) {
                throw new IOException("client config exceeds size limit");
            }
            ByteBuffer data = ByteBuffer.allocate(maxBytes + 1);
            while (in.read(data) >= 0) {
                if (!data.hasRemaining()) {
                    throw new IOException("client config exceeds size limit");
                }
            }
            return new String(data.array(), 0, data.position(), StandardCharsets.UTF_8);
        }
    }

    private static void restrictToOwner(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class,
                LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("owner-only permissions unavailable for client config");
        }
        UserPrincipal owner = view.getOwner();
        AclEntry grant = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
        view.setAcl(Collections.singletonList(grant));
        for (AclEntry entry : view.getAcl()) {
            if (entry.type() == AclEntryType.ALLOW && !owner.equals(entry.principal())) {
                throw new IOException("client config ACL still permits other users");
            }
        }
    }

    public static void writePrivateAtomically(Path target, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_CONFIG_BYTES) {
            throw new IOException("client config exceeds size limit");
        }
        Path file = checkedPath(target, true);
        Path dir = file.getParent();
        boolean posix = Files.getFileStore(dir).supportsFileAttributeView("posix");
        Path temp = posix
                ? Files.createTempFile(dir, ".client-", ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                : Files.createTempFile(dir, ".client-", ".tmp");
        try {
            // Do not write secret bytes until the temporary file is private.
            if (!posix) {
                restrictToOwner(temp);
            }
            try (SeekableByteChannel out = Files.newByteChannel(temp, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS)) {
                ByteBuffer data = ByteBuffer.wrap(bytes);
                while (data.hasRemaining()) {
                    out.write(data);
                }
            }
            if (!checkedPath(target, false).equals(file)) {
                throw new IOException("client config directory changed during save");
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
