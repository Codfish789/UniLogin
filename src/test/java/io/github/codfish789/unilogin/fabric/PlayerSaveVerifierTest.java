package io.github.codfish789.unilogin.fabric;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.junit.jupiter.api.Assertions.assertThrows;

class PlayerSaveVerifierTest {
    @TempDir Path dir;

    private CompoundTag sample() {
        CompoundTag tag = new CompoundTag();
        tag.putString("UUID", "local-player");
        tag.putString("Dimension", "minecraft:overworld");
        tag.putString("Pos", "[1,2,3]");
        tag.putString("Rotation", "[4,5]");
        tag.putString("Inventory", "7 diamonds");
        tag.putString("equipment", "helmet and shield");
        return tag;
    }

    private void save(Path file, CompoundTag data) throws IOException {
        Path tmp = Files.createTempFile(dir, "player", ".dat");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            NbtIo.writeCompressed(data, out);
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void acceptsBothInitialSavesAndReplacements() throws IOException {
        Path file = dir.resolve("player.dat");
        for (int i = 0; i < 2; i++) {
            PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample());
            CompoundTag actual = sample();
            actual.putInt("modTicks", i);
            save(file, actual);
            check.verify();
        }
    }

    @Test
    void rejectsMissingAndTruncatedData() throws IOException {
        Path file = dir.resolve("player.dat");
        PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample());
        assertThrows(IOException.class, check::verify);
        Files.write(file, new byte[]{1, 2, 3});
        assertThrows(IOException.class, check::verify);
        assertThrows(IOException.class, () -> new PlayerSaveVerifier(dir, sample()));
    }

    @Test
    void rejectsAStaleFileIfTheGameSwallowsASaveError() throws IOException {
        Path file = dir.resolve("player.dat");
        CompoundTag stale = sample();
        stale.remove("Inventory");
        save(file, stale);
        PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample());
        assertThrows(IOException.class, check::verify);
    }

    @Test
    void checksIdentityLocationMainInventoryAndEquipment() throws IOException {
        Path file = dir.resolve("player.dat");
        for (String key : new String[]{"UUID", "Dimension", "Pos", "Rotation", "Inventory", "equipment"}) {
            PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample());
            CompoundTag actual = sample();
            actual.remove(key);
            save(file, actual);
            assertThrows(IOException.class, check::verify, key);
        }
    }
}
