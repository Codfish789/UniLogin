package io.github.codfish789.unilogin.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import net.minecraft.client.MinecraftClient;

/**
 * Client-local config: {@code configVersion}, {@code lastUiMode}, {@code keybind} and the optional
 * "remember password" record ({@code rememberedServer}, {@code rememberedUsername},
 * {@code rememberedPassword}). The remembered password is <strong>obfuscated, not encrypted</strong>
 * ({@link RememberedSecret}); nothing is saved unless the user ticks the checkbox and a GUI login
 * succeeds. Do not use "remember password" on a shared computer. No tokens or server data are
 * persisted.
 * 1.13.2 Fabric: the config directory is derived from {@link MinecraftClient#runDirectory} (there
 * is no FMLPaths without Forge); a package-visible {@code fileOverride} exists for unit tests.
 */
public final class ClientConfig {
    private static volatile String lastUiMode = "AUTO";
    private static volatile String keybind = "NONE";
    private static volatile String rememberedServer;
    private static volatile String rememberedUsername;
    private static volatile String rememberedPassword;

    /** M-04: Maximum accepted size for client.json (64 KiB). */
    public static final long MAX_CONFIG_BYTES = 65536L;

    /** Test hook: explicit client.json path; null = the real Minecraft run directory. */
    public static volatile Path fileOverride;

    private ClientConfig() {
    }

    private static Path file() {
        if (fileOverride != null) {
            return fileOverride;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.runDirectory.toPath().resolve("config").resolve("unilogin").resolve("client.json");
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

    public static synchronized void load() {
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        try {
            Path f = file();
            if (f == null || Files.isSymbolicLink(f) || !Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            Path parent = f.toAbsolutePath().getParent();
            if (parent != null && Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
                // Validate canonical parent directory before reading (reject symlink parent mismatch).
                Path realParent = parent.toRealPath();
                if (!realParent.equals(parent.normalize())) {
                    return;
                }
            }
            if (Files.size(f) > MAX_CONFIG_BYTES) {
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
            // Optional remember-password record: all three fields must be present strings.
            String rs = stringField(o, "rememberedServer");
            String ru = stringField(o, "rememberedUsername");
            String rp = stringField(o, "rememberedPassword");
            if (rs != null && !rs.isEmpty() && ru != null && !ru.isEmpty() && rp != null && !rp.isEmpty()) {
                rememberedServer = rs;
                rememberedUsername = ru;
                rememberedPassword = rp;
            }
        } catch (Throwable ignored) {
            // invalid client config falls back to defaults (never crash, never block login)
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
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
            if (isRecordPresent()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            io.github.codfish789.unilogin.core.client.ClientConfigFile.writePrivateAtomically(f, o.toString() + "\n");
        } catch (Throwable ignored) {
            // best effort; never break gameplay or authentication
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

    /**
     * REMEMBER_PASSWORD_SPEC §3.1: the saved password for exactly this (server, username) pair,
     * matched case-insensitively; null when there is no record, it does not match, or it cannot
     * be decoded/validated.
     */
    public static synchronized String rememberedPasswordFor(String server, String username) {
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
    public static synchronized void rememberLogin(String server, String username, String password) {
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
    public static synchronized void forgetRemembered() {
        clearRememberedFields();
        save();
    }

    /** Clears the record only when it belongs to the same (server, username); otherwise untouched. */
    public static synchronized void forgetRememberedIfMatches(String server, String username) {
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
}
