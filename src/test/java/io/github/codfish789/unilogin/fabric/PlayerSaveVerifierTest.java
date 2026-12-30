package io.github.codfish789.unilogin.fabric;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The server may swallow save errors, so a normal return is not proof of a durable restore. */
final class PlayerSaveVerifierTest {
    @TempDir Path directory;

    private static NbtCompound player() {
        NbtCompound expected = new NbtCompound();
        expected.putLong("UUIDMost", 24L);
        expected.putLong("UUIDLeast", 61L);
        expected.putString("Dimension", "minecraft:overworld");
        expected.putString("Pos", "12.0 64.0 -5.0");
        expected.putString("Rotation", "90 0");
        expected.putString("Inventory", "7 diamonds");
        expected.putString("equipment", "shield");
        expected.putInt("SelectedItemSlot", 0);
        return expected;
    }

    private void save(Path file, NbtCompound snapshot) throws IOException {
        Path temp = Files.createTempFile(directory, "player-", ".tmp");
        try (OutputStream out = Files.newOutputStream(temp)) {
            NbtIo.writeCompressed(snapshot, out);
        }
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    @Test void verifiesFirstSaveAndReplacementWithoutComparingVolatileTags() throws IOException {
        Path file = directory.resolve("player.dat");
        for (int n = 0; n < 2; n++) {
            PlayerSaveVerifier guard = new PlayerSaveVerifier(file, player());
            NbtCompound saved = player();
            saved.putInt("TimeSinceRest", 100 + n);
            save(file, saved);
            assertDoesNotThrow(guard::verify);
        }
    }

    @Test void rejectsMissingOrCorruptDataAndNonFiles() throws IOException {
        Path file = directory.resolve("player.dat");
        PlayerSaveVerifier guard = new PlayerSaveVerifier(file, player());
        assertThrows(IOException.class, guard::verify);
        Files.write(file, new byte[] {1, 2, 3, 4});
        assertThrows(IOException.class, guard::verify);
        assertThrows(IOException.class, () -> new PlayerSaveVerifier(directory, player()));
    }

    @Test void rejectsStaleOrUnrelatedDataEvenIfVanillaReturnedNormally() throws IOException {
        Path file = directory.resolve("player.dat");
        for (String key : new String[] {"UUIDMost", "UUIDLeast", "Dimension", "Pos", "Rotation", "Inventory", "equipment", "SelectedItemSlot"}) {
            NbtCompound stale = player();
            stale.remove(key);
            save(file, stale);
            PlayerSaveVerifier guard = new PlayerSaveVerifier(file, player());
            assertThrows(IOException.class, guard::verify, key);
            save(file, stale);
            assertThrows(IOException.class, guard::verify, key);
        }
    }

    @Test void rejectsAdditionalInventoryInAnEmptySave() throws IOException {
        Path file = directory.resolve("player.dat");
        NbtCompound empty = player();
        empty.remove("Inventory");
        PlayerSaveVerifier guard = new PlayerSaveVerifier(file, empty);
        save(file, player());
        assertThrows(IOException.class, guard::verify);
    }
}
