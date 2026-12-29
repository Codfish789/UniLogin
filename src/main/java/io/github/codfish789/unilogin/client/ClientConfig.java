package io.github.codfish789.unilogin.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Client-local configuration at {@code config/unilogin/client.json}: {@code configVersion},
 * {@code lastUiMode} (GUI/CHAT, optional), {@code keybind} (default NONE), plus an optional single
 * "remember password" record. The remembered password is obfuscated with
 * {@link RememberedSecret} (NOT encrypted), is not saved by default, and is only written after the
 * user ticks the remember-password checkbox and a GUI LOGIN succeeds. Never stores hashes, nonces,
 * keys or tokens. <b>Security:</b> anyone who can read the client directory can recover the
 * remembered password; do not enable this on a shared computer. The server still stores only bcrypt
 * password hashes. Corrupt files fall back to defaults.
 */
public final class ClientConfig {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin-Client");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final String FILE = "config/unilogin/client.json";
    public static final long MAX_FILE_BYTES = 64L * 1024L;

    public int configVersion = 1;
    /** null = no explicit preference (follow server default); otherwise "GUI" or "CHAT". */
    public String lastUiMode;
    public String keybind = "NONE";
    /** Optional single remembered record (obfuscated, never plaintext); null when absent/corrupt. */
    public volatile String rememberedServer;
    public volatile String rememberedUsername;
    public volatile String rememberedPassword;
    /** Last directory used by load/save so the static remember APIs can persist silently. */
    private static volatile Path storageDir;

    private static final ClientConfig INSTANCE = new ClientConfig();

    public static ClientConfig get() {
        return INSTANCE;
    }

    public static synchronized void load(Path gameDir) {
        storageDir = gameDir;
        Path file = gameDir.resolve(FILE);
        INSTANCE.configVersion = 1;
        INSTANCE.lastUiMode = null;
        INSTANCE.keybind = "NONE";
        INSTANCE.rememberedServer = null;
        INSTANCE.rememberedUsername = null;
        INSTANCE.rememberedPassword = null;
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                LOG.warn("UniLogin client: refusing to load non-regular/symlinked client.json; using defaults");
                return;
            }
            Path realGameDir = gameDir.toAbsolutePath().normalize().toRealPath();
            Path parent = file.toAbsolutePath().normalize().getParent();
            if (parent == null || Files.isSymbolicLink(parent)) {
                LOG.warn("UniLogin client: refusing to load client.json from symlinked parent; using defaults");
                return;
            }
            Path realParent = parent.toRealPath();
            if (!realParent.startsWith(realGameDir)) {
                LOG.warn("UniLogin client: client.json parent escapes game directory; using defaults");
                return;
            }
            Path realFile = file.toRealPath();
            if (!realFile.startsWith(realParent)) {
                LOG.warn("UniLogin client: client.json resolves outside parent directory; using defaults");
                return;
            }
            long size = Files.size(realFile);
            if (size > MAX_FILE_BYTES) {
                LOG.warn("UniLogin client: client.json exceeds 64 KiB cap ({} bytes); using defaults", size);
                return;
            }
            byte[] raw;
            try (InputStream in = Files.newInputStream(realFile, LinkOption.NOFOLLOW_LINKS)) {
                raw = in.readNBytes((int) MAX_FILE_BYTES + 1);
            }
            if (raw.length > MAX_FILE_BYTES) {
                LOG.warn("UniLogin client: client.json exceeded 64 KiB while reading; using defaults");
                return;
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            JsonElement el = JsonParser.parseString(text);
            if (el == null || !el.isJsonObject()) {
                LOG.warn("UniLogin client: client.json is invalid; using defaults");
                return;
            }
            JsonObject o = el.getAsJsonObject();
            JsonElement mode = o.get("lastUiMode");
            if (mode != null && mode.isJsonPrimitive() && mode.getAsJsonPrimitive().isString()) {
                String m = mode.getAsString();
                if ("GUI".equals(m) || "CHAT".equals(m)) {
                    INSTANCE.lastUiMode = m;
                }
            }
            JsonElement kb = o.get("keybind");
            if (kb != null && kb.isJsonPrimitive() && kb.getAsJsonPrimitive().isString()) {
                String b = kb.getAsString();
                if ("NONE".equals(b) || b.matches("[A-Za-z0-9_.:+-]{1,64}")) {
                    INSTANCE.keybind = b;
                }
            }
            // Remembered record: all three must be non-empty strings and decode successfully;
            // missing/non-string/corrupt records are treated as no record (never fail login).
            String rs = stringField(o, "rememberedServer");
            String ru = stringField(o, "rememberedUsername");
            String rp = stringField(o, "rememberedPassword");
            if (rs != null && ru != null && rp != null && RememberedSecret.decode(rs, ru, rp) != null) {
                INSTANCE.rememberedServer = rs;
                INSTANCE.rememberedUsername = ru;
                INSTANCE.rememberedPassword = rp;
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin client: failed to read client.json ({}); using defaults", t.getClass().getSimpleName());
        }
    }

    private static String stringField(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            String v = e.getAsString();
            if (!v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    /**
     * Writes configVersion, optional lastUiMode, keybind and (only when a remembered record exists)
     * the three remembered fields in that order. Existing fields are always preserved.
     */
    public synchronized void save(Path gameDir) {
        storageDir = gameDir;
        try {
            Path file = gameDir.resolve(FILE);
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            JsonObject o = new JsonObject();
            o.addProperty("configVersion", 1);
            if (lastUiMode != null && ("GUI".equals(lastUiMode) || "CHAT".equals(lastUiMode))) {
                o.addProperty("lastUiMode", lastUiMode);
            }
            o.addProperty("keybind", keybind == null ? "NONE" : keybind);
            if (rememberedServer != null && rememberedUsername != null && rememberedPassword != null
                    && !rememberedServer.isEmpty() && !rememberedUsername.isEmpty() && !rememberedPassword.isEmpty()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            io.github.codfish789.unilogin.core.client.ClientConfigFile.writePrivateAtomically(file, GSON.toJson(o) + "\n");
        } catch (Throwable t) {
            LOG.warn("UniLogin client: failed to write client.json ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * Returns the remembered password only when the stored record matches this server+username
     * (case-insensitive) and decodes cleanly; otherwise null.
     */
    public static synchronized String rememberedPasswordFor(String server, String username) {
        if (server == null || username == null) {
            return null;
        }
        String key = ServerKeyNormalizer.normalize(server);
        String user = username.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || user.isEmpty()) {
            return null;
        }
        ClientConfig c = INSTANCE;
        String rs = c.rememberedServer;
        String ru = c.rememberedUsername;
        String rp = c.rememberedPassword;
        if (rs == null || ru == null || rp == null) {
            return null;
        }
        // Compare canonical server keys with equals() and usernames with Locale.ROOT lower-case
        // equality (never equalsIgnoreCase: ASCII i and dotless-i are different keys/hosts).
        if (!ServerKeyNormalizer.normalize(rs).equals(key)
                || !ru.trim().toLowerCase(Locale.ROOT).equals(user)) {
            return null;
        }
        return RememberedSecret.decode(rs, ru, rp);
    }

    /**
     * Stores/overwrites the single remembered record and saves client.json. Null/empty
     * server/username/password is equivalent to {@link #forgetRemembered()}. Save failures are
     * silent and never affect the game.
     */
    public static synchronized void rememberLogin(String server, String username, String password) {
        String key = ServerKeyNormalizer.normalize(server);
        String u = username == null ? null : username.trim();
        String encoded = RememberedSecret.encode(key, u, password);
        if (encoded.isEmpty()) {
            INSTANCE.rememberedServer = null;
            INSTANCE.rememberedUsername = null;
            INSTANCE.rememberedPassword = null;
            saveCurrent();
            return;
        }
        INSTANCE.rememberedServer = key;
        INSTANCE.rememberedUsername = u;
        INSTANCE.rememberedPassword = encoded;
        saveCurrent();
    }

    /** Clears the remembered record (removing the three keys) and saves client.json. */
    public static synchronized void forgetRemembered() {
        INSTANCE.rememberedServer = null;
        INSTANCE.rememberedUsername = null;
        INSTANCE.rememberedPassword = null;
        saveCurrent();
    }

    /** Clears the remembered record only when it matches this server+username (case-insensitive). */
    public static synchronized void forgetRememberedIfMatches(String server, String username) {
        if (server == null || username == null) {
            return;
        }
        String key = ServerKeyNormalizer.normalize(server);
        String user = username.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || user.isEmpty()) {
            return;
        }
        String rs = INSTANCE.rememberedServer;
        String ru = INSTANCE.rememberedUsername;
        if (rs != null && ru != null && ServerKeyNormalizer.normalize(rs).equals(key)
                && ru.trim().toLowerCase(Locale.ROOT).equals(user)) {
            INSTANCE.rememberedServer = null;
            INSTANCE.rememberedUsername = null;
            INSTANCE.rememberedPassword = null;
            saveCurrent();
        }
    }

    private static void saveCurrent() {
        Path dir = storageDir;
        if (dir != null) {
            INSTANCE.save(dir);
        }
    }

    /** preferredUiMode field for ClientHello: 0 AUTO, 1 GUI, 2 CHAT. */
    public int preferredUiMode() {
        if ("GUI".equals(lastUiMode)) {
            return 1;
        }
        if ("CHAT".equals(lastUiMode)) {
            return 2;
        }
        return 0;
    }
}
