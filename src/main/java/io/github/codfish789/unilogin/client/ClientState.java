package io.github.codfish789.unilogin.client;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;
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
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketCustomPayload;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/** Client-side authentication state machine (PROTOCOL §7). All state is in memory only. */
public final class ClientState {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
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
    /** Last server-reported ban remainder; used to fill {minutes} in GUI error templates. */
    public static volatile long banRemainingMs;
    public static volatile long retryUntil;
    public static volatile String errorKey;
    public static volatile String noticeKey;
    public static volatile long pendingId;
    public static volatile long pendingSince;
    private static volatile long pendingToken;
    // Pending GUI LOGIN remember-password data (cleared after AuthResult / disconnect / timeout).
    static volatile boolean pendingRemember;
    static volatile String pendingPassword;
    static volatile String pendingServer;
    static volatile String pendingUsername;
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
        banRemainingMs = 0;
        retryUntil = 0;
        errorKey = null;
        noticeKey = null;
        pendingId = 0;
        pendingSince = 0;
        pendingToken++;
        clearPendingRemember();
        ClientConfig.suppressAutofill(false);
        serverTitle = null;
        serverWelcome = null;
    }

    /**
     * Clears any matching saved remembered password and suppresses GUI autofill for the rest of
     * the current session (invoked on /logout, /unregister, /changepassword and server re-auth).
     */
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

    static void onServerChatReceived(String plainText) {
        if (plainText == null || plainText.isEmpty()) {
            return;
        }
        String cleaned = I18n.stripFormatting(plainText).trim();
        if (cleaned.isEmpty()) {
            return;
        }
        String cpOk = text("unilogin.chat.changepassword.success").trim();
        String logoutOk = text("unilogin.chat.logout.success").trim();
        String unregOk = text("unilogin.chat.unregister.success").trim();
        if ((!cpOk.isEmpty() && cleaned.contains(cpOk))
                || (!logoutOk.isEmpty() && cleaned.contains(logoutOk))
                || (!unregOk.isEmpty() && cleaned.contains(unregOk))) {
            onCredentialMutated();
        }
    }

    /** Remember records use the session login name first; the profile name is only a fallback. */
    static String rememberUsernameFor(String sessionName, String profileName) {
        return sessionName == null || sessionName.isEmpty() ? profileName : sessionName;
    }

    private static void clearPendingRemember() {
        pendingRemember = false;
        pendingPassword = null;
        pendingServer = null;
        pendingUsername = null;
    }

    /**
     * Applies the GUI LOGIN save/clear rule once for a request-bound AuthResult, then clears the
     * pending password reference. Other outcomes only clear pending data.
     */
    private static void settlePendingRemember(int code) {
        String server = pendingServer;
        String username = pendingUsername;
        String password = pendingPassword;
        boolean remember = pendingRemember;
        boolean hadPending = server != null && !server.isEmpty() && username != null && !username.isEmpty();
        clearPendingRemember();
        if (!hadPending) {
            return;
        }
        if (code == 0) {
            if (remember) {
                ClientConfig.rememberLogin(server, username, password);
            } else {
                ClientConfig.forgetRememberedIfMatches(server, username);
            }
        } else if (code == ResultCode.ERR_INVALID_PASSWORD) {
            // Security rule: any invalid-password result clears only the matching saved record,
            // whether or not the box was ticked, so a stale password cannot be retried 3 times.
            ClientConfig.forgetRememberedIfMatches(server, username);
        }
    }

    public static String locale() {
        try {
            net.minecraft.client.resources.Language sel = Minecraft.getInstance().getLanguageManager().getCurrentLanguage();
            return sel == null || sel.getLanguageCode() == null ? "en_us" : I18n.normalize(sel.getLanguageCode());
        } catch (Throwable t) {
            return "en_us";
        }
    }

    public static String text(String key, Object... args) {
        // GUI text never shows the chat prefix or the chat-only GUI button: default-fill those
        // placeholders so chat templates reused by the GUI (e.g. register.successLoginRequired,
        // chat.wait) cannot leak a literal {prefix}/{guiButton}.
        Object[] merged = new Object[(args == null ? 0 : args.length) + 4];
        merged[0] = "prefix";
        merged[1] = "";
        merged[2] = "guiButton";
        merged[3] = "";
        if (args != null && args.length > 0) {
            System.arraycopy(args, 0, merged, 4, args.length);
        }
        return I18n.stripFormatting(TEXT.text(locale(), key, merged));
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
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() == null) {
                return;
            }
            // Raw C2S custom payload with wire = [type] || appFrame (never SimpleChannel.send:
            // Forge 1.14.4 maps message class -> index, which collapses same-class registrations
            // to 0x13 and corrupts the discriminator; see Network's class javadoc).
            byte[] wire = Network.buildWire(type, appFrame);
            PacketBuffer buf = new PacketBuffer(Unpooled.buffer(wire.length));
            buf.writeBytes(wire);
            // 1.14.4: ClientPlayNetHandler#sendPacket + #getNetworkManager (renamed in 1.16).
            mc.getConnection().sendPacket(new CPacketCustomPayload(Network.CHANNEL_ID, buf));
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
            clearPendingRemember();
        }
        // helloSent is connection-scoped and is kept true after an auth success: a same-connection
        // /logout sends a new Challenge on the SAME connection (server keeps s.hello=true and
        // delivers ModeState/OpenGui via pendingPostChallenge), so no second ClientHello is needed.
        // Only a fresh connection (after disconnect -> ClientState.reset() -> helloSent=false)
        // sends ClientHello on its first Challenge.
        if (!helloSent) {
            String loc = locale();
            if (loc.length() > 32) {
                loc = loc.substring(0, 32);
            }
            byte[] hello = ProtocolCodec.clientHello(loc, ClientConfig.preferredUiMode(), UniLoginMod.MOD_VERSION);
            send(Protocol.C2S_CLIENT_HELLO, hello);
            helloSent = true;
        }
        // P1 task-159: a Challenge while AUTHENTICATED is a REAUTH episode (server /logout,
        // /unregister). The old code deliberately kept phase=AUTHENTICATED here; with the
        // first-tick reset fixed this left the client "authenticated" after /logout -> local
        // interaction lock off and onOpenGui returning early. Always enter CHALLENGE_READY
        // (a following ModeState/OpenGui moves on to CHAT_MODE/GUI_OPEN as usual).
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
        // 1.13.2: Minecraft#addScheduledTask, currentScreen + displayGuiScreen.
        try {
            Minecraft.getInstance().addScheduledTask(() -> {
                if (Minecraft.getInstance().currentScreen instanceof UniLoginScreen) {
                    ((UniLoginScreen) Minecraft.getInstance().currentScreen).onServerForm(form);
                } else {
                    Minecraft.getInstance().displayGuiScreen(new UniLoginScreen());
                }
            });
        } catch (Throwable ignored) {
            // no client instance (unit tests / shutdown): phase stays GUI_OPEN
        }
    }

    /**
     * Whether a server OpenGui should be accepted. False when the Challenge was wiped (the P1
     * first-tick-reset bug: challenge == null made every first-connect /login gui a silent no-op).
     * Package-visible for the ClientStateTest regression.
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
        boolean requestResult = rid != 0 && rid == pendingId;
        if (ar.code == 0) {
            if (ar.authMethod >= 1 && ar.authMethod <= 4) {
                // SEC-05: only a real authenticated success (authMethod 1..4) may mutate the saved
                // remember record. A code=0 with an invalid authMethod (0/99/...) must not save/clear.
                if (requestResult) {
                    settlePendingRemember(0);
                } else {
                    clearPendingRemember();
                }
                pendingId = 0;
                pendingToken++;
                errorKey = null;
                phase = Phase.AUTHENTICATED;
                challenge = null;
                // Keep helloSent=true: ClientHello is connection-scoped (server s.hello stays
                // true after authentication). A same-connection /logout reauth Challenge must
                // NOT re-send hello; only ClientState.reset() on disconnect flips it to false.
                helloSent = true;
                remainingAttempts = 0xFF;
                banRemainingMs = 0;
                closeScreen();
                return;
            }
            // Register-only success: switch to LOGIN and wait for the rotated challenge.
            clearPendingRemember();
            pendingId = 0;
            pendingToken++;
            errorKey = null;
            form = Protocol.FORM_LOGIN;
            noticeKey = "unilogin.chat.register.successLoginRequired";
            phase = Phase.CHALLENGE_READY;
            return;
        }
        if (ar.code == ResultCode.ERR_ALREADY_AUTHENTICATED) {
            if (requestResult) {
                settlePendingRemember(ar.code);
            }
            pendingId = 0;
            errorKey = null;
            phase = Phase.AUTHENTICATED;
            challenge = null;
            closeScreen();
            return;
        }
        pendingId = 0;
        pendingToken++;
        if (requestResult) {
            settlePendingRemember(ar.code);
        }
        remainingAttempts = ar.remainingAttempts;
        banRemainingMs = ar.banRemainingMs;
        retryUntil = ar.retryAfterMs > 0 ? System.currentTimeMillis() + ar.retryAfterMs : 0;
        errorKey = ResultCode.errorKey(ar.code);
        if (ar.code == ResultCode.ERR_NOT_REGISTERED) {
            form = Protocol.FORM_REGISTER;
        } else if (ar.code == ResultCode.ERR_ALREADY_REGISTERED) {
            form = Protocol.FORM_LOGIN;
        }
    }

    private static void onKick(Messages.Kick kick) {
        pendingId = 0;
        pendingToken++;
        clearPendingRemember();
        challenge = null;
        helloSent = false;
        phase = Phase.INCOMPATIBLE;
        closeScreen();
    }

    private static void onError(Messages.Error err) {
        if (err.code == ResultCode.ERR_PROTOCOL_VERSION) {
            incompatible();
        } else if (err.code == ResultCode.ERR_ALREADY_AUTHENTICATED) {
            clearPendingRemember();
            phase = Phase.AUTHENTICATED;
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
        pendingId = 0;
        pendingToken++;
        clearPendingRemember();
        challenge = null;
        helloSent = false;
        errorKey = "unilogin.chat.protocolMismatch";
        closeScreen();
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                // 1.14.4: PlayerEntity#sendStatusMessage (renamed displayClientMessage in 1.16).
                mc.player.sendStatusMessage(new net.minecraft.util.text.TextComponentString(text("unilogin.chat.protocolMismatch",
                        "clientVersion", Protocol.VERSION, "serverVersion", "?")), false);
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static void closeScreen() {
        try {
            if (Minecraft.getInstance().currentScreen instanceof UniLoginScreen) {
                Minecraft.getInstance().displayGuiScreen(null);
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
     * GUI submit with an explicit "Remember password" flag. Only LOGIN submissions arm pending
     * remember data; REGISTER submissions clear any pending data and never touch saved records.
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
        // No request is in flight: a new attempt (including one failing local validation) must not
        // leave stale remember-password data from an earlier submission.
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
            if (register) {
                clearPendingRemember();
            } else {
                pendingRemember = remember;
                pendingPassword = password;
                pendingServer = ClientConfig.currentServerKey();
                String rememberUser = ClientConfig.currentUsername();
                pendingUsername = rememberUsernameFor(rememberUser, username);
            }
            pendingId = requestId;
            pendingSince = now;
            final long token = ++pendingToken;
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
        if (requestedMode == Protocol.UI_MODE_CHAT && (pendingId != 0 || phase == Phase.SUBMITTING)) {
            // An AuthSubmit is in flight: switching to CHAT must not clear pendingId/clear the
            // pending remember snapshot. (Switching back to GUI stays allowed.)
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
                // A Challenge may already have been processed while the client player is still
                // null (join in progress). Only reset stale state that has no accepted handshake.
                if (phase != Phase.DISCONNECTED
                        && ClientResetPolicy.shouldResetOnJoin(isAuthenticated(), helloSent, challenge != null)) {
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
                // Defensive: server relocked this connection (e.g. after /logout); onChallenge now
                // already moves to CHALLENGE_READY, this covers any late state setter.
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
