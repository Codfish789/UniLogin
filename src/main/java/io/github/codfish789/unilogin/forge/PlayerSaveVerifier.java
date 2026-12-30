package io.github.codfish789.unilogin.forge;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.PlayerDataStorage;

/** A vanilla player save may log a failure and return normally. Keep the pending row until verified. */
final class PlayerSaveVerifier {
    private static final String[] FIELDS = {"UUID", "Dimension", "Pos", "Rotation", "Inventory"};

    private PlayerSaveVerifier() {
    }

    static void save(MinecraftServer server, ServerPlayer player) throws IOException {
        if (!server.isSameThread() || server.getPlayerList().getPlayer(player.getUUID()) != player) {
            throw new IOException("Player no longer attached to this server");
        }
        Path target = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
        CompoundTag expected = player.saveWithoutId(new CompoundTag());
        BasicFileAttributes before = attributesIfPresent(target);
        PlayerList players = server.getPlayerList();
        PlayerDataStorage storage = storageOf(players);
        if (storage != null) {
            storage.save(player);
        } else {
            // Some module configurations disallow access to the single-player save path.
            players.saveAll();
        }
        verify(target, before, expected);
    }

    private static PlayerDataStorage storageOf(PlayerList players) {
        // The vanilla name is remapped at runtime. Match the unique storage type instead.
        try {
            for (Field field : PlayerList.class.getDeclaredFields()) {
                if (field.getType() == PlayerDataStorage.class) {
                    field.setAccessible(true);
                    return (PlayerDataStorage) field.get(players);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException inaccessible) {
            // Use the public save path.
        }
        return null;
    }

    private static BasicFileAttributes attributesIfPresent(Path file) throws IOException {
        try {
            return attributes(file);
        } catch (NoSuchFileException firstSave) {
            return null;
        }
    }

    private static BasicFileAttributes attributes(Path file) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile()) {
            throw new IOException("Player data is not a regular file");
        }
        return attrs;
    }

    static void verify(Path file, BasicFileAttributes before, CompoundTag expected) throws IOException {
        BasicFileAttributes after = attributes(file);
        if (before != null && before.fileKey() != null && before.fileKey().equals(after.fileKey())
                && before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new IOException("Player data was not replaced");
        }
        CompoundTag actual;
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            ch.force(true);
            actual = NbtIo.readCompressed(Channels.newInputStream(ch), net.minecraft.nbt.NbtAccounter.create(64L * 1024 * 1024));
        }
        for (String field : FIELDS) {
            if (expected.get(field) == null || !Objects.equals(expected.get(field), actual.get(field))) {
                throw new IOException("Player save mismatch in " + field);
            }
        }
    }
}

