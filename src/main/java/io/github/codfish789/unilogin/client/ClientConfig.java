package io.github.codfish789.unilogin.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client-local configuration at {@code config/unilogin/client.json}: only {@code configVersion},
 * {@code lastUiMode} (GUI/CHAT, optional) and {@code keybind} (default NONE). Never stores passwords,
 * hashes, nonces, keys, tokens or server addresses. Corrupt files fall back to defaults.
 */
public final class ClientConfig {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin-Client");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final String FILE = "config/unilogin/client.json";

    public int configVersion = 1;
    /** null = no explicit preference (follow server default); otherwise "GUI" or "CHAT". */
    public String lastUiMode;
    public String keybind = "NONE";

    private static final ClientConfig INSTANCE = new ClientConfig();

    public static ClientConfig get() {
        return INSTANCE;
    }

    public static synchronized void load(Path gameDir) {
        Path file = gameDir.resolve(FILE);
        INSTANCE.configVersion = 1;
        INSTANCE.lastUiMode = null;
        INSTANCE.keybind = "NONE";
        if (!Files.exists(file)) {
            return;
        }
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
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
        } catch (Throwable t) {
            LOG.warn("UniLogin client: failed to read client.json ({}); using defaults", t.getClass().getSimpleName());
        }
    }

    /** Writes only configVersion, optional lastUiMode and keybind (never any credential). */
    public synchronized void save(Path gameDir) {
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
            Files.writeString(file, GSON.toJson(o) + "\n", StandardCharsets.UTF_8);
        } catch (Throwable t) {
            LOG.warn("UniLogin client: failed to write client.json ({})", t.getClass().getSimpleName());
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
