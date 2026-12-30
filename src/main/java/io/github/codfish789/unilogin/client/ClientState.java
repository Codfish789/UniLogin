package io.github.codfish789.unilogin.client;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.forge.Network;

import io.netty.buffer.Unpooled;

import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-side authentication state machine (PROTOCOL §7). All state is in memory only. */
public final class ClientState {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final I18n TEXT = new I18n("en_us", null, null);

    public enum Phase { DISCONNECTED, WAITING_CHALLENGE, CHALLENGE_READY, GUI_OPEN, CHAT_MODE, SUBMITTING, AUTHENTICATED, INCOMPATIBLE }

    public static volatile Phase phase = Phase.DISCONNECTED;
    public static volatile Messages.Challenge challenge;
    public static volatile int form = Protocol.FORM_LOGIN;
    public static volatile int serverMode = 0;
    public static volatile boolean helloSent;
    public static volatile long deadline;
    public static volatile int remainingAttempts;
    public static volatile long retryUntil;
    /** Server-announced remaining temporary-ban time from the last AuthResult (0 when none). */
    public static volatile long banRemainingMs;
    public static volatile String errorKey;
    public static volatile String noticeKey;
    public static volatile long pendingId;
    public static volatile long pendingSince;
    private static volatile long pendingToken;
    static volatile boolean pendingRemember;
    static volatile String pendingRememberServer;
    static volatile String pendingRememberUsername;
    static volatile String pendingRememberPassword;
    /** Test-only hook: records C2S frames without a live connection; null in production. */
    static volatile java.util.function.BiConsumer<Integer, byte[]> sendForTesting;
    public static volatile String serverTitle;
    public static volatile String serverWelcome;

    private ClientState() {
    }

    public static void reset() {
        phase = Phase.DISCONNECTED;
        challenge = null;
        form = Protocol.FORM_LOGIN;
        serverMode = 0;
        helloSent = false;
        deadline = 0;
        remainingAttempts = 0;
        retryUntil = 0;
        banRemainingMs = 0;
        errorKey = null;
        noticeKey = null;
        pendingId = 0;
        pendingSince = 0;
        pendingToken++;
        serverTitle = null;
        serverWelcome = null;
        clearPendingRemember();
        ClientConfig.suppressAutofill(false);
    }

    private static void clearPendingRemember() {
        pendingRemember = false;
        pendingRememberServer = null;
        pendingRememberUsername = null;
        pendingRememberPassword = null;
    }


    public static void onCredentialMutated() {
        onCredentialMutated(ClientConfig.currentServerKey(), ClientConfig.currentUsername());
    }

    static void onCredentialMutated(String server, String username) {
        clearPendingRemember();
        ClientConfig.forgetRememberedIfMatches(server, username);
        ClientConfig.suppressAutofill(true);
    }

    static boolean isCredentialMutatingCommand(String rawMessage) {
        if (rawMessage == null) {
            return false;
        }
        String s = rawMessage.trim();
        if (!s.startsWith("/")) {
            return false;
        }
        s = s.substring(1).trim();
        if (s.isEmpty()) {
            return false;
        }
        int sp = s.indexOf(' ');
        String root = (sp < 0 ? s : s.substring(0, sp)).toLowerCase(java.util.Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0) {
            root = root.substring(colon + 1);
        }
        return "logout".equals(root) || "unregister".equals(root)
                || "changepassword".equals(root) || "cp".equals(root);
    }

    static void onLocalCommandSent(String rawMessage) {
        if (isCredentialMutatingCommand(rawMessage)) {
            onCredentialMutated();
        }
    }

    /** The vanilla command packet omits the slash. Only copy the command name, never its arguments. */
    public static void onCommandSent(String command) {
        if (command == null || command.isEmpty()) {
            return;
        }
        int space = command.indexOf(' ');
        String root = space < 0 ? command : command.substring(0, space);
        try {
            onLocalCommandSent(root.startsWith("/") ? root : "/" + root);
        } catch (RuntimeException ignored) {
            // A local config failure must not interrupt command delivery.
        }
    }


    static void onServerChatReceived(String plainText) {
        if (plainText == null || plainText.isEmpty()) {
            return;
        }
        String cleaned = I18n.stripFormatting(plainText.replace('\u00a7', '&')).trim();
        String prefix = text("unilogin.chat.prefix");
        if (!cleaned.isEmpty()
                && (cleaned.equals(text("unilogin.chat.changepassword.success", "prefix", prefix).trim())
                || cleaned.equals(text("unilogin.chat.logout.success", "prefix", prefix).trim())
                || cleaned.equals(text("unilogin.chat.unregister.success", "prefix", prefix).trim()))) {
            onCredentialMutated();
        }
    }

    public static String locale() {
        try {
            String sel = Minecraft.getInstance().getLanguageManager().getSelected();
            return sel == null ? "en_us" : I18n.normalize(sel);
        } catch (Throwable t) {
            return "en_us";
        }
    }

    public static String text(String key, Object... args) {
        return I18n.stripFormatting(TEXT.text(locale(), key, args));
    }

    public static boolean isAuthenticated() {
        return phase == Phase.AUTHENTICATED;
    }

    public static boolean isPending() {
        return pendingId != 0;
    }

    public static boolean isCompatible() {
        return phase != Phase.INCOMPATIBLE && phase != Phase.DISCONNECTED;
    }

    /**
     * UX_STANDARD §4: client-side local interaction lock while a Challenge was accepted and the
     * session is not authenticated yet (never for exempt/auto-login/other-server sessions).
     */
    public static boolean interactionLocked() {
        return challenge != null && phase != Phase.AUTHENTICATED && phase != Phase.INCOMPATIBLE
                && phase != Phase.DISCONNECTED;
    }

    public static int countdownSeconds() {
        long ms = deadline - System.currentTimeMillis();
        return (int) Math.max(0L, (ms + 999L) / 1000L);
    }

    static void send(int type, byte[] appFrame) {
        try {
            java.util.function.BiConsumer<Integer, byte[]> testSend = sendForTesting;
            if (testSend != null) {
                testSend.accept(type, appFrame);
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() == null) {
                return;
            }
            // Raw C2S custom payload with wire = [type] || appFrame (never SimpleChannel.send:
            // Forge 47.4.32 maps message class -> index, which collapses same-class registrations
            // to 0x13 and corrupts the discriminator; see Network's class javadoc).
            byte[] wire = Network.buildWire(type, appFrame);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(wire.length));
            buf.writeBytes(wire);
            mc.getConnection().send(new ServerboundCustomPayloadPacket(Network.CHANNEL_ID, buf));
        } catch (Throwable t) {
            LOG.debug("UniLogin client send failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Called on the client main thread for every S2C appFrame routed by the channel. */
    public static void onServerFrame(int index, byte[] appFrame) {
        if (appFrame == null || !Protocol.isS2C(index)) {
            return;
        }
        try {
            ProtocolCodec.HeaderStatus hs = ProtocolCodec.checkHeader(appFrame, index);
            if (hs == ProtocolCodec.HeaderStatus.VERSION_MISMATCH) {
                incompatible();
                return;
            }
            if (hs != ProtocolCodec.HeaderStatus.OK || appFrame.length > Protocol.HARD_MAX_FRAME) {
                return;
            }
            switch (index) {
                case Protocol.S2C_AUTH_CHALLENGE:
                    onChallenge(ProtocolCodec.parseChallenge(appFrame));
                    break;
                case Protocol.S2C_MODE_STATE:
                    onModeState(ProtocolCodec.parseModeState(appFrame));
                    break;
                case Protocol.S2C_OPEN_GUI:
                    onOpenGui(ProtocolCodec.parseOpenGui(appFrame));
                    break;
                case Protocol.S2C_AUTH_RESULT:
                    onAuthResult(ProtocolCodec.parseAuthResult(appFrame));
                    break;
                case Protocol.S2C_KICK:
                    onKick(ProtocolCodec.parseKick(appFrame));
                    break;
                case Protocol.S2C_ERROR:
                    onError(ProtocolCodec.parseError(appFrame));
                    break;
                default:
                    break;
            }
        } catch (ProtocolFormatException e) {
            LOG.debug("UniLogin client ignored malformed frame");
        } catch (Throwable t) {
            LOG.debug("UniLogin client frame error: {}", t.getClass().getSimpleName());
        }
    }

    private static void onChallenge(Messages.Challenge c) {
        if (phase == Phase.INCOMPATIBLE) {
            return;
        }
        long now = System.currentTimeMillis();
        // UX_STANDARD §2: a rotated/re-sent Challenge never restarts the overall auth deadline;
        // only a fresh episode (first Challenge / REAUTH after /logout) adopts a new deadline.
        boolean reauth = phase == Phase.AUTHENTICATED;
        if (reauth) {
            onCredentialMutated();
        }
        boolean freshEpisode = reauth || challenge == null;
        deadline = ClientViewPolicy.adoptOrClampDeadline(freshEpisode ? 0L : deadline, now,
                c.authTimeoutSeconds);
        challenge = c;
        serverTitle = c.title;
        serverWelcome = c.welcome;
        remainingAttempts = c.remainingAttempts;
        retryUntil = 0;
        if (pendingId != 0) {
            pendingId = 0;
            pendingToken++;
        }
        clearPendingRemember();
        if (!helloSent) {
            String loc = locale();
            if (loc.length() > 32) {
                loc = loc.substring(0, 32);
            }
            byte[] hello = ProtocolCodec.clientHello(loc, ClientConfig.preferredUiMode(), UniLoginMod.MOD_VERSION);
            send(Protocol.C2S_CLIENT_HELLO, hello);
            helloSent = true;
        }
        // Reauth (server /logout while AUTHENTICATED, task-189 real-client finding, same source
        // as 1.13.2 task-159/175): a new Challenge while AUTHENTICATED is a fresh unauthenticated
        // episode. The old guard deliberately kept AUTHENTICATED, so /logout left local state
        // unlocked=false / interactionLocked()=false; onOpenGui then returned early and the GUI
        // never reopened. Always follow the new Challenge. (helloSent is false after auth
        // success, so ClientHello is re-sent on the same connection and the server answers with
        // ModeState + pendingPostChallenge OpenGui.)
        phase = Phase.CHALLENGE_READY;
    }

    private static void onModeState(Messages.ModeState ms) {
        if (ms.reason == Protocol.REASON_REAUTH) {
            onCredentialMutated();
        }
        serverMode = ms.mode;
        if (phase != Phase.AUTHENTICATED && phase != Phase.INCOMPATIBLE && ms.remainingAuthTimeoutSeconds > 0) {
            // Authoritative server snapshot may only pull the deadline earlier (never extend).
            deadline = ClientViewPolicy.adoptOrClampDeadline(deadline, System.currentTimeMillis(),
                    ms.remainingAuthTimeoutSeconds);
        }
        if (ms.mode == Protocol.UI_MODE_CHAT || ms.guiOpen == 0) {
            closeScreen();
        }
        if (phase != Phase.AUTHENTICATED && phase != Phase.INCOMPATIBLE) {
            phase = ms.mode == Protocol.UI_MODE_CHAT ? Phase.CHAT_MODE : Phase.CHALLENGE_READY;
        }
    }

    private static void onOpenGui(Messages.OpenGui og) {
        if (og.reason == Protocol.GUI_REASON_REAUTH) {
            onCredentialMutated();
        }
        if (!canOpenGui()) {
            return;
        }
        form = og.form;
        if (og.remainingAuthTimeoutSeconds > 0) {
            deadline = ClientViewPolicy.adoptOrClampDeadline(deadline, System.currentTimeMillis(),
                    og.remainingAuthTimeoutSeconds);
        }
        phase = Phase.GUI_OPEN;
        try {
            Minecraft.getInstance().execute(() -> {
                if (Minecraft.getInstance().screen instanceof UniLoginScreen) {
                    ((UniLoginScreen) Minecraft.getInstance().screen).onServerForm(form);
                } else {
                    Minecraft.getInstance().setScreen(new UniLoginScreen());
                }
            });
        } catch (Throwable ignored) {
            // no client instance (unit tests / shutdown): phase stays GUI_OPEN
        }
    }

    /**
     * Whether a server OpenGui may be accepted. False while authenticated/incompatible or when no
     * Challenge is held (the old reauth bug kept AUTHENTICATED + challenge -> GUI suppressed).
     */
    static boolean canOpenGui() {
        return phase != Phase.AUTHENTICATED && phase != Phase.INCOMPATIBLE && challenge != null;
    }

    private static void onAuthResult(Messages.AuthResult ar) {
        long rid = ar.requestId;
        boolean proactiveOk = rid == 0 && ar.action == 0 && ar.code == 0 && ar.authMethod >= 1 && ar.authMethod <= 4;
        if (rid != 0 && rid != pendingId) {
            return;
        }
        if (rid == 0 && !proactiveOk) {
            return;
        }
        // Only the response matching the in-flight GUI LOGIN request may consume the pending
        // remember state (never a requestId==0 proactive/chat OK or a stale result).
        boolean pendingLogin = pendingRememberServer != null && pendingId != 0 && rid == pendingId;
        String rememberServer = pendingLogin ? pendingRememberServer : null;
        String rememberUsername = pendingLogin ? pendingRememberUsername : null;
        String rememberPassword = pendingLogin ? pendingRememberPassword : null;
        boolean remember = pendingLogin && pendingRemember;
        if (pendingLogin) {
            clearPendingRemember();
        }
        if (rid == 0 && ar.code == 0) {
            // Accepted proactive/chat OK makes any pending GUI login stale (pendingId is cleared
            // below): drop the plaintext password while keeping the remaining pending state.
            pendingRememberPassword = null;
        }
        if (ar.code == 0) {
            pendingId = 0;
            pendingToken++;
            errorKey = null;
            if (ar.authMethod >= 1 && ar.authMethod <= 4) {
                // SEC-05: only a real authenticated success (authMethod 1..4) may mutate the saved
                // remember record. A code=0 with an invalid authMethod (0/99/...) must not save/clear.
                if (pendingLogin) {
                    if (remember) {
                        ClientConfig.rememberLogin(rememberServer, rememberUsername, rememberPassword);
                    } else {
                        ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername);
                    }
                }
                phase = Phase.AUTHENTICATED;
                challenge = null;
                helloSent = false;
                remainingAttempts = 0xFF;
                closeScreen();
                return;
            }
            // Register-only success: switch to LOGIN and wait for the rotated challenge.
            form = Protocol.FORM_LOGIN;
            noticeKey = "unilogin.chat.register.successLoginRequired";
            phase = Phase.CHALLENGE_READY;
            return;
        }
        if (ar.code == ResultCode.ERR_ALREADY_AUTHENTICATED) {
            pendingId = 0;
            errorKey = null;
            phase = Phase.AUTHENTICATED;
            challenge = null;
            closeScreen();
            return;
        }
        pendingId = 0;
        pendingToken++;
        remainingAttempts = ar.remainingAttempts;
        retryUntil = ar.retryAfterMs > 0 ? System.currentTimeMillis() + ar.retryAfterMs : 0;
        banRemainingMs = ar.banRemainingMs;
        errorKey = ResultCode.errorKey(ar.code);
        if (ar.code == ResultCode.ERR_INVALID_PASSWORD && pendingLogin) {
            // Security: a rejected GUI login must not keep auto-filling a stale/wrong password,
            // regardless of the checkbox state.
            ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername);
        }
        if (ar.code == ResultCode.ERR_NOT_REGISTERED) {
            form = Protocol.FORM_REGISTER;
        } else if (ar.code == ResultCode.ERR_ALREADY_REGISTERED) {
            form = Protocol.FORM_LOGIN;
        }
    }

    private static void onKick(Messages.Kick kick) {
        clearPendingRemember();
        pendingId = 0;
        pendingToken++;
        challenge = null;
        helloSent = false;
        phase = Phase.INCOMPATIBLE;
        closeScreen();
    }

    private static void onError(Messages.Error err) {
        if (err.code == ResultCode.ERR_PROTOCOL_VERSION) {
            incompatible();
        } else if (err.code == ResultCode.ERR_ALREADY_AUTHENTICATED) {
            phase = Phase.AUTHENTICATED;
            clearPendingRemember();
            challenge = null;
            closeScreen();
        } else if (err.code == ResultCode.ERR_BAD_REQUEST && pendingId != 0) {
            pendingId = 0;
            pendingToken++;
            clearPendingRemember();
        } else if (err.code == ResultCode.ERR_SERVER_BUSY) {
            retryUntil = System.currentTimeMillis() + Math.max(1000L, err.retryAfterMs);
        }
    }

    private static void incompatible() {
        phase = Phase.INCOMPATIBLE;
        clearPendingRemember();
        pendingId = 0;
        pendingToken++;
        challenge = null;
        helloSent = false;
        errorKey = "unilogin.chat.protocolMismatch";
        closeScreen();
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(text("unilogin.chat.protocolMismatch",
                        "clientVersion", Protocol.VERSION, "serverVersion", "?")), false);
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static void closeScreen() {
        try {
            if (Minecraft.getInstance().screen instanceof UniLoginScreen) {
                Minecraft.getInstance().setScreen(null);
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    /**
     * Validates and submits credentials. Returns null on success, or an i18n key describing a local
     * validation failure (no secret is logged or persisted).
     */
    public static String submit(boolean register, String password, String confirm) {
        return submit(register, password, confirm, false);
    }

    /**
     * Extended GUI submit. {@code remember} is only meaningful for LOGIN; it is carried with the
     * pending request until the matching AuthResult so the optional remember-password record can
     * be written/cleared on the client only.
     */
    public static String submit(boolean register, String password, String confirm, boolean remember) {
        if (phase != Phase.CHALLENGE_READY && phase != Phase.GUI_OPEN && phase != Phase.SUBMITTING) {
            return "unilogin.gui.error.submitting";
        }
        if (challenge == null) {
            return "unilogin.gui.error.submitting";
        }
        if (pendingId != 0) {
            return "unilogin.gui.error.submitting";
        }
        // Only a submit that has passed the in-flight guard may replace/clear stale pending state;
        // a repeated Enter while a request is pending must leave the first request's snapshot intact.
        clearPendingRemember();
        long now = System.currentTimeMillis();
        if (now < retryUntil || now >= deadline) {
            return "unilogin.gui.error.submitting";
        }
        if (password == null || password.isEmpty()) {
            return "unilogin.gui.error.emptyPassword";
        }
        if (register && (confirm == null || confirm.isEmpty())) {
            return "unilogin.gui.error.emptyConfirm";
        }
        if (register && !password.equals(confirm)) {
            return "unilogin.gui.error.confirmMismatch";
        }
        byte[] pw = password.getBytes(StandardCharsets.UTF_8);
        if (pw.length > Protocol.PASSWORD_MAX_BYTES) {
            Arrays.fill(pw, (byte) 0);
            return "unilogin.error.password_too_long";
        }
        String username;
        try {
            // AuthSubmit protocol identity always comes from the player's game profile.
            username = Minecraft.getInstance().player == null ? "" : Minecraft.getInstance().player.getGameProfile().getName();
        } catch (Throwable t) {
            Arrays.fill(pw, (byte) 0);
            return "unilogin.gui.error.username";
        }
        long requestId;
        do {
            requestId = RANDOM.nextLong() & Long.MAX_VALUE;
        } while (requestId == 0);
        int action = register ? Protocol.ACTION_REGISTER : Protocol.ACTION_LOGIN;
        try {
            AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                    Crypto.parseRsaPublicKeySpki(challenge.rsaPublicKeyDer), challenge.nonce, requestId, action,
                    username, pw);
            pendingId = requestId;
            pendingSince = now;
            final long token = ++pendingToken;
            if (!register) {
                pendingRemember = remember;
                pendingRememberServer = ClientConfig.currentServerKey();
                // Same helper/source as the Login-screen autofill lookup, snapshotted at submit.
                String rememberUsername = ClientConfig.currentUsername();
                pendingRememberUsername = rememberUsername == null || rememberUsername.isEmpty()
                        ? username : rememberUsername;
                pendingRememberPassword = password;
            }
            phase = Phase.SUBMITTING;
            errorKey = null;
            noticeKey = null;
            send(Protocol.C2S_AUTH_SUBMIT, built.appFrame);
            Arrays.fill(built.aesKey, (byte) 0);
            Arrays.fill(built.plaintext, (byte) 0);
            return null;
        } catch (Throwable t) {
            pendingId = 0;
            clearPendingRemember();
            return "unilogin.gui.error.submitting";
        } finally {
            Arrays.fill(pw, (byte) 0);
        }
    }

    public static void sendModeSwitch(int requestedMode) {
        if (!helloSent || challenge == null || phase == Phase.AUTHENTICATED || phase == Phase.INCOMPATIBLE) {
            return;
        }
        // P1: never switch modes while a GUI submit is in flight. sendModeSwitch used to clear
        // pendingId/pendingRemember before the server's AuthResult arrived, so onAuthResult then
        // rejected the matching request id: a successful login left the client stuck in CHAT_MODE
        // with the local interaction lock held forever. Mode switches now wait for the result.
        if (pendingId != 0 || phase == Phase.SUBMITTING) {
            return;
        }
        pendingId = 0;
        pendingToken++;
        clearPendingRemember();
        ClientConfig.setUiMode(requestedMode == Protocol.UI_MODE_GUI ? "GUI" : "CHAT");
        send(Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(requestedMode));
        if (requestedMode == Protocol.UI_MODE_CHAT) {
            phase = Phase.CHAT_MODE;
            closeScreen();
        }
    }

    public static void requestGuiByKey() {
        if (phase == Phase.AUTHENTICATED || phase == Phase.INCOMPATIBLE || !helloSent || challenge == null) {
            return;
        }
        if (phase == Phase.CHAT_MODE) {
            sendModeSwitch(Protocol.UI_MODE_GUI);
        }
    }

    public static void tick() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) {
                if (phase != Phase.DISCONNECTED) {
                    reset();
                }
                return;
            }
            if (pendingId != 0 && System.currentTimeMillis() - pendingSince > 15000L) {
                pendingId = 0;
                pendingToken++;
                clearPendingRemember();
                errorKey = "unilogin.gui.error.submitting";
                if (phase == Phase.SUBMITTING) {
                    phase = serverMode == Protocol.UI_MODE_CHAT ? Phase.CHAT_MODE : Phase.GUI_OPEN;
                }
            }
            if (phase == Phase.AUTHENTICATED && challenge != null) {
                // server relocked this connection (e.g. after /logout): follow the new challenge
                phase = Phase.CHALLENGE_READY;
            }
            if (phase == Phase.INCOMPATIBLE && !helloSent) {
                return;
            }
        } catch (Throwable ignored) {
            // never crash the client tick
        }
    }
}
