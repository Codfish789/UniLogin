package io.github.codfish789.unilogin.fabric.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Client local configuration: {@code config/unilogin/client.json}. Only {@code configVersion},
 * {@code lastUiMode} and {@code keybind} are ever read or written; no credentials, tokens or
 * server data are persisted.
 */
final class ClientConfig {
    private ClientConfig() {
    }

    static final String MODE_GUI = "GUI";
    static final String MODE_CHAT = "CHAT";

    private static String lastUiMode; // null = no memory yet
    private static String keybind = "NONE";
    private static boolean loaded;

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("unilogin").resolve("client.json");
    }

    static synchronized void load() {
        loaded = true;
        lastUiMode = null;
        keybind = "NONE";
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return;
        }
        try {
            String text = io.github.codfish789.unilogin.core.util.J8.readString(f, StandardCharsets.UTF_8);
            JsonObject o = new JsonParser().parse(text).getAsJsonObject();
            String m = o.has("lastUiMode") && o.get("lastUiMode").isJsonPrimitive() ? o.get("lastUiMode").getAsString() : null;
            if (MODE_GUI.equals(m) || MODE_CHAT.equals(m)) {
                lastUiMode = m;
            }
            String k = o.has("keybind") && o.get("keybind").isJsonPrimitive() ? o.get("keybind").getAsString() : "NONE";
            keybind = k == null || k.isEmpty() || k.length() > 32 ? "NONE" : k;
        } catch (Throwable t) {
            // corrupted config -> defaults (never crash, never block login)
            lastUiMode = null;
            keybind = "NONE";
        }
    }

    private static void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    static synchronized String lastUiMode() {
        ensureLoaded();
        return lastUiMode;
    }

    static synchronized String keybind() {
        ensureLoaded();
        return keybind;
    }

    /** Persists only lastUiMode and keybind (plus configVersion); never any secret. */
    static synchronized void setLastUiMode(String mode) {
        ensureLoaded();
        if (!MODE_GUI.equals(mode) && !MODE_CHAT.equals(mode)) {
            return;
        }
        lastUiMode = mode;
        save();
    }

    private static void save() {
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            JsonObject o = new JsonObject();
            o.addProperty("configVersion", 1);
            if (lastUiMode != null) {
                o.addProperty("lastUiMode", lastUiMode);
            }
            o.addProperty("keybind", keybind == null ? "NONE" : keybind);
            Path tmp = f.resolveSibling("client.json.tmp");
            io.github.codfish789.unilogin.core.util.J8.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable ignored) {
            // persistence failure must never break gameplay or authentication
        }
    }
}
