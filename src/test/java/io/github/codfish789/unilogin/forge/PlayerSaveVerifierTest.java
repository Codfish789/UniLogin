package io.github.codfish789.unilogin.forge;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.zip.GZIPOutputStream;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlayerSaveVerifierTest {
    @TempDir Path temp;

    private CompoundTag state() {
        CompoundTag tag = new CompoundTag();
        tag.putString("UUID", "player");
        tag.putString("Dimension", "minecraft:overworld");
        tag.putString("Pos", "10,64,10");
        tag.putString("Rotation", "0,0");
        ListTag items = new ListTag();
        CompoundTag item = new CompoundTag();
        item.putByte("Slot", (byte) 0);
        item.putString("id", "minecraft:diamond");
        items.add(item);
        tag.put("Inventory", items);
        return tag;
    }

    private static byte[] encoded(CompoundTag tag) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DataOutputStream stream = new DataOutputStream(new GZIPOutputStream(out))) {
            NbtIo.write(tag, stream);
        }
        return out.toByteArray();
    }

    @Test
    void verifiesSavedInventoryAndRejectsStaleContents() throws Exception {
        Path file = temp.resolve("player.dat");
        CompoundTag expected = state();
        Files.write(file, encoded(expected));
        PlayerSaveVerifier.verify(file, null, expected);
        BasicFileAttributes before = Files.readAttributes(file, BasicFileAttributes.class);
        if (before.fileKey() != null) {
            assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, before, expected));
        }
        for (String key : new String[]{"UUID", "Dimension", "Pos", "Rotation", "Inventory"}) {
            CompoundTag wrong = state();
            wrong.remove(key);
            Files.write(file, encoded(wrong));
            assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, null, expected), key);
        }
        CompoundTag empty = state();
        empty.put("Inventory", new ListTag());
        Files.write(file, encoded(empty));
        assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, null, expected));
    }

    @Test
    void rejectsMissingUnreadableOrNonRegularSave() throws Exception {
        Path file = temp.resolve("player.dat");
        assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, null, state()));
        assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(temp, null, state()));
        Files.write(file, new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, null, state()));
    }

    @Test
    void missingOrWrongInventoryTagIsNotAnEmptyInventory() throws Exception {
        CompoundTag snapshot = new CompoundTag();
        assertNull(ForgeBridge.decodeInventoryNbtGzip(encoded(snapshot)));
        snapshot.putInt("Inventory", 7);
        assertNull(ForgeBridge.decodeInventoryNbtGzip(encoded(snapshot)));
        snapshot.put("Inventory", new ListTag());
        assertEquals(0, ForgeBridge.decodeInventoryNbtGzip(encoded(snapshot)).size());
    }
}

