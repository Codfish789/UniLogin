package io.github.codfish789.unilogin.client;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;

import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Client-local config: {@code configVersion}, optional {@code lastUiMode}/{@code keybind}, and the
 * optional remember-password record ({@code rememberedServer/Username/Password}). The password is
 * stored only as v1 obfuscation (NOT encryption — anyone who can read the client directory can
 * recover it); it is never saved unless the user ticks "Remember password" and a GUI login
 * succeeds. No other credentials/secrets are stored locally.
 */
public final class ClientConfig {
    static final long MAX_CONFIG_BYTES = 65536L;
    private static volatile String lastUiMode = "AUTO";
    private static volatile String keybind = "NONE";
    private static volatile String rememberedServer;
    private static volatile String rememberedUsername;
    private static volatile String rememberedPassword;
    /** Test-only override; never set in production. */
    private static volatile boolean autofillSuppressed;
    private static volatile Path fileOverride;

    private ClientConfig() {
    }

    static synchronized void setFileForTesting(Path path) {
        fileOverride = path;
    }

    private static Path file() {
        Path override = fileOverride;
        if (override != null) {
            return override;
        }
        return FMLPaths.CONFIGDIR.get().resolve("unilogin").resolve("client.json");
    }

    public static synchronized void load() {
        Path f = file();
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        try {
            if (Files.isSymbolicLink(f) || !Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            String text = io.github.codfish789.unilogin.core.client.ClientConfigFile
                    .readBoundedRegularFile(f, (int) MAX_CONFIG_BYTES);
            if (text == null) {
                return;
            }
            JsonObject o = JsonParser.parseString(text).getAsJsonObject();
            if (o.has("lastUiMode") && o.get("lastUiMode").isJsonPrimitive()) {
                String m = o.get("lastUiMode").getAsString();
                if ("GUI".equals(m) || "CHAT".equals(m) || "AUTO".equals(m)) {
                    lastUiMode = m;
                }
            }
            if (o.has("keybind") && o.get("keybind").isJsonPrimitive()) {
                keybind = o.get("keybind").getAsString();
            }
            String srv = string(o, "rememberedServer");
            String usr = string(o, "rememberedUsername");
            String pw = string(o, "rememberedPassword");
            if (srv != null && usr != null && pw != null && !srv.isEmpty() && !usr.isEmpty() && !pw.isEmpty()) {
                rememberedServer = srv;
                rememberedUsername = usr;
                rememberedPassword = pw;
            }
        } catch (Throwable ignored) {
            // invalid client config falls back to defaults (no remembered record)
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
        }
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    public static synchronized void save() {
        try {
            Path f = file();
            JsonObject o = new JsonObject();
            o.addProperty("configVersion", 1);
            o.addProperty("lastUiMode", lastUiMode);
            o.addProperty("keybind", keybind);
            if (ServerKeyNormalizer.isKnown(rememberedServer) && rememberedServer != null && !rememberedServer.isEmpty()
                    && rememberedUsername != null && !rememberedUsername.isEmpty()
                    && rememberedPassword != null && !rememberedPassword.isEmpty()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            io.github.codfish789.unilogin.core.client.ClientConfigFile.writePrivateAtomically(f, o.toString() + "\n");
            // Best effort: restrict the file to the current user on POSIX filesystems.
        } catch (Throwable ignored) {
            // best effort; never crash the client on config write failure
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

    // ------------------------------------------------------------------ remember password (client only)

    /** Normalized current server key: server entry ip (lower-case), "local" for integrated, else "unknown". */
    public static String currentServerKey() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc == null) {
                return "unknown";
            }
            net.minecraft.client.multiplayer.ServerData server = mc.getCurrentServer();
            String ip = server == null ? null : server.ip;
            if (ip != null && !ip.trim().isEmpty()) {
                return ServerKeyNormalizer.normalize(ip);
            }
            if (mc.hasSingleplayerServer() || mc.isLocalServer()) {
                return "local";
            }
            return "unknown";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** Current login account name (never logged by this class). */
    public static String currentUsername() {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            return mc == null || mc.getUser() == null ? "" : mc.getUser().getName();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Returns the decoded saved password for this server/username, or null when absent/mismatched/corrupt. */
    public static void suppressAutofill(boolean suppressed) {
        autofillSuppressed = suppressed;
    }

    public static boolean isAutofillSuppressed() {
        return autofillSuppressed;
    }

    public static synchronized String rememberedPasswordFor(String server, String username) {
        if (!ServerKeyNormalizer.isKnown(server)) {
            return null;
        }
        if (autofillSuppressed) {
            return null;
        }
        String key = ServerKeyNormalizer.normalize(server);
        String user = username == null ? "" : username.trim();
        if (key.isEmpty() || user.isEmpty() || rememberedServer == null || rememberedUsername == null
                || rememberedPassword == null || rememberedPassword.isEmpty()) {
            return null;
        }
        // Compare canonical IDNA keys with equals, never equalsIgnoreCase: Java folds the dotless
        // i to 'i' whereas i.example.com and the dotless-i host are distinct DNS names.
        if (!ServerKeyNormalizer.normalize(rememberedServer).equals(key)
                || !rememberedUsername.toLowerCase(Locale.ROOT).equals(user.toLowerCase(Locale.ROOT))) {
            return null;
        }
        return RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);
    }

    /** Saves the last successful GUI login password (obfuscated) together with the current server/username. */
    public static synchronized void rememberLogin(String server, String username, String password) {
        String serverKey = ServerKeyNormalizer.normalize(server);
        String user = username == null ? "" : username.trim();
        String encoded = ServerKeyNormalizer.isKnown(server) ? RememberedSecret.encode(serverKey, user, password) : "";
        if (encoded.isEmpty()) {
            forgetRemembered();
            return;
        }
        autofillSuppressed = false;
        rememberedServer = serverKey;
        rememberedUsername = user;
        rememberedPassword = encoded;
        save();
    }

    /** Removes the saved remember-password record and rewrites client.json without the 3 fields. */
    public static synchronized void forgetRemembered() {
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        save();
    }

    /** Clears only when the saved record belongs to this exact server+username (case-insensitive). */
    public static synchronized void forgetRememberedIfMatches(String server, String username) {
        if (!ServerKeyNormalizer.isKnown(server)) {
            return;
        }
        String key = ServerKeyNormalizer.normalize(server);
        String user = username == null ? "" : username.trim();
        if (key.isEmpty() || user.isEmpty() || rememberedServer == null || rememberedUsername == null) {
            return;
        }
        if (ServerKeyNormalizer.normalize(rememberedServer).equals(key)
                && rememberedUsername.toLowerCase(Locale.ROOT).equals(user.toLowerCase(Locale.ROOT))) {
            forgetRemembered();
        }
    }
}
