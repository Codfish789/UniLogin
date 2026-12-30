package io.github.codfish789.unilogin.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.UxPolicy;
import io.github.codfish789.unilogin.core.PasswordPolicy;
import io.github.codfish789.unilogin.core.WhitelistRegex;
import io.github.codfish789.unilogin.core.client.RememberedSecret;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import io.github.codfish789.unilogin.i18n.I18n;
import io.github.codfish789.unilogin.protocol.Crypto;
import io.github.codfish789.unilogin.protocol.Frames;
import io.github.codfish789.unilogin.protocol.ResultCode;
import io.github.codfish789.unilogin.server.NetworkChannel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiDisconnected;
import net.minecraft.client.gui.GuiErrorScreen;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.KeyBinding;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Optional client runtime (1.12.2). Holds UI/protocol state: Challenge, pending request id,
 * timers, UI mode. Passwords exist briefly as char[] in the GUI submit call and are zeroed;
 * the only optional persisted secret is the user-opted-in remember-password record
 * (obfuscated, not encrypted; saved only after a successful GUI login with the checkbox
 * checked). {@code client.json} stores {@code configVersion}, {@code lastUiMode},
 * {@code keybind}, and optionally {@code rememberedServer}/{@code rememberedUsername}/
 * {@code rememberedPassword}. Shared computers should not enable "remember password".
 */
public final class ClientRuntime {

    private static final Logger LOG = LogManager.getLogger("UniLogin");

    private static final ArrayBlockingQueue<Runnable> MAIN = new ArrayBlockingQueue<Runnable>(256);
    // This cleanup must survive both a full packet queue and an immediate disconnect.
    private static final AtomicReference<Runnable> PENDING_FORGET = new AtomicReference<Runnable>();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static volatile Frames.Challenge challenge;
    static volatile boolean helloSent;
    static volatile boolean authenticated;
    static volatile boolean kickPending;
    static volatile boolean incompatible;
    static volatile int mode = 0; // 0 unknown, 1 GUI, 2 CHAT
    static volatile boolean guiOpen;
    static volatile int form = Frames.FORM_LOGIN;
    static volatile long pendingRequestId;
    static volatile int pendingAction;
    /** Wall-clock time the current AuthSubmit was sent (pending timeout fallback). */
    static volatile long pendingSince;
    static volatile long retryUntil;
    static volatile long guiOpenedAt;
    /** Absolute auth deadline (ms) derived monotonically from server Challenge/ModeState/OpenGui snapshots. */
    static volatile long authDeadlineAt;
    /** Server-authoritative remaining attempts for the LOGIN form; 0xFF = unknown (hidden). */
    static volatile int remainingAttempts = 0xFF;
    static volatile String errorKey;
    static volatile Map<String, String> errorPh = Collections.emptyMap();
    static volatile boolean holding;
    /** True once the server-driven auth GUI was actually shown; gates modal anti-popup/reopen. */
    static volatile boolean guiShown; // false after local disconnect / kick

    static String lastUiMode; // null = not remembered
    static String keybind = "NONE";
    /** Optional remember-password record (only present when the user opted in and login succeeded). */
    static String rememberedServer;
    static String rememberedUsername;
    static String rememberedPassword; // v1: obfuscated value; never plaintext
    /** In-flight GUI LOGIN submit (cleared after the matching AuthResult or any reset/disconnect). */
    static volatile boolean pendingRemember;
    static volatile String pendingPassword;
    static volatile String pendingServer;
    static volatile String pendingUsername;
    /** M-04: suppresses password autofill after explicit /logout, /unregister, or /changepassword. */
    static volatile boolean suppressAutofill;
    /** Test seam only (null in production): lets storage tests point client.json at a temp file. */
    static File configFileOverride;
    /**
     * Test seam only (null in production): captures ClientHello wire bytes instead of sending
     * them through NetworkChannel, so unit tests can prove reconnect/kick relogin resends hello.
     */
    static volatile java.util.function.Consumer<byte[]> helloWireSink;
    private static KeyBinding keyBinding;
    private static String lastLanguage;

    private ClientRuntime() {
    }

    // ------------------------------------------------------------------
    // init / persistence
    // ------------------------------------------------------------------

    public static void init() {
        loadConfig();
        lastLanguage = currentLocale();
        try {
            int key = keybind == null || keybind.isEmpty() || "NONE".equalsIgnoreCase(keybind)
                    ? org.lwjgl.input.Keyboard.KEY_NONE : org.lwjgl.input.Keyboard.getKeyIndex(keybind);
            if (key != org.lwjgl.input.Keyboard.KEY_NONE) {
                keyBinding = new KeyBinding("key.unilogin.gui", key, "UniLogin");
                net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(keyBinding);
            }
        } catch (Throwable t) {
            keybind = "NONE";
        }
    }

    private static File clientConfigFile() {
        if (configFileOverride != null) {
            return configFileOverride;
        }
        Minecraft mc = Minecraft.getMinecraft();
        File dir = new File(mc.gameDir, "config/unilogin");
        return new File(dir, "client.json");
    }

    static synchronized void loadConfig() {
        // A corrupt/incomplete record never leaves a stale in-memory remembered secret behind.
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        File f = clientConfigFile();
        if (!f.isFile()) {
            return;
        }
        try {
            String text = io.github.codfish789.unilogin.core.client.ClientConfigFile.readPrivate(f.toPath());
            if (text == null) {
                return;
            }
            JsonElement el = new JsonParser().parse(text);
            if (el == null || !el.isJsonObject()) {
                return;
            }
            JsonObject o = el.getAsJsonObject();
            JsonElement lm = o.get("lastUiMode");
            if (lm != null && lm.isJsonPrimitive() && lm.getAsJsonPrimitive().isString()) {
                String v = lm.getAsString();
                if ("GUI".equals(v) || "CHAT".equals(v)) {
                    lastUiMode = v;
                }
            }
            JsonElement kb = o.get("keybind");
            if (kb != null && kb.isJsonPrimitive() && kb.getAsJsonPrimitive().isString()) {
                String v = kb.getAsString();
                if (!v.isEmpty() && v.length() <= 32 && v.matches("^[A-Za-z0-9_]+$")) {
                    keybind = v;
                }
            }
            JsonElement rs = o.get("rememberedServer");
            JsonElement ru = o.get("rememberedUsername");
            JsonElement rp = o.get("rememberedPassword");
            if (rs != null && rs.isJsonPrimitive() && rs.getAsJsonPrimitive().isString()
                    && ru != null && ru.isJsonPrimitive() && ru.getAsJsonPrimitive().isString()
                    && rp != null && rp.isJsonPrimitive() && rp.getAsJsonPrimitive().isString()) {
                String srv = rs.getAsString();
                String usr = ru.getAsString();
                String pwd = rp.getAsString();
                if (!srv.isEmpty() && !usr.isEmpty() && !pwd.isEmpty()) {
                    rememberedServer = srv;
                    rememberedUsername = usr;
                    rememberedPassword = pwd;
                }
            }
        } catch (Throwable t) {
            // corrupt client config -> defaults, never crash, never block joining
            lastUiMode = null;
            keybind = "NONE";
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
        }
    }

    static synchronized void saveConfig() {
        try {
            File f = clientConfigFile();
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory()) {
                dir.mkdirs();
            }
            JsonObject o = new JsonObject();
            o.addProperty("configVersion", 1);
            if (lastUiMode != null) {
                o.addProperty("lastUiMode", lastUiMode);
            }
            o.addProperty("keybind", keybind == null ? "NONE" : keybind);
            if (rememberedServer != null && rememberedUsername != null && rememberedPassword != null
                    && !rememberedServer.isEmpty() && !rememberedUsername.isEmpty()
                    && !rememberedPassword.isEmpty()) {
                o.addProperty("rememberedServer", rememberedServer);
                o.addProperty("rememberedUsername", rememberedUsername);
                o.addProperty("rememberedPassword", rememberedPassword);
            }
            io.github.codfish789.unilogin.core.client.ClientConfigFile.writePrivateAtomically(f.toPath(), GSON.toJson(o) + "\n");
        } catch (Throwable t) {
            LOG.warn("UniLogin client: could not save client.json ({})", t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------
    // optional remember-password storage (client-only; obfuscated, not encrypted)
    // ------------------------------------------------------------------

    /** Clears only the in-flight submit remember data (never the saved client.json record). */
    static void clearPendingRemember() {
        pendingRemember = false;
        pendingPassword = null;
        pendingServer = null;
        pendingUsername = null;
    }

    /** C-06: never save or autofill passwords under empty or sentinel "unknown" server keys. */
    static boolean isRememberableServerKey(String server) {
        String key = ServerKeyNormalizer.normalize(server);
        return !key.isEmpty() && !"unknown".equals(key) && !"<unknown>".equals(key);
    }

    /** M-04: clear remembered secret and suppress autofill on /logout, /unregister, /changepassword. */
    static void onSensitiveClientCommand(String message) {
        onSensitiveClientCommand(message, currentServerKey(), currentUsername());
    }

    static void onSensitiveClientCommand(String message, final String server, final String username) {
        if (message == null) {
            return;
        }
        String text = message.trim();
        if (!text.startsWith("/")) {
            return;
        }
        int end = 1;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        String root = text.substring(1, end).toLowerCase(Locale.ROOT);
        if ("logout".equals(root) || "unregister".equals(root)
                || "changepassword".equals(root) || "cp".equals(root)) {
            suppressAutofill = true;
            // Never retain chat text or password arguments in the tick queue.
            PENDING_FORGET.set(new Runnable() {
                @Override
                public void run() {
                    forgetRememberedIfMatches(server, username);
                }
            });
        }
    }

    private static boolean rememberedMatches(String server, String username) {
        if (server == null || username == null || rememberedServer == null || rememberedUsername == null) {
            return false;
        }
        // Compare canonical IDNA keys with equals: equalsIgnoreCase treats ASCII i and dotless-i as
        // equal, which would autofill one host's password on a different IDN homograph host.
        String key = ServerKeyNormalizer.normalize(server);
        return isRememberableServerKey(key)
                && ServerKeyNormalizer.normalize(rememberedServer).equals(key)
                && rememberedUsername.trim().toLowerCase(Locale.ROOT)
                        .equals(username.trim().toLowerCase(Locale.ROOT));
    }

    /** Returns the decoded password only when the saved record matches server+username (case-insensitive). */
    static synchronized String rememberedPasswordFor(String server, String username) {
        if (suppressAutofill || !rememberedMatches(server, username) || rememberedPassword == null) {
            return null;
        }
        String plain = RememberedSecret.decode(rememberedServer, rememberedUsername, rememberedPassword);
        return plain == null || plain.isEmpty() ? null : plain;
    }

    /** Saves the single most-recent record (last checked GUI login); empty password is equivalent to forget. */
    static synchronized void rememberLogin(String server, String username, String password) {
        String srv = ServerKeyNormalizer.normalize(server);
        if (!isRememberableServerKey(srv)) {
            return;
        }
        String usr = username == null ? "" : username.trim();
        String enc = RememberedSecret.encode(srv, usr, password);
        if (enc == null || enc.isEmpty()) {
            rememberedServer = null;
            rememberedUsername = null;
            rememberedPassword = null;
        } else {
            rememberedServer = srv;
            rememberedUsername = usr;
            rememberedPassword = enc;
        }
        saveConfig();
    }

    static synchronized void forgetRemembered() {
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        saveConfig();
    }

    /** Clears the saved record only when it belongs to the same server+username (case-insensitive). */
    static synchronized void forgetRememberedIfMatches(String server, String username) {
        if (!rememberedMatches(server, username)) {
            return;
        }
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        saveConfig();
    }

    /** Normalized current server key: serverIP -> remote socket address -> "local" -> "unknown". */
    static String currentServerKey() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            Object data = mc.getCurrentServerData();
            if (data != null) {
                String ip = ((net.minecraft.client.multiplayer.ServerData) data).serverIP;
                if (ip != null && !ip.trim().isEmpty()) {
                    return ServerKeyNormalizer.normalize(ip);
                }
            }
            if (mc.isSingleplayer()) {
                return "local";
            }
            if (mc.getConnection() != null && mc.getConnection().getNetworkManager() != null) {
                java.net.SocketAddress sa = mc.getConnection().getNetworkManager().getRemoteAddress();
                if (sa instanceof java.net.InetSocketAddress) {
                    java.net.InetSocketAddress isa = (java.net.InetSocketAddress) sa;
                    String host = isa.getHostString();
                    if (host != null && !host.trim().isEmpty()) {
                        return ServerKeyNormalizer.normalize(host + ":" + isa.getPort());
                    }
                }
            }
            return "unknown";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** Current logged-in account name from the Minecraft session. */
    static String currentUsername() {
        try {
            String u = Minecraft.getMinecraft().getSession().getUsername();
            return u == null ? "" : u;
        } catch (Throwable t) {
            return "";
        }
    }

    // ------------------------------------------------------------------
    // locale / text helpers
    // ------------------------------------------------------------------

    static String currentLocale() {
        try {
            String code = Minecraft.getMinecraft().getLanguageManager().getCurrentLanguage().getLanguageCode();
            String n = I18n.normalizeLocale(code);
            return n == null ? "en_us" : n;
        } catch (Throwable t) {
            return "en_us";
        }
    }

    /** Raw client resource text (1.12.2 .lang) with {name} placeholders filled. */
    static String tr(String key, Object... pairs) {
        String raw;
        try {
            // LanguageManager populates this map from the active resource packs.
            // I18n.format treats the literal percent in the password rules as a format specifier.
            raw = net.minecraft.util.text.translation.I18n.translateToLocal(key);
        } catch (Throwable t) {
            raw = key;
        }
        if (raw == null || raw.equals(key)) {
            raw = fallbackEnglish(key);
        }
        if (raw == null) {
            raw = "";
        }
        StringBuilder sb = new StringBuilder(raw);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String p = "{" + pairs[i] + "}";
            String v = String.valueOf(pairs[i + 1]);
            int idx;
            while ((idx = sb.indexOf(p)) >= 0) {
                sb.replace(idx, idx + p.length(), v);
            }
        }
        return I18n.toLegacyText(sb.toString());
    }

    /** Exact English fallback values for the most critical GUI keys (never show a bare key). */
    private static String fallbackEnglish(String key) {
        if ("unilogin.gui.checkbox.rememberPassword".equals(key)) return "Save password on trusted devices only";
        if ("unilogin.gui.tooltip.rememberPassword".equals(key)) return "Anyone who can read the local file can recover the password.";
        if ("unilogin.gui.error.emptyPassword".equals(key)) return "Please enter a password.";
        if ("unilogin.gui.error.emptyConfirm".equals(key)) return "Please enter the password again.";
        if ("unilogin.gui.error.confirmMismatch".equals(key)) return "The two passwords do not match.";
        if ("unilogin.gui.error.submitting".equals(key)) return "Submitting, please wait...";
        if ("unilogin.error.generic".equals(key)) return "Something went wrong. Please try again.";
        if ("unilogin.chat.register.successLoginRequired".equals(key)) {
            return "Registration successful. Please enter /login <password> to log in.";
        }
        return null;
    }

    static String errorKey(ResultCode code) {
        if (code == null) {
            return "unilogin.error.generic";
        }
        switch (code) {
            case ERR_INVALID_PASSWORD: return "unilogin.error.invalid_password";
            case ERR_NOT_REGISTERED: return "unilogin.error.not_registered";
            case ERR_ALREADY_REGISTERED: return "unilogin.error.already_registered";
            case ERR_PASSWORD_TOO_SHORT: return "unilogin.error.password_too_short";
            case ERR_PASSWORD_TOO_LONG: return "unilogin.error.password_too_long";
            case ERR_PASSWORD_CHARSET: return "unilogin.error.password_charset";
            case ERR_PASSWORD_EQUALS_USERNAME: return "unilogin.error.password_equals_username";
            case ERR_PASSWORD_WEAK: return "unilogin.error.password_weak";
            case ERR_CONFIRM_MISMATCH: return "unilogin.error.confirm_mismatch";
            case ERR_USERNAME_MISMATCH: return "unilogin.error.username_mismatch";
            case ERR_RATE_LIMITED: return "unilogin.error.rate_limited";
            case ERR_REQUEST_IN_FLIGHT: return "unilogin.error.in_flight";
            case ERR_SERVER_BUSY: return "unilogin.error.server_busy";
            case ERR_NONCE_INVALID: return "unilogin.error.nonce_invalid";
            case ERR_NONCE_EXPIRED: return "unilogin.error.nonce_expired";
            case ERR_NONCE_REPLAYED: return "unilogin.error.nonce_replayed";
            case ERR_DECRYPT_FAILED: return "unilogin.error.decrypt_failed";
            case ERR_BAD_REQUEST: return "unilogin.error.bad_request";
            case ERR_UNSUPPORTED_ACTION: return "unilogin.error.unsupported_action";
            case ERR_ALREADY_AUTHENTICATED: return "unilogin.error.already_authenticated";
            case ERR_REGISTER_DISABLED: return "unilogin.error.register_disabled";
            case ERR_REGISTER_IP_LIMIT: return "unilogin.error.register_ip_limit";
            case ERR_ACCOUNT_TEMP_BANNED: return "unilogin.error.account_temp_banned";
            case ERR_IP_TEMP_BANNED: return "unilogin.error.ip_temp_banned";
            case ERR_TOO_MANY_ATTEMPTS: return "unilogin.error.too_many_attempts";
            case ERR_IDLE_TIMEOUT: return "unilogin.error.idle_timeout";
            case ERR_IDENTITY_CONFLICT: return "unilogin.error.identity_conflict";
            case ERR_STORAGE_UNAVAILABLE: return "unilogin.error.storage_unavailable";
            case ERR_SHUTTING_DOWN: return "unilogin.error.shutting_down";
            case ERR_PROTOCOL_VERSION: return "unilogin.error.protocol_version";
            case ERR_PROTOCOL_VIOLATION: return "unilogin.error.protocol_violation";
            case ERR_ADMIN_DISCONNECT: return "unilogin.error.admin_disconnect";
            case ERR_INTERNAL: return "unilogin.error.internal_error";
            case ERR_UNSUPPORTED_MESSAGE: return "unilogin.error.unsupported_message";
            case ERR_INVALID_STATE: return "unilogin.error.invalid_state";
            case ERR_PREAUTH_DENIED: return "unilogin.error.preauth_denied";
            case ERR_RESTORE_FAILED: return "unilogin.error.restore_failed";
            default: return "unilogin.error.generic";
        }
    }

    static String formatMillis(long ms) {
        return Long.toString(ms);
    }

    // ------------------------------------------------------------------
    // incoming frames (netty -> main tick)
    // ------------------------------------------------------------------

    public static void onWireFromNetty(final byte[] wire) {
        MAIN.offer(new Runnable() {
            @Override
            public void run() {
                handleWire(wire);
            }
        });
    }

    static void drainMainQueue() {
        Runnable forget = PENDING_FORGET.getAndSet(null);
        if (forget != null) {
            forget.run();
        }
        Runnable r;
        int n = 0;
        while (n++ < 256 && (r = MAIN.poll()) != null) {
            try {
                r.run();
            } catch (Throwable t) {
                LOG.warn("UniLogin client: frame handling failed ({})", t.getClass().getSimpleName());
            }
        }
    }

    private static void handleWire(byte[] wire) {
        Frames.FrameMessage msg;
        try {
            msg = Frames.decodeWire(wire, Frames.MAX_INBOUND_BYTES);
        } catch (Frames.FrameException e) {
            if (e.versionMismatch) {
                markIncompatible();
            }
            return;
        }
        if (msg == null) {
            return;
        }
        if (kickPending) {
            return;
        }
        if (msg instanceof Frames.Challenge) {
            handleChallenge((Frames.Challenge) msg);
        } else if (msg instanceof Frames.ModeState) {
            Frames.ModeState m = (Frames.ModeState) msg;
            tightenDeadline(m.remainingAuthTimeoutSeconds);
            mode = m.mode;
            guiOpen = m.guiOpen && m.mode == Frames.UI_GUI;
            if (!guiOpen || mode == Frames.UI_CHAT) {
                holding = false;
                guiShown = false;
                closeGui();
            } else {
                // GUI mode declared by the server: arm the modal guard immediately.
                holding = true;
            }
        } else if (msg instanceof Frames.OpenGui) {
            Frames.OpenGui o = (Frames.OpenGui) msg;
            if (challenge != null && !authenticated && mode == Frames.UI_GUI && !incompatible && !kickPending) {
                form = o.form;
                tightenDeadline(o.remainingAuthTimeoutSeconds);
                guiOpen = true;
                holding = true;
                guiOpenedAt = System.currentTimeMillis();
                openGui();
            }
        } else if (msg instanceof Frames.AuthResult) {
            handleAuthResult((Frames.AuthResult) msg);
        } else if (msg instanceof Frames.Kick) {
            kickPending = true;
            holding = false;
            guiShown = false;
            challenge = null;
            pendingRequestId = 0;
            closeGui();
        } else if (msg instanceof Frames.ErrorMessage) {
            handleError((Frames.ErrorMessage) msg);
        }
    }

    static void handleChallenge(Frames.Challenge ch) {
        long now = System.currentTimeMillis();
        boolean wasAuthenticated = authenticated;
        if (kickPending) {
            return;
        }
        clearPendingRemember();
        if (wasAuthenticated) {
            // server re-locked us (e.g. /logout, admin reset): fresh unauthenticated episode
            authenticated = false;
            suppressAutofill = true;
            forgetRememberedIfMatches(currentServerKey(), currentUsername());
            holding = true;
            guiShown = false;
            retryUntil = 0;
            errorKey = null;
            errorPh = Collections.emptyMap();
            pendingRequestId = 0;
        } else {
            // Challenge rotation within the same episode (after a failed submit / TTL / nonce):
            // keep the server error visible until the player edits the field or retries.
            pendingRequestId = 0;
        }
        // Adopt on first Challenge / REAUTH (deadline cleared or expired); on rotation within the
        // same episode only pull the deadline earlier, never reset it to a full timeout.
        authDeadlineAt = UxPolicy.adoptOrClampDeadline(authDeadlineAt, now, ch.authTimeoutSeconds, 3600_000L);
        if (ch.remainingAttempts >= 0 && ch.remainingAttempts <= 0xFE) {
            remainingAttempts = ch.remainingAttempts;
        }
        challenge = ch;
        // Entering/refreshing auth (first Challenge included) arms the modal guard; the
        // actual anti-popup/reopen logic still requires guiShown+guiOpen+GUI mode.
        holding = true;
        if (!helloSent) {
            sendHello();
        }
        if (mode == Frames.UI_GUI && guiOpen && guiShown) {
            openGui();
        }
    }

    /** Clear the visible server error (called when the player starts editing a field). */
    static void clearError() {
        errorKey = null;
        errorPh = Collections.emptyMap();
    }

    static void handleAuthResult(Frames.AuthResult r) {
        boolean activeOk = r.requestId == 0 && r.action == 0 && r.code == ResultCode.OK && r.authMethod >= 1 && r.authMethod <= 4;
        if (activeOk) {
            clearPendingRemember();
            markAuthenticated();
            return;
        }
        if (pendingRequestId == 0 || r.requestId != pendingRequestId) {
            return;
        }
        boolean wasGuiLogin = pendingAction == Frames.ACTION_LOGIN;
        boolean shouldRemember = pendingRemember;
        String rememberedPw = pendingPassword;
        String rememberedSrv = pendingServer;
        String rememberedUsr = pendingUsername;
        pendingRequestId = 0;
        clearPendingRemember();
        if (r.code == ResultCode.OK) {
            // SEC-05: only a real authenticated success (authMethod 1..4) may mutate the saved
            // remember record. A code=OK with an invalid authMethod (0/99/...) must not save/clear.
            if (r.authMethod >= 1 && r.authMethod <= 4) {
                if (wasGuiLogin && r.action == Frames.ACTION_LOGIN) {
                    if (shouldRemember) {
                        rememberLogin(rememberedSrv, rememberedUsr, rememberedPw);
                    } else {
                        forgetRememberedIfMatches(rememberedSrv, rememberedUsr);
                    }
                }
                markAuthenticated();
            } else {
                // registered, not auto-logged-in
                form = Frames.FORM_LOGIN;
                retryUntil = System.currentTimeMillis() + 300;
                errorKey = "unilogin.chat.register.successLoginRequired";
                errorPh = Collections.emptyMap();
                ClientRuntime.notifyGuiRefresh();
            }
            return;
        }
        if (wasGuiLogin && r.action == Frames.ACTION_LOGIN && r.code == ResultCode.ERR_INVALID_PASSWORD) {
            // Safety rule: never keep/auto-fill an old password after a rejected login, whether
            // or not the checkbox was checked. Only the matching server+username record is cleared.
            forgetRememberedIfMatches(rememberedSrv, rememberedUsr);
        }
        long now = System.currentTimeMillis();
        if (r.remainingAttempts >= 0 && r.remainingAttempts <= 0xFE && r.code != ResultCode.OK) {
            remainingAttempts = r.remainingAttempts;
        }
        retryUntil = r.retryAfterMs > 0 ? now + r.retryAfterMs : 0;
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("millis", Integer.toString(r.retryAfterMs));
        ph.put("min", Integer.toString(challenge == null ? 6 : challenge.minPasswordLength));
        ph.put("max", Integer.toString(challenge == null ? 64 : challenge.maxPasswordLength));
        ph.put("minutes", Long.toString(Math.max(1, (r.banRemainingMs + 59999) / 60000)));
        ph.put("attempts", Integer.toString(r.remainingAttempts >= 0 && r.remainingAttempts <= 0xFE
                ? r.remainingAttempts : 0));
        if (r.action == Frames.ACTION_REGISTER && r.code == ResultCode.ERR_ALREADY_REGISTERED) {
            form = Frames.FORM_LOGIN;
        } else if (r.action == Frames.ACTION_LOGIN && r.code == ResultCode.ERR_NOT_REGISTERED) {
            form = Frames.FORM_REGISTER;
        }
        if (r.code == ResultCode.ERR_ALREADY_AUTHENTICATED) {
            markAuthenticated();
            return;
        }
        errorKey = errorKey(r.code);
        errorPh = ph;
        ClientRuntime.notifyGuiRefresh();
    }

    private static void handleError(Frames.ErrorMessage e) {
        if (e.code == ResultCode.ERR_PROTOCOL_VERSION) {
            markIncompatible();
        } else if (e.code == ResultCode.ERR_ALREADY_AUTHENTICATED) {
            markAuthenticated();
        } else if (e.code == ResultCode.ERR_BAD_REQUEST) {
            pendingRequestId = 0;
            clearPendingRemember();
            errorKey = "unilogin.error.bad_request";
            errorPh = Collections.emptyMap();
            notifyGuiRefresh();
        }
    }

    private static void markIncompatible() {
        clearPendingRemember();
        incompatible = true;
        holding = false;
        guiShown = false;
        challenge = null;
        pendingRequestId = 0;
        authDeadlineAt = 0L;
        closeGui();
        // Client-only non-blocking notice: a local chat message (no secrets).
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.player != null) {
                mc.player.sendMessage(new net.minecraft.util.text.TextComponentString(
                        tr("unilogin.chat.protocolMismatch", "clientVersion", Integer.toString(Frames.PROTOCOL_VERSION),
                                "serverVersion", Integer.toString(Frames.PROTOCOL_VERSION))));
            }
        } catch (Throwable ignored) {
            // ignored
        }
    }

    private static void markAuthenticated() {
        clearPendingRemember();
        suppressAutofill = false;
        authenticated = true;
        guiShown = false;
        challenge = null;
        pendingRequestId = 0;
        retryUntil = 0;
        errorKey = null;
        guiOpen = false;
        holding = false;
        authDeadlineAt = 0L;
        remainingAttempts = 0xFF;
        closeGui();
    }

    /** Monotonic countdown snapshot: a server-provided remaining value may only pull the deadline earlier. */
    private static void tightenDeadline(int serverRemainingSeconds) {
        if (serverRemainingSeconds < 0 || authenticated || kickPending) {
            return;
        }
        authDeadlineAt = UxPolicy.adoptOrClampDeadline(authDeadlineAt, System.currentTimeMillis(),
                serverRemainingSeconds, 3600_000L);
    }

    /** Remaining seconds for the GUI / title countdown (clamped >=1 at/after the deadline; 0 only without a challenge). */
    static int remainingSeconds() {
        long deadline = authDeadlineAt;
        if (deadline == 0L) {
            Frames.Challenge ch = challenge;
            return ch == null ? 0 : ch.authTimeoutSeconds;
        }
        return Math.max(1, UxPolicy.remainingSeconds(deadline, System.currentTimeMillis()));
    }

    /** Attempts row is shown on BOTH Register and Login for a real server count (not 0xFF). */
    static boolean showAttempts(boolean registerForm) {
        return UxPolicy.showAttempts(registerForm, remainingAttempts);
    }

    private static void notifyGuiRefresh() {
        try {
            if (Minecraft.getMinecraft().currentScreen instanceof GuiUniLogin) {
                ((GuiUniLogin) Minecraft.getMinecraft().currentScreen).onResult();
            }
        } catch (Throwable ignored) {
            // ignored
        }
    }

    // ------------------------------------------------------------------
    // outgoing
    // ------------------------------------------------------------------

    static void sendHello() {
        String loc = currentLocale();
        int pref = "GUI".equals(lastUiMode) ? 1 : ("CHAT".equals(lastUiMode) ? 2 : 0);
        try {
            byte[] wire = Frames.toWire(new Frames.ClientHello(loc, pref, UniLoginMod.MOD_VERSION));
            java.util.function.Consumer<byte[]> sink = helloWireSink;
            if (sink != null) {
                sink.accept(wire);
            } else {
                NetworkChannel.sendToServer(wire);
            }
            helloSent = true;
        } catch (Throwable t) {
            LOG.warn("UniLogin client: could not send ClientHello ({})", t.getClass().getSimpleName());
        }
    }

    /** Legacy 3-arg submit (unchecked remember) kept for existing callers/tests. */
    static boolean submit(String password, String confirm, boolean register) {
        return submit(password, confirm, register, false);
    }

    /** Called by GUI on submit. Returns true when the request was sent (pending set). */
    static boolean submit(String password, String confirm, boolean register, boolean remember) {
        Minecraft mc = Minecraft.getMinecraft();
        Frames.Challenge ch = challenge;
        if (ch == null || authenticated || kickPending || incompatible || pendingRequestId != 0) {
            return false;
        }
        clearPendingRemember();
        long now = System.currentTimeMillis();
        if (now < retryUntil) {
            errorKey = "unilogin.error.rate_limited";
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("millis", Long.toString(Math.max(1, retryUntil - now)));
            errorPh = ph;
            return false;
        }
        char[] pw = password == null ? new char[0] : password.toCharArray();
        char[] cf = confirm == null ? new char[0] : confirm.toCharArray();
        try {
            if (pw.length == 0) {
                errorKey = "unilogin.gui.error.emptyPassword";
                errorPh = Collections.emptyMap();
                return false;
            }
            if (register) {
                if (cf.length == 0) {
                    errorKey = "unilogin.gui.error.emptyConfirm";
                    errorPh = Collections.emptyMap();
                    return false;
                }
                if (!Arrays.equals(pw, cf)) {
                    errorKey = "unilogin.gui.error.confirmMismatch";
                    errorPh = Collections.emptyMap();
                    return false;
                }
            }
            String playerName = mc.player == null ? "" : mc.player.getName();
            String pwStr = new String(pw);
            if (!register) {
                // LOGIN: never apply the current password policy locally (lead ruling: login
                // only verifies the stored hash). Only structural limits apply; the server
                // independently validates UTF-8 and hash.
                if (pwStr.getBytes(StandardCharsets.UTF_8).length > 128) {
                    errorKey = "unilogin.error.password_too_long";
                    errorPh = phMinMax(ch);
                    return false;
                }
            } else {
                // REGISTER / first-password local UX pre-check; the server re-validates all.
                if (pw.length < ch.minPasswordLength) {
                    errorKey = "unilogin.error.password_too_short";
                    errorPh = phMinMax(ch);
                    return false;
                }
                if (pw.length > ch.maxPasswordLength) {
                    errorKey = "unilogin.error.password_too_long";
                    errorPh = phMinMax(ch);
                    return false;
                }
                if (!PasswordPolicy.containsOnlySafeChars(pwStr)
                        || !WhitelistRegex.matches(WhitelistRegex.compile(ch.whitelistRegex), pwStr)) {
                    errorKey = "unilogin.error.password_charset";
                    errorPh = Collections.emptyMap();
                    return false;
                }
                if (pwStr.equalsIgnoreCase(playerName)) {
                    errorKey = "unilogin.error.password_equals_username";
                    errorPh = Collections.emptyMap();
                    return false;
                }
            }
            int action = register ? Frames.ACTION_REGISTER : Frames.ACTION_LOGIN;
            long requestId = Crypto.randomNonZeroLong();
            byte[] nonce = ch.nonce;
            byte[] user = playerName.getBytes(StandardCharsets.UTF_8);
            byte[] passwordBytes = pwStr.getBytes(StandardCharsets.UTF_8);
            Frames.AuthPlaintext pt = new Frames.AuthPlaintext(nonce, requestId, action, playerName, passwordBytes);
            byte[] plaintext = Frames.encodeAuthPlaintext(pt);
            byte[] aesKey = Crypto.randomBytes(Crypto.AES_KEY_BYTES);
            byte[] iv = Crypto.randomBytes(Crypto.GCM_IV_BYTES);
            byte[] aad = Crypto.buildAad(requestId);
            RSAPublicKey pub = Crypto.parseRsaPublicKey(ch.rsaPublicKeyDer);
            try {
                byte[] ciphertext = Crypto.aesGcmEncrypt(aesKey, iv, plaintext, aad);
                byte[] rsa = Crypto.rsaEncryptAesKey(pub, aesKey);
                byte[] wire = Frames.toWire(new Frames.AuthSubmit(requestId, rsa, iv, ciphertext));
                pendingRequestId = requestId;
                pendingAction = action;
                pendingSince = now;
                if (!register) {
                    // Snapshot at submit time: server/account can change before the AuthResult returns.
                    pendingRemember = remember;
                    pendingPassword = pwStr;
                    pendingServer = currentServerKey();
                    pendingUsername = currentUsername();
                } else {
                    clearPendingRemember();
                }
                errorKey = null;
                errorPh = Collections.emptyMap();
                NetworkChannel.sendToServer(wire);
                return true;
            } finally {
                Arrays.fill(aesKey, (byte) 0);
                Arrays.fill(plaintext, (byte) 0);
                Arrays.fill(passwordBytes, (byte) 0);
                Arrays.fill(nonce, (byte) 0);
                Arrays.fill(pw, '\0');
                Arrays.fill(cf, '\0');
            }
        } catch (Throwable t) {
            pendingRequestId = 0;
            pendingAction = 0;
            clearPendingRemember();
            errorKey = "unilogin.error.generic";
            errorPh = Collections.emptyMap();
            LOG.warn("UniLogin client: submit failed ({})", t.getClass().getSimpleName());
            return false;
        } finally {
            Arrays.fill(pw, '\0');
            Arrays.fill(cf, '\0');
        }
    }

    private static Map<String, String> phMinMax(Frames.Challenge ch) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("min", Integer.toString(ch.minPasswordLength));
        ph.put("max", Integer.toString(ch.maxPasswordLength));
        return ph;
    }

    static void switchToChat() {
        if (pendingRequestId != 0) {
            // An AuthSubmit is in flight: switching modes must not erase pendingRequestId (that
            // would let a late AuthResult be mis-attributed or drop the remember/clear decision).
            return;
        }
        clearPendingRemember();
        lastUiMode = "CHAT";
        saveConfig();
        pendingRequestId = 0;
        guiOpen = false;
        holding = false;
        guiShown = false;
        mode = Frames.UI_CHAT;
        closeGui();
        try {
            if (!incompatible && !kickPending && challenge != null) {
                NetworkChannel.sendToServer(Frames.toWire(new Frames.ModeSwitch(Frames.UI_CHAT)));
            }
        } catch (Throwable ignored) {
            // GUI already closed locally
        }
    }

    static void requestGui() {
        if (authenticated || incompatible || kickPending || challenge == null) {
            return;
        }
        try {
            NetworkChannel.sendToServer(Frames.toWire(new Frames.ModeSwitch(Frames.UI_GUI)));
        } catch (Throwable ignored) {
            // ignore
        }
    }

    static void disconnect() {
        beginLocalDisconnect();
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.world != null) {
                mc.world.sendQuittingDisconnectingPacket();
            }
            if (mc.player != null) {
                mc.player.closeScreen();
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    /**
     * Local state half of the GUI Disconnect button (before the network quit packet). Kept
     * separate so the reconnect unit tests can exercise the exact state transition without a
     * live Minecraft client. A subsequent ClientDisconnectionFromServerEvent / tick leave reset
     * clears this state for the next connection.
     */
    static void beginLocalDisconnect() {
        clearPendingRemember();
        holding = false;
        guiShown = false;
        kickPending = true;
        challenge = null;
        pendingRequestId = 0;
        closeGui();
    }

    static void openGui() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen instanceof GuiUniLogin) {
                guiShown = true;
                return;
            }
            mc.displayGuiScreen(new GuiUniLogin());
            guiShown = true;
        } catch (Throwable t) {
            LOG.warn("UniLogin client: cannot open GUI ({})", t.getClass().getSimpleName());
        }
    }

    static void closeGui() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen instanceof GuiUniLogin) {
                mc.displayGuiScreen(null);
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    // ------------------------------------------------------------------
    // tick / anti-popup
    // ------------------------------------------------------------------

    public static void onClientTick() {
        drainMainQueue();
        // Pending-request timeout: a lost AuthSubmit/AuthResult or a send failure must never
        // leave the GUI stuck on "Submitting" forever. 1.13.2+ ClientState has the same 15s cap.
        if (pendingRequestId != 0 && pendingSince > 0
                && System.currentTimeMillis() - pendingSince > 15000L) {
            pendingRequestId = 0;
            pendingAction = 0;
            clearPendingRemember();
            errorKey = "unilogin.error.generic";
            errorPh = Collections.emptyMap();
            notifyGuiRefresh();
        }
        try {
            Minecraft mc = Minecraft.getMinecraft();
            boolean live = mc.player != null && mc.world != null;
            if (!live) {
                if (mc.currentScreen == null || mc.currentScreen instanceof GuiMainMenu) {
                    // left the world: forget ALL session state. A CHAT 3-wrong-password kick
                    // clears challenge/authenticated but leaves helloSent/kickPending set; the
                    // old challenge!=null||authenticated condition then skipped this reset, so
                    // the next connection's first Challenge believed ClientHello was already
                    // sent (server s.hello=false -> no /login gui, no hello locale, dead GUI).
                    if (needsResetWhenLeavingWorld()) {
                        resetForNewSession();
                    }
                }
                return;
            }
            String lang = currentLocale();
            if (!lang.equals(lastLanguage)) {
                lastLanguage = lang;
            }
            if (keyBinding != null && keyBinding.isPressed() && !authenticated && !incompatible) {
                requestGui();
            }
            if (shouldHoldGui(mc)) {
                GuiScreen cur = mc.currentScreen;
                if (!(cur instanceof GuiUniLogin) && !isAllowedTransientScreen(cur)) {
                    GuiUniLogin.reopen();
                }
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin client tick error ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * True when any per-connection client state is still set. Used by the tick leave path and
     * tests; the FML ClientConnected/ClientDisconnection events also reset unconditionally.
     */
    static boolean needsResetWhenLeavingWorld() {
        return challenge != null || authDeadlineAt != 0L || helloSent || authenticated || kickPending
                || incompatible || mode != 0 || guiOpen || guiShown || form != Frames.FORM_LOGIN
                || pendingRequestId != 0 || pendingAction != 0 || retryUntil != 0 || guiOpenedAt != 0
                || errorKey != null || (errorPh != null && !errorPh.isEmpty())
                || remainingAttempts != 0xFF || !holding || suppressAutofill;
    }

    static void resetForNewSession() {
        MAIN.clear();
        clearPendingRemember();
        suppressAutofill = false;
        challenge = null;
        helloSent = false;
        authenticated = false;
        kickPending = false;
        incompatible = false;
        mode = 0;
        guiOpen = false;
        guiShown = false;
        form = Frames.FORM_LOGIN;
        pendingRequestId = 0;
        pendingAction = 0;
        retryUntil = 0;
        errorKey = null;
        errorPh = Collections.emptyMap();
        holding = true;
        guiOpenedAt = 0;
        authDeadlineAt = 0L;
        remainingAttempts = 0xFF;
        // lastUiMode is the persisted client preference (client.json), not per-connection state;
        // keep it so the next connection's ClientHello still expresses the preferred mode.
    }

    static boolean shouldHoldGui(Minecraft mc) {
        return holding && guiShown && guiOpen && mode == Frames.UI_GUI && challenge != null && !authenticated
                && !kickPending && !incompatible && mc.player != null && mc.world != null;
    }

    /** Screens belonging to disconnect/error flows must never be covered by the auth GUI. */
    static boolean isAllowedTransientScreen(GuiScreen cur) {
        if (cur == null) {
            return false;
        }
        return cur instanceof GuiDisconnected || cur instanceof GuiErrorScreen
                || cur instanceof net.minecraft.client.gui.GuiMemoryErrorScreen;
    }

    /** Called from GuiOpenEvent: returns true when the open should be blocked. */
    static boolean shouldBlockGuiOpen(GuiScreen gui) {
        if (gui == null || gui instanceof GuiUniLogin) {
            return false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player == null || mc.world == null) {
            return false;
        }
        if (isAllowedTransientScreen(gui)) {
            return false;
        }
        if (gui instanceof GuiChat) {
            // chat stays blocked while the modal auth GUI is active
            return shouldHoldGui(mc);
        }
        return shouldHoldGui(mc);
    }
}
