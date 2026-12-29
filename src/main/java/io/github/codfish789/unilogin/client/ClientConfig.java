package io.github.codfish789.unilogin.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Client-local config: configVersion, lastUiMode, keybind, and an optional remembered-password
 * record. Remembered passwords are only stored in local v1 obfuscation (not encryption) after the
 * user ticks "Remember password" and the GUI login succeeds; by default nothing is saved.
 */
public final class ClientConfig {
    static final long MAX_CONFIG_BYTES = 65536L;
    private static volatile String lastUiMode = "AUTO";
    private static volatile String keybind = "NONE";
    private static volatile String rememberedServer = "";
    private static volatile String rememberedUsername = "";
    private static volatile String rememberedPassword = "";
    private static volatile boolean autofillSuppressed;
    private static volatile Path fileOverride;

    private ClientConfig() {
    }

    static void setFileForTests(Path file) {
        fileOverride = file;
    }

    static void clearFileForTests() {
        fileOverride = null;
    }

    private static Path file() {
        Path override = fileOverride;
        if (override != null) {
            return override;
        }
        return FMLPaths.CONFIGDIR.get().resolve("unilogin").resolve("client.json");
    }

    public static synchronized void load() {
        try {
            Path f = file();
            if (Files.isSymbolicLink(f) || !Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) {
                rememberedServer = "";
                rememberedUsername = "";
                rememberedPassword = "";
                return;
            }
            Path abs = f.toAbsolutePath().normalize();
            Path parent = abs.getParent();
            Path safeFile = abs;
            if (parent != null) {
                if (!Files.exists(parent)) {
                    rememberedServer = "";
                    rememberedUsername = "";
                    rememberedPassword = "";
                    return;
                }
                Path realParent = parent.toRealPath();
                safeFile = realParent.resolve(abs.getFileName());
            }
            if (Files.isSymbolicLink(safeFile) || !Files.isRegularFile(safeFile, LinkOption.NOFOLLOW_LINKS)) {
                rememberedServer = "";
                rememberedUsername = "";
                rememberedPassword = "";
                return;
            }
            long size = Files.size(safeFile);
            if (size < 0 || size > MAX_CONFIG_BYTES) {
                rememberedServer = "";
                rememberedUsername = "";
                rememberedPassword = "";
                return;
            }
            JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(safeFile), StandardCharsets.UTF_8)).getAsJsonObject();
            if (o.has("lastUiMode") && o.get("lastUiMode").isJsonPrimitive()) {
                String m = o.get("lastUiMode").getAsString();
                if ("GUI".equals(m) || "CHAT".equals(m) || "AUTO".equals(m)) {
                    lastUiMode = m;
                }
            }
            if (o.has("keybind") && o.get("keybind").isJsonPrimitive()) {
                keybind = o.get("keybind").getAsString();
            }
            rememberedServer = stringField(o, "rememberedServer");
            rememberedUsername = stringField(o, "rememberedUsername");
            rememberedPassword = stringField(o, "rememberedPassword");
        } catch (Throwable ignored) {
            // invalid client config falls back to defaults and no remembered record
            rememberedServer = "";
            rememberedUsername = "";
            rememberedPassword = "";
        }
    }

    private static String stringField(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return "";
        }
        return e.getAsString();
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
            if (hasRemembered()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            io.github.codfish789.unilogin.core.client.ClientConfigFile.writePrivateAtomically(f, o.toString() + "\n");
        } catch (Throwable ignored) {
            // best effort; never let local storage failures affect gameplay
        }
    }

    private static boolean hasRemembered() {
        return !rememberedServer.isEmpty() && !rememberedUsername.isEmpty() && !rememberedPassword.isEmpty();
    }

    private static String normalizeServer(String server) {
        return ServerKeyNormalizer.normalize(server);
    }

    private static String normalizeUser(String username) {
        return username == null ? "" : username.trim();
    }

    /** Current server key: lower-cased server address, "local" for integrated/singleplayer, else "unknown". */
    public static String currentServerKey() {
        try {
            Minecraft mc = Minecraft.getInstance();
            ServerData data = mc.getCurrentServerData();
            if (data != null && data.serverIP != null && !data.serverIP.trim().isEmpty()) {
                return normalizeServer(data.serverIP);
            }
            if (mc.isIntegratedServerRunning() || mc.isSingleplayer()) {
                return "local";
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return "unknown";
    }

    /** Current local account name used as the remembered username key. */
    public static String currentUsername() {
        try {
            Minecraft mc = Minecraft.getInstance();
            Session user = mc.getSession();
            if (user != null && user.getUsername() != null && !user.getUsername().isEmpty()) {
                return user.getUsername();
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return "";
    }

    public static void suppressAutofill(boolean suppressed) {
        autofillSuppressed = suppressed;
    }

    public static boolean isAutofillSuppressed() {
        return autofillSuppressed;
    }

    /** Returns the decoded password only when the stored record matches server+username and autofill is not suppressed. */
    public static synchronized String rememberedPasswordFor(String server, String username) {
        if (autofillSuppressed) {
            return null;
        }
        String ns = normalizeServer(server);
        String nu = normalizeUser(username);
        if (ns.isEmpty() || nu.isEmpty() || !hasRemembered()) {
            return null;
        }
        String storedServer = ServerKeyNormalizer.normalize(rememberedServer);
        String storedUser = rememberedUsername == null ? "" : rememberedUsername.toLowerCase(Locale.ROOT);
        if (!storedServer.equals(ns) || !nu.toLowerCase(Locale.ROOT).equals(storedUser)) {
            return null;
        }
        return RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);
    }

    /** Saves/replaces the single remembered record; empty input is equivalent to forgetRemembered(). */
    public static synchronized void rememberLogin(String server, String username, String password) {
        String ns = normalizeServer(server);
        String nu = normalizeUser(username);
        String encoded = RememberedSecret.encode(ns, nu, password);
        if (encoded.isEmpty()) {
            forgetRemembered();
            return;
        }
        autofillSuppressed = false;
        rememberedServer = ns;
        rememberedUsername = nu;
        rememberedPassword = encoded;
        save();
    }

    public static synchronized void forgetRemembered() {
        rememberedServer = "";
        rememberedUsername = "";
        rememberedPassword = "";
        save();
    }

    public static synchronized void forgetRememberedIfMatches(String server, String username) {
        String ns = normalizeServer(server);
        String nu = normalizeUser(username);
        if (ns.isEmpty() || nu.isEmpty() || !hasRemembered()) {
            return;
        }
        String storedServer = ServerKeyNormalizer.normalize(rememberedServer);
        String storedUser = rememberedUsername == null ? "" : rememberedUsername.toLowerCase(Locale.ROOT);
        if (storedServer.equals(ns) && nu.toLowerCase(Locale.ROOT).equals(storedUser)) {
            forgetRemembered();
        }
    }

    public static String uiMode() {
        return lastUiMode;
    }

    public static synchronized void setUiMode(String mode) {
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
