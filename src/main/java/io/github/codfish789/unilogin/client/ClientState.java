package io.github.codfish789.unilogin.client;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.fabric.Network;

import io.netty.buffer.Unpooled;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.resource.language.LanguageDefinition;
import net.minecraft.util.PacketByteBuf;
import net.minecraft.network.packet.c2s.play.CustomPayloadC2SPacket;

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
    public static volatile long retryUntil;
    public static volatile String errorKey;
    public static volatile String noticeKey;
    public static volatile long pendingId;
    public static volatile long pendingSince;
    private static volatile long pendingToken;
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
        errorKey = null;
        noticeKey = null;
        pendingId = 0;
        pendingSince = 0;
        pendingToken++;
        serverTitle = null;
        serverWelcome = null;
    }

    public static String locale() {
        try {
            LanguageDefinition sel = MinecraftClient.getInstance().getLanguageManager().getLanguage();
            return sel == null || sel.getCode() == null ? "en_us" : I18n.normalize(sel.getCode());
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
            MinecraftClient mc = MinecraftClient.getInstance();
            // 1.13.2: MinecraftClient.getNetworkHandler() is player.networkHandler, and mc.player
            // is still null while the client is on the "downloading terrain" screen — a Challenge
            // can arrive before that (the server sends it right after join). Fall back to the
            // handler instance that delivered the payload so the first ClientHello is not lost.
            net.minecraft.client.network.ClientPlayNetworkHandler handler = mc.getNetworkHandler();
            if (handler == null) {
                handler = ClientRuntime.activeHandler();
            }
            if (handler == null) {
                return;
            }
            // Raw C2S custom payload with wire = [type] || appFrame.
            byte[] wire = Network.buildWire(type, appFrame);
            PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer(wire.length));
            buf.writeBytes(wire);
            handler.sendPacket(new CustomPayloadC2SPacket(Network.CHANNEL, buf));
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
        boolean freshEpisode = phase == Phase.AUTHENTICATED || challenge == null;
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
        if (!helloSent) {
            String loc = locale();
            if (loc.length() > 32) {
                loc = loc.substring(0, 32);
            }
            byte[] hello = ProtocolCodec.clientHello(loc, ClientConfig.preferredUiMode(), UniLoginFabric.MOD_VERSION);
            send(Protocol.C2S_CLIENT_HELLO, hello);
            helloSent = true;
            LOG.info("UniLogin client: Challenge received; ClientHello sent (locale={}, uiMode={}, version={})", loc, ClientConfig.preferredUiMode(), UniLoginFabric.MOD_VERSION);
        }
        if (phase != Phase.INCOMPATIBLE) {
            // task-173 real-client probe: after /logout the server re-locks and sends a fresh
            // Challenge while the client is still AUTHENTICATED (freshEpisode above). The old
            // `phase != AUTHENTICATED` guard kept the client AUTHENTICATED, so /logout never
            // re-engaged the local lock / GUI (server locked, client locally "authenticated").
            // A Challenge received while AUTHENTICATED is exactly the REAUTH-after-/logout episode.
            phase = Phase.CHALLENGE_READY;
        }
    }

    private static void onModeState(Messages.ModeState ms) {
        serverMode = ms.mode;
        LOG.info("UniLogin client: ModeState mode={} guiOpen={} remaining={}s", ms.mode, ms.guiOpen, ms.remainingAuthTimeoutSeconds);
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
        if (phase == Phase.AUTHENTICATED || phase == Phase.INCOMPATIBLE || challenge == null) {
            return;
        }
        form = og.form;
        LOG.info("UniLogin client: OpenGui form={} -> showing GuiUniLogin", og.form);
        if (og.remainingAuthTimeoutSeconds > 0) {
            deadline = ClientViewPolicy.adoptOrClampDeadline(deadline, System.currentTimeMillis(),
                    og.remainingAuthTimeoutSeconds);
        }
        phase = Phase.GUI_OPEN;
        // 1.13.2: Minecraft#addScheduledTask, currentScreen + displayGuiScreen.
        MinecraftClient.getInstance().submit(() -> {
            if (MinecraftClient.getInstance().currentScreen instanceof GuiUniLogin) {
                ((GuiUniLogin) MinecraftClient.getInstance().currentScreen).onServerForm(form);
            } else {
                MinecraftClient.getInstance().setScreen(new GuiUniLogin());
            }
        });
    }

    private static void onAuthResult(Messages.AuthResult ar) {
        long rid = ar.requestId;
        // task-173 real-client probe: a CHAT command auth (/register, /login, /l) is submitted with
        // requestId=0 and action=ACTION_LOGIN(1)/ACTION_REGISTER(2) (AuthManager.submitCommandAuth ->
        // submitBusiness(..., 0L, action, ...)). The old proactive guard only accepted action==0, so
        // the AuthResult OK of a successful chat command was ignored: the server authenticated the
        // player (chat "Registration successful") while the client stayed CHALLENGE_READY /
        // locally locked. Accept the command-auth actions too (still rid==0, code==0, authMethod 1..4).
        boolean proactiveOk = rid == 0 && ar.code == 0 && ar.authMethod >= 1 && ar.authMethod <= 4
                && (ar.action == 0 || ar.action == Protocol.ACTION_LOGIN || ar.action == Protocol.ACTION_REGISTER);
        if (rid != 0 && rid != pendingId) {
            return;
        }
        if (rid == 0 && !proactiveOk) {
            return;
        }
        if (ar.code == 0) {
            pendingId = 0;
            pendingToken++;
            errorKey = null;
            if (ar.authMethod >= 1 && ar.authMethod <= 4) {
                LOG.info("UniLogin client: AuthResult OK - authenticated (authMethod={})", ar.authMethod);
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
        errorKey = ResultCode.errorKey(ar.code);
        if (ar.code == ResultCode.ERR_NOT_REGISTERED) {
            form = Protocol.FORM_REGISTER;
        } else if (ar.code == ResultCode.ERR_ALREADY_REGISTERED) {
            form = Protocol.FORM_LOGIN;
        }
    }

    private static void onKick(Messages.Kick kick) {
        LOG.info("UniLogin client: S2C_KICK reason={}", kick.reason);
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
            challenge = null;
            closeScreen();
        } else if (err.code == ResultCode.ERR_BAD_REQUEST && pendingId != 0) {
            pendingId = 0;
            pendingToken++;
        } else if (err.code == ResultCode.ERR_SERVER_BUSY) {
            retryUntil = System.currentTimeMillis() + Math.max(1000L, err.retryAfterMs);
        }
    }

    private static void incompatible() {
        phase = Phase.INCOMPATIBLE;
        pendingId = 0;
        pendingToken++;
        challenge = null;
        helloSent = false;
        errorKey = "unilogin.chat.protocolMismatch";
        closeScreen();
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player != null) {
                // 1.14.4: PlayerEntity#sendStatusMessage (renamed displayClientMessage in 1.16).
                mc.player.sendMessage(new net.minecraft.text.LiteralText(text("unilogin.chat.protocolMismatch",
                        "clientVersion", Protocol.VERSION, "serverVersion", "?")), false);
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static void closeScreen() {
        try {
            if (MinecraftClient.getInstance().currentScreen instanceof GuiUniLogin) {
                MinecraftClient.getInstance().setScreen(null);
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
        if (phase != Phase.CHALLENGE_READY && phase != Phase.GUI_OPEN && phase != Phase.SUBMITTING) {
            return "unilogin.gui.error.submitting";
        }
        if (challenge == null) {
            return "unilogin.gui.error.submitting";
        }
        if (pendingId != 0) {
            return "unilogin.gui.error.submitting";
        }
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
            username = MinecraftClient.getInstance().player == null ? "" : MinecraftClient.getInstance().player.getGameProfile().getName();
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
            phase = Phase.SUBMITTING;
            errorKey = null;
            noticeKey = null;
            send(Protocol.C2S_AUTH_SUBMIT, built.appFrame);
            Arrays.fill(built.aesKey, (byte) 0);
            Arrays.fill(built.plaintext, (byte) 0);
            return null;
        } catch (Throwable t) {
            pendingId = 0;
            return "unilogin.gui.error.submitting";
        } finally {
            Arrays.fill(pw, (byte) 0);
        }
    }

    public static void sendModeSwitch(int requestedMode) {
        if (!helloSent || challenge == null || phase == Phase.AUTHENTICATED || phase == Phase.INCOMPATIBLE) {
            return;
        }
        pendingId = 0;
        pendingToken++;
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
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player == null) {
                if (phase != Phase.DISCONNECTED) {
                    reset();
                }
                return;
            }
            if (pendingId != 0 && System.currentTimeMillis() - pendingSince > 15000L) {
                pendingId = 0;
                pendingToken++;
                errorKey = "unilogin.gui.error.submitting";
                if (phase == Phase.SUBMITTING) {
                    phase = serverMode == Protocol.UI_MODE_CHAT ? Phase.CHAT_MODE : Phase.GUI_OPEN;
                }
            }
            if (phase == Phase.AUTHENTICATED && !helloSent && challenge != null) {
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
