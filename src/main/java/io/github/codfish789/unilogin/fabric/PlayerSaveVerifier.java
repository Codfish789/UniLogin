package io.github.codfish789.unilogin.fabric;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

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
    private final CompoundTag expected;
    private final BasicFileAttributes previous;

    static PlayerSaveVerifier capture(MinecraftServer server, ServerPlayer player) throws IOException {
        if (!server.isSameThread() || server.getPlayerList().getPlayer(player.getUUID()) != player) {
            throw new IOException("Player is not attached to this server");
        }
        Path file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
        net.minecraft.world.level.storage.TagValueOutput out = net.minecraft.world.level.storage.TagValueOutput
                .createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, player.registryAccess());
        player.saveWithoutId(out);
        CompoundTag expected = out.buildResult();
        return new PlayerSaveVerifier(file, expected);
    }

    PlayerSaveVerifier(Path path, CompoundTag expected) throws IOException {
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
        CompoundTag saved;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            channel.force(true);
            saved = NbtIo.readCompressed(Channels.newInputStream(channel), NbtAccounter.create(64L << 20));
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
