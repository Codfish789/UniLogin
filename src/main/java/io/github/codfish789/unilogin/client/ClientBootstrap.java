package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.I18n;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.NetworkHandler;
import io.github.codfish789.unilogin.protocol.Protocol;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional client-side UniLogin implementation for 1.20.1 Forge/NeoForge: protocol state mirror,
 * Challenge/ClientHello handling, modal auth GUI, chat-command fallback and client.json persistence.
 * Loaded only on the physical client (DistExecutor from the mod entry).
 */
public final class ClientBootstrap {
    private static final AtomicBoolean MOVEMENT_FREEZE_LOGGED = new AtomicBoolean(false);
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin-Client");
    public static final String CLIENT_MOD_VERSION = "1.0.0";

    private static boolean initialized;
    static Path gameDir;
    static I18n i18n;

    // ---- client protocol state (touched on the client main thread only)
    static volatile Messages.Challenge challenge;
    static volatile boolean helloSent;
    static volatile boolean protocolCompatible = true;
    static volatile boolean incompatible;
    static volatile boolean authenticated;
    static volatile boolean kickPending;
    static volatile int mode; // 0 unknown, 1 GUI, 2 CHAT
    static volatile int form = Protocol.FORM_LOGIN;
    static volatile long challengeDeadlineAt;
    /** Overall auth deadline (server Challenge/ModeState/OpenGui snapshots may only pull it earlier). */
    static volatile long authDeadlineAt;
    /** Last real server-provided remaining attempts (0xFF = unknown/unlimited -> UI hides it). */
    static volatile int remainingAttempts = 0xFF;
    /** Set when a UniLogin Challenge was accepted for this connection; gates the local interaction lock. */
    static volatile boolean authPending;
    static volatile long pendingSince;
    static volatile long pendingRequestId;
    static volatile int pendingAction;
    // remember-password pending state (GUI LOGIN only; cleared on result/reset/close)
    static volatile boolean pendingRemember;
    static volatile String pendingServer;
    static volatile String pendingUsername;
    static volatile String pendingPassword;
    /** M-04: suppresses remembered-password autofill after /logout, /unregister, or /changepassword. */
    static volatile boolean suppressRememberAutofill;
    static volatile long retryUntil;
    static volatile boolean awaitingChallenge;
    static volatile boolean wantGui;
    static volatile String errorKey;
    // UX review fix: hold a failed AuthResult error across the rotated Challenge that follows it.
    private static boolean preserveErrorOnNextChallenge;
    static volatile Map<String, String> errorParams = java.util.Collections.emptyMap();
    static volatile long errorAt;
    static final AtomicBoolean incompatibleNotified = new AtomicBoolean(false);

    private ClientBootstrap() {
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        gameDir = resolveGameDir();
        ClientConfig.load(gameDir);
        i18n = new I18n(gameDir, ConfigLoader.defaults());
        NetworkHandler.setClientSink(ClientBootstrap::onServerFrame);
        NetworkHandler.setClientSender(NetworkHandler::sendRawToServer);
        MinecraftForge.EVENT_BUS.register(new Events());
        LOG.info("UniLogin client {} initialized (GUI + chat-command fallback)", CLIENT_MOD_VERSION);
    }

    /** M-04: resolve the Minecraft instance game directory via FMLPaths rather than JVM CWD. */
    static Path resolveGameDir() {
        try {
            Path p = net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get();
            if (p != null) {
                return p.toAbsolutePath().normalize();
            }
        } catch (Throwable ignored) {
            // fallback when invoked outside FML runtime (e.g. unit tests)
        }
        return Path.of("").toAbsolutePath().normalize();
    }

    static String locale() {
        try {
            String sel = Minecraft.getInstance().getLanguageManager().getSelected();
            if (sel != null) {
                String norm = I18n.normalize(sel);
                if (norm.matches("[a-z0-9_]{2,32}")) {
                    return norm;
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return "en_us";
    }

    static String t(String key) {
        return t(key, java.util.Collections.emptyMap());
    }

    static String t(String key, Map<String, String> params) {
        I18n i = i18n;
        if (i == null) {
            return key;
        }
        try {
            return i.plain(locale(), key, params);
        } catch (Throwable e) {
            return key;
        }
    }

    static void resetState() {
        clearPendingRemember();
        suppressRememberAutofill = false;
        challenge = null;
        helloSent = false;
        protocolCompatible = true;
        incompatible = false;
        authenticated = false;
        kickPending = false;
        mode = 0;
        form = Protocol.FORM_LOGIN;
        challengeDeadlineAt = 0;
        authDeadlineAt = 0;
        remainingAttempts = 0xFF;
        authPending = false;
        pendingSince = 0;
        pendingRequestId = 0;
        pendingAction = 0;
        retryUntil = 0;
        awaitingChallenge = false;
        wantGui = false;
        errorKey = null;
        errorParams = java.util.Collections.emptyMap();
        incompatibleNotified.set(false);
    }

    /** Snapshot of a GUI LOGIN submission's remember-password choice (called by AuthScreen.onSubmit). */
    static synchronized void setPendingRemember(boolean remember, String server, String username, String password) {
        pendingRemember = remember;
        pendingServer = server;
        pendingUsername = username;
        pendingPassword = password;
    }

    /** Clears pending remember data (including the password reference); never touches saved records. */
    static synchronized void clearPendingRemember() {
        pendingRemember = false;
        pendingServer = null;
        pendingUsername = null;
        pendingPassword = null;
    }

    public static void onOutgoingCommand(String command) {
        if (ClientViewPolicy.invalidatesRememberedPassword(command)) {
            invalidateRememberedForLifecycle(true);
        }
    }

    /** M-04: clears matching remembered password and suppresses autofill after /logout, /unregister, /changepassword. */
    static void invalidateRememberedForLifecycle(boolean suppressAutofill) {
        if (suppressAutofill) {
            suppressRememberAutofill = true;
        }
        clearPendingRemember();
        try {
            ClientConfig.forgetRememberedIfMatches(AuthScreen.currentServerKey(), AuthScreen.accountUsername());
        } catch (Throwable ignored) {
            // best effort
        }
    }

    static boolean canSubmit(long now) {
        Messages.Challenge c = challenge;
        return c != null && !authenticated && !kickPending && !incompatible && helloSent
                && pendingRequestId == 0 && now < challengeDeadlineAt && now < authDeadlineAt
                && now >= retryUntil && !awaitingChallenge;
    }

    /** Remaining whole seconds of the overall authentication deadline (clamped 1..3600; 0 if none). */
    static int remainingSeconds() {
        long dl = authDeadlineAt;
        if (dl <= 0) {
            return 0;
        }
        return ReminderStyle.remainingSeconds(dl, System.currentTimeMillis());
    }

    /**
     * UX standard §4: true while local attack/block-breaking/use/place/entity interaction must be
     * blocked (unauthenticated on a UniLogin server that accepted a Challenge). Exempt/auto-login/
     * singleplayer/other-server sessions never accept a Challenge and are never locked.
     */
    public static boolean isInteractionLocked() {
        return ClientViewPolicy.interactionLocked(authPending, authenticated, incompatible, kickPending);
    }

    static boolean isOpenAllowed() {
        return protocolCompatible && helloSent && !authenticated && !kickPending && !incompatible
                && challenge != null && mode == Protocol.MODE_GUI;
    }

    static void setError(String key, Map<String, String> params) {
        errorKey = key;
        errorParams = params == null ? java.util.Collections.emptyMap() : params;
        errorAt = System.currentTimeMillis();
    }

    static void clearError() {
        errorKey = null;
        errorParams = java.util.Collections.emptyMap();
        preserveErrorOnNextChallenge = false;
    }

    private static Map<String, String> resultParams(Messages.Challenge c, Messages.AuthResult r) {
        Map<String, String> p = new HashMap<>();
        long now = System.currentTimeMillis();
        if (c != null) {
            p.put("min", Integer.toString(c.minPasswordLength));
            p.put("max", Integer.toString(c.maxPasswordLength));
        }
        p.put("millis", Long.toString(Math.max(1L, r.retryAfterMs)));
        p.put("minutes", Long.toString(Math.max(1L, (r.banRemainingMs + 59_999L) / 60_000L)));
        p.put("attempts", Integer.toString(r.remainingAttempts));
        // registration.maxAccountsPerIp is server-only and not on the wire; never fabricate {limit}.
        p.put("seconds", Long.toString(Math.max(1L, (authDeadlineAt - now + 999L) / 1000L)));
        return p;
    }

    private static void sendHello() {
        try {
            Messages.ClientHello h = new Messages.ClientHello();
            String loc = locale();
            if (!loc.matches("[A-Za-z0-9_-]{2,32}")) {
                loc = "en_us";
            }
            h.locale = loc;
            h.preferredUiMode = ClientConfig.get().preferredUiMode();
            h.clientModVersion = CLIENT_MOD_VERSION;
            NetworkHandler.sendToServer(Protocol.C2S_CLIENT_HELLO, h.encode());
            helloSent = true;
        } catch (Throwable t) {
            LOG.warn("UniLogin client: failed to send ClientHello ({})", t.getClass().getSimpleName());
        }
    }

    static void sendModeSwitch(int requestedMode) {
        try {
            Messages.ModeSwitch m = new Messages.ModeSwitch();
            m.requestedMode = requestedMode;
            NetworkHandler.sendToServer(Protocol.C2S_MODE_SWITCH, m.encode());
        } catch (Throwable t) {
            LOG.warn("UniLogin client: failed to send ModeSwitch ({})", t.getClass().getSimpleName());
        }
    }

    static void closeAuthScreen() {
        clearPendingRemember();
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AuthScreen) {
            mc.setScreen(null);
        }
    }

    static void openOrUpdateScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AuthScreen screen) {
            screen.updateForm(form);
        } else if (isOpenAllowed()) {
            mc.setScreen(new AuthScreen());
        }
    }

    static void onScreenClosedByServer() {
        wantGui = false;
        closeAuthScreen();
    }

    private static void onAuthenticated() {
        clearPendingRemember();
        suppressRememberAutofill = false;
        authenticated = true;
        kickPending = false;
        authPending = false;
        authDeadlineAt = 0;
        remainingAttempts = 0xFF;
        challenge = null;
        pendingRequestId = 0;
        pendingAction = 0;
        pendingSince = 0;
        awaitingChallenge = false;
        wantGui = false;
        mode = 0;
        clearError();
        closeAuthScreen();
    }

    private static void handleIncompatible(int serverVersion) {
        clearPendingRemember();
        protocolCompatible = false;
        incompatible = true;
        authPending = false;
        authDeadlineAt = 0;
        mode = Protocol.MODE_CHAT;
        wantGui = false;
        closeAuthScreen();
        challenge = null;
        if (incompatibleNotified.compareAndSet(false, true)) {
            Map<String, String> p = new HashMap<>();
            p.put("clientVersion", Integer.toString(Protocol.VERSION));
            p.put("serverVersion", Integer.toString(serverVersion));
            try {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.sendSystemMessage(Component.literal(t("unilogin.chat.protocolMismatch", p)));
                }
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    // ------------------------------------------------------------------ S2C dispatch (client main thread)

    static void onServerFrame(int type, byte[] appFrame, boolean oversized) {
        try {
            if (oversized || appFrame == null) {
                return;
            }
            if (type < Protocol.S2C_AUTH_CHALLENGE || type > Protocol.S2C_ERROR) {
                return;
            }
            Messages.Header h;
            try {
                h = Messages.inspect(appFrame);
            } catch (Messages.BadFrame bf) {
                return;
            }
            if (h.type != type) {
                return;
            }
            if (h.version != Protocol.VERSION) {
                if (type == Protocol.S2C_AUTH_CHALLENGE || type == Protocol.S2C_AUTH_RESULT || type == Protocol.S2C_ERROR) {
                    handleIncompatible(h.version);
                }
                return;
            }
            switch (type) {
                case Protocol.S2C_AUTH_CHALLENGE:
                    handleChallenge(Messages.Challenge.decode(appFrame));
                    break;
                case Protocol.S2C_MODE_STATE:
                    handleModeState(Messages.ModeState.decode(appFrame));
                    break;
                case Protocol.S2C_OPEN_GUI:
                    handleOpenGui(Messages.OpenGui.decode(appFrame));
                    break;
                case Protocol.S2C_AUTH_RESULT:
                    handleAuthResult(Messages.AuthResult.decode(appFrame));
                    break;
                case Protocol.S2C_KICK:
                    handleKick(Messages.Kick.decode(appFrame));
                    break;
                case Protocol.S2C_ERROR:
                    handleError(Messages.ErrorMessage.decode(appFrame));
                    break;
                default:
                    break;
            }
        } catch (Messages.BadFrame bf) {
            // invalid S2C frame: ignore, keep state (client never crashes on bad frames)
        } catch (Throwable t) {
            LOG.warn("UniLogin client: error handling S2C 0x{} ({})", Integer.toHexString(type), t.getClass().getSimpleName());
        }
    }

    private static void handleChallenge(Messages.Challenge c) {
        clearPendingRemember();
        if (kickPending || incompatible) {
            return;
        }
        boolean wasAuthenticated = authenticated;
        authenticated = false;
        if (wasAuthenticated) {
            // M-04: REAUTH after /logout or /unregister — clear remembered credential and suppress autofill.
            invalidateRememberedForLifecycle(true);
            mode = 0;
            wantGui = false;
            closeAuthScreen();
            // New episode (REAUTH after /logout): the fresh Challenge carries the full timeout again.
            authDeadlineAt = 0;
        }
        challenge = c;
        long now = System.currentTimeMillis();
        challengeDeadlineAt = now + Math.max(1, c.challengeTtlSeconds) * 1000L;
        // Overall auth deadline: adopt on the first Challenge of an episode; rotated Challenges only
        // carry the remaining auth seconds and can never extend/reset the countdown (UX standard §2/§3).
        authDeadlineAt = ClientViewPolicy.adoptOrClampDeadline(authDeadlineAt, now, c.authTimeoutSeconds);
        remainingAttempts = c.remainingAttempts;
        // A UniLogin Challenge is now in force: lock local world interaction until authentication
        // succeeds (prevents client-side ghost holes/predicted blocks on protected servers).
        authPending = true;
        pendingRequestId = 0;
        pendingAction = 0;
        pendingSince = 0;
        awaitingChallenge = false;
        retryUntil = 0;
        if (ClientViewPolicy.clearErrorOnChallenge(preserveErrorOnNextChallenge)) {
            clearError();
        }
        preserveErrorOnNextChallenge = false;
        if (!helloSent) {
            sendHello();
        }
        if (mode == Protocol.MODE_GUI && wantGui) {
            openOrUpdateScreen();
        }
    }

    private static void handleModeState(Messages.ModeState m) {
        if (!authenticated && !kickPending && !incompatible) {
            authDeadlineAt = ClientViewPolicy.adoptOrClampDeadline(authDeadlineAt, System.currentTimeMillis(),
                    m.remainingAuthTimeoutSeconds);
        }
        mode = m.mode;
        if (m.mode == Protocol.MODE_CHAT || m.guiOpen == 0) {
            wantGui = false;
            closeAuthScreen();
        }
    }

    private static void handleOpenGui(Messages.OpenGui g) {
        if (challenge == null || authenticated || kickPending || !helloSent || incompatible) {
            return;
        }
        if (mode == 0) {
            mode = Protocol.MODE_GUI;
        }
        if (mode != Protocol.MODE_GUI) {
            return;
        }
        authDeadlineAt = ClientViewPolicy.adoptOrClampDeadline(authDeadlineAt, System.currentTimeMillis(),
                g.remainingAuthTimeoutSeconds);
        form = g.form;
        wantGui = true;
        openOrUpdateScreen();
    }

    /**
     * True only when the AuthResult matches the exact pending GUI LOGIN submission. The
     * requestId==0 / activeOk shortcut used for normal auth completion is intentionally NOT used
     * for remember-password writes or deletes (chat /login, auto-login and stale results must never
     * touch the saved record).
     */
    private static boolean isPendingGuiLoginResult(Messages.AuthResult r) {
        return pendingPassword != null
                && pendingAction == Protocol.ACTION_LOGIN
                && pendingRequestId != 0
                && r.requestId == pendingRequestId;
    }

    private static void handleAuthResult(Messages.AuthResult r) {
        if (r.code == Protocol.OK && r.authMethod >= 1 && r.authMethod <= 4) {
            boolean pendingLogin = isPendingGuiLoginResult(r);
            if (pendingLogin) {
                if (pendingRemember) {
                    ClientConfig.rememberLogin(pendingServer, pendingUsername, pendingPassword);
                } else {
                    ClientConfig.forgetRememberedIfMatches(pendingServer, pendingUsername);
                }
            }
            if (pendingLogin || r.requestId == 0L || r.requestId == pendingRequestId) {
                clearPendingRemember();
            }
            if (r.requestId == 0L || r.requestId == pendingRequestId) {
                onAuthenticated();
            }
            return;
        }
        if (r.code == Protocol.OK && r.authMethod == 0 && r.action == Protocol.ACTION_REGISTER) {
            if (r.requestId == pendingRequestId) {
                clearPendingRemember();
                pendingRequestId = 0;
                pendingAction = 0;
                form = Protocol.FORM_LOGIN;
                awaitingChallenge = true;
                clearError();
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen instanceof AuthScreen screen) {
                    screen.onRegisteredOnly();
                }
            }
            return;
        }
        if (pendingRequestId == 0 && r.requestId != 0) {
            return; // late result for an old request
        }
        if (r.requestId != 0 && r.requestId != pendingRequestId) {
            return;
        }
        boolean pendingLogin = isPendingGuiLoginResult(r);
        if (pendingLogin && r.code == Protocol.ERR_INVALID_PASSWORD) {
            ClientConfig.forgetRememberedIfMatches(pendingServer, pendingUsername);
        }
        clearPendingRemember();
        pendingRequestId = 0;
        pendingAction = 0;
        pendingSince = 0;
        long now = System.currentTimeMillis();
        if (r.code == Protocol.ERR_ALREADY_AUTHENTICATED) {
            onAuthenticated();
            return;
        }
        if (r.remainingAttempts != 0xFF) {
            remainingAttempts = r.remainingAttempts; // real server count (3 -> 2 -> 1 -> kick)
        }
        int previousForm = form;
        if (r.code == Protocol.ERR_NOT_REGISTERED) {
            form = Protocol.FORM_REGISTER;
        } else if (r.code == Protocol.ERR_ALREADY_REGISTERED) {
            form = Protocol.FORM_LOGIN;
        }
        Map<String, String> params = resultParams(challenge, r);
        if (r.retryAfterMs > 0) {
            retryUntil = now + r.retryAfterMs;
        }
        if (r.code == Protocol.ERR_RATE_LIMITED || r.code == Protocol.ERR_REQUEST_IN_FLIGHT) {
            awaitingChallenge = false;
        } else {
            awaitingChallenge = true; // server rotates the Challenge on failure; wait for the new one
        }
        setError(AuthManager.errorKeyFor(r.code), params);
        preserveErrorOnNextChallenge = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AuthScreen screen) {
            screen.onServerError(previousForm != form);
        }
        // Terminal-ish results: keep the (frozen) error visible until KICK/disconnect arrives.
    }

    private static void handleKick(Messages.Kick k) {
        clearPendingRemember();
        kickPending = true;
        authPending = false;
        authDeadlineAt = 0;
        remainingAttempts = 0xFF;
        challenge = null;
        pendingRequestId = 0;
        pendingAction = 0;
        awaitingChallenge = false;
        wantGui = false;
        clearError();
        closeAuthScreen();
    }

    private static void handleError(Messages.ErrorMessage e) {
        long now = System.currentTimeMillis();
        switch (e.code) {
            case Protocol.ERR_PROTOCOL_VERSION:
                handleIncompatible(e.serverProtocolVersion);
                break;
            case Protocol.ERR_ALREADY_AUTHENTICATED:
                onAuthenticated();
                break;
            case Protocol.ERR_BAD_REQUEST:
                clearPendingRemember();
                pendingRequestId = 0;
                pendingAction = 0;
                retryUntil = now + 1000L;
                awaitingChallenge = false;
                setError(AuthManager.errorKeyFor(e.code), resultParams(challenge, null, e.retryAfterMs));
                break;
            case Protocol.ERR_SERVER_BUSY:
                retryUntil = now + Math.max(250L, e.retryAfterMs);
                setError(AuthManager.errorKeyFor(e.code), resultParams(challenge, null, e.retryAfterMs));
                break;
            default:
                LOG.debug("UniLogin client: S2C_ERROR code={} ignored", e.code);
                break;
        }
    }

    private static Map<String, String> resultParams(Messages.Challenge c, Messages.AuthResult r, long retryAfterMs) {
        Map<String, String> p = new HashMap<>();
        if (c != null) {
            p.put("min", Integer.toString(c.minPasswordLength));
            p.put("max", Integer.toString(c.maxPasswordLength));
        }
        p.put("millis", Long.toString(Math.max(1L, retryAfterMs)));
        p.put("minutes", "1");
        p.put("attempts", "0");
        // registration.maxAccountsPerIp is server-only and not on the wire; never fabricate {limit}.
        p.put("seconds", Integer.toString(Math.max(1, remainingSeconds())));
        return p;
    }

    // ------------------------------------------------------------------ events

    public static final class Events {
        /**
         * task-79 local movement freeze (2b2t-style void waiting room). Forge fires this event in
         * {@code LocalPlayer.aiStep()} AFTER {@code this.input.tick(...)} (the KeyboardInput refill
         * point) and before {@code travel()/super.aiStep()} consumes the input. Zeroing the input
         * here — unlike a HEAD-of-aiStep clear, which KeyboardInput.tick would overwrite — makes
         * W/A/S/D, space/jump, shift/sneak, sprint and spectator flight produce zero local
         * displacement. Mouse look is handled outside aiStep and stays responsive; GUI/chat input
         * is untouched. Authenticated/exempt/singleplayer/other-server sessions are never locked.
         * The server still snaps any position-changing packet immediately every tick.
         */
        @SubscribeEvent
        public void onMovementInput(MovementInputUpdateEvent event) {
            try {
                if (!ClientBootstrap.isInteractionLocked()) {
                    MOVEMENT_FREEZE_LOGGED.set(false);
                    return;
                }
                if (MOVEMENT_FREEZE_LOGGED.compareAndSet(false, true)) {
                    LOG.info("UniLogin client: local movement freeze active (input cleared after Input.tick)");
                }
                Input in = event.getInput();
                if (in != null) {
                    in.leftImpulse = 0.0f;
                    in.forwardImpulse = 0.0f;
                    in.up = false;
                    in.down = false;
                    in.left = false;
                    in.right = false;
                    in.jumping = false;
                    in.shiftKeyDown = false;
                }
                if (event.getEntity() instanceof LocalPlayer lp) {
                    lp.setDeltaMovement(0.0, 0.0, 0.0);
                    lp.resetFallDistance();
                    lp.setSprinting(false);
                }
            } catch (Throwable ignored) {
                // best effort; the server snap/tick enforcement is authoritative
            }
        }

        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            try {
                tickClient();
            } catch (Throwable t) {
                // never crash the client from a tick
            }
        }

        @SubscribeEvent
        public void onClientChatReceived(net.minecraftforge.client.event.ClientChatReceivedEvent.System event) {
            try {
                if (event == null || event.isOverlay() || event.getMessage() == null) {
                    return;
                }
                if (ClientViewPolicy.isCredentialInvalidatingChat(event.getMessage().getString(), i18n)) {
                    invalidateRememberedForLifecycle(true);
                }
            } catch (Throwable ignored) {
                // never crash client chat listener
            }
        }

        @SubscribeEvent
        public void onLoggingOut(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            resetState();
        }

        @SubscribeEvent
        public void onLoggingIn(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
            resetState();
        }
    }

    private static void tickClient() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            if (wantGui && mc.screen instanceof AuthScreen) {
                closeAuthScreen();
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (!isOpenAllowed()) {
            return;
        }
        if (wantGui) {
            Screen screen = mc.screen;
            if (screen instanceof AuthScreen auth) {
                if (auth.currentForm() != form) {
                    auth.updateForm(form);
                }
            } else {
                String name = screen == null ? "" : screen.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
                if (screen == null || !(name.contains("disconnect") || name.contains("receivinglevel"))) {
                    mc.setScreen(new AuthScreen());
                }
            }
        }
    }
}
