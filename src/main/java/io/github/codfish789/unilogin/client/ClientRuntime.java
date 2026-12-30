package io.github.codfish789.unilogin.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.UniLoginMod;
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
import net.minecraft.util.StatCollector;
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
 * Optional client runtime (1.7.10). Holds UI/protocol state: Challenge, pending request id,
 * timers, UI mode. Passwords exist briefly as char[] in the GUI submit call and are zeroed;
 * the only optional persisted secret is the user-opted-in remember-password record
 * (obfuscated, not encrypted; saved only after a successful GUI login with the checkbox
 * checked). {@code client.json} stores {@code configVersion}, {@code lastUiMode},
 * {@code keybind}, and optionally {@code rememberedServer}/{@code rememberedUsername}/
 * {@code rememberedPassword}. Shared computers should not enable 'remember password'.
 */
public final class ClientRuntime {

    private static final Logger LOG = LogManager.getLogger("UniLogin");

    private static final ArrayBlockingQueue<Runnable> MAIN = new ArrayBlockingQueue<Runnable>(256);
    // This cleanup must survive both a full packet queue and an immediate disconnect.
    private static final AtomicReference<Runnable> PENDING_FORGET = new AtomicReference<Runnable>();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static volatile Frames.Challenge challenge;
    /** Local receipt time of the latest Challenge; countdown = authTimeoutSeconds - elapsed. */
    static volatile long challengeAt;
    static volatile boolean helloSent;
    static volatile boolean authenticated;
    static volatile boolean kickPending;
    static volatile boolean incompatible;
    static volatile int mode = 0; // 0 unknown, 1 GUI, 2 CHAT
    static volatile boolean guiOpen;
    static volatile int form = Frames.FORM_LOGIN;
    static volatile long pendingRequestId;
    static volatile int pendingAction;
    static volatile long retryUntil;
    static volatile long guiOpenedAt;
    static volatile String errorKey;
    static volatile Map<String, String> errorPh = Collections.emptyMap();
    static volatile boolean holding;
    /** True once the server-driven auth GUI was actually shown; gates modal anti-popup/reopen. */
    static volatile boolean guiShown;
    /** Server title-mode hint active: CHAT mode should render the persistent HUD overlay. */
    static volatile boolean hudEnabled; // false after local disconnect / kick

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
    /** Test seam only (null in production): lets storage tests point client.json at a temp file. */
    static File configFileOverride;
    /** M-04: suppress autofill for the current episode after /logout, /unregister, /changepassword. */
    static volatile boolean suppressAutofill;
    private static final String CMD_WATCH_HANDLER = "unilogin_client_cmd_watch";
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
                cpw.mods.fml.client.registry.ClientRegistry.registerKeyBinding(keyBinding);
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
        File dir = new File(mc.mcDataDir, "config/unilogin");
        return new File(dir, "client.json");
    }

    static synchronized void loadConfig() {
        // A corrupt/incomplete record never leaves a stale in-memory remembered secret behind.
        rememberedServer = null;
        rememberedUsername = null;
        rememberedPassword = null;
        File f = clientConfigFile();
        if (!f.exists()) {
            return;
        }
        try {
            String text = io.github.codfish789.unilogin.core.client.ClientConfigFile.readPrivate(f.toPath());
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
                if (isRememberableServerKey(srv) && !usr.isEmpty() && !pwd.isEmpty()) {
                    rememberedServer = srv;
                    rememberedUsername = usr;
                    rememberedPassword = pwd;
                }
            }
        } catch (Throwable t) {
            // corrupt / symlink / oversized client config -> defaults, never crash, never block joining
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
            if (isRememberableServerKey(rememberedServer) && rememberedUsername != null && rememberedPassword != null
                    && !rememberedUsername.isEmpty() && !rememberedPassword.isEmpty()) {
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

    /** C-06: refuse to save or autofill remembered secrets for empty or "unknown" server keys. */
    static boolean isRememberableServerKey(String server) {
        String key = ServerKeyNormalizer.normalize(server);
        return !key.isEmpty() && !"unknown".equals(key) && !"<unknown>".equals(key);
    }

    private static boolean rememberedMatches(String server, String username) {
        if (server == null || username == null || rememberedServer == null || rememberedUsername == null) {
            return false;
        }
        String key = ServerKeyNormalizer.normalize(server);
        String savedKey = ServerKeyNormalizer.normalize(rememberedServer);
        return isRememberableServerKey(key) && isRememberableServerKey(savedKey)
                && savedKey.equals(key)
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

    /** Saves the single most-recent record (last checked GUI login); refuses unknown/empty server keys. */
    static synchronized void rememberLogin(String server, String username, String password) {
        if (!isRememberableServerKey(server)) {
            return;
        }
        String srv = ServerKeyNormalizer.normalize(server);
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

    /** M-04: clear and suppress remembered password when user runs /logout, /unregister, /changepassword. */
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

    /** Normalized current server key: direct ServerData.serverIP, "local", or socket address fallback (C-06). */
    static String currentServerKey() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            net.minecraft.client.multiplayer.ServerData data = mc.func_147104_D();
            if (data != null && data.serverIP != null && !data.serverIP.trim().isEmpty()) {
                return ServerKeyNormalizer.normalize(data.serverIP);
            }
            if (mc.isSingleplayer()) {
                return "local";
            }
            net.minecraft.client.network.NetHandlerPlayClient nh = mc.getNetHandler();
            if (nh != null && nh.getNetworkManager() != null) {
                java.net.SocketAddress sa = nh.getNetworkManager().getSocketAddress();
                if (sa instanceof java.net.InetSocketAddress) {
                    java.net.InetSocketAddress isa = (java.net.InetSocketAddress) sa;
                    String host = isa.getHostString();
                    if (host != null && !host.trim().isEmpty()) {
                        String addr = host.indexOf(':') >= 0 ? ("[" + host + "]:" + isa.getPort())
                                : (host + ":" + isa.getPort());
                        return ServerKeyNormalizer.normalize(addr);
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

    /** Raw client resource text (1.7.10 .lang) with {name} placeholders filled. */
    static String tr(String key, Object... pairs) {
        String raw;
        try {
            raw = StatCollector.translateToLocal(key);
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
        return sb.toString().replace('&', '\u00a7');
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
            mode = m.mode;
            guiOpen = m.guiOpen && m.mode == Frames.UI_GUI;
            if (!guiOpen || mode == Frames.UI_CHAT) {
                holding = false;
                guiShown = false;
                hudEnabled = false;
                closeGui();
            } else {
                // GUI mode declared by the server: arm the modal guard immediately.
                holding = true;
            }
        } else if (msg instanceof Frames.OpenGui) {
            Frames.OpenGui o = (Frames.OpenGui) msg;
            if (challenge != null && !authenticated && !incompatible && !kickPending) {
                form = o.form;
                if (mode == Frames.UI_GUI) {
                    guiOpen = true;
                    holding = true;
                    hudEnabled = false;
                    guiOpenedAt = System.currentTimeMillis();
                    openGui();
                } else if (mode == Frames.UI_CHAT) {
                    // UX_STANDARD 3: 1.7.10 title mode has no native title packet. The
                    // server reuses S2C_OPEN_GUI(form, remaining) in CHAT mode as a form
                    // hint; our client records it and renders the persistent HUD overlay
                    // instead of opening a GUI.
                    hudEnabled = true;
                }
            }
        } else if (msg instanceof Frames.AuthResult) {
            handleAuthResult((Frames.AuthResult) msg);
        } else if (msg instanceof Frames.Kick) {
            kickPending = true;
            holding = false;
            guiShown = false;
            hudEnabled = false;
            guiOpen = false;
            mode = 0;
            authenticated = false;
            challenge = null;
            challengeAt = 0;
            pendingRequestId = 0;
            retryUntil = 0;
            closeGui();
        } else if (msg instanceof Frames.ErrorMessage) {
            handleError((Frames.ErrorMessage) msg);
        }
    }

    private static void handleChallenge(Frames.Challenge ch) {
        boolean wasAuthenticated = authenticated;
        if (kickPending) {
            return;
        }
        clearPendingRemember();
        if (wasAuthenticated) {
            // server re-locked us (e.g. /logout, /unregister, admin reset): fresh unauthenticated episode;
            // M-04: clear and suppress remembered password autofill for this re-lock.
            suppressAutofill = true;
            forgetRememberedIfMatches(currentServerKey(), currentUsername());
            authenticated = false;
            holding = true;
            guiShown = false;
            hudEnabled = false;
            retryUntil = 0;
            errorKey = null;
            errorPh = Collections.emptyMap();
            pendingRequestId = 0;
        } else {
            // Challenge rotation within the same episode (after a failed submit / TTL / nonce):
            // keep the server error visible until the player edits the field or retries.
            pendingRequestId = 0;
        }
        challenge = ch;
        challengeAt = System.currentTimeMillis();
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
                // GUI has no chat prefix: fill the chat template's {prefix}/{guiButton} with ""
                // so the success notice never shows a literal "{prefix}".
                Map<String, String> noticePh = new HashMap<String, String>();
                noticePh.put("prefix", "");
                noticePh.put("guiButton", "");
                errorPh = noticePh;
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
        retryUntil = r.retryAfterMs > 0 ? now + r.retryAfterMs : 0;
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("millis", Integer.toString(r.retryAfterMs));
        ph.put("min", Integer.toString(challenge == null ? 6 : challenge.minPasswordLength));
        ph.put("max", Integer.toString(challenge == null ? 64 : challenge.maxPasswordLength));
        ph.put("minutes", Long.toString(Math.max(1, (r.banRemainingMs + 59999) / 60000)));
        // Vanilla UI v2: invalid_password template carries {attempts}; the AuthResult's
        // remainingAttempts is the real post-decrement count from the server (2, 1, 0).
        ph.put("attempts", Integer.toString(Math.max(0, r.remainingAttempts)));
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
        hudEnabled = false;
        challenge = null;
        pendingRequestId = 0;
        closeGui();
        // Client-only non-blocking notice: a local chat message (no secrets).
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer != null) {
                mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentText(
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
        hudEnabled = false;
        challenge = null;
        pendingRequestId = 0;
        retryUntil = 0;
        errorKey = null;
        guiOpen = false;
        holding = false;
        closeGui();
        try {
            UniLoginPlayerController.restoreIfUnlocked(Minecraft.getMinecraft());
        } catch (Throwable ignored) {
            // best effort
        }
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
            NetworkChannel.sendToServer(wire);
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
            String playerName = mc.thePlayer == null ? "" : mc.thePlayer.getCommandSenderName();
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
            // Keep the Challenge nonce reusable: the server may answer without rotating the
            // Challenge (rate limit / in-flight), and a retry must still use this nonce.
            byte[] nonce = ch.nonce.clone();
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
            // A failed send must not leave the GUI stuck in "Submitting..." with a stale id.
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
            // A GUI login/register request is in flight: keep the pending id and the GUI so
            // its AuthResult is still accepted (clearing it desyncs client and server auth state).
            return;
        }
        clearPendingRemember();
        lastUiMode = "CHAT";
        saveConfig();
        pendingRequestId = 0;
        guiOpen = false;
        holding = false;
        guiShown = false;
        hudEnabled = false;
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
        clearPendingRemember();
        holding = false;
        guiShown = false;
        hudEnabled = false;
        kickPending = true;
        challenge = null;
        pendingRequestId = 0;
        closeGui();
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.theWorld != null) {
                mc.theWorld.sendQuittingDisconnectingPacket();
            }
            if (mc.thePlayer != null) {
                mc.thePlayer.closeScreen();
            }
        } catch (Throwable ignored) {
            // ignore
        }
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
        try {
            Minecraft mc = Minecraft.getMinecraft();
            ensureClientCommandWatcher(mc);
            UniLoginPlayerController.ensureInstalled(mc);
            boolean live = mc.thePlayer != null && mc.theWorld != null;
            if (!live) {
                if (mc.currentScreen instanceof GuiDisconnected) {
                    // task-88: a server kick/disconnect reached the client. Frames.Kick can
                    // race the vanilla disconnect packet (or be dropped once the channel
                    // closes), so clear stale challenge/hudEnabled/locked state here;
                    // GuiDisconnected needs no HUD. Idempotent per tick.
                    onDisconnectedScreen();
                } else if (mc.currentScreen == null || mc.currentScreen instanceof GuiMainMenu) {
                    // left the world: forget session state; next join starts fresh
                    if (challenge != null || authenticated || incompatible || kickPending || hudEnabled) {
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
     * task-88: clear session/HUD/lock state when a server kick or disconnect has put the
     * client on {@code GuiDisconnected}. The server sends Frames.Kick immediately before
     * the vanilla disconnect packet, so the custom frame may not be processed before the
     * channel closes (CHAT third wrong password / timeout / ban kicks). After this:
     * {@code hudEnabled=false}, {@code challenge=null}, {@code isLocallyLocked()=false},
     * {@code kickPending=true}; visible GuiDisconnected text is untouched and the next
     * session still starts fresh through resetForNewSession() at the main menu.
     * Called from ClientEvents.onGuiOpen (immediate) and onClientTick safety net.
     */
    /** M-04: attach lightweight outbound watcher on client Netty pipeline to detect /logout, /unregister, /changepassword. */
    private static void ensureClientCommandWatcher(Minecraft mc) {
        if (mc == null) {
            return;
        }
        try {
            net.minecraft.client.network.NetHandlerPlayClient nh = mc.getNetHandler();
            if (nh == null || nh.getNetworkManager() == null) {
                return;
            }
            io.netty.channel.Channel ch = null;
            for (java.lang.reflect.Field f : net.minecraft.network.NetworkManager.class.getDeclaredFields()) {
                if (io.netty.channel.Channel.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object v = f.get(nh.getNetworkManager());
                    if (v instanceof io.netty.channel.Channel) {
                        ch = (io.netty.channel.Channel) v;
                        break;
                    }
                }
            }
            if (ch == null || !ch.isActive() || ch.pipeline().get(CMD_WATCH_HANDLER) != null) {
                return;
            }
            final String server = currentServerKey();
            final String username = currentUsername();
            if (ch.pipeline().get("packet_handler") != null) {
                ch.pipeline().addBefore("packet_handler", CMD_WATCH_HANDLER,
                        new io.netty.channel.ChannelOutboundHandlerAdapter() {
                            @Override
                            public void write(io.netty.channel.ChannelHandlerContext ctx, Object msg,
                                              io.netty.channel.ChannelPromise promise) throws Exception {
                                if (msg instanceof net.minecraft.network.play.client.C01PacketChatMessage) {
                                    final String text = ((net.minecraft.network.play.client.C01PacketChatMessage) msg).func_149439_c();
                                    onSensitiveClientCommand(text, server, username);
                                }
                                super.write(ctx, msg, promise);
                            }
                        });
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    static void onDisconnectedScreen() {
        MAIN.clear();
        clearPendingRemember();
        suppressAutofill = false;
        try {
            UniLoginPlayerController.restoreIfUnlocked(Minecraft.getMinecraft());
        } catch (Throwable ignored) {
            // best effort
        }
        challenge = null;
        challengeAt = 0;
        hudEnabled = false;
        holding = false;
        guiShown = false;
        guiOpen = false;
        authenticated = false;
        incompatible = false;
        mode = 0;
        pendingRequestId = 0;
        retryUntil = 0;
        errorKey = null;
        errorPh = Collections.emptyMap();
        kickPending = true; // connection gone; cleared by resetForNewSession() on main menu / next join
    }

    /**
     * task-88: a new network connection is starting (FML ClientConnectedToServerEvent).
     * Clear any leftover kick/disconnect flags from the previous connection so a direct
     * reconnect (even without passing through GuiMainMenu) starts with a clean runtime.
     */
    static void onNetworkConnected() {
        resetForNewSession();
    }

    static void resetForNewSession() {
        MAIN.clear();
        clearPendingRemember();
        suppressAutofill = false;
        challenge = null;
        challengeAt = 0;
        helloSent = false;
        authenticated = false;
        kickPending = false;
        incompatible = false;
        mode = 0;
        guiOpen = false;
        guiShown = false;
        hudEnabled = false;
        pendingRequestId = 0;
        retryUntil = 0;
        errorKey = null;
        errorPh = Collections.emptyMap();
        form = Frames.FORM_LOGIN;
        holding = true;
        guiOpenedAt = 0;
    }

    static boolean shouldHoldGui(Minecraft mc) {
        return holding && guiShown && guiOpen && mode == Frames.UI_GUI && challenge != null && !authenticated
                && !kickPending && !incompatible && mc.thePlayer != null && mc.theWorld != null;
    }

    /**
     * Client-side local lock for unauthenticated play: active from receiving a Challenge
     * until authentication succeeds (or the session is kicked/incompatible/disconnected).
     * Exempt players and auto-login never receive a Challenge, so they are never locked.
     */
    static boolean isLocallyLocked() {
        return challenge != null && !authenticated && !kickPending && !incompatible;
    }

    /** Remaining auth seconds from the server-issued Challenge (monotonic; rotation updates it). */
    static int remainingSeconds() {
        Frames.Challenge ch = challenge;
        if (ch == null) {
            return 0;
        }
        long elapsed = Math.max(0L, System.currentTimeMillis() - challengeAt) / 1000L;
        return (int) Math.max(1L, ch.authTimeoutSeconds - elapsed); // clamp displayed seconds >=1 at deadline boundary
    }

    /** True while the current challenge deadline has not elapsed (unclamped gate for input enablement). */
    static boolean authTimeLeft() {
        Frames.Challenge ch = challenge;
        return ch != null && System.currentTimeMillis() - challengeAt < ch.authTimeoutSeconds * 1000L;
    }

    /**
     * UX_STANDARD 3 title mode HUD visibility: only in CHAT mode after the server sent the
     * OpenGui form hint (i.e. display=title, interval&gt;0, compatible client), while the
     * auth GUI is not shown, nobody is authenticated and no vanilla screen is open.
     */
    static boolean shouldShowHud(Minecraft mc) {
        return hudEnabled && mode == Frames.UI_CHAT && challenge != null && !authenticated
                && !kickPending && !incompatible && mc.thePlayer != null && mc.theWorld != null
                && mc.currentScreen == null;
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
        if (mc.thePlayer == null || mc.theWorld == null) {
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
