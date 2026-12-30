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

import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.server.MinecraftServer;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.management.PlayerList;
import net.minecraft.world.storage.FolderName;
import net.minecraft.world.storage.PlayerData;

/** A vanilla player save may log a failure and return normally. Keep the pending row until verified. */
final class PlayerSaveVerifier {
    private static final String[] FIELDS = {"UUID", "Dimension", "Pos", "Rotation", "Inventory"};

    private PlayerSaveVerifier() {
    }

    static void save(MinecraftServer server, ServerPlayerEntity player) throws IOException {
        if (!server.isSameThread() || server.getPlayerList().getPlayer(player.getUUID()) != player) {
            throw new IOException("Player no longer attached to this server");
        }
        Path target = server.getWorldPath(FolderName.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
        CompoundNBT expected = player.saveWithoutId(new CompoundNBT());
        BasicFileAttributes before = attributesIfPresent(target);
        PlayerList players = server.getPlayerList();
        PlayerData storage = storageOf(players);
        if (storage != null) {
            storage.save(player);
        } else {
            // Some module configurations disallow access to the single-player save path.
            players.saveAll();
        }
        verify(target, before, expected);
    }

    private static PlayerData storageOf(PlayerList players) {
        // The vanilla name is remapped at runtime. Match the unique storage type instead.
        try {
            for (Field field : PlayerList.class.getDeclaredFields()) {
                if (field.getType() == PlayerData.class) {
                    field.setAccessible(true);
                    return (PlayerData) field.get(players);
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

    static void verify(Path file, BasicFileAttributes before, CompoundNBT expected) throws IOException {
        BasicFileAttributes after = attributes(file);
        if (before != null && before.fileKey() != null && before.fileKey().equals(after.fileKey())
                && before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new IOException("Player data was not replaced");
        }
        CompoundNBT actual;
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                LinkOption.NOFOLLOW_LINKS)) {
            ch.force(true);
            actual = CompressedStreamTools.readCompressed(Channels.newInputStream(ch));
        }
        for (String field : FIELDS) {
            if (expected.get(field) == null || !Objects.equals(expected.get(field), actual.get(field))) {
                throw new IOException("Player save mismatch in " + field);
            }
        }
    }
}

