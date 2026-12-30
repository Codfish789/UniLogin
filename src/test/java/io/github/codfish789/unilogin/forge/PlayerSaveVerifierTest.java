package io.github.codfish789.unilogin.forge;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.zip.GZIPOutputStream;

import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.nbt.CompressedStreamTools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlayerSaveVerifierTest {
    @TempDir Path temp;

    private CompoundNBT state() {
        CompoundNBT tag = new CompoundNBT();
        tag.putString("UUID", "player");
        tag.putString("Dimension", "minecraft:overworld");
        tag.putString("Pos", "10,64,10");
        tag.putString("Rotation", "0,0");
        ListNBT items = new ListNBT();
        CompoundNBT item = new CompoundNBT();
        item.putByte("Slot", (byte) 0);
        item.putString("id", "minecraft:diamond");
        items.add(item);
        tag.put("Inventory", items);
        return tag;
    }

    private static byte[] encoded(CompoundNBT tag) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DataOutputStream stream = new DataOutputStream(new GZIPOutputStream(out))) {
            CompressedStreamTools.write(tag, stream);
        }
        return out.toByteArray();
    }

    @Test
    void verifiesSavedInventoryAndRejectsStaleContents() throws Exception {
        Path file = temp.resolve("player.dat");
        CompoundNBT expected = state();
        Files.write(file, encoded(expected));
        PlayerSaveVerifier.verify(file, null, expected);
        BasicFileAttributes before = Files.readAttributes(file, BasicFileAttributes.class);
        if (before.fileKey() != null) {
            assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, before, expected));
        }
        for (String key : new String[]{"UUID", "Dimension", "Pos", "Rotation", "Inventory"}) {
            CompoundNBT wrong = state();
            wrong.remove(key);
            Files.write(file, encoded(wrong));
            assertThrows(IOException.class, () -> PlayerSaveVerifier.verify(file, null, expected), key);
        }
        CompoundNBT empty = state();
        empty.put("Inventory", new ListNBT());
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
        CompoundNBT snapshot = new CompoundNBT();
        assertNull(ForgeBridge.decodeInventoryNbtGzip(encoded(snapshot)));
        snapshot.putInt("Inventory", 7);
        assertNull(ForgeBridge.decodeInventoryNbtGzip(encoded(snapshot)));
        snapshot.put("Inventory", new ListNBT());
        assertEquals(0, ForgeBridge.decodeInventoryNbtGzip(encoded(snapshot)).size());
    }
}

