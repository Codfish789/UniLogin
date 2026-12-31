package io.github.codfish789.unilogin.neoforge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Properties;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import static org.junit.jupiter.api.Assertions.assertThrows;

class PlayerSaveVerifierTest {
    @TempDir Path dir;

    private static final PlayerSaveVerifier.Reader READ = input -> {
        Properties fields = new Properties();
        try (GZIPInputStream in = new GZIPInputStream(input)) {
            fields.load(in);
        }
        return fields::get;
    };

    private Properties sample() {
        Properties tag = new Properties();
        tag.setProperty("UUID", "local-player");
        tag.setProperty("Dimension", "minecraft:overworld");
        tag.setProperty("Pos", "[1,2,3]");
        tag.setProperty("Rotation", "[4,5]");
        tag.setProperty("Inventory", "7 diamonds");
        tag.setProperty("equipment", "helmet and shield");
        return tag;
    }

    private void save(Path file, Properties data) throws IOException {
        Path tmp = Files.createTempFile(dir, "player", ".dat");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
            data.store(out, null);
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void acceptsBothInitialSavesAndReplacements() throws IOException {
        Path file = dir.resolve("player.dat");
        for (int i = 0; i < 2; i++) {
            PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample()::get);
            Properties actual = sample();
            actual.setProperty("modTicks", Integer.toString(i));
            save(file, actual);
            check.verify(READ);
        }
    }

    @Test
    void rejectsMissingAndTruncatedData() throws IOException {
        Path file = dir.resolve("player.dat");
        PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample()::get);
        assertThrows(IOException.class, () -> check.verify(READ));
        Files.write(file, new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> check.verify(READ));
        assertThrows(IOException.class, () -> new PlayerSaveVerifier(dir, sample()::get));
    }

    @Test
    void rejectsAStaleFileIfTheGameSwallowsASaveError() throws IOException {
        Path file = dir.resolve("player.dat");
        Properties stale = sample();
        stale.remove("Inventory");
        save(file, stale);
        PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample()::get);
        assertThrows(IOException.class, () -> check.verify(READ));
    }

    @Test
    void checksIdentityLocationMainInventoryAndEquipment() throws IOException {
        Path file = dir.resolve("player.dat");
        for (String key : new String[]{"UUID", "Dimension", "Pos", "Rotation", "Inventory", "equipment"}) {
            PlayerSaveVerifier check = new PlayerSaveVerifier(file, sample()::get);
            Properties actual = sample();
            actual.remove(key);
            save(file, actual);
            assertThrows(IOException.class, () -> check.verify(READ), key);
        }
    }
}
