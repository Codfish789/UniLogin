package io.github.codfish789.unilogin.neoforge.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;

/**
 * Client local configuration: {@code config/unilogin/client.json}. {@code configVersion},
 * {@code lastUiMode} and {@code keybind} are always kept; the optional remember-password record
 * ({@code rememberedServer}/{@code rememberedUsername}/{@code rememberedPassword}) is written
 * only after the player ticks "Remember password" and a GUI login succeeds, and only the most
 * recent record is kept. The password is stored obfuscated via {@link RememberedSecret}, not in
 * plain text and not encrypted: anyone who can read this file can recover it, so players should
 * not tick the box on shared computers. The server still stores only bcrypt hashes.
 */
final class ClientConfig {
    private ClientConfig() {
    }

    static final String MODE_GUI = "GUI";
    static final String MODE_CHAT = "CHAT";

    private static String lastUiMode; // null = no memory yet
    private static String keybind = "NONE";
    private static String rememberedServer;
    private static String rememberedUsername;
    private static String rememberedPassword;
    private static boolean loaded;
    /** Test-only storage override; null in production (loader config dir). */
    private static Path testFile;

    private static Path file() {
        if (testFile != null) {
            return testFile;
        }
        return java.nio.file.Paths.get("config").resolve("unilogin").resolve("client.json");
    }

    static synchronized void load() {
        loaded = true;
        lastUiMode = null;
        keybind = "NONE";
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return;
        }
        try {
            String text = Files.readString(f, StandardCharsets.UTF_8);
            JsonObject o = JsonParser.parseString(text).getAsJsonObject();
            String m = o.has("lastUiMode") && o.get("lastUiMode").isJsonPrimitive() ? o.get("lastUiMode").getAsString() : null;
            if (MODE_GUI.equals(m) || MODE_CHAT.equals(m)) {
                lastUiMode = m;
            }
            String k = o.has("keybind") && o.get("keybind").isJsonPrimitive() ? o.get("keybind").getAsString() : "NONE";
            keybind = k == null || k.isEmpty() || k.length() > 32 ? "NONE" : k;
            rememberedServer = stringField(o, "rememberedServer");
            rememberedUsername = stringField(o, "rememberedUsername");
            rememberedPassword = stringField(o, "rememberedPassword");
        } catch (Throwable t) {
            // corrupted config -> defaults (never crash, never block login)
            lastUiMode = null;
            keybind = "NONE";
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
        }
    }

    /** Optional JSON string field: missing/non-string/empty -> null (no record). */
    private static String stringField(JsonObject o, String key) {
        if (!o.has(key)) {
            return null;
        }
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return null;
        }
        String v = e.getAsString();
        return v.isEmpty() ? null : v;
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

    /** Persists the existing fields (configVersion/lastUiMode/keybind) and any remembered record. */
    static synchronized void setLastUiMode(String mode) {
        ensureLoaded();
        if (!MODE_GUI.equals(mode) && !MODE_CHAT.equals(mode)) {
            return;
        }
        lastUiMode = mode;
        save();
    }

    /**
     * REMEMBER_PASSWORD_SPEC §3.3: returns the saved password only when a valid record exists for
     * this exact canonical server + lower-cased username and passes checksum/UTF-8 validation.
     */
    static synchronized String rememberedPasswordFor(String server, String username) {
        ensureLoaded();
        if (!sameRecord(server, username)) {
            return null;
        }
        return RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);
    }

    /**
     * Saves (or overwrites) the single most recent record. An empty/invalid password or empty
     * server/username is equivalent to forgetting the record. Server is stored canonicalized (IDNA + lower-case).
     */
    static synchronized void rememberLogin(String server, String username, String password) {
        ensureLoaded();
        String serverKey = ServerKeyNormalizer.normalize(server);
        String user = username == null ? "" : username.trim();
        String encoded = RememberedSecret.encode(serverKey, user, password);
        if (encoded == null || encoded.isEmpty()) {
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
            save();
            return;
        }
        rememberedServer = serverKey;
        rememberedUsername = user;
        rememberedPassword = encoded;
        save();
    }

    /** Removes the remembered record (all three JSON fields) and saves. */
    static synchronized void forgetRemembered() {
        ensureLoaded();
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        save();
    }

    /** Removes the remembered record only when it matches the given server + username. */
    static synchronized void forgetRememberedIfMatches(String server, String username) {
        ensureLoaded();
        if (!sameRecord(server, username)) {
            return;
        }
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        save();
    }

    private static boolean sameRecord(String server, String username) {
        if (rememberedServer == null || rememberedUsername == null || rememberedPassword == null
                || server == null || username == null) {
            return false;
        }
        String key = ServerKeyNormalizer.normalize(server);
        String user = username.trim().toLowerCase(Locale.ROOT);
        // Canonical server key + Locale.ROOT lower-case username equality; never equalsIgnoreCase
        // (ASCII i and dotless-i are distinct hosts/users).
        return !key.isEmpty() && !user.isEmpty()
                && ServerKeyNormalizer.normalize(rememberedServer).equals(key)
                && rememberedUsername.trim().toLowerCase(Locale.ROOT).equals(user);
    }

    private static boolean hasRemembered() {
        return rememberedServer != null && rememberedUsername != null && rememberedPassword != null;
    }

    /** Test-only: redirect storage to {@code file} and reset in-memory state (no loader access). */
    static synchronized void useFileForTesting(Path file) {
        testFile = file;
        loaded = false;
        lastUiMode = null;
        keybind = "NONE";
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
    }

    /** Test-only: drop the storage override and in-memory state. */
    static synchronized void clearTestingOverride() {
        testFile = null;
        loaded = false;
        lastUiMode = null;
        keybind = "NONE";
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
            if (hasRemembered()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            Path tmp = f.resolveSibling("client.json.tmp");
            Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                // Best effort on POSIX filesystems; Windows/non-POSIX throws and is ignored.
                Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
            } catch (Throwable ignored) {
                // permissions are best effort only
            }
        } catch (Throwable ignored) {
            // persistence failure must never break gameplay or authentication
        }
    }
}
