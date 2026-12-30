package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.core.WhitelistRegex;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.ServerKeyNormalizer;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import io.github.codfish789.unilogin.core.protocol.ProtocolCrypto;
import io.github.codfish789.unilogin.core.protocol.WireCodec;
import io.github.codfish789.unilogin.core.security.PasswordPolicy;
import io.github.codfish789.unilogin.fabric.UniLoginFabric;
import io.github.codfish789.unilogin.fabric.UniLoginPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Client-side authentication state machine (optional GUI). The server is authoritative; the
 * client only renders the Challenge policy, builds encrypted AuthSubmit envelopes and reacts to
 * ModeState/OpenGui/AuthResult/Kick. No key or nonce is ever persisted. The optional remember-password
 * record is stored by {@link ClientConfig} (obfuscated) only after a ticked GUI login succeeds; the
 * password of an in-flight GUI login is kept in memory as pending data and cleared on every result,
 * Challenge, reset and disconnect — never logged and never sent outside the encrypted AuthSubmit.
 */
public final class ClientAuthState {
    private ClientAuthState() {
    }

    static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("unilogin", "auth");
    private static final SecureRandom RNG = new SecureRandom();
    private static final String MOD_VERSION = "1.0.0";

    private static PublicKey rsaKey;
    private static byte[] nonce;
    private static String title = "UniLogin";
    private static String welcome = "";
    private static int minLen = 6;
    private static int maxLen = 64;
    private static String whitelistRegex = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
    private static Pattern whitelistPattern;
    private static int challengeTtl = 30;
    private static int authTimeout = 60;
    private static int defaultUiMode = 1;
    private static long challengeDeadline;
    private static long authDeadline;
    private static int remainingAttempts = 3;

    static int mode; // 0 unknown, 1 GUI, 2 CHAT
    static int form = 1;
    static boolean helloSent;
    static boolean authenticated;
    static boolean kickPending;
    static boolean incompatible;
    /**
     * True after this connection accepted a UniLogin Challenge and until it is authenticated / kicked
     * / incompatible / reset. Gates the client-side interaction lock (attack, block breaking, item
     * use, placement, entity interaction): exempt/auto-login/singleplayer sessions never set it, so
     * they are never blocked locally.
     */
    static volatile boolean authPending;
    static volatile boolean suppressAutofill;
    static boolean guiExpected;
    static long pendingRequestId;
    static int pendingAction;
    /**
     * REMEMBER_PASSWORD §3.2: pending GUI LOGIN material (in memory only) captured at submit time
     * and consumed exactly once by the matching AuthResult; cleared on every other terminal path.
     */
    static boolean pendingRemember;
    private static String pendingPassword;
    private static String pendingServer;
    private static String pendingUsername;
    static long pendingSince;
    static long retryAt;
    static String errorKey;
    static Map<String, Object> errorArgs = Map.of();
    static String noticeKey;
    static String noticeArg;
    static long noticeUntil;

    /**
     * Defensive JOIN hook (synchronous from the JOIN callback): a play-packet Challenge may already
     * have been processed when JOIN fires on the render thread (see ClientResetPolicy), so only
     * reset if this connection has no accepted Challenge/hello state yet.
     */
    static void onConnectionJoin() {
        if (ClientResetPolicy.shouldResetOnJoin(authenticated, helloSent, rsaKey != null)) {
            reset();
        } else {
            UniLoginFabric.LOGGER.debug("[UniLogin] client JOIN: keeping accepted Challenge/hello state (helloSent={})",
                    helloSent);
        }
    }

    static void reset() {
        UniLoginFabric.LOGGER.debug("[UniLogin] client reset (before: authenticated={} helloSent={} mode={} form={})",
                authenticated, helloSent, mode, form);
        rsaKey = null;
        nonce = null;
        title = "UniLogin";
        welcome = "";
        minLen = 6;
        maxLen = 64;
        whitelistRegex = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";
        whitelistPattern = null;
        challengeTtl = 30;
        authTimeout = 60;
        defaultUiMode = 1;
        challengeDeadline = 0;
        authDeadline = 0;
        remainingAttempts = 3;
        mode = 0;
        form = 1;
        helloSent = false;
        authenticated = false;
        kickPending = false;
        incompatible = false;
        authPending = false;
        suppressAutofill = false;
        guiExpected = false;
        pendingRequestId = 0;
        pendingAction = 0;
        pendingSince = 0;
        retryAt = 0;
        errorKey = null;
        errorArgs = Map.of();
        noticeKey = null;
        noticeArg = null;
        noticeUntil = 0;
        clearPendingRemember();
    }

    static boolean hasChallenge() {
        return rsaKey != null && nonce != null;
    }

    static int minLen() {
        return minLen;
    }

    static int maxLen() {
        return maxLen;
    }

    static String title() {
        return title;
    }

    static String welcome() {
        return welcome;
    }

    static int remainingAttempts() {
        return remainingAttempts;
    }

    /**
     * Countdown shown in the GUI: overall authentication time left (authDeadline), NOT the rotating
     * Challenge TTL. A rotated Challenge does not restart this timer; ModeState/OpenGui snapshots
     * may only pull it earlier.
     */
    static int remainingSeconds() {
        long dl = authDeadline;
        long sec = (dl - System.currentTimeMillis() + 999) / 1000;
        return (int) Math.max(0, Math.min(3600, sec));
    }

    static boolean isPending() {
        return pendingRequestId != 0;
    }

    /** Drops pending remember material only; the saved client.json record is never touched here. */
    private static void clearPendingRemember() {
        pendingRemember = false;
        pendingPassword = null;
        pendingServer = null;
        pendingUsername = null;
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static void sendWire(Object message) {
        try {
            byte[] wire = WireCodec.encodeWire(message);
            ClientPlayNetworking.send(new UniLoginPayload(wire));
            UniLoginFabric.LOGGER.debug("[UniLogin] client sent {} wireLen={}", message.getClass().getSimpleName(), wire.length);
        } catch (Throwable t) {
            // network failure: GUI remains usable / will be closed on disconnect; never silent.
            UniLoginFabric.LOGGER.warn("[UniLogin] client send failed for {}: {}: {}", message.getClass().getSimpleName(),
                    t.getClass().getName(), String.valueOf(t.getMessage()));
        }
    }

    static void closeGui() {
        Minecraft client = mc();
        if (client == null) {
            return;
        }
        guiExpected = false;
        client.execute(() -> {
            if (client.gui.screen() instanceof LoginScreen screen) {
                screen.forceClose();
            }
        });
    }

    private static void forceCloseAndClearPending() {
        pendingRequestId = 0;
        pendingAction = 0;
        clearPendingRemember();
        closeGui();
    }

    // ------------------------------------------------------------------ inbound (main thread)

    static void handleWire(byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }
        WireCodec.Decoded decoded;
        try {
            decoded = WireCodec.decodeWire(data, ProtocolConstants.MAX_WIRE_ABS);
        } catch (WireCodec.WireException e) {
            UniLoginFabric.LOGGER.debug("[UniLogin] client decode failed kind={} msg={} len={}", e.kind(), e.getMessage(),
                    data.length);
            if (e.kind() == WireCodec.Kind.VERSION_MISMATCH) {
                markIncompatible();
            }
            return;
        }
        Object m = decoded.message();
        UniLoginFabric.LOGGER.debug("[UniLogin] client decoded msg={} authenticated={} helloSent={} mode={}",
                m.getClass().getSimpleName(), authenticated, helloSent, mode);
        if (m instanceof Messages.Challenge ch) {
            onChallenge(ch);
        } else if (m instanceof Messages.ModeState ms) {
            onModeState(ms);
        } else if (m instanceof Messages.OpenGui og) {
            onOpenGui(og);
        } else if (m instanceof Messages.AuthResult ar) {
            onResult(ar);
        } else if (m instanceof Messages.Kick kick) {
            onKick(kick);
        } else if (m instanceof Messages.Error err) {
            onError(err);
        }
    }

    private static void markIncompatible() {
        incompatible = true;
        authPending = false;
        helloSent = false;
        mode = ProtocolConstants.UI_CHAT;
        forceCloseAndClearPending();
        noticeKey = "unilogin.gui.notice.protocolMismatch";
        noticeUntil = System.currentTimeMillis() + 15000L;
    }

    private static void onChallenge(Messages.Challenge ch) {
        ClientResetPolicy.ChallengeDecision decision = ClientResetPolicy.decideChallenge(authenticated, kickPending, incompatible);
        if (decision == ClientResetPolicy.ChallengeDecision.IGNORE) {
            UniLoginFabric.LOGGER.debug("[UniLogin] client Challenge ignored (kickPending={} incompatible={})",
                    kickPending, incompatible);
            return;
        }
        if (decision == ClientResetPolicy.ChallengeDecision.ACCEPT_REAUTH) {
            // Server-initiated re-authentication (/logout, forced relock): a fresh Challenge starts a
            // new unauthenticated episode. Keep helloSent=true so no duplicate ClientHello is sent.
            UniLoginFabric.LOGGER.debug("[UniLogin] client REAUTH Challenge accepted (previous episode authenticated)");
            authenticated = false;
            pendingRequestId = 0;
            pendingAction = 0;
            clearPendingRemember();
            suppressAutofill = true;
            ClientConfig.forgetRememberedIfMatches(currentServerKey(), rememberUsername());
            errorKey = null;
            errorArgs = Map.of();
            noticeKey = null;
            noticeArg = null;
            retryAt = 0;
            form = ProtocolConstants.FORM_LOGIN;
            clearInputRequested = true;
            // New episode: the new Challenge carries the full remaining auth timeout again.
            authDeadline = 0;
            challengeDeadline = 0;
        }
        PublicKey key;
        try {
            key = ProtocolCrypto.parseRsaPublicKey(ch.rsaPublicKeyDer());
        } catch (Exception e) {
            UniLoginFabric.LOGGER.warn("[UniLogin] client Challenge rejected: RSA key parse failed: {}: {}",
                    e.getClass().getSimpleName(), e.getMessage());
            return;
        }
        Pattern p = PasswordPolicy.compileWhitelist(ch.whitelistRegex());
        if (p == null) {
            UniLoginFabric.LOGGER.warn("[UniLogin] client Challenge rejected: invalid or unsafe whitelist regex");
            return;
        }
        if (ch.defaultUiMode() != 1 && ch.defaultUiMode() != 2) {
            UniLoginFabric.LOGGER.warn("[UniLogin] client Challenge rejected: invalid defaultUiMode={}", ch.defaultUiMode());
            return;
        }
        if (ch.minPasswordLength() < 6 || ch.maxPasswordLength() > 128 || ch.minPasswordLength() > ch.maxPasswordLength()) {
            UniLoginFabric.LOGGER.warn("[UniLogin] client Challenge rejected: password length rules min={} max={}",
                    ch.minPasswordLength(), ch.maxPasswordLength());
            return;
        }
        rsaKey = key;
        nonce = ch.nonce();
        defaultUiMode = ch.defaultUiMode();
        challengeTtl = ch.challengeTtlSeconds();
        authTimeout = ch.authTimeoutSeconds();
        title = ch.title();
        welcome = ch.welcome();
        minLen = ch.minPasswordLength();
        maxLen = ch.maxPasswordLength();
        whitelistRegex = ch.whitelistRegex();
        whitelistPattern = p;
        remainingAttempts = ch.remainingAttempts();
        long now = System.currentTimeMillis();
        challengeDeadline = now + challengeTtl * 1000L;
        // Server sends remaining auth seconds here. First Challenge adopts it; rotated Challenges
        // never extend/reset the overall auth deadline (only a smaller snapshot can pull it in).
        authDeadline = ClientViewPolicy.adoptOrClampDeadline(authDeadline, now, authTimeout);
        // New Challenge: any pending submission is superseded (late result is ignored by requestId).
        pendingRequestId = 0;
        pendingAction = 0;
        clearPendingRemember();
        // A UniLogin Challenge is now in force for this connection: lock local world interaction
        // until authentication succeeds (prevents client-side block-breaking prediction ghost holes).
        authPending = true;
        UniLoginFabric.LOGGER.debug("[UniLogin] client Challenge accepted: form={} mode={} helloAlreadySent={}",
                form, mode, helloSent);
        if (!helloSent) {
            sendClientHello();
        }
    }

    private static void sendClientHello() {
        Minecraft client = mc();
        String locale = "en_us";
        try {
            if (client != null && client.options != null && client.options.languageCode != null) {
                locale = I18n.normalizeLocale(client.options.languageCode);
            }
        } catch (Throwable ignored) {
            // default
        }
        if (locale.isEmpty() || locale.length() > 32 || !locale.matches("[a-z0-9_-]+")) {
            locale = "en_us";
        }
        int preferred = 0;
        String remembered = ClientConfig.lastUiMode();
        if (ClientConfig.MODE_GUI.equals(remembered)) {
            preferred = 1;
        } else if (ClientConfig.MODE_CHAT.equals(remembered)) {
            preferred = 2;
        }
        helloSent = true;
        UniLoginFabric.LOGGER.debug("[UniLogin] client sendClientHello locale={} preferred={}", locale, preferred);
        sendWire(new Messages.ClientHello(locale, preferred, MOD_VERSION));
    }

    private static void onModeState(Messages.ModeState ms) {
        if (authenticated || kickPending || incompatible) {
            return;
        }
        // Server-authoritative remaining auth time snapshot: clamp only (never extend).
        authDeadline = ClientViewPolicy.adoptOrClampDeadline(authDeadline, System.currentTimeMillis(),
                ms.remainingAuthTimeoutSeconds());
        mode = ms.mode();
        if (!ms.guiOpen()) {
            guiExpected = false;
            Minecraft client = mc();
            if (client != null) {
                client.execute(() -> {
                    if (client.gui.screen() instanceof LoginScreen screen) {
                        screen.forceClose();
                    }
                });
            }
        }
    }

    private static void onOpenGui(Messages.OpenGui og) {
        if (authenticated || kickPending || incompatible || !helloSent || mode != ProtocolConstants.UI_GUI) {
            return;
        }
        // Sync the countdown with the server's remaining auth timeout (clamp only, never extend).
        authDeadline = ClientViewPolicy.adoptOrClampDeadline(authDeadline, System.currentTimeMillis(),
                og.remainingAuthTimeoutSeconds());
        form = og.form() == ProtocolConstants.FORM_REGISTER ? ProtocolConstants.FORM_REGISTER : ProtocolConstants.FORM_LOGIN;
        guiExpected = true;
        if (og.reason() == ProtocolConstants.OPEN_REASON_COMMAND_LOGIN_GUI) {
            ClientConfig.setLastUiMode(ClientConfig.MODE_GUI);
        } else if (og.reason() == ProtocolConstants.OPEN_REASON_REAUTH) {
            suppressAutofill = true;
            if (form == ProtocolConstants.FORM_REGISTER) {
                ClientConfig.forgetRememberedIfMatches(currentServerKey(), rememberUsername());
            }
        }
        Minecraft client = mc();
        if (client == null) {
            return;
        }
        client.execute(() -> {
            if (authenticated || kickPending) {
                return;
            }
            if (!(client.gui.screen() instanceof LoginScreen)) {
                client.gui.setScreen(new LoginScreen());
            }
        });
    }

    private static void onResult(Messages.AuthResult ar) {
        boolean activeOk = ar.requestId() == 0 && ar.action() == 0 && ar.code() == 0 && ar.authMethod() >= 1 && ar.authMethod() <= 4;
        if (!activeOk) {
            if (pendingRequestId == 0 || ar.requestId() != pendingRequestId) {
                return; // stale result for an older request
            }
        }
        // REMEMBER_PASSWORD §3.2: only a pending GUI LOGIN submission (matching requestId above) may
        // touch the saved record. Auto-login OK (requestId 0/activeOk), register-only results and chat
        // logins (no AuthResult) never save or clear it.
        boolean guiLoginResult = !activeOk && ar.requestId() != 0
                && pendingAction == ProtocolConstants.ACTION_LOGIN;
        boolean remember = pendingRemember;
        String rememberPassword = pendingPassword;
        String rememberServer = pendingServer;
        String rememberUsername = pendingUsername;
        pendingRequestId = 0;
        pendingAction = 0;
        clearPendingRemember();
        if (ar.code() == 0) {
            if (ar.authMethod() >= 1 && ar.authMethod() <= 4) {
                if (guiLoginResult) {
                    if (remember) {
                        ClientConfig.rememberLogin(rememberServer, rememberUsername, rememberPassword);
                    } else {
                        ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername);
                    }
                }
                authenticated = true;
                authPending = false;
                suppressAutofill = false;
                errorKey = null;
                forceCloseAndClearPending();
            } else {
                // registered but not authenticated (autoLoginOnRegister=false)
                form = ProtocolConstants.FORM_LOGIN;
                errorKey = null;
                noticeKey = "unilogin.chat.register.successLoginRequired";
                noticeUntil = System.currentTimeMillis() + 8000L;
                clearInputRequested = true;
            }
            return;
        }
        // Security: never keep auto-filling a password the server just rejected (3 failures -> kick).
        // Only a matching stored record is removed; other servers/accounts and other error codes are
        // left untouched. 1 = ERR_INVALID_PASSWORD.
        if (guiLoginResult && ar.code() == 1) {
            ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername);
        }
        remainingAttempts = ar.remainingAttempts() == 0xFF ? remainingAttempts : ar.remainingAttempts();
        errorKey = errorKeyFor(ar.code());
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("min", minLen);
        args.put("max", maxLen);
        args.put("millis", Math.max(1, ar.retryAfterMs()));
        args.put("minutes", Math.max(1, (ar.banRemainingMs() + 59_999L) / 60_000L));
        // The client never receives registration.maxAccountsPerIp, so {limit} must not be
        // invented here: the GUI maps this error to the numeric-placeholder-free
        // unilogin.gui.error.register_ip_limit key (see ClientViewPolicy.guiErrorKey).
        // Vanilla v2: invalid_password now carries "{attempts} attempts left" - feed the real
        // remaining count so the GUI error row never shows a literal placeholder.
        args.put("attempts", Math.max(0, remainingAttempts));
        errorArgs = args;
        if (ar.retryAfterMs() > 0) {
            retryAt = System.currentTimeMillis() + ar.retryAfterMs();
        }
        if (ar.code() == 2) {
            form = ProtocolConstants.FORM_REGISTER;
        } else if (ar.code() == 3) {
            form = ProtocolConstants.FORM_LOGIN;
        } else if (ar.code() == 20) {
            authenticated = true;
            authPending = false;
            errorKey = null;
            forceCloseAndClearPending();
        }
        clearInputRequested = true;
    }

    /** Set when the screen should clear its password input fields (failure/register-only success). */
    static volatile boolean clearInputRequested;

    static void consumeClearInput() {
        clearInputRequested = false;
    }

    private static void onKick(Messages.Kick kick) {
        kickPending = true;
        authPending = false;
        forceCloseAndClearPending();
    }

    private static void onError(Messages.Error err) {
        if (err.code() == 30) {
            markIncompatible();
        } else if (err.code() == 20) {
            authenticated = true;
            authPending = false;
            forceCloseAndClearPending();
        } else if (err.code() == 18) {
            pendingRequestId = 0;
            pendingAction = 0;
            clearPendingRemember();
            errorKey = "unilogin.error.bad_request";
            errorArgs = Map.of();
        } else if (err.code() == 35) {
            errorKey = "unilogin.error.invalid_state";
            errorArgs = Map.of();
        }
    }

    // ------------------------------------------------------------------ outbound

    static void switchToChat() {
        // An in-flight GUI submit must still resolve: clearing pendingRequestId here would make the
        // matching AuthResult look stale, so a successful login would leave the client
        // unauthenticated (interaction lock on) while the server is already authenticated.
        if (pendingRequestId != 0) {
            return;
        }
        pendingRequestId = 0;
        pendingAction = 0;
        clearPendingRemember();
        mode = ProtocolConstants.UI_CHAT;
        guiExpected = false;
        errorKey = null;
        ClientConfig.setLastUiMode(ClientConfig.MODE_CHAT);
        Minecraft client = mc();
        if (client != null && client.gui.screen() instanceof LoginScreen screen) {
            screen.forceClose();
        }
        if (helloSent) {
            sendWire(new Messages.ModeSwitch(ProtocolConstants.UI_CHAT));
        }
    }

    /**
     * Local pre-check + encrypted submission. Returns true when an AuthSubmit was sent. Local
     * checks are UX only; the server independently validates everything.
     */
    static boolean submit(int action, String password, String confirm) {
        return submit(action, password, confirm, false);
    }

    /**
     * Local pre-check + encrypted submission. Returns true when an AuthSubmit was sent. Local
     * checks are UX only; the server independently validates everything. {@code remember} is the
     * GUI LOGIN form's "Remember password" checkbox state: only a LOGIN submission snapshots
     * remember/password/server/username as pending in-memory data (consumed by the matching
     * AuthResult); nothing is written to disk at submit time and nothing is ever auto-submitted.
     */
    static boolean submit(int action, String password, String confirm, boolean remember) {
        if (authenticated || kickPending || incompatible || !helloSent || rsaKey == null || nonce == null) {
            clearPendingRemember();
            return false;
        }
        long now = System.currentTimeMillis();
        if (now >= authDeadline || now >= challengeDeadline) {
            if (pendingRequestId == 0) {
                clearPendingRemember();
            }
            errorKey = "unilogin.error.nonce_expired";
            errorArgs = Map.of();
            return false;
        }
        if (now < retryAt) {
            if (pendingRequestId == 0) {
                clearPendingRemember();
            }
            errorKey = "unilogin.error.rate_limited";
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("millis", Math.max(1, retryAt - now));
            errorArgs = a;
            return false;
        }
        if (pendingRequestId != 0) {
            return false;
        }
        // Idle local pre-check: a rejected submit must not leave stale pending remember material.
        clearPendingRemember();
        String error = null;
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("min", minLen);
        args.put("max", maxLen);
        if (action == ProtocolConstants.ACTION_LOGIN) {
            if (password == null || password.isEmpty()) {
                error = "unilogin.gui.error.emptyPassword";
            } else if (password.getBytes(StandardCharsets.UTF_8).length > 128) {
                error = "unilogin.error.password_too_long";
            }
        } else {
            if (password == null || password.isEmpty()) {
                error = "unilogin.gui.error.emptyPassword";
            } else if (confirm == null || confirm.isEmpty()) {
                error = "unilogin.gui.error.emptyConfirm";
            } else if (!password.equals(confirm)) {
                error = "unilogin.error.confirm_mismatch";
            } else if (password.length() < minLen) {
                error = "unilogin.error.password_too_short";
            } else if (password.length() > maxLen) {
                error = "unilogin.error.password_too_long";
            } else if (!PasswordPolicy.hardCharsetValid(password)
                    || !WhitelistRegex.matches(whitelistPattern, password)) {
                error = "unilogin.error.password_charset";
            } else if (username() != null && password.equalsIgnoreCase(username())) {
                error = "unilogin.error.password_equals_username";
            }
        }
        if (error != null) {
            errorKey = error;
            errorArgs = args;
            clearInputRequested = true;
            return false;
        }
        String user = username();
        if (user == null || user.isEmpty()) {
            return false;
        }
        try {
            Messages.AuthSubmit submit = ProtocolCrypto.createAuthSubmit(rsaKey, nonce, action, user,
                    password.getBytes(StandardCharsets.UTF_8), RNG);
            byte[] wire = WireCodec.encodeWire(submit);
            if (wire.length > ProtocolConstants.MAX_WIRE_ABS) {
                return false;
            }
            ClientPlayNetworking.send(new UniLoginPayload(wire));
            pendingRequestId = submit.requestId();
            pendingAction = action;
            pendingSince = now;
            if (action == ProtocolConstants.ACTION_LOGIN) {
                // Snapshot server/username/password/checkbox now: the result may arrive after a
                // server or account change, and autofill uses the same server-key/username helpers.
                pendingRemember = remember;
                pendingPassword = password;
                pendingServer = currentServerKey();
                // The record key uses the same session-first helper as autofill; the AuthSubmit
                // protocol identity above stays the player profile (user).
                pendingUsername = rememberUsername();
            } else {
                clearPendingRemember();
            }
            errorKey = null;
            errorArgs = Map.of();
            return true;
        } catch (Throwable t) {
            clearPendingRemember();
            errorKey = "unilogin.error.internal_error";
            errorArgs = Map.of();
            return false;
        }
    }

    static void disconnectButton() {
        Minecraft client = mc();
        if (client == null) {
            return;
        }
        net.minecraft.network.chat.Component reason = Component.literal(ClientLang.t("unilogin.gui.button.disconnect"));
        try {
            if (client.getConnection() != null) {
                client.getConnection().getConnection().disconnect(reason);
            } else {
                client.disconnect(new DisconnectedScreen(null, Component.literal("UniLogin"), reason), false);
            }
        } catch (Throwable t) {
            client.disconnect(new DisconnectedScreen(null, Component.literal("UniLogin"), reason), false);
        }
    }

    static String username() {
        Minecraft client = mc();
        if (client == null || client.player == null) {
            return null;
        }
        try {
            return client.player.getGameProfile().name();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Normalized current-server key for remember-password records: {@code local} for the
     * integrated/singleplayer server, otherwise the lower-cased current server address, or
     * {@code unknown} when no server entry exists. Snapshotted at submit time (and reused for
     * autofill) so the save and autofill keys cannot drift.
     */
    static String currentServerKey() {
        Minecraft client = mc();
        if (client == null) {
            return "unknown";
        }
        try {
            if (client.hasSingleplayerServer()) {
                return "local";
            }
            ServerData data = client.getCurrentServer();
            if (data != null && data.ip != null && !data.ip.trim().isEmpty()) {
                return ServerKeyNormalizer.normalize(data.ip);
            }
            if (client.isLocalServer()) {
                return "local";
            }
        } catch (Throwable ignored) {
            // fall through to unknown
        }
        return "unknown";
    }

    /**
     * Account name for remember-password keys/autofill: the client session/user name first (matching
     * the other families), falling back to the player's profile name if no session user is present.
     */
    static String rememberUsername() {
        try {
            Minecraft client = mc();
            if (client != null && client.getUser() != null && client.getUser().getName() != null
                    && !client.getUser().getName().isEmpty()) {
                return client.getUser().getName();
            }
        } catch (Throwable ignored) {
            // fall through to the player profile name
        }
        return username();
    }

    /** Called from client tick: re-open the login GUI if something closed it while still unauthenticated. */
    static void onClientTick(Minecraft client) {
        if (client == null || client.player == null || authenticated || kickPending || incompatible) {
            return;
        }
        if (isPending() && System.currentTimeMillis() - pendingSince > 15000L) {
            // client-side wait timeout: stop waiting for a lost response; server remains authoritative
            pendingRequestId = 0;
            pendingAction = 0;
            clearPendingRemember();
            errorKey = "unilogin.error.generic";
            errorArgs = Map.of();
            clearInputRequested = true;
        }
        if (guiExpected && mode == ProtocolConstants.UI_GUI && form > 0) {
            Screen cur = client.gui.screen();
            if (cur == null || (!(cur instanceof LoginScreen) && !(cur instanceof DisconnectedScreen))) {
                client.gui.setScreen(new LoginScreen());
            }
        }
    }

    static boolean isAutofillSuppressed() {
        return suppressAutofill;
    }

    /**
     * Clears/suppresses any remembered password for the current server/user when the player sends
     * /logout, /unregister, /changepassword, or /cp locally so stale credentials are not autofilled.
     */
    public static void onLocalAuthCommand(String rawCommand) {
        if (rawCommand == null) {
            return;
        }
        String trimmed = rawCommand.trim();
        if (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return;
        }
        int sp = trimmed.indexOf(' ');
        String cmd = (sp < 0 ? trimmed : trimmed.substring(0, sp)).toLowerCase(Locale.ROOT);
        if ("logout".equals(cmd) || "unregister".equals(cmd)) {
            suppressAutofill = true;
            ClientConfig.forgetRememberedIfMatches(currentServerKey(), rememberUsername());
        } else if ("changepassword".equals(cmd) || "cp".equals(cmd)) {
            ClientConfig.forgetRememberedIfMatches(currentServerKey(), rememberUsername());
        }
    }

    static boolean isProtocolIncompatible() {
        return incompatible;
    }

    /** True while local attack/break/use/place/interact input must be blocked (unauthenticated on a UniLogin server). */
    public static boolean isInteractionLocked() {
        return ClientViewPolicy.interactionLocked(authPending, authenticated, incompatible, kickPending);
    }

    static void markAuthenticated() {
        authenticated = true;
        authPending = false;
        kickPending = false;
        forceCloseAndClearPending();
    }

    static void clearForDisconnect() {
        reset();
    }

    static String errorKeyFor(int code) {
        switch (code) {
            case 1: return "unilogin.error.invalid_password";
            case 2: return "unilogin.error.not_registered";
            case 3: return "unilogin.error.already_registered";
            case 4: return "unilogin.error.password_too_short";
            case 5: return "unilogin.error.password_too_long";
            case 6: return "unilogin.error.password_charset";
            case 7: return "unilogin.error.password_equals_username";
            case 8: return "unilogin.error.password_weak";
            case 9: return "unilogin.error.confirm_mismatch";
            case 10: return "unilogin.error.username_mismatch";
            case 11: return "unilogin.error.rate_limited";
            case 12: return "unilogin.error.in_flight";
            case 13: return "unilogin.error.server_busy";
            case 14: return "unilogin.error.nonce_invalid";
            case 15: return "unilogin.error.nonce_expired";
            case 16: return "unilogin.error.nonce_replayed";
            case 17: return "unilogin.error.decrypt_failed";
            case 18: return "unilogin.error.bad_request";
            case 19: return "unilogin.error.unsupported_action";
            case 20: return "unilogin.error.already_authenticated";
            case 21: return "unilogin.error.register_disabled";
            case 22: return "unilogin.error.register_ip_limit";
            case 23: return "unilogin.error.account_temp_banned";
            case 24: return "unilogin.error.ip_temp_banned";
            case 25: return "unilogin.error.too_many_attempts";
            case 26: return "unilogin.error.idle_timeout";
            case 27: return "unilogin.error.identity_conflict";
            case 28: return "unilogin.error.storage_unavailable";
            case 29: return "unilogin.error.shutting_down";
            case 30: return "unilogin.error.protocol_version";
            case 31: return "unilogin.error.protocol_violation";
            case 32: return "unilogin.error.admin_disconnect";
            case 33: return "unilogin.error.internal_error";
            case 34: return "unilogin.error.unsupported_message";
            case 35: return "unilogin.error.invalid_state";
            case 36: return "unilogin.error.preauth_denied";
            case 37: return "unilogin.error.restore_failed";
            default: return "unilogin.error.generic";
        }
    }
}
