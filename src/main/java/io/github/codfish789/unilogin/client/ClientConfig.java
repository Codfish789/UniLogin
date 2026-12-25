package io.github.codfish789.unilogin.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.MinecraftClient;

/**
 * Client-local config: only {@code configVersion}, {@code lastUiMode} and {@code keybind}. No secrets.
 * 1.13.2 Fabric: the config directory is derived from {@link MinecraftClient#runDirectory} (there
 * is no FMLPaths without Forge).
 */
public final class ClientConfig {
    private static volatile String lastUiMode = "AUTO";
    private static volatile String keybind = "NONE";

    private ClientConfig() {
    }

    private static Path file() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.runDirectory.toPath().resolve("config").resolve("unilogin").resolve("client.json");
    }

    public static synchronized void load() {
        try {
            Path f = file();
            if (!Files.isRegularFile(f)) {
                return;
            }
            JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).getAsJsonObject();
            if (o.has("lastUiMode") && o.get("lastUiMode").isJsonPrimitive()) {
                String m = o.get("lastUiMode").getAsString();
                if ("GUI".equals(m) || "CHAT".equals(m) || "AUTO".equals(m)) {
                    lastUiMode = m;
                }
            }
            if (o.has("keybind") && o.get("keybind").isJsonPrimitive()) {
                keybind = o.get("keybind").getAsString();
            }
        } catch (Throwable ignored) {
            // invalid client config falls back to defaults
        }
    }

    public static synchronized void save() {
        try {
            Path f = file();
            if (f.getParent() != null) {
                Files.createDirectories(f.getParent());
            }
            JsonObject o = new JsonObject();
            o.addProperty("configVersion", 1);
            o.addProperty("lastUiMode", lastUiMode);
            o.addProperty("keybind", keybind);
            Files.write(f, (o.toString() + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            // best effort; never store credentials
        }
    }

    public static String uiMode() {
        return lastUiMode;
    }

    public static void setUiMode(String mode) {
        if ("GUI".equals(mode) || "CHAT".equals(mode) || "AUTO".equals(mode)) {
            lastUiMode = mode;
            save();
        }
    }

    public static int preferredUiMode() {
        if ("GUI".equals(lastUiMode)) {
            return 1;
        }
        if ("CHAT".equals(lastUiMode)) {
            return 2;
        }
        return 0;
    }

    public static String keybind() {
        return keybind;
    }
}
