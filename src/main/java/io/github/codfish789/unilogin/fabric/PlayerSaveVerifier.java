package io.github.codfish789.unilogin.fabric;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.WorldSavePath;

import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/** Verify the authoritative player file before consuming the only pending restore. */
final class PlayerSaveVerifier {
    private static final String[] REQUIRED = {"UUID", "Dimension", "Pos", "Rotation"};
    private static final String[] CONTENTS = {"Inventory", "equipment", "EnderItems", "SelectedItemSlot"};

    private final Path path;
    private final NbtCompound expected;
    private final BasicFileAttributes previous;

    static PlayerSaveVerifier capture(MinecraftServer server, ServerPlayerEntity player) throws IOException {
        if (!server.isOnThread() || server.getPlayerManager().getPlayer(player.getUuid()) != player) {
            throw new IOException("Player is not attached to this server");
        }
        Path file = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(player.getUuid() + ".dat");
        net.minecraft.storage.NbtWriteView view = net.minecraft.storage.NbtWriteView.create(
                net.minecraft.util.ErrorReporter.EMPTY, player.getEntityWorld().getRegistryManager());
        player.writeData(view);
        NbtCompound expected = view.getNbt();
        return new PlayerSaveVerifier(file, expected);
    }

    PlayerSaveVerifier(Path path, NbtCompound expected) throws IOException {
        this.path = path;
        this.expected = expected;
        BasicFileAttributes before;
        try {
            before = attributes();
        } catch (NoSuchFileException firstSave) {
            before = null;
        }
        this.previous = before;
    }

    private BasicFileAttributes attributes() throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile()) {
            throw new IOException("Player data is not a regular file");
        }
        return attrs;
    }

    void verify() throws IOException {
        // Vanilla can log a failed save or replacement and still return normally.
        BasicFileAttributes current = attributes();
        if (previous != null && previous.fileKey() != null && previous.fileKey().equals(current.fileKey())
                && previous.lastModifiedTime().equals(current.lastModifiedTime())) {
            throw new IOException("Player data was not replaced");
        }
        NbtCompound saved;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
            saved = NbtIo.readCompressed(Channels.newInputStream(channel), NbtSizeTracker.of(64L * 1024 * 1024));
        }
        // Compare stable fields only. Other mods may add time-dependent tags on save.
        for (String key : REQUIRED) {
            if (expected.get(key) == null || !Objects.equals(expected.get(key), saved.get(key))) {
                throw new IOException("Unexpected saved player field " + key);
            }
        }
        for (String key : CONTENTS) {
            if (!Objects.equals(expected.get(key), saved.get(key))) {
                throw new IOException("Unexpected saved inventory field " + key);
            }
        }
    }
}
