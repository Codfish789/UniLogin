package io.github.codfish789.unilogin.fabric.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Client local configuration: {@code config/unilogin/client.json}. Only {@code configVersion},
 * {@code lastUiMode}, {@code keybind} and the optional "remember password" record
 * ({@code rememberedServer}, {@code rememberedUsername}, {@code rememberedPassword}) are ever
 * read or written. The remembered password is <strong>obfuscated, not encrypted</strong>
 * ({@link RememberedSecret}); nothing is saved unless the user ticks the checkbox and a GUI login
 * succeeds. Do not use "remember password" on a shared computer. No tokens or server data are
 * persisted.
 */
final class ClientConfig {
    private ClientConfig() {
    }

    static final String MODE_GUI = "GUI";
    static final String MODE_CHAT = "CHAT";
    static final long MAX_CONFIG_BYTES = 65_536L;

    private static String lastUiMode; // null = no memory yet
    private static String keybind = "NONE";
    private static String rememberedServer;
    private static String rememberedUsername;
    private static String rememberedPassword;
    private static boolean loaded;

    /** Test hook: explicit client.json path; null = the real Fabric config directory. */
    static volatile Path fileOverride;

    private static Path file() {
        if (fileOverride != null) {
            return fileOverride;
        }
        return FabricLoader.getInstance().getConfigDir().resolve("unilogin").resolve("client.json");
    }

    static synchronized void load() {
        loaded = true;
        lastUiMode = null;
        keybind = "NONE";
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        Path f = file();
        if (!Files.exists(f, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(f)
                || !Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Path abs = f.toAbsolutePath().normalize();
            Path parent = abs.getParent();
            if (parent == null || Files.isSymbolicLink(parent)) {
                return;
            }
            Path realParent = parent.toRealPath();
            if (Files.size(abs) > MAX_CONFIG_BYTES) {
                return;
            }
            Path realFile = abs.toRealPath();
            if (!realFile.startsWith(realParent)) {
                return;
            }
            byte[] bytes = Files.readAllBytes(realFile);
            if (bytes.length > MAX_CONFIG_BYTES) {
                return;
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            JsonObject o = new JsonParser().parse(text).getAsJsonObject();
            String m = o.has("lastUiMode") && o.get("lastUiMode").isJsonPrimitive() ? o.get("lastUiMode").getAsString() : null;
            if (MODE_GUI.equals(m) || MODE_CHAT.equals(m)) {
                lastUiMode = m;
            }
            String k = o.has("keybind") && o.get("keybind").isJsonPrimitive() ? o.get("keybind").getAsString() : "NONE";
            keybind = k == null || k.isEmpty() || k.length() > 32 ? "NONE" : k;
            // Optional remember-password record: all three fields must be present strings.
            String rs = stringField(o, "rememberedServer");
            String ru = stringField(o, "rememberedUsername");
            String rp = stringField(o, "rememberedPassword");
            if (rs != null && !rs.isEmpty() && ru != null && !ru.isEmpty() && rp != null && !rp.isEmpty()) {
                rememberedServer = rs;
                rememberedUsername = ru;
                rememberedPassword = rp;
            }
        } catch (Throwable t) {
            // corrupted config -> defaults (never crash, never block login)
            lastUiMode = null;
            keybind = "NONE";
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
        }
    }

    private static String stringField(JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonPrimitive()) {
            return null;
        }
        if (!o.get(key).getAsJsonPrimitive().isString()) {
            return null;
        }
        try {
            return o.get(key).getAsString();
        } catch (Throwable t) {
            return null;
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

    /** Persists lastUiMode, keybind, configVersion and (only when present) the remembered record. */
    static synchronized void setLastUiMode(String mode) {
        ensureLoaded();
        if (!MODE_GUI.equals(mode) && !MODE_CHAT.equals(mode)) {
            return;
        }
        lastUiMode = mode;
        save();
    }

    /**
     * REMEMBER_PASSWORD_SPEC §3.1: the saved password for exactly this (server, username) pair,
     * matched case-insensitively; null when there is no record, it does not match, or it cannot
     * be decoded/validated.
     */
    static synchronized String rememberedPasswordFor(String server, String username) {
        ensureLoaded();
        if (!isRecordPresent() || server == null || server.isEmpty() || username == null || username.isEmpty()) {
            return null;
        }
        // Security P1: compare IDNA-canonical server keys with equals(), never equalsIgnoreCase
        // (Java equalsIgnoreCase equates 'i' with dotless 'ı', which are different DNS hosts).
        String key = ServerKeyNormalizer.normalize(server);
        if (key.isEmpty() || !ServerKeyNormalizer.normalize(rememberedServer).equals(key)
                || !rememberedUsername.toLowerCase(Locale.ROOT).equals(username.toLowerCase(Locale.ROOT))) {
            return null;
        }
        // Decode with the stored values so legacy records (pre-normalizer servers) still work.
        return RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);
    }

    /** REMEMBER_PASSWORD_SPEC §3.3: store/overwrite the single remembered record (empty -> forget). */
    static synchronized void rememberLogin(String server, String username, String password) {
        ensureLoaded();
        String key = ServerKeyNormalizer.normalize(server);
        String encoded = RememberedSecret.encode(key, username, password);
        if (encoded.isEmpty()) {
            clearRememberedFields();
            save();
            return;
        }
        rememberedServer = key;
        rememberedUsername = username;
        rememberedPassword = encoded;
        save();
    }

    /** REMEMBER_PASSWORD_SPEC §3.3: drop the remembered record and remove the three JSON fields. */
    static synchronized void forgetRemembered() {
        ensureLoaded();
        clearRememberedFields();
        save();
    }

    /** Clears the record only when it belongs to the same (server, username); otherwise untouched. */
    static synchronized void forgetRememberedIfMatches(String server, String username) {
        ensureLoaded();
        if (!isRecordPresent() || server == null || server.isEmpty() || username == null || username.isEmpty()) {
            return;
        }
        // Security P1: IDNA-canonical server key comparison (no equalsIgnoreCase); username uses Locale.ROOT.
        String key = ServerKeyNormalizer.normalize(server);
        if (key.isEmpty() || !ServerKeyNormalizer.normalize(rememberedServer).equals(key)
                || !rememberedUsername.toLowerCase(Locale.ROOT).equals(username.toLowerCase(Locale.ROOT))) {
            return;
        }
        clearRememberedFields();
        save();
    }

    private static boolean isRecordPresent() {
        return rememberedServer != null && !rememberedServer.isEmpty()
                && rememberedUsername != null && !rememberedUsername.isEmpty()
                && rememberedPassword != null && !rememberedPassword.isEmpty();
    }

    private static void clearRememberedFields() {
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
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
            if (isRecordPresent()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            io.github.codfish789.unilogin.core.client.ClientConfigFile.writePrivateAtomically(f, o.toString());
        } catch (Throwable ignored) {
            // persistence failure must never break gameplay or authentication
        }
    }
}
