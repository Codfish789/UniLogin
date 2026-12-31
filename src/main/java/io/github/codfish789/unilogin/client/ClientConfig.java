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

import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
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
            String text = io.github.codfish789.unilogin.core.client.ClientConfigFile
                    .readBoundedRegularFile(f, (int) MAX_CONFIG_BYTES);
            if (text == null) {
                rememberedServer = "";
                rememberedUsername = "";
                rememberedPassword = "";
                return;
            }
            JsonObject o = new JsonParser().parse(text).getAsJsonObject();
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
            JsonObject o = new JsonObject();
            o.addProperty("configVersion", 1);
            o.addProperty("lastUiMode", lastUiMode);
            o.addProperty("keybind", keybind);
            if (ServerKeyNormalizer.isKnown(rememberedServer) && hasRemembered()) {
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
            ServerData data = mc.getCurrentServer();
            if (data != null && data.ip != null && !data.ip.trim().isEmpty()) {
                return normalizeServer(data.ip);
            }
            if (mc.isLocalServer()) {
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
            User user = mc.getUser();
            if (user != null && user.getName() != null && !user.getName().isEmpty()) {
                return user.getName();
            }
            if (mc.player != null && mc.player.getGameProfile() != null
                    && mc.player.getGameProfile().getName() != null) {
                return mc.player.getGameProfile().getName();
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return "";
    }

    /** Returns the decoded password only when the stored record matches server+username. */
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
        String encoded = ServerKeyNormalizer.isKnown(server) ? RememberedSecret.encode(ns, nu, password) : "";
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
        if (!ServerKeyNormalizer.isKnown(server)) {
            return;
        }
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
