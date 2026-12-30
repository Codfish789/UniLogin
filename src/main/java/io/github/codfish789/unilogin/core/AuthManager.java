package io.github.codfish789.unilogin.core;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.LogoutReason;
import io.github.codfish789.unilogin.api.RegistrationTrigger;
import io.github.codfish789.unilogin.api.UniLoginApiException;
import io.github.codfish789.unilogin.api.event.UniLoginAuthFailureEvent;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.AuthLogic.Arrival;
import io.github.codfish789.unilogin.core.AuthLogic.ArrivalPlan;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.crypto.CryptoUtil;
import io.github.codfish789.unilogin.crypto.PasswordHasher;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.NetworkHandler;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.storage.Account;
import io.github.codfish789.unilogin.storage.AccountDao;
import io.github.codfish789.unilogin.storage.Storage;
import io.github.codfish789.unilogin.storage.StorageException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.bossevents.CustomBossEvent;
import net.minecraft.server.bossevents.CustomBossEvents;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Server-side authentication core: per-connection state machine (PROTOCOL.md §6), join resolution
 * (RUNTIME.md §4), bounded crypto/auth pools, tick-driven timers, network dispatch, public API
 * backing, admin/self-service operations used by commands, and logout/re-lock handling.
 *
 * <p>All session state is mutated on the server main thread only (worker results are applied via
 * {@code server.execute}). No {@code ServerPlayer} reference is stored in a session.</p>
 */
public final class AuthManager implements ApiBridge.Backend {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final int LEDGER_MAX = 64;

    public enum State {
        UNAUTHENTICATED, AUTHENTICATING, AUTHENTICATED, EXEMPT, CLOSED
    }

    public static final class NonceEntry {
        public long expiresAt;
        public boolean consumed;

        NonceEntry(long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    /** Per-online-player authentication state. */
    public static final class Session {
        public final UUID uuid;
        public String username;
        public String usernameLower;
        public String offlineUuid;
        public boolean offlineArrival;
        public volatile State state = State.UNAUTHENTICATED;
        public volatile AuthSource apiSource = AuthSource.UNKNOWN;
        public String locale = "en_us";
        public int form = Protocol.FORM_LOGIN;
        public boolean setPasswordOnly;
        public boolean hello;
        public boolean clientCompatible;
        public boolean incompatible;
        public boolean challengeSent;
        public int mode = 0;
        public boolean strongPremium;
        public boolean migration;
        public boolean migrationToPremium;
        public boolean rename;
        public boolean upgradeToPremium;
        public Long accountId;
        private long authenticatedSessionEpoch;
        private long authenticatedSessionExpiry;
        public boolean autoProvision;
        public String lastClientVersion = "";

        KeyPair rsaKeyPair;
        byte[] rsaPublicKeyDer;
        boolean rsaPending;
        byte[] currentNonce;
        final LinkedHashMap<String, NonceEntry> nonceLedger = new LinkedHashMap<>();
        long challengeExpiresAt;
        long authDeadline;
        int remainingAttempts;
        int violations;
        long lastAcceptedAt;
        boolean inFlight;
        long attemptToken;
        long pendingRequestId;
        int pendingAction;
        int authEpoch;
        long episodeStart;
        int graceStartTick = -1;
        boolean graceDelivered;
        boolean deadlineActive;
        long nextReminderAt;
        /** Next periodic chat reminder for forced-CHAT servers (independent of title refresh). */
        long nextChatReminderAt;
        /** Per-connection: forced-CHAT serverAnnouncement already sent with the first guide. */
        boolean chatAnnouncementSent;
        long lastGuiOpenAt;
        long lastFrameAt;
        boolean authenticatedOnce;
        public boolean restoreRowPresent;
        public boolean restoreBlocked;
        // UX standard §3 (2026-12-25): persistent title + command-only subtitle + actionbar state.
        boolean titleShown;
        int titleForm = -1;
        int titleSeconds = -1;
        int titleAttempts = -1;
        boolean suppressNextChatGuide;
        // UX standard §5: void-isolation episode state (anchor/gamemode owned by Protection).
        boolean isolationVoidActive;
    /** Reentrancy guard for Protection.restoreFromVoid (hardening 2.1). */
    boolean isolationRestoring;
        String isolationReturnDim;
        double isolationReturnX;
        double isolationReturnY;
        double isolationReturnZ;
        float isolationReturnYaw;
        float isolationReturnPitch;
        net.minecraft.world.level.GameType isolationReturnGameType;
        /** task-94: void entry failed -> lockdown fallback; locked-info filters must not apply. */
        boolean isolationVoidFailed;
        /** task-94: true while intentionally sending player-list resync/hide/clear packets. */
        boolean isolationListSyncBypass;
        Arrival arrival;

        Session(UUID uuid) {
            this.uuid = uuid;
        }
    }

    /** Arms the overall auth deadline for the async arrival-resolution window (before a Challenge exists). */
    public static void armJoinDeadline(Session s, long now, int timeoutSeconds) {
        s.deadlineActive = true;
        s.authDeadline = DeadlinePolicy.arm(now, timeoutSeconds);
    }

    /** True only when the episode deadline is armed and has elapsed (never for a fresh session with deadline 0). */
    public static boolean deadlineReached(Session s, long now) {
        return DeadlinePolicy.isExpired(s.deadlineActive, s.authDeadline, now);
    }

    private final java.nio.file.Path gameDir;
    private volatile Config cfg;
    private final I18n i18n;
    private final Storage storage;
    private final AuditLog audit;
    private final PendingMigrations pendingMigrations = new PendingMigrations();
    private final Protection protection;
    private final AuthLogic.PreAuthGate preAuthGate = this::dispatchPreAuthBlocking;

    private final ThreadPoolExecutor authPool;
    private final ThreadPoolExecutor cryptoPool;

    private final ConcurrentHashMap<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final IpSessionRevocations ipRevocations = new IpSessionRevocations();
    /**
     * task-79 security: UUIDs whose new connection has been created but has not yet entered void
     * (join->void window). Populated from the ServerGamePacketListenerImpl constructor before the
     * login/world packets are sent, so the outbound filter can drop overworld chunks/entities/
     * position; removed once the episode starts (or on exempt/reject/disconnect/auth).
     */
    private final java.util.Set<UUID> preVoidGates = ConcurrentHashMap.newKeySet();
    private volatile MinecraftServer server;
    private volatile boolean shuttingDown;
    private volatile boolean drainRequested;
    private long tickCount;
    private long nextReconnectAt;
    private long nextMaintenanceAt;
    private long reconnectDelayMs;
    private long lastMaintenanceWarn;

    public AuthManager(java.nio.file.Path gameDir) {
        this.gameDir = gameDir;
        Config loaded = ConfigLoader.loadOrCreate(gameDir, LOG);
        if (!"NONE".equals(loaded.proxyMode)) {
            LOG.error("UniLogin: proxy.mode={} is unsupported. IP sessions, bans and registration limits are disabled.", loaded.proxyMode);
        }
        this.cfg = loaded;
        this.i18n = new I18n(gameDir, loaded);
        this.storage = new Storage(gameDir, loaded);
        this.audit = new AuditLog(gameDir, loaded);
        this.authPool = newPool("UniLogin-Auth-", loaded.effectiveAuthPoolSize(), loaded.authQueueCapacity);
        this.cryptoPool = newPool("UniLogin-Crypto-", loaded.effectiveCryptoPoolSize(), loaded.cryptoQueueCapacity);
        this.protection = new Protection(this);
        this.reconnectDelayMs = loaded.reconnectInitialDelayMs;
        ApiBridge.install(this);
        if (!storage.init()) {
            LOG.error("UniLogin: storage is unavailable; all authentication is fail-closed until storage recovers ({})", storage.lastFailure());
        }
    }

    private static ThreadPoolExecutor newPool(String prefix, int size, int queueCapacity) {
        AtomicInteger counter = new AtomicInteger();
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, prefix + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        ThreadPoolExecutor ex = new ThreadPoolExecutor(size, size, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity), tf, new ThreadPoolExecutor.AbortPolicy());
        ex.allowCoreThreadTimeOut(true);
        return ex;
    }

    // ------------------------------------------------------------------ accessors

    public Config config() {
        return cfg;
    }

    public I18n i18n() {
        return i18n;
    }

    public Storage storage() {
        return storage;
    }

    public AuditLog audit() {
        return audit;
    }

    public Protection protection() {
        return protection;
    }

    public PendingMigrations pendingMigrations() {
        return pendingMigrations;
    }

    public MinecraftServer server() {
        return server;
    }

    public void attachServer(MinecraftServer server) {
        this.server = server;
    }

    public java.nio.file.Path gameDir() {
        return gameDir;
    }

    public boolean isShuttingDown() {
        return shuttingDown;
    }

    public Session session(UUID uuid) {
        return sessions.get(uuid);
    }

    public java.util.Collection<Session> sessions() {
        return sessions.values();
    }

    /** Whether this online player is currently locked (unauthenticated or verifying). */
    public boolean isLocked(UUID uuid) {
        Session s = sessions.get(uuid);
        return s != null && (s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING);
    }

    /** M-08: true when the entity is a Forge/NeoForge FakePlayer (must never be locked or enrolled). */
    public static boolean isFakePlayer(net.minecraft.world.entity.Entity entity) {
        return entity instanceof net.minecraftforge.common.util.FakePlayer;
    }

    public boolean isLockedPlayer(ServerPlayer player) {
        return player != null && !isFakePlayer(player) && isLocked(player.getUUID());
    }

    private ServerPlayer player(UUID uuid) {
        MinecraftServer s = server;
        return s == null ? null : s.getPlayerList().getPlayer(uuid);
    }

    /** Player lookup for the protection module (never stored in a session). */
    public ServerPlayer playerOf(UUID uuid) {
        return player(uuid);
    }

    public void sendKickPacketPublic(Session s, int reason, long banRemainingMs) {
        sendKickPacket(s, reason, banRemainingMs);
    }

    public void disconnectPublic(Session s, String kickKey, Map<String, String> params) {
        disconnect(s, kickKey, params);
    }

    public void sendGuidePublic(Session s, String key) {
        sendGuide(s, key);
    }

    public void sendChatPublic(Session s, String key, Map<String, String> params) {
        sendChat(s, key, params);
    }

    /** Formats an error key for a protocol result code (used by chat-command feedback). */
    public static String errorKeyFor(int code) {
        switch (code) {
            case Protocol.ERR_INVALID_PASSWORD: return "unilogin.error.invalid_password";
            case Protocol.ERR_NOT_REGISTERED: return "unilogin.error.not_registered";
            case Protocol.ERR_ALREADY_REGISTERED: return "unilogin.error.already_registered";
            case Protocol.ERR_PASSWORD_TOO_SHORT: return "unilogin.error.password_too_short";
            case Protocol.ERR_PASSWORD_TOO_LONG: return "unilogin.error.password_too_long";
            case Protocol.ERR_PASSWORD_CHARSET: return "unilogin.error.password_charset";
            case Protocol.ERR_PASSWORD_EQUALS_USERNAME: return "unilogin.error.password_equals_username";
            case Protocol.ERR_PASSWORD_WEAK: return "unilogin.error.password_weak";
            case Protocol.ERR_CONFIRM_MISMATCH: return "unilogin.error.confirm_mismatch";
            case Protocol.ERR_USERNAME_MISMATCH: return "unilogin.error.username_mismatch";
            case Protocol.ERR_RATE_LIMITED: return "unilogin.error.rate_limited";
            case Protocol.ERR_REQUEST_IN_FLIGHT: return "unilogin.error.in_flight";
            case Protocol.ERR_SERVER_BUSY: return "unilogin.error.server_busy";
            case Protocol.ERR_NONCE_INVALID: return "unilogin.error.nonce_invalid";
            case Protocol.ERR_NONCE_EXPIRED: return "unilogin.error.nonce_expired";
            case Protocol.ERR_NONCE_REPLAYED: return "unilogin.error.nonce_replayed";
            case Protocol.ERR_DECRYPT_FAILED: return "unilogin.error.decrypt_failed";
            case Protocol.ERR_BAD_REQUEST: return "unilogin.error.bad_request";
            case Protocol.ERR_UNSUPPORTED_ACTION: return "unilogin.error.unsupported_action";
            case Protocol.ERR_ALREADY_AUTHENTICATED: return "unilogin.error.already_authenticated";
            case Protocol.ERR_REGISTER_DISABLED: return "unilogin.error.register_disabled";
            case Protocol.ERR_REGISTER_IP_LIMIT: return "unilogin.error.register_ip_limit";
            case Protocol.ERR_ACCOUNT_TEMP_BANNED: return "unilogin.error.account_temp_banned";
            case Protocol.ERR_IP_TEMP_BANNED: return "unilogin.error.ip_temp_banned";
            case Protocol.ERR_TOO_MANY_ATTEMPTS: return "unilogin.error.too_many_attempts";
            case Protocol.ERR_IDLE_TIMEOUT: return "unilogin.error.idle_timeout";
            case Protocol.ERR_IDENTITY_CONFLICT: return "unilogin.error.identity_conflict";
            case Protocol.ERR_STORAGE_UNAVAILABLE: return "unilogin.error.storage_unavailable";
            case Protocol.ERR_SHUTTING_DOWN: return "unilogin.error.shutting_down";
            case Protocol.ERR_PROTOCOL_VERSION: return "unilogin.error.protocol_version";
            case Protocol.ERR_PROTOCOL_VIOLATION: return "unilogin.error.protocol_violation";
            case Protocol.ERR_ADMIN_DISCONNECT: return "unilogin.error.admin_disconnect";
            case Protocol.ERR_INTERNAL: return "unilogin.error.internal_error";
            case Protocol.ERR_UNSUPPORTED_MESSAGE: return "unilogin.error.unsupported_message";
            case Protocol.ERR_INVALID_STATE: return "unilogin.error.invalid_state";
            case Protocol.ERR_PREAUTH_DENIED: return "unilogin.error.preauth_denied";
            case Protocol.ERR_RESTORE_FAILED: return "unilogin.error.restore_failed";
            default: return "unilogin.error.generic";
        }
    }

    private Map<String, String> errorParams(Session s, long retryOrBanMs) {
        Map<String, String> m = new java.util.HashMap<>();
        m.put("min", Integer.toString(cfg.minPasswordLength));
        m.put("max", Integer.toString(cfg.maxPasswordLength));
        m.put("limit", Integer.toString(cfg.maxAccountsPerIp));
        long millis = retryOrBanMs > 0 ? retryOrBanMs : 0L;
        m.put("millis", Long.toString(Math.max(1L, millis)));
        m.put("minutes", Long.toString(Math.max(1L, (millis + 59_999L) / 60_000L)));
        m.put("attempts", Integer.toString(Math.max(0, s.remainingAttempts)));
        m.put("seconds", Integer.toString(remainingTimeoutSeconds(s)));
        return m;
    }

    private void replyCode(Session s, int code, long retryOrBanMs) {
        Map<String, String> p = errorParams(s, retryOrBanMs);
        if (code == Protocol.ERR_PASSWORD_TOO_SHORT) {
            p.put("min", Integer.toString(cfg.minPasswordLength));
        } else if (code == Protocol.ERR_PASSWORD_TOO_LONG) {
            p.put("max", Integer.toString(cfg.maxPasswordLength));
        }
        sendChat(s, errorKeyFor(code), p);
    }

    /** `/login gui` and `/unilogin gui`: request the server to reopen the GUI (RUNTIME §10.3). */
    public void requestGuiFromCommand(ServerPlayer player) {
        Session s = sessions.get(player.getUUID());
        if (s == null) {
            return;
        }
        if (LoginModePolicy.commandGuiDisabled(cfg.loginMode)) {
            // Forced CHAT: both /login gui and /unilogin gui share this helper. Never open the GUI.
            sendChat(s, "unilogin.cmd.gui.disabled", java.util.Collections.emptyMap());
            return;
        }
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            sendChat(s, "unilogin.cmd.gui.alreadyAuthenticated", java.util.Collections.emptyMap());
            return;
        }
        if (!s.hello || !s.clientCompatible) {
            sendChat(s, "unilogin.cmd.gui.unavailable", java.util.Collections.emptyMap());
            return;
        }
        long now = System.currentTimeMillis();
        if (cfg.guiReopenCooldownMs > 0 && s.lastGuiOpenAt > 0 && now < s.lastGuiOpenAt + cfg.guiReopenCooldownMs) {
            replyCode(s, Protocol.ERR_RATE_LIMITED, s.lastGuiOpenAt + cfg.guiReopenCooldownMs - now);
            return;
        }
        if (s.state == State.AUTHENTICATING || s.inFlight) {
            // GUI may be reopened while a verification is in flight; the client disables submit while pending.
            if (s.rsaKeyPair == null) {
                replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
                return;
            }
            s.mode = Protocol.MODE_GUI;
            sendModeState(s, Protocol.MODE_GUI, 1, 3);
            sendOpenGui(s, s.form, 1);
            s.nextReminderAt = 0;
            return;
        }
        if (s.rsaKeyPair == null || s.currentNonce == null) {
            if (s.rsaKeyPair == null) {
                replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
                return;
            }
            issueChallenge(s, false);
        } else if (now >= s.challengeExpiresAt) {
            issueChallenge(s, true);
        }
        s.mode = Protocol.MODE_GUI;
        sendModeState(s, Protocol.MODE_GUI, 1, 3);
        sendOpenGui(s, s.form, 1);
        s.nextReminderAt = 0;
    }

    /** `/login &lt;password&gt;` chat command (same in-flight lock/cooldown/business logic as AuthSubmit LOGIN). */
    public void commandLogin(ServerPlayer player, String password) {
        Session s = sessions.get(player.getUUID());
        if (s == null) {
            return;
        }
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            sendChat(s, "unilogin.error.already_authenticated", java.util.Collections.emptyMap());
            return;
        }
        if (s.state == State.AUTHENTICATING || s.inFlight) {
            replyCode(s, Protocol.ERR_REQUEST_IN_FLIGHT, 250);
            return;
        }
        long now = System.currentTimeMillis();
        if (cfg.minSubmitIntervalMs > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + cfg.minSubmitIntervalMs) {
            replyCode(s, Protocol.ERR_RATE_LIMITED, s.lastAcceptedAt + cfg.minSubmitIntervalMs - now);
            return;
        }
        if (submitCommandAuth(s, password, Protocol.ACTION_LOGIN)) {
            sendChat(s, "unilogin.chat.wait", java.util.Collections.emptyMap());
        }
    }

    /** `/register &lt;password&gt; &lt;confirm&gt;` chat command. Confirmation is checked before any submission. */
    public void commandRegister(ServerPlayer player, String password, String confirm) {
        Session s = sessions.get(player.getUUID());
        if (s == null) {
            return;
        }
        if (!password.equals(confirm)) {
            replyCode(s, Protocol.ERR_CONFIRM_MISMATCH, 0);
            return;
        }
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            // PREMIUM_OPTIONAL: an authenticated premium account with no password may bind one via /register.
            if (s.state == State.AUTHENTICATED && s.apiSource == AuthSource.PREMIUM_VERIFIED && s.accountId != null) {
                bindPasswordForAuthenticated(s, password);
            } else {
                sendChat(s, "unilogin.error.already_authenticated", java.util.Collections.emptyMap());
            }
            return;
        }
        if (s.state == State.AUTHENTICATING || s.inFlight) {
            replyCode(s, Protocol.ERR_REQUEST_IN_FLIGHT, 250);
            return;
        }
        long now = System.currentTimeMillis();
        if (cfg.minSubmitIntervalMs > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + cfg.minSubmitIntervalMs) {
            replyCode(s, Protocol.ERR_RATE_LIMITED, s.lastAcceptedAt + cfg.minSubmitIntervalMs - now);
            return;
        }
        if (submitCommandAuth(s, password, Protocol.ACTION_REGISTER)) {
            sendChat(s, "unilogin.chat.wait", java.util.Collections.emptyMap());
        }
    }

    private boolean submitCommandAuth(Session s, String password, int action) {
        final long now = System.currentTimeMillis();
        s.inFlight = true;
        s.state = State.AUTHENTICATING;
        s.attemptToken++;
        final long token = s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingRequestId = 0;
        s.pendingAction = action;
        final Config cfgSnapshot = cfg;
        final int remainingBefore = s.remainingAttempts;
        final long lastAccepted = s.lastAcceptedAt;
        final Arrival arrival = s.arrival;
        final Messages.AuthPlaintext plain = new Messages.AuthPlaintext();
        plain.username = s.username;
        plain.password = password;
        plain.passwordBytes = password.getBytes(StandardCharsets.UTF_8);
        plain.action = action;
        boolean submitted = submitAuth(() -> {
            AuthLogic.SubmitResult result;
            try {
                result = AuthLogic.processSubmit(storage, cfgSnapshot, pendingMigrations, arrival, preAuthGate, plain, action,
                        remainingBefore, lastAccepted, now);
            } catch (Throwable t) {
                LOG.error("UniLogin: command auth task failed ({})", t.getClass().getSimpleName());
                result = new AuthLogic.SubmitResult();
                result.kind = AuthLogic.SubmitResult.Kind.INTERNAL;
                result.code = Protocol.ERR_INTERNAL;
                result.action = action;
                result.remainingAttemptsAfter = remainingBefore;
            } finally {
                CryptoUtil.wipe(plain.passwordBytes);
            }
            final AuthLogic.SubmitResult fr = result;
            postToMain(() -> applyCommandResult(s, token, action == Protocol.ACTION_REGISTER, fr));
        });
        if (!submitted) {
            s.inFlight = false;
            s.state = State.UNAUTHENTICATED;
            replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
            return false;
        }
        return true;
    }

    /**
     * Hardening spec 1: counted registration failures consume the same per-connection attempt
     * budget as login (s.remainingAttempts). Called once from each FAILURE path (protocol GUI
     * AuthSubmit and chat /register) before the normal error is sent; when the budget reaches 0
     * it sets kick/kickTooMany so the existing "send error first, then KICK(ERR_TOO_MANY_ATTEMPTS
     * = 25, remaining 0) + localized unilogin.kick.tooManyAttempts disconnect + cleanup" path runs.
     */
    private void applyRegisterFailureBudget(Session s, AuthLogic.SubmitResult result) {
        if (result == null || result.action != Protocol.ACTION_REGISTER
                || !AuthLogic.registerFailureCounts(result.code)) {
            return;
        }
        int remaining = AuthLogic.registerFailureRemaining(s.remainingAttempts, result.code);
        s.remainingAttempts = remaining;
        result.remainingAttemptsAfter = remaining;
        if (remaining == 0) {
            result.kick = true;
            result.kickTooMany = true;
        }
    }

    private void applyCommandResult(Session s, long token, boolean register, AuthLogic.SubmitResult result) {
        if (s.state != State.AUTHENTICATING || s.attemptToken != token || sessions.get(s.uuid) != s) {
            return;
        }
        s.inFlight = false;
        s.pendingRequestId = 0;
        s.pendingAction = 0;
        switch (result.kind) {
            case SUCCESS_PASSWORD:
            case REGISTERED_AND_LOGGED_IN: {
                if (result.auditEvent != null) {
                    auditSubmitEvent(s, result);
                }
                if (result.registerEvent) {
                    auditRegisterSelf(s, result.account, result.source);
                }
                s.remainingAttempts = 255;
                RegistrationTrigger trigger = result.registerEvent ? RegistrationTrigger.SELF_REGISTER : null;
                AuthMethod method = result.method == null ? AuthMethod.PASSWORD : result.method;
                finalizeAuthenticated(s, result.account, method, result.source, trigger, null, true);
                return;
            }
            case REGISTERED_ONLY: {
                s.remainingAttempts = cfg.maxFailuresPerConnection;
                s.form = Protocol.FORM_LOGIN;
                s.state = State.UNAUTHENTICATED;
                if (result.registerEvent) {
                    auditRegisterSelf(s, result.account, result.source);
                }
                dispatchRegister(s, result.account, result.source == null ? AuthSource.OFFLINE : result.source, RegistrationTrigger.SELF_REGISTER);
                sendChat(s, "unilogin.chat.register.successLoginRequired", java.util.Collections.emptyMap());
                issueChallenge(s, true);
                if (s.mode == Protocol.MODE_GUI) {
                    sendOpenGui(s, Protocol.FORM_LOGIN, 0);
                }
                return;
            }
            case BUSY:
            case INTERNAL:
            default: {
                s.state = State.UNAUTHENTICATED;
                s.remainingAttempts = result.remainingAttemptsAfter > 0 ? result.remainingAttemptsAfter : s.remainingAttempts;
                replyCode(s, result.kind == AuthLogic.SubmitResult.Kind.BUSY ? Protocol.ERR_SERVER_BUSY
                        : (result.code == 0 ? Protocol.ERR_INTERNAL : result.code), result.kind == AuthLogic.SubmitResult.Kind.BUSY ? 1000 : 0);
                issueChallenge(s, true);
                return;
            }
            case FAILURE:
                break;
        }
        int code = result.code;
        s.remainingAttempts = Math.max(0, Math.min(255, result.remainingAttemptsAfter));
        applyRegisterFailureBudget(s, result);
        if (result.failureReason != null) {
            dispatchAuthFailure(s, result.failureReason, AuthMethod.PASSWORD, result.failedAttempts, result.banRemainingMs);
        }
        if (result.auditEvent != null) {
            auditSubmitEvent(s, result);
        }
        replyCode(s, code, result.banRemainingMs > 0 ? result.banRemainingMs : result.retryAfterMs);
        if (result.kick) {
            int kickReason = result.kickTooMany ? Protocol.ERR_TOO_MANY_ATTEMPTS : code;
            sendKickPacket(s, kickReason, result.banRemainingMs);
            String key;
            Map<String, String> params = new java.util.HashMap<>();
            if (kickReason == Protocol.ERR_ACCOUNT_TEMP_BANNED) {
                key = "unilogin.kick.accountTempBanned";
                params.put("minutes", Long.toString(Math.max(1L, (result.banRemainingMs + 59_999L) / 60_000L)));
            } else if (kickReason == Protocol.ERR_IP_TEMP_BANNED) {
                key = "unilogin.kick.ipTempBanned";
                params.put("minutes", Long.toString(Math.max(1L, (result.banRemainingMs + 59_999L) / 60_000L)));
            } else if (kickReason == Protocol.ERR_TOO_MANY_ATTEMPTS) {
                key = "unilogin.kick.tooManyAttempts";
            } else if (kickReason == Protocol.ERR_IDENTITY_CONFLICT) {
                key = result.failureReason == AuthFailureReason.PREMIUM_BOUND_OFFLINE
                        ? "unilogin.kick.premiumBoundOffline" : "unilogin.kick.identityConflict";
            } else if (kickReason == Protocol.ERR_PREAUTH_DENIED) {
                key = "unilogin.kick.preauthDenied";
            } else if (kickReason == Protocol.ERR_STORAGE_UNAVAILABLE) {
                key = "unilogin.kick.storageUnavailable";
            } else if (kickReason == Protocol.ERR_INTERNAL) {
                key = "unilogin.kick.internalError";
            } else {
                key = "unilogin.kick.generic";
            }
            disconnect(s, key, params);
            cleanupSession(s, true);
            return;
        }
        s.state = State.UNAUTHENTICATED;
        int oldForm = s.form;
        if (result.newForm == Protocol.FORM_REGISTER) {
            s.form = Protocol.FORM_REGISTER;
            s.setPasswordOnly = false;
        } else if (result.newForm == Protocol.FORM_LOGIN) {
            s.form = Protocol.FORM_LOGIN;
        }
        issueChallenge(s, true);
        if (result.newForm != 0 && s.mode == Protocol.MODE_GUI) {
            sendOpenGui(s, s.form, 0);
        } else if (result.newForm == Protocol.FORM_REGISTER && oldForm != Protocol.FORM_REGISTER) {
            sendChatGuide(s, false);
        }
    }

    private void bindPasswordForAuthenticated(Session s, String password) {
        final Config cfgSnapshot = cfg;
        final long accountId = s.accountId == null ? -1 : s.accountId;
        final UUID uuid = s.uuid;
        final String username = s.username;
        final String lower = s.usernameLower;
        boolean submitted = submitAuth(() -> {
            try {
                Account acc = storage.read(c -> AccountDao.findById(c, cfgSnapshot.tablePrefix, accountId, false));
                if (acc == null) {
                    postToMain(() -> sendChat(s, "unilogin.error.generic", java.util.Collections.emptyMap()));
                    return;
                }
                if (acc.hasPassword()) {
                    postToMain(() -> sendChat(s, "unilogin.error.already_authenticated", java.util.Collections.emptyMap()));
                    return;
                }
                int policy = AuthLogic.validateNewPassword(cfgSnapshot, password, username);
                if (policy != 0) {
                    postToMain(() -> replyCode(s, policy, 0));
                    return;
                }
                if (!dispatchPreAuthBlocking(uuid, username, AuthSource.PREMIUM_VERIFIED, AuthMethod.PASSWORD, true)) {
                    postToMain(() -> replyCode(s, Protocol.ERR_PREAUTH_DENIED, 0));
                    return;
                }
                final String hash = PasswordHasher.hash(password, cfgSnapshot.bcryptCost);
                final long now = System.currentTimeMillis();
                storage.write(c -> {
                    Account cur = AccountDao.findById(c, cfgSnapshot.tablePrefix, accountId, storage.useForUpdate());
                    if (cur == null || cur.hasPassword()) {
                        return null;
                    }
                    cur.passwordHash = hash;
                    cur.passwordUpdatedAt = now;
                    cur.sessionIp = null;
                    cur.sessionExpireTime = 0;
                    cur.sessionEpoch = cur.sessionEpoch + 1;
                    cur.updatedAt = now;
                    AccountDao.update(c, cfgSnapshot.tablePrefix, cur);
                    return cur;
                });
                postToMain(() -> {
                    sendChat(s, "unilogin.chat.bindpassword.success", java.util.Collections.emptyMap());
                    Map<String, Object> detail = new java.util.LinkedHashMap<>();
                    detail.put("actorSelf", true);
                    audit.record("PASSWORD_CHANGE", "INFO", s.username, s.uuid.toString(), s.arrival == null ? null : s.arrival.effectiveIp,
                            "self", s.username, null, "SUCCESS", null, detail);
                });
            } catch (Throwable t) {
                LOG.warn("UniLogin: password bind failed ({})", t.getClass().getSimpleName());
                postToMain(() -> sendChat(s, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap()));
            }
        });
        if (!submitted) {
            replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
        }
    }

    /** `/changepassword &lt;old&gt; &lt;new&gt;` (self-service, keeps the current session authenticated). */
    public void commandChangePassword(ServerPlayer player, String oldPassword, String newPassword) {
        Session s = sessions.get(player.getUUID());
        if (s == null) {
            return;
        }
        if (s.state != State.AUTHENTICATED) {
            sendChat(s, "unilogin.error.not_authenticated", java.util.Collections.emptyMap());
            return;
        }
        if (!cfg.changepasswordEnabled) {
            sendChat(s, "unilogin.error.command_not_allowed", java.util.Collections.emptyMap());
            return;
        }
        int policy = AuthLogic.validateNewPassword(cfg, newPassword, s.username);
        if (policy != 0) {
            replyCode(s, policy, 0);
            return;
        }
        final Config cfgSnapshot = cfg;
        final Long accountId = s.accountId;
        final String lower = s.usernameLower;
        final String username = s.username;
        final UUID uuid = s.uuid;
        boolean submitted = submitAuth(() -> {
            try {
                Account acc = storage.read(c -> accountId == null ? null : AccountDao.findById(c, cfgSnapshot.tablePrefix, accountId, false));
                if (acc == null || !acc.hasPassword() || !PasswordHasher.verify(oldPassword, acc.passwordHash)) {
                    postToMain(() -> replyCode(s, Protocol.ERR_INVALID_PASSWORD, 0));
                    return;
                }
                final String oldHash = acc.passwordHash;
                final String newHash = PasswordHasher.hash(newPassword, cfgSnapshot.bcryptCost);
                final long now = System.currentTimeMillis();
                Boolean ok = storage.write(c -> {
                    Account cur = AccountDao.findById(c, cfgSnapshot.tablePrefix, accountId, storage.useForUpdate());
                    if (cur == null || cur.passwordHash == null || !cur.passwordHash.equals(oldHash)) {
                        return false;
                    }
                    cur.passwordHash = newHash;
                    cur.passwordUpdatedAt = now;
                    cur.sessionIp = null;
                    cur.sessionExpireTime = 0;
                    cur.sessionEpoch = cur.sessionEpoch + 1;
                    cur.updatedAt = now;
                    AccountDao.update(c, cfgSnapshot.tablePrefix, cur);
                    return true;
                });
                if (!Boolean.TRUE.equals(ok)) {
                    postToMain(() -> replyCode(s, Protocol.ERR_INVALID_PASSWORD, 0));
                    return;
                }
                postToMain(() -> {
                    Map<String, Object> detail = new java.util.LinkedHashMap<>();
                    detail.put("actorSelf", true);
                    audit.record("PASSWORD_CHANGE", "INFO", s.username, s.uuid.toString(),
                            s.arrival == null ? null : s.arrival.effectiveIp, "self", s.username, null, "SUCCESS", null, detail);
                    sendChat(s, "unilogin.chat.changepassword.success", java.util.Collections.emptyMap());
                });
            } catch (Throwable t) {
                LOG.warn("UniLogin: changepassword failed ({})", t.getClass().getSimpleName());
                postToMain(() -> sendChat(s, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap()));
            }
        });
        if (!submitted) {
            replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
        }
    }

    /** `/logout`: revoke the IP session in storage, then re-lock the connection in place. */
    public void commandLogout(ServerPlayer player) {
        Session s = sessions.get(player.getUUID());
        if (s == null) {
            return;
        }
        if (s.state != State.AUTHENTICATED) {
            sendChat(s, "unilogin.error.not_authenticated", java.util.Collections.emptyMap());
            return;
        }
        if (!cfg.logoutEnabled) {
            sendChat(s, "unilogin.error.command_not_allowed", java.util.Collections.emptyMap());
            return;
        }
        final Config cfgSnapshot = cfg;
        final Long accountId = s.accountId;
        final long epoch = s.authenticatedSessionEpoch;
        if (accountId != null) {
            ipRevocations.revoke(accountId, epoch, s.authenticatedSessionExpiry, System.currentTimeMillis());
        }
        // Close the local session before scheduling JDBC, including when the queue is full.
        relockAfterLogout(s, LogoutReason.COMMAND_LOGOUT, true, false);
        boolean submitted = submitAuth(() -> {
            try {
                final long now = System.currentTimeMillis();
                if (accountId != null) {
                    storage.write(c -> {
                        Account cur = AccountDao.findById(c, cfgSnapshot.tablePrefix, accountId, storage.useForUpdate());
                        if (cur != null) {
                            cur.sessionIp = null;
                            cur.sessionExpireTime = 0;
                            cur.sessionEpoch = cur.sessionEpoch + 1;
                            cur.updatedAt = now;
                            AccountDao.update(c, cfgSnapshot.tablePrefix, cur);
                        }
                        return null;
                    });
                    ipRevocations.committed(accountId, epoch);
                }
                postToMain(() -> {
                    Map<String, Object> detail = new java.util.LinkedHashMap<>();
                    audit.record("LOGOUT", "INFO", s.username, s.uuid.toString(),
                            s.arrival == null ? null : s.arrival.effectiveIp, "COMMAND_LOGOUT", s.username, null, "SUCCESS", null, detail);
                });
            } catch (Throwable t) {
                LOG.error("UniLogin: logout storage failure ({}), local session already locked", t.getClass().getSimpleName());
                postToMain(() -> {
                    if (sessions.get(s.uuid) == s && s.state != State.CLOSED) {
                        sendChat(s, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    }
                });
            }
        });
        if (!submitted) {
            replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
        }
    }

    /** `/unregister &lt;password&gt;` (self-service hard delete; pending_restore rows are preserved). */
    public void commandUnregister(ServerPlayer player, String password) {
        Session s = sessions.get(player.getUUID());
        if (s == null) {
            return;
        }
        if (s.state != State.AUTHENTICATED) {
            sendChat(s, "unilogin.error.not_authenticated", java.util.Collections.emptyMap());
            return;
        }
        if (!cfg.unregisterEnabled) {
            sendChat(s, "unilogin.error.command_not_allowed", java.util.Collections.emptyMap());
            return;
        }
        final Config cfgSnapshot = cfg;
        final Long accountId = s.accountId;
        boolean submitted = submitAuth(() -> {
            try {
                Account acc = storage.read(c -> accountId == null ? null : AccountDao.findById(c, cfgSnapshot.tablePrefix, accountId, false));
                if (acc == null || !acc.hasPassword() || !PasswordHasher.verify(password, acc.passwordHash)) {
                    postToMain(() -> replyCode(s, Protocol.ERR_INVALID_PASSWORD, 0));
                    return;
                }
                storage.write(c -> AccountDao.deleteById(c, cfgSnapshot.tablePrefix, accountId));
                postToMain(() -> {
                    Map<String, Object> detail = new java.util.LinkedHashMap<>();
                    detail.put("self", true);
                    audit.record("LOGOUT", "INFO", s.username, s.uuid.toString(),
                            s.arrival == null ? null : s.arrival.effectiveIp, "SELF_UNREGISTER", s.username, null, "SUCCESS", null, detail);
                    relockAfterLogout(s, LogoutReason.SELF_UNREGISTER, false, false);
                    s.form = Protocol.FORM_REGISTER;
                    s.accountId = null;
                    sendChat(s, "unilogin.chat.unregister.success", java.util.Collections.emptyMap());
                    issueChallenge(s, true);
                });
            } catch (Throwable t) {
                LOG.warn("UniLogin: unregister failed ({})", t.getClass().getSimpleName());
                postToMain(() -> sendChat(s, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap()));
            }
        });
        if (!submitted) {
            replyCode(s, Protocol.ERR_SERVER_BUSY, 1000);
        }
    }

    private static String normLocale(String locale) {
        return locale == null ? "" : locale.toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private boolean validUsername(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) {
            return false;
        }
        if (name.toLowerCase(Locale.ROOT).length() > 32) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ lifecycle / tick

    public void onServerStarting() {
        shuttingDown = false;
        drainRequested = false;
        PasswordLogFilter.install(this::config);
        long now = System.currentTimeMillis();
        nextReconnectAt = now + reconnectDelayMs;
        nextMaintenanceAt = now + cfg.maintenanceIntervalHours * 3_600_000L;
        if (!storage.isAvailable() && storage.attemptReconnect()) {
            LOG.info("UniLogin: storage reconnected at startup");
        }
        try {
            protection.warnIsolationConfig();
        } catch (Throwable t) {
            LOG.warn("UniLogin: isolation config check failed ({})", t.getClass().getSimpleName());
        }
        LOG.info("UniLogin: server core started (protocolVersion={}, apiVersion={}, modVersion=1.0.0, backend={}, schemaVersion=1)",
                Protocol.VERSION, "1.0.0", cfg.storageType);
    }

    /** Called from ServerTickEvent.Post on the server thread. */
    public void tick() {
        MinecraftServer srv = server;
        if (srv == null) {
            return;
        }
        tickCount++;
        long now = System.currentTimeMillis();

        if (!storage.isAvailable() && !storage.isDeterministicFailure() && now >= nextReconnectAt) {
            if (storage.attemptReconnect()) {
                reconnectDelayMs = cfg.reconnectInitialDelayMs;
                LOG.info("UniLogin: storage reconnected; authentication resumed");
            } else {
                reconnectDelayMs = Math.min(Math.max(cfg.reconnectInitialDelayMs, reconnectDelayMs * 2), cfg.reconnectMaxDelayMs);
                nextReconnectAt = now + reconnectDelayMs;
                if (now - lastMaintenanceWarn > 60_000L) {
                    lastMaintenanceWarn = now;
                    LOG.error("UniLogin: storage still unavailable; authentication remains fail-closed");
                }
            }
        }
        if (now >= nextMaintenanceAt) {
            nextMaintenanceAt = now + cfg.maintenanceIntervalHours * 3_600_000L;
            if (storage.isAvailable()) {
                try {
                    int removed = storage.cleanupExpiredIpBans(now, cfg.ipBanWindowSeconds * 1000L);
                    if (removed > 0) {
                        LOG.info("UniLogin: maintenance removed {} expired ip_bans row(s)", removed);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("UniLogin: maintenance task failed ({})", e.getClass().getSimpleName());
                }
            }
        }

        for (Session s : sessions.values()) {
            try {
                tickSession(s, now);
            } catch (Throwable t) {
                LOG.error("UniLogin: tick error for {} ({})", s.username, t.getClass().getSimpleName());
            }
        }
    }

    private void tickSession(Session s, long now) {
        if (s.state == State.CLOSED) {
            return;
        }
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            // Periodic ClientSettings late refresh for language (cheap; every 20 ticks)
            if (tickCount % 20 == 0) {
                refreshLocale(s);
            }
            return;
        }
        if (tickCount % 20 == 0) {
            refreshLocale(s);
        }
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            // Player vanished without logout event: clean up defensively.
            cleanupSession(s, false);
            return;
        }
        if (deadlineReached(s, now)) {
            timeoutSession(s);
            return;
        }
        if (!s.hello && !s.incompatible && s.graceStartTick >= 0 && !s.graceDelivered
                && tickCount - s.graceStartTick >= cfg.noClientGraceTicks) {
            s.graceDelivered = true;
            s.clientCompatible = false;
            if (s.mode == 0 || s.mode == Protocol.MODE_GUI) {
                s.mode = Protocol.MODE_CHAT;
            }
            // task-79: after an explicit /logout relock for no-hello/vanilla clients the single
            // logout line is the guide — never send a second initial guide after the grace delay.
            if (s.suppressNextChatGuide) {
                s.suppressNextChatGuide = false;
            } else {
                sendChatGuide(s, false);
            }
        }
        boolean forcedChat = LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode);
        if (forcedChat) {
            tickForcedChatReminders(s, p, now);
        }
        // task-69/79: immediate actionbar refresh when seconds or real remaining attempts change
        // (wrong password, rotated challenge snapshot) — never wait for the 1s timer.
        if (!s.incompatible && !forcedChat && s.titleShown && s.mode == Protocol.MODE_CHAT && s.state == State.UNAUTHENTICATED
                && ReminderStyle.persistentTitleEnabled(cfg.chatReminderDisplay, cfg.chatReminderIntervalSeconds)) {
            int sec = remainingTimeoutSeconds(s);
            int att = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
            if (sec != s.titleSeconds || att != s.titleAttempts) {
                sendTitleActionbarRefresh(s, p, sec, att);
            }
        }
        // Periodic reminder: persistent title/subtitle/actionbar (default display=title) or one short chat
        // line (display=chat); the first guide is always the single chat message above.
        if (!s.incompatible && !forcedChat && (s.graceDelivered || s.mode == Protocol.MODE_CHAT) && cfg.chatReminderIntervalSeconds > 0
                && s.state == State.UNAUTHENTICATED && s.nextReminderAt > 0 && now >= s.nextReminderAt) {
            sendReminder(s, now);
        }
        // Challenge TTL rotation
        if (s.state == State.UNAUTHENTICATED && s.rsaKeyPair != null && s.currentNonce != null && !s.inFlight
                && now >= s.challengeExpiresAt && now < s.authDeadline) {
            issueChallenge(s, true);
        }
        // RSA generation retry if the crypto pool was temporarily saturated
        if (s.state == State.UNAUTHENTICATED && s.rsaKeyPair == null && !s.rsaPending && s.episodeStart > 0) {
            requestRsa(s, s.authEpoch);
        }
    }

    /** Forced CHAT: title is independent of interval; chat has its own periodic schedule. */
    private void tickForcedChatReminders(Session s, ServerPlayer p, long now) {
        int interval = cfg.chatReminderIntervalSeconds;
        if (cfg.chatLoginShowTitle) {
            int sec = remainingTimeoutSeconds(s);
            int att = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
            if (!s.titleShown || s.titleForm != s.form) {
                sendPersistentTitleStart(s, p);
            } else if (sec != s.titleSeconds || att != s.titleAttempts || now >= s.nextReminderAt) {
                sendTitleActionbarRefresh(s, p, sec, att);
            }
        } else {
            clearTitle(s, p);
            s.nextReminderAt = 0;
        }
        if (cfg.chatLoginShowChat && interval > 0) {
            if (s.nextChatReminderAt > 0 && now >= s.nextChatReminderAt) {
                if (!cfg.chatLoginChatText.isEmpty()) {
                    sendCustomChat(s, cfg.chatLoginChatText);
                } else {
                    sendChat(s, s.form == Protocol.FORM_REGISTER
                            ? "unilogin.chat.guide.reminderRegister" : "unilogin.chat.guide.reminder", reminderParams(s));
                }
                s.nextChatReminderAt = now + interval * 1000L;
            }
        } else {
            s.nextChatReminderAt = 0;
        }
    }

    private void refreshLocale(Session s) {
        if (!cfg.useClientLocale) {
            return;
        }
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        try {
            String lang = p.getLanguage();
            if (lang == null) {
                return;
            }
            String norm = normLocale(lang);
            if (norm.isEmpty() || norm.length() > 32 || !norm.matches("[a-z0-9_]{2,32}") || norm.equals(s.locale)) {
                return;
            }
            s.locale = norm;
            // task-71/79: late ClientSettings (or a language change) refreshes the complete persistent
            // reminder group (title + command subtitle + actionbar) in the new locale; deadline and
            // remaining attempts are untouched and no guide/chat line is re-sent.
            int interval = cfg.chatReminderIntervalSeconds;
            boolean persistent = ClientViewPolicy.persistentTitleEnabled(cfg.chatReminderDisplay, interval);
            boolean reminderOn = ClientViewPolicy.reminderEnabled(interval);
            boolean refresh = ReminderStyle.refreshTitleOnLocaleChange(true, s.state == State.UNAUTHENTICATED,
                    s.mode == Protocol.MODE_CHAT, s.titleShown, persistent, reminderOn);
            if (refresh) {
                sendPersistentTitleStart(s, p);
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    private void scheduleReminder(Session s, long now) {
        if (cfg.chatReminderIntervalSeconds > 0) {
            s.nextReminderAt = now + cfg.chatReminderIntervalSeconds * 1000L;
        } else {
            s.nextReminderAt = 0;
        }
    }

    private void timeoutSession(Session s) {
        if (s.state == State.CLOSED) {
            return;
        }
        int timeoutSecs = cfg.authTimeoutSeconds;
        // Invalidate any in-flight result token before tearing down.
        s.attemptToken++;
        dispatchAuthFailure(s, AuthFailureReason.TIMEOUT, AuthMethod.PASSWORD, 0, 0);
        sendKickPacket(s, Protocol.ERR_IDLE_TIMEOUT, 0);
        if (s.challengeSent) {
            disconnect(s, "unilogin.kick.timeout", Map.of("seconds", Integer.toString(timeoutSecs)));
        } else {
            disconnect(s, "unilogin.kick.timeout", Map.of("seconds", Integer.toString(timeoutSecs)));
        }
        cleanupSession(s, true);
    }

    /** Called from ServerStoppingEvent on the server thread. */
    public void onServerStopping() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        drainRequested = true;
        LOG.info("UniLogin: shutting down; notifying {} locked connection(s)", sessions.size());
        for (Session s : new ArrayList<>(sessions.values())) {
            try {
                if (s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING) {
                    s.attemptToken++;
                    try {
                        ServerPlayer p = player(s.uuid);
                        if (p != null) {
                            protection.restoreFromVoid(s, p);
                        }
                    } catch (Throwable ignored) {
                        // best effort before shutdown persistence
                    }
                    if (s.challengeSent) {
                        sendKickPacket(s, Protocol.ERR_SHUTTING_DOWN, 0);
                    }
                }
            } catch (Throwable ignored) {
                // keep shutting down
            }
        }
        for (Session s : new ArrayList<>(sessions.values())) {
            cleanupSession(s, false);
        }
        sessions.clear();
        try {
            authPool.shutdown();
            cryptoPool.shutdown();
            authPool.awaitTermination(2, TimeUnit.SECONDS);
            cryptoPool.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        authPool.shutdownNow();
        cryptoPool.shutdownNow();
        audit.close();
        storage.close();
        PasswordLogFilter.uninstall();
        ApiBridge.uninstall();
    }

    // ------------------------------------------------------------------ join

    public void onPlayerJoin(ServerPlayer player) {
        if (player == null || isFakePlayer(player)) {
            return;
        }
        try {
            handleJoin(player);
        } catch (Throwable t) {
            LOG.error("UniLogin: join handling failed for {} (fail-closed): {}", player.getGameProfile().getName(), t.getClass().getSimpleName());
            safeDisconnect(player, "unilogin.kick.internalError");
        }
    }

    /** H-03 pure policy helper: delegates to {@link SecurityPolicies#isLoginExempt}. */
    public static boolean isLoginExempt(boolean dedicatedServer, boolean onlineMode, boolean enableInOnlineMode,
                                        boolean lanPublished, boolean lanAuthEnabled, boolean lanHostBypass,
                                        boolean isSingleplayerOwner) {
        return SecurityPolicies.isLoginExempt(dedicatedServer, onlineMode, enableInOnlineMode,
                lanPublished, lanAuthEnabled, lanHostBypass, isSingleplayerOwner);
    }

    /** H-04 & H-05 pure policy helper: delegates to {@link SecurityPolicies#populateArrivalIp}. */
    public static void populateArrivalIp(Arrival a, String ipRaw, Config cfg, boolean viaTrustedProxy) {
        SecurityPolicies.populateArrivalIp(a, ipRaw, cfg, viaTrustedProxy);
    }

    /** RUNTIME §3.6 / H-03: online-mode dormancy and singleplayer/LAN exemptions disable auth as a whole. */
    private boolean isExemptLogin(MinecraftServer srv, GameProfile profile) {
        try {
            boolean dedicated = srv.isDedicatedServer();
            boolean onlineMode = srv.usesAuthentication();
            boolean lanPublished = !dedicated && isLanPublished();
            boolean host = lanPublished && srv.isSingleplayerOwner(profile);
            return isLoginExempt(dedicated, onlineMode, cfg.enableInOnlineMode,
                    lanPublished, cfg.lanAuthEnabled, cfg.lanHostBypass, host);
        } catch (Throwable t) {
            LOG.warn("UniLogin: could not determine server mode ({}); assuming dedicated online-mode settings", t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Pre-Play anti-impersonation gate invoked by the NeoForge Mixin at
     * {@code ServerLoginPacketListenerImpl.handleAcceptedLogin} HEAD, before login success is sent
     * and before NeoForge's {@code PlayerList.getPlayerForLogin} kicks players sharing the incoming
     * UUID (RUNTIME §4.1 #4).
     *
     * <p>Only reads the in-memory session table; never mutates a session, kicks anyone or touches
     * storage. A duplicate (same effective UUID or same case-insensitive username as an online
     * session in any auth state) makes this return true so the caller can refuse the NEW login.
     * Exempt/dormant modes and malformed names return false and fall through to the regular join
     * path, which owns those semantics.</p>
     */
    public boolean preJoinReject(GameProfile profile) {
        MinecraftServer srv = server;
        if (srv == null || profile == null) {
            return false;
        }
        String username = profile.getName();
        if (username == null || username.isEmpty() || !validUsername(username)) {
            return false;
        }
        if (shuttingDown || drainRequested) {
            return false;
        }
        if (isExemptLogin(srv, profile)) {
            return false;
        }
        UUID incoming = LoginGuardLogic.effectiveUuid(profile.getId(), username);
        List<LoginGuardLogic.Candidate> online = new ArrayList<>();
        for (Session s : sessions.values()) {
            online.add(new LoginGuardLogic.Candidate(s.uuid, s.username, s.state != State.CLOSED));
        }
        LoginGuardLogic.Candidate conflict = LoginGuardLogic.findConflict(online, incoming, username);
        if (conflict == null) {
            return false;
        }
        // RUNTIME §8's event enum has no duplicate-login event (ALREADY_ONLINE is not contract-listed
        // for this branch and AuditLog refuses non-enum names), so use a WARN log as the trace.
        LOG.warn("UniLogin: refused duplicate login before Play for {} (conflicts with online session {} [{}])",
                username, conflict.username, conflict.uuid);
        return true;
    }

    private void handleJoin(ServerPlayer player) {
        if (shuttingDown || drainRequested) {
            safeDisconnect(player, "unilogin.kick.shuttingDown");
            return;
        }
        GameProfile profile = player.getGameProfile();
        String username = profile.getName();
        UUID uuid = profile.getId();
        if (username == null || uuid == null || !validUsername(username)) {
            LOG.warn("UniLogin: rejecting connection with invalid username/uuid");
            safeDisconnect(player, "unilogin.kick.generic");
            return;
        }
        String lower = username.toLowerCase(Locale.ROOT);

        boolean dedicated = true;
        boolean onlineMode = false;
        boolean singleplayer = false;
        boolean lanPublished = false;
        try {
            dedicated = server.isDedicatedServer();
            onlineMode = server.usesAuthentication();
            singleplayer = server.isSingleplayer();
            lanPublished = !dedicated && isLanPublished();
        } catch (Throwable t) {
            LOG.warn("UniLogin: could not determine server mode ({}); assuming dedicated online-mode settings", t.getClass().getSimpleName());
        }

        boolean exempt = isExemptLogin(server, profile);
        if (exempt) {
            Session old = sessions.get(uuid);
            if (old != null) {
                cleanupSession(old, true);
            }
            Session s = new Session(uuid);
            s.username = username;
            s.usernameLower = lower;
            s.offlineArrival = false;
            s.state = State.EXEMPT;
            s.apiSource = AuthSource.UNKNOWN;
            s.locale = resolveInitialLocale(player);
            s.authenticatedOnce = true;
            sessions.put(uuid, s);
            if (preVoidGates.remove(uuid)) {
                resyncWorldAfterPreVoidBypass(player);
                resyncMetadataForBypass(player);
            }
            LOG.info("UniLogin: {} joined in EXEMPT state (onlineMode={}, singleplayer={}, lan={})", username, onlineMode, singleplayer, lanPublished);
            return;
        }

        // anti session takeover: never kick/replace an existing online session; reject the new one
        Session existing = sessions.get(uuid);
        if (existing != null && existing.state != State.CLOSED) {
            LOG.warn("UniLogin: rejected duplicate connection for {} (already online)", username);
            safeDisconnect(player, "unilogin.kick.alreadyOnline");
            return;
        }
        for (Session other : sessions.values()) {
            if (other.state != State.CLOSED && lower.equals(other.usernameLower)) {
                LOG.warn("UniLogin: rejected duplicate username connection for {} (case-insensitive collision)", username);
                safeDisconnect(player, "unilogin.kick.alreadyOnline");
                return;
            }
        }

        // effective IP (mode NONE only; forwarded headers are never read)
        String ipRaw = null;
        try {
            ipRaw = player.getIpAddress();
        } catch (Throwable ignored) {
            // ignore
        }

        UUID derived = ApiBridge.offlineUuid(username);
        boolean offlineArrival;
        boolean strong = false;
        boolean onlineForcedStrong = dedicated && onlineMode && cfg.enableInOnlineMode;
        if (onlineForcedStrong) {
            offlineArrival = false;
            strong = true;
        } else {
            offlineArrival = uuid.equals(derived);
        }

        Arrival a = new Arrival();
        a.incomingUuid = uuid;
        a.username = username;
        a.usernameLower = lower;
        a.offlineUuid = derived.toString();
        a.playerKey = uuid.toString();
        a.offlineArrival = offlineArrival;
        a.strongPremium = strong;
        populateArrivalIp(a, ipRaw, cfg, false);
        boolean loopback = IpUtil.normalize(ipRaw) != null && IpUtil.isLoopback(a.effectiveIp);
        if (!a.ipConfirmed && !loopback && IpUtil.normalize(ipRaw) != null) {
            LOG.warn("UniLogin: socket peer is in proxy.trustedProxies while proxy.mode=NONE; IP features disabled for this connection");
        } else if (loopback && lastLoopbackWarn == 0) {
            lastLoopbackWarn = System.currentTimeMillis();
            LOG.warn("UniLogin: loopback connection detected; IP-scoped features (IP ban, IP session, per-IP registration limit) are disabled for loopback connections");
        }
        a.now = System.currentTimeMillis();

        Session s = new Session(uuid);
        s.username = username;
        s.usernameLower = lower;
        s.offlineUuid = a.offlineUuid;
        s.offlineArrival = offlineArrival;
        s.strongPremium = strong;
        s.locale = resolveInitialLocale(player);
        s.arrival = a;
        s.state = State.UNAUTHENTICATED;
        // Arm the overall auth deadline for the async arrival-resolution window too; beginEpisode
        // refreshes it once the episode starts. Otherwise authDeadline=0 would time the player out on
        // the very next tick before any Challenge is sent.
        armJoinDeadline(s, System.currentTimeMillis(), cfg.authTimeoutSeconds);
        sessions.put(uuid, s);

        final ServerPlayer playerRef = player;
        boolean submitted = submitAuth(() -> resolveArrivalAsync(s, playerRef, onlineForcedStrong));
        if (!submitted) {
            LOG.error("UniLogin: auth pool saturated at join for {}; rejecting (fail-closed)", username);
            rejectJoin(s, ArrivalPlanReject.internal(), false);
        }
    }

    private long lastLoopbackWarn;

    private static final class ArrivalPlanReject {
        final String kickKey;
        final AuthFailureReason reason;
        final long banRemainingMs;
        final String auditEvent;
        final String auditAction;

        ArrivalPlanReject(String kickKey, AuthFailureReason reason, long banRemainingMs, String auditEvent, String auditAction) {
            this.kickKey = kickKey;
            this.reason = reason;
            this.banRemainingMs = banRemainingMs;
            this.auditEvent = auditEvent;
            this.auditAction = auditAction;
        }

        static ArrivalPlanReject internal() {
            return new ArrivalPlanReject("unilogin.kick.internalError", AuthFailureReason.INTERNAL_ERROR, 0, null, null);
        }
    }

    private String resolveInitialLocale(ServerPlayer player) {
        if (cfg.useClientLocale) {
            try {
                String lang = player.getLanguage();
                if (lang != null) {
                    String norm = normLocale(lang);
                    if (!norm.isEmpty() && norm.matches("[a-z0-9_]{2,32}")) {
                        return norm;
                    }
                }
            } catch (Throwable ignored) {
                // ignore
            }
        }
        return normLocale(cfg.defaultLocale);
    }

    /** H-03: integrated servers always return isSingleplayer()==true even when open to LAN; call isPublished() directly. */
    private boolean isLanPublished() {
        MinecraftServer s = server;
        if (s == null || s.isDedicatedServer()) {
            return false;
        }
        try {
            return s.isPublished();
        } catch (Throwable t) {
            // An unknown publication state must not exempt remote players.
            return true;
        }
    }

    /** Worker: resolve arrival, auto-login if applicable, then post the next step to the main thread. */
    private void resolveArrivalAsync(Session s, ServerPlayer player, boolean onlineForcedStrong) {
        try {
            Arrival a = s.arrival;
            // A previous connection may have staged a restore before the operator changed modes.
            // Auto-login paths must see it too. Do the existence check off the server thread.
            s.restoreRowPresent = storage.read(c -> io.github.codfish789.unilogin.storage.PendingRestoreDao
                    .exists(c, cfg.tablePrefix, a.playerKey));
            if (!a.offlineArrival && !onlineForcedStrong) {
                boolean hasTextures = false;
                try {
                    hasTextures = player.getGameProfile().getProperties().containsKey("textures");
                } catch (Throwable ignored) {
                    // ignore
                }
                s.strongPremium = PremiumProbe.strongForArrival(cfg, player, a.incomingUuid, a.username, false, hasTextures);
                a.strongPremium = s.strongPremium;
            }
            long now = System.currentTimeMillis();
            a.now = now;

            if (a.offlineArrival) {
                ArrivalPlan ipPlan = AuthLogic.ipSessionPlan(storage, cfg, a);
                if (ipPlan != null) {
                    performAutoIpSession(s, ipPlan, now);
                    return;
                }
            }
            ArrivalPlan plan = AuthLogic.resolve(storage, cfg, a, pendingMigrations);
            switch (plan.kind) {
                case REJECT: {
                    postToMain(() -> rejectJoin(s, plan, false));
                    return;
                }
                case AUTO_PREMIUM: {
                    performAutoPremium(s, plan, now);
                    return;
                }
                case LOCK_LOGIN:
                case LOCK_REGISTER:
                case FIRST_SET_PASSWORD: {
                    postToMain(() -> beginEpisode(s, plan));
                    return;
                }
                default:
                    postToMain(() -> rejectJoin(s, plan, false));
            }
        } catch (Throwable t) {
            LOG.error("UniLogin: arrival resolution error for {} ({}); rejecting", s.username, t.getClass().getSimpleName());
            postToMain(() -> rejectJoin(s, ArrivalPlanReject.internal(), false));
        }
    }

    private void rejectJoin(Session s, ArrivalPlan plan, boolean credentialTrail) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s) {
            return;
        }
        if (plan.auditEvent != null) {
            auditIdentity(s, plan.auditEvent, plan.auditAction, plan.failureReason);
        }
        if (plan.failureReason != null) {
            dispatchAuthFailure(s, plan.failureReason, AuthMethod.PASSWORD, 0, plan.banRemainingMs);
        }
        s.attemptToken++;
        Map<String, String> params = new java.util.HashMap<>();
        params.put("minutes", Long.toString(Math.max(1L, (plan.banRemainingMs + 59_999L) / 60_000L)));
        disconnect(s, plan.kickKey == null ? "unilogin.kick.generic" : plan.kickKey, params);
        cleanupSession(s, true);
    }

    private void rejectJoin(Session s, ArrivalPlanReject plan, boolean credentialTrail) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s) {
            return;
        }
        if (plan.auditEvent != null) {
            auditIdentity(s, plan.auditEvent, plan.auditAction, plan.reason);
        }
        if (plan.reason != null) {
            dispatchAuthFailure(s, plan.reason, AuthMethod.PASSWORD, 0, plan.banRemainingMs);
        }
        Map<String, String> params = new java.util.HashMap<>();
        params.put("minutes", Long.toString(Math.max(1L, (plan.banRemainingMs + 59_999L) / 60_000L)));
        disconnect(s, plan.kickKey, params);
        cleanupSession(s, true);
    }

    private void auditIdentity(Session s, String event, String action, AuthFailureReason reason) {
        Map<String, Object> detail = new java.util.LinkedHashMap<>();
        detail.put("policy", cfg.conflictPolicy);
        detail.put("reasonCategory", action == null ? "conflict" : action);
        audit.record(event, "WARN", s.username, s.uuid.toString(), s.arrival == null ? null : s.arrival.effectiveIp,
                action, s.username, null, "DENIED", reason == null ? null : reason.name(), detail);
    }

    // ------------------------------------------------------------------ episode start / challenge

    private void beginEpisode(Session s, AuthLogic.ArrivalPlan plan) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s) {
            return;
        }
        s.form = plan.form == 0 ? Protocol.FORM_LOGIN : plan.form;
        s.setPasswordOnly = plan.setPasswordOnly;
        s.migration = plan.migration;
        s.migrationToPremium = plan.migrationToPremium;
        s.rename = plan.rename;
        s.upgradeToPremium = plan.upgradeToPremium;
        s.autoProvision = plan.autoProvision;
        if (plan.account != null) {
            s.accountId = plan.account.id;
            s.apiSource = AuthLogic.sourceOf(plan.account);
        }
        s.strongPremium = s.strongPremium || plan.strongPremium;
        long now = System.currentTimeMillis();
        s.authEpoch++;
        s.episodeStart = now;
        s.deadlineActive = true;
        s.authDeadline = now + cfg.authTimeoutSeconds * 1000L;
        s.remainingAttempts = cfg.maxFailuresPerConnection;
        s.inFlight = false;
        s.attemptToken++;
        s.hello = false;
        s.clientCompatible = false;
        s.incompatible = false;
        s.mode = 0;
        s.challengeSent = false;
        s.lastAcceptedAt = 0;
        s.graceStartTick = -1;
        s.graceDelivered = false;
        s.nextReminderAt = 0;
        s.nextChatReminderAt = 0;
        s.isolationVoidFailed = false;
        s.isolationListSyncBypass = false;
        s.lastGuiOpenAt = 0;
        s.pendingRequestId = 0;
        s.pendingAction = 0;
        s.currentNonce = null;
        s.nonceLedger.clear();
        destroyKeys(s);
        s.state = State.UNAUTHENTICATED;
        requestRsa(s, s.authEpoch);
        try {
            protection.onLockStarted(s);
        } catch (Throwable t) {
            s.restoreBlocked = true;
            LOG.error("UniLogin: protection lock start failed for {} ({})", s.username, t.getClass().getSimpleName());
        }
        // task-79: episode started (void entered or lockdown fallback decided); consume pre-void gate.
        preVoidGates.remove(s.uuid);
    }

    private void requestRsa(Session s, int epoch) {
        if (s.rsaPending || s.rsaKeyPair != null || s.state == State.CLOSED) {
            return;
        }
        s.rsaPending = true;
        boolean ok = submitCrypto(() -> {
            KeyPair kp;
            byte[] der;
            try {
                kp = CryptoUtil.generateRsaKeyPair();
                der = CryptoUtil.encodePublicKey(kp.getPublic());
                if (der == null || der.length < 256 || der.length > 512) {
                    throw new IllegalStateException("unexpected RSA public key encoding length");
                }
                CryptoUtil.parseRsaPublicKey(der);
            } catch (Throwable t) {
                LOG.error("UniLogin: RSA key generation failed ({}); retrying", t.getClass().getSimpleName());
                postToMain(() -> {
                    s.rsaPending = false;
                });
                return;
            }
            final KeyPair fkp = kp;
            final byte[] fder = der;
            postToMain(() -> {
                s.rsaPending = false;
                if (s.state != State.UNAUTHENTICATED || s.authEpoch != epoch || sessions.get(s.uuid) != s) {
                    destroyKeys(s);
                    return;
                }
                destroyKeys(s);
                s.rsaKeyPair = fkp;
                s.rsaPublicKeyDer = fder;
                issueChallenge(s, false);
                if (s.hello && s.mode == Protocol.MODE_GUI && s.state == State.UNAUTHENTICATED) {
                    sendModeState(s, Protocol.MODE_GUI, 1,
                            LoginModePolicy.forcedMode(cfg.loginMode) != 0
                                    ? LoginModePolicy.REASON_SERVER_DEFAULT : LoginModePolicy.REASON_CLIENT_HELLO);
                    sendOpenGui(s, s.form, 0);
                } else if (s.hello && s.mode == Protocol.MODE_CHAT && s.state == State.UNAUTHENTICATED) {
                    if (s.suppressNextChatGuide) {
                        s.suppressNextChatGuide = false;
                    } else {
                        sendChatGuide(s, false);
                    }
                }
            });
        });
        if (!ok) {
            s.rsaPending = false;
            // crypto pool saturated: retry from tick; no challenge can be sent yet (fail-closed)
            LOG.warn("UniLogin: crypto pool saturated while generating RSA key for {}; will retry on next tick", s.username);
        }
    }

    private void destroyKeys(Session s) {
        s.rsaPublicKeyDer = null;
        if (s.rsaKeyPair != null) {
            try {
                if (s.rsaKeyPair.getPrivate() instanceof java.security.interfaces.RSAPrivateCrtKey crt) {
                    CryptoUtil.wipe(crt.getPrimeP().toByteArray());
                    CryptoUtil.wipe(crt.getPrimeQ().toByteArray());
                    CryptoUtil.wipe(crt.getPrivateExponent().toByteArray());
                }
            } catch (Throwable ignored) {
                // best effort
            }
            s.rsaKeyPair = null;
        }
        if (s.currentNonce != null) {
            CryptoUtil.wipe(s.currentNonce);
            s.currentNonce = null;
        }
        for (NonceEntry e : s.nonceLedger.values()) {
            e.consumed = true;
        }
        s.nonceLedger.clear();
    }

    /** Issues a new nonce/challenge on the main thread (initial or TTL/retry rotation). */
    private void issueChallenge(Session s, boolean rotation) {
        if (s.state != State.UNAUTHENTICATED || s.rsaKeyPair == null || s.rsaPublicKeyDer == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= s.authDeadline) {
            return;
        }
        // expire the previous active nonce immediately on rotation
        if (s.currentNonce != null) {
            NonceEntry old = s.nonceLedger.get(CryptoUtil.hex(s.currentNonce));
            if (old != null && !old.consumed) {
                old.expiresAt = now;
            }
        }
        byte[] nonce;
        String nk;
        do {
            nonce = CryptoUtil.randomBytes(Protocol.NONCE_LEN);
            nk = CryptoUtil.hex(nonce);
        } while (s.nonceLedger.containsKey(nk));
        long expiresAt = Math.min(now + cfg.challengeTtlMs, s.authDeadline);
        s.nonceLedger.put(nk, new NonceEntry(expiresAt));
        // bound the ledger; keep the newest entries
        Iterator<Map.Entry<String, NonceEntry>> it = s.nonceLedger.entrySet().iterator();
        while (s.nonceLedger.size() > LEDGER_MAX && it.hasNext()) {
            it.next();
            it.remove();
        }
        s.currentNonce = nonce;
        s.challengeExpiresAt = expiresAt;
        s.challengeSent = true;

        Messages.Challenge c = new Messages.Challenge();
        c.nonce = nonce;
        c.rsaPublicKeyDer = s.rsaPublicKeyDer;
        c.defaultUiMode = LoginModePolicy.challengeDefaultMode(cfg.loginMode, cfg.isGuiDefault());
        c.challengeTtlSeconds = (int) clamp((expiresAt - now + 999L) / 1000L, 1, 3600);
        c.authTimeoutSeconds = (int) clamp((s.authDeadline - now + 999L) / 1000L, 1, 3600);
        c.remainingAttempts = Math.max(0, Math.min(255, s.remainingAttempts));
        c.minPasswordLength = cfg.minPasswordLength;
        c.maxPasswordLength = cfg.maxPasswordLength;
        c.whitelistRegex = cfg.whitelistRegex;
        c.title = i18n.titlePlain(s.locale);
        c.welcome = (s.incompatible || LoginModePolicy.serverAnnouncementAllowed(cfg.loginMode, cfg.chatLoginShowChat))
                ? i18n.welcomePlain(s.locale, s.username) : "";
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        NetworkHandler.sendToPlayer(p, Protocol.S2C_AUTH_CHALLENGE, c.encode());
        if (!rotation) {
            s.graceStartTick = (int) tickCount;
            s.graceDelivered = false;
        }
    }

    private static long clamp(long v, long min, long max) {
        return Math.max(min, Math.min(max, v));
    }

    // ------------------------------------------------------------------ auto paths

    private void performAutoPremium(Session s, AuthLogic.ArrivalPlan plan, long now) {
        Arrival a = s.arrival;
        boolean created = plan.autoProvision;
        if (!dispatchPreAuthBlocking(a.incomingUuid, a.username, AuthSource.PREMIUM_VERIFIED, AuthMethod.PREMIUM_AUTO, created)) {
            postToMain(() -> rejectPreAuth(s, AuthMethod.PREMIUM_AUTO));
            return;
        }
        AutoResult res = storage.write(c -> doAutoPremiumWrite(c, a, plan, now));
        Account fallback = res.status == AutoResult.Status.OK || res.banRemainingMs > 0
                ? null : loadFallbackAccount(a);
        postToMain(() -> applyAutoResult(s, res, AuthMethod.PREMIUM_AUTO, fallback));
    }

    private static final class AutoResult {
        enum Status { OK, STALE, FAILED }

        Status status = Status.FAILED;
        Account account;
        boolean created;
        boolean renamed;
        String oldUsername;
        long banRemainingMs;
    }

    private AutoResult doAutoPremiumWrite(java.sql.Connection c, Arrival a, AuthLogic.ArrivalPlan plan, long now) {
        AutoResult out = new AutoResult();
        String pfx = cfg.tablePrefix;
        try {
            if (plan.autoProvision || plan.account == null) {
                if (AccountDao.findByName(c, pfx, a.usernameLower, false) != null) {
                    out.status = AutoResult.Status.STALE;
                    return out;
                }
                if (AccountDao.uuidTakenByOther(c, pfx, a.incomingUuid.toString(), 0)) {
                    out.status = AutoResult.Status.STALE;
                    return out;
                }
                Account na = new Account();
                na.usernameLower = a.usernameLower;
                na.usernameCanonical = a.username;
                na.uuid = a.incomingUuid.toString();
                na.offlineUuid = a.offlineUuid;
                na.authSource = "PREMIUM_VERIFIED";
                na.passwordHash = null;
                na.registerIp = a.effectiveIp;
                na.registerTime = now;
                na.lastLoginTime = now;
                na.lastLoginIp = a.effectiveIp;
                na.passwordUpdatedAt = 0;
                na.sessionEpoch = 1;
                na.updatedAt = now;
                try {
                    na.id = AccountDao.insert(c, pfx, na);
                } catch (java.sql.SQLException e) {
                    if (isUnique(e)) {
                        out.status = AutoResult.Status.STALE;
                        return out;
                    }
                    throw e;
                }
                if (a.playerKey != null) {
                    io.github.codfish789.unilogin.storage.PendingRestoreDao.backfillAccount(c, pfx, a.playerKey, na.id, now);
                }
                out.account = na;
                out.created = true;
                out.status = AutoResult.Status.OK;
                return out;
            }
            boolean forUpdate = storage.useForUpdate();
            Account cur = AccountDao.findById(c, pfx, plan.account.id, forUpdate);
            if (cur == null || cur.isOfflineSource()) {
                out.status = AutoResult.Status.STALE;
                return out;
            }
            if (cur.banUntil > now) {
                out.banRemainingMs = cur.banUntil - now;
                out.status = AutoResult.Status.STALE;
                return out;
            }
            boolean nameMatches = cur.usernameLower.equals(a.usernameLower);
            if (!nameMatches) {
                if (!a.strongPremium || AccountDao.nameTakenByOther(c, pfx, a.usernameLower, cur.id)) {
                    out.status = AutoResult.Status.STALE;
                    return out;
                }
                if (AccountDao.offlineUuidTakenByOther(c, pfx, a.offlineUuid, cur.id)) {
                    out.status = AutoResult.Status.STALE;
                    return out;
                }
                out.oldUsername = cur.usernameCanonical;
                cur.usernameCanonical = a.username;
                cur.usernameLower = a.usernameLower;
                cur.offlineUuid = a.offlineUuid;
                out.renamed = true;
            }
            if (cur.isUnknownSource()) {
                cur.authSource = "PREMIUM_VERIFIED";
            }
            cur.lastLoginTime = now;
            cur.lastLoginIp = a.effectiveIp;
            cur.failedAttempts = 0;
            cur.firstFailTime = 0;
            cur.banUntil = 0;
            cur.sessionIp = null;
            cur.sessionExpireTime = 0;
            cur.sessionEpoch = cur.sessionEpoch + 1;
            cur.updatedAt = now;
            AccountDao.update(c, pfx, cur);
            out.account = cur;
            out.status = AutoResult.Status.OK;
            return out;
        } catch (java.sql.SQLException e) {
            if (isUnique(e)) {
                out.status = AutoResult.Status.STALE;
                return out;
            }
            throw new StorageException("auto premium transaction failed", e);
        }
    }

    private static boolean isUnique(java.sql.SQLException e) {
        String state = e.getSQLState();
        if (state != null && state.startsWith("23")) {
            return true;
        }
        String m = e.getMessage();
        return m != null && (m.toLowerCase(Locale.ROOT).contains("unique") || m.toLowerCase(Locale.ROOT).contains("duplicate entry"));
    }

    private void performAutoIpSession(Session s, AuthLogic.ArrivalPlan plan, long now) {
        Arrival a = s.arrival;
        if (!dispatchPreAuthBlocking(a.incomingUuid, a.username, AuthSource.OFFLINE, AuthMethod.IP_SESSION, false)) {
            postToMain(() -> rejectPreAuth(s, AuthMethod.IP_SESSION));
            return;
        }
        IpWrite w = storage.write(c -> doIpSessionWrite(c, a, plan, now));
        Account fallback = w.status == IpWrite.Status.STALE ? loadFallbackAccount(a) : null;
        postToMain(() -> applyAutoIpResult(s, w, fallback));
    }

    private static final class IpWrite {
        enum Status { OK, STALE, BANNED }

        Status status = Status.STALE;
        Account account;
        long banRemainingMs;
    }

    private IpWrite doIpSessionWrite(java.sql.Connection c, Arrival a, AuthLogic.ArrivalPlan plan, long now) {
        IpWrite out = new IpWrite();
        String pfx = cfg.tablePrefix;
        try {
            Account cur = AccountDao.findById(c, pfx, plan.account.id, storage.useForUpdate());
            now = Math.max(now, System.currentTimeMillis());
            if (cur == null || !cur.isOfflineSource() || cur.sessionEpoch != plan.account.sessionEpoch
                    || ipRevocations.blocks(cur.id, cur.sessionEpoch, now)
                    || cur.sessionIp == null || cur.sessionExpireTime <= now
                    || !cur.sessionIp.equals(a.effectiveIp) || !cfg.ipSessionEnabled || !a.ipSessionAllowed) {
                out.status = IpWrite.Status.STALE;
                return out;
            }
            if (cur.banUntil > now) {
                out.banRemainingMs = cur.banUntil - now;
                out.status = IpWrite.Status.BANNED;
                return out;
            }
            cur.lastLoginTime = now;
            cur.lastLoginIp = a.effectiveIp;
            cur.failedAttempts = 0;
            cur.firstFailTime = 0;
            cur.banUntil = 0;
            cur.sessionIp = a.effectiveIp;
            cur.sessionExpireTime = now + cfg.ipSessionTtlSeconds * 1000L;
            cur.sessionEpoch = cur.sessionEpoch + 1;
            cur.updatedAt = now;
            AccountDao.update(c, pfx, cur);
            out.account = cur;
            out.status = IpWrite.Status.OK;
            return out;
        } catch (java.sql.SQLException e) {
            throw new StorageException("ip session transaction failed", e);
        }
    }

    /** Called on the auth worker before the fallback is dispatched to the game thread. */
    private Account loadFallbackAccount(Arrival arrival) {
        try {
            return storage.read(c -> AccountDao.findByName(c, cfg.tablePrefix, arrival.usernameLower, false));
        } catch (StorageException unavailable) {
            // The password episode reads the account again when credentials are submitted.
            return null;
        }
    }

    private void applyAutoIpResult(Session s, IpWrite w, Account fallbackAccount) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s || s.state != State.UNAUTHENTICATED) {
            return;
        }
        if (w.status == IpWrite.Status.OK) {
            s.remainingAttempts = 255;
            finalizeAuthenticated(s, w.account, AuthMethod.IP_SESSION, AuthSource.OFFLINE, null, null, true);
            return;
        }
        if (w.status == IpWrite.Status.BANNED) {
            dispatchAuthFailure(s, AuthFailureReason.ACCOUNT_TEMP_BANNED, AuthMethod.IP_SESSION, 0, w.banRemainingMs);
            sendKickPacket(s, Protocol.ERR_ACCOUNT_TEMP_BANNED, w.banRemainingMs);
            disconnect(s, "unilogin.kick.accountTempBanned", Map.of("minutes", Long.toString(Math.max(1L, (w.banRemainingMs + 59_999L) / 60_000L))));
            cleanupSession(s, true);
            return;
        }
        // Session no longer valid: fall back to the normal password episode.
        ArrivalPlan fallback = new ArrivalPlan();
        fallback.kind = ArrivalPlan.Kind.LOCK_LOGIN;
        fallback.form = Protocol.FORM_LOGIN;
        fallback.account = fallbackAccount;
        beginEpisode(s, fallback);
    }

    private void applyAutoResult(Session s, AutoResult res, AuthMethod method, Account fallbackAccount) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s || s.state != State.UNAUTHENTICATED) {
            return;
        }
        if (res.status == AutoResult.Status.OK && res.account != null) {
            RegistrationTrigger trigger = res.created ? RegistrationTrigger.PREMIUM_AUTO_PROVISION : null;
            if (res.created) {
                Map<String, Object> detail = new java.util.LinkedHashMap<>();
                detail.put("authSource", "PREMIUM_VERIFIED");
                detail.put("registerIp", res.account.registerIp);
                audit.record("REGISTER", "INFO", "SYSTEM", null, s.arrival == null ? null : s.arrival.effectiveIp,
                        "premium_auto", res.account.usernameCanonical, res.account.uuid, "SUCCESS", null, detail);
            }
            if (res.renamed) {
                Map<String, Object> detail = new java.util.LinkedHashMap<>();
                detail.put("oldUsername", res.oldUsername);
                detail.put("newUsername", res.account.usernameCanonical);
                audit.record("PREMIUM_RENAME", "INFO", "SYSTEM", null, null, "premium_rename",
                        res.account.usernameCanonical, res.account.uuid, "SUCCESS", null, detail);
            }
            s.remainingAttempts = 255;
            finalizeAuthenticated(s, res.account, method, AuthSource.PREMIUM_VERIFIED, trigger, null, true);
            return;
        }
        if (res.status == AutoResult.Status.STALE && res.banRemainingMs > 0) {
            dispatchAuthFailure(s, AuthFailureReason.ACCOUNT_TEMP_BANNED, method, 0, res.banRemainingMs);
            sendKickPacket(s, Protocol.ERR_ACCOUNT_TEMP_BANNED, res.banRemainingMs);
            disconnect(s, "unilogin.kick.accountTempBanned", Map.of("minutes", Long.toString(Math.max(1L, (res.banRemainingMs + 59_999L) / 60_000L))));
            cleanupSession(s, true);
            return;
        }
        // Policy/name state changed between resolve and auto-login: fall back to password episode.
        ArrivalPlan fallback = new ArrivalPlan();
        fallback.kind = ArrivalPlan.Kind.LOCK_LOGIN;
        fallback.form = Protocol.FORM_LOGIN;
        fallback.account = fallbackAccount;
        beginEpisode(s, fallback);
    }

    private void rejectPreAuth(Session s, AuthMethod method) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s) {
            return;
        }
        dispatchAuthFailure(s, AuthFailureReason.PREAUTH_DENIED, method, 0, 0);
        disconnect(s, "unilogin.kick.preauthDenied", java.util.Collections.emptyMap());
        cleanupSession(s, true);
    }

    // ------------------------------------------------------------------ receiving frames

    /** Entry point for a decoded Forge/NeoForge channel message (already on the server main thread). */
    public void onClientFrame(ServerPlayer player, int index, byte[] appFrame, boolean oversized) {
        try {
            Session s = sessions.get(player.getUUID());
            if (s == null || s.state == State.CLOSED) {
                return;
            }
            s.lastFrameAt = System.currentTimeMillis();
            int maxInbound = Math.min(Protocol.HARD_MAX_APPFRAME_BYTES, Math.max(512, cfg.maxInboundMessageBytes));
            if (oversized || appFrame == null || appFrame.length > maxInbound) {
                // Frame exceeded the configured/hard limit: cannot parse fields safely.
                countViolation(s);
                if (s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING) {
                    sendError(s, Protocol.ERR_BAD_REQUEST, 0);
                }
                maybeKickViolation(s);
                return;
            }
            if (s.incompatible) {
                // After a protocol downgrade we ignore all further application frames of this peer.
                return;
            }
            Messages.Header h;
            try {
                h = Messages.inspect(appFrame);
            } catch (Messages.BadFrame bf) {
                countViolation(s);
                maybeKickViolation(s);
                return;
            }
            if (h.version != Protocol.VERSION) {
                // Protocol mismatch: downgrade to chat, never kick a normal player for a version difference.
                s.incompatible = true;
                s.clientCompatible = false;
                s.hello = false;
                s.mode = Protocol.MODE_CHAT;
                s.graceDelivered = true;
                s.nextReminderAt = 0;
                sendError(s, Protocol.ERR_PROTOCOL_VERSION, 0);
                sendChatGuide(s, false);
                return;
            }
            if (h.type != index) {
                countViolation(s);
                maybeKickViolation(s);
                return;
            }
            switch (index) {
                case Protocol.C2S_CLIENT_HELLO:
                    handleClientHello(s, appFrame);
                    break;
                case Protocol.C2S_MODE_SWITCH:
                    handleModeSwitch(s, appFrame);
                    break;
                case Protocol.C2S_AUTH_SUBMIT:
                    handleAuthSubmit(s, appFrame);
                    break;
                default:
                    // Registered S2C message type received from a client: direction violation.
                    countViolation(s);
                    maybeKickViolation(s);
                    break;
            }
        } catch (Throwable t) {
            LOG.error("UniLogin: unexpected error while handling client frame (index=0x{}) for {}: {}",
                    Integer.toHexString(index), player.getGameProfile().getName(), t.getClass().getSimpleName());
            Session s = sessions.get(player.getUUID());
            if (s != null) {
                countViolation(s);
                maybeKickViolation(s);
            }
        }
    }

    private void countViolation(Session s) {
        s.violations++;
        if (cfg.debug) {
            LOG.info("UniLogin: protocol violation {}/{} for {}", s.violations, Protocol.MAX_VIOLATIONS, s.username);
        }
    }

    private void maybeKickViolation(Session s) {
        if (s.violations >= Protocol.MAX_VIOLATIONS) {
            sendKickPacket(s, Protocol.ERR_PROTOCOL_VIOLATION, 0);
            disconnect(s, "unilogin.kick.generic", java.util.Collections.emptyMap());
            cleanupSession(s, true);
        }
    }

    private void sendError(Session s, int code, long retryAfterMs) {
        if (!Protocol.isErrorCode(code)) {
            return;
        }
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        Messages.ErrorMessage e = new Messages.ErrorMessage();
        e.code = code;
        e.serverProtocolVersion = Protocol.VERSION;
        e.retryAfterMs = clamp(retryAfterMs, 0, 5000);
        NetworkHandler.sendToPlayer(p, Protocol.S2C_ERROR, e.encode());
    }

    private void sendAuthResult(Session s, int action, long requestId, int code, int remaining, long retryAfter,
                                long banRemainingMs, int authMethod) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        Messages.AuthResult r = new Messages.AuthResult();
        r.action = action;
        r.requestId = requestId;
        r.code = code;
        r.remainingAttempts = Math.max(0, Math.min(255, remaining));
        r.retryAfterMs = clamp(retryAfter, 0, 5000);
        r.banRemainingMs = Math.max(0, banRemainingMs);
        r.authMethod = authMethod;
        try {
            NetworkHandler.sendToPlayer(p, Protocol.S2C_AUTH_RESULT, r.encode());
        } catch (IllegalArgumentException ex) {
            LOG.error("UniLogin: refused to send invalid AuthResult (code={}, action={}, authMethod={})", code, action, authMethod);
        }
    }

    private void sendModeState(Session s, int mode, int guiOpen, int reason) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        Messages.ModeState m = new Messages.ModeState();
        m.mode = mode;
        m.guiOpen = guiOpen;
        m.reason = reason;
        m.remainingAuthTimeoutSeconds = remainingTimeoutSeconds(s);
        NetworkHandler.sendToPlayer(p, Protocol.S2C_MODE_STATE, m.encode());
    }

    private void sendOpenGui(Session s, int form, int reason) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        // UX standard §3: opening the GUI clears any persistent title/subtitle reminder.
        clearTitle(s, p);
        s.nextReminderAt = 0;
        s.nextChatReminderAt = 0;
        int remaining = Math.max(1, remainingTimeoutSeconds(s));
        Messages.OpenGui g = new Messages.OpenGui();
        g.form = form;
        g.remainingAuthTimeoutSeconds = remaining;
        g.reason = reason;
        NetworkHandler.sendToPlayer(p, Protocol.S2C_OPEN_GUI, g.encode());
        s.lastGuiOpenAt = System.currentTimeMillis();
    }

    private int remainingTimeoutSeconds(Session s) {
        long now = System.currentTimeMillis();
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            return 0;
        }
        return (int) clamp((s.authDeadline - now + 999L) / 1000L, 1, 3600);
    }

    private void sendKickPacket(Session s, int reason, long banRemainingMs) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        if (!Protocol.isKickReason(reason)) {
            return;
        }
        try {
            Messages.Kick k = new Messages.Kick();
            k.reason = reason;
            k.banRemainingMs = banRemainingMs;
            NetworkHandler.sendToPlayer(p, Protocol.S2C_KICK, k.encode());
        } catch (IllegalArgumentException e) {
            LOG.error("UniLogin: refused to send invalid Kick (reason={}, banRemainingMs={})", reason, banRemainingMs);
        }
    }

    private void sendChat(Session s, String key, Map<String, String> params) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        try {
            Map<String, String> all = params == null ? new java.util.HashMap<>() : new java.util.HashMap<>(params);
            // Vanilla UI style v2: invalid_password now includes "{attempts} attempts left"; secondary
            // flows (changepassword/bindpassword/unregister wrong password) call sendChat without that
            // arg -> fill it from the session's real remaining count so a literal placeholder never leaks.
            if (i18n.template(s.locale, key).contains("{attempts}") && !all.containsKey("attempts")) {
                all.put("attempts", Integer.toString(ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts)));
            }
            // Vanilla UI style v2: every in-game chat/system feedback line starts with the existing
            // vanilla legacy prefix; messages whose template lacks {prefix} (e.g. invalid_password)
            // get it here; existing-prefixed lines are not duplicated; clickable markers untouched.
            String colored = I18n.withChatPrefix(i18n.colored(s.locale, key, all));
            p.sendSystemMessage(McText.renderColored(i18n, s.locale, colored));
        } catch (Throwable t) {
            LOG.warn("UniLogin: failed to send chat message to {} ({})", s.username, t.getClass().getSimpleName());
        }
    }

    private void sendGuide(Session s, String key) {
        Map<String, String> params = new java.util.HashMap<>();
        params.put("guiButton", guideButton(s));
        params.put("seconds", Integer.toString(remainingTimeoutSeconds(s)));
        params.put("attempts", Integer.toString(Math.max(0, s.remainingAttempts)));
        params.put("min", Integer.toString(cfg.minPasswordLength));
        params.put("max", Integer.toString(cfg.maxPasswordLength));
        if (s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING) {
            if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode) && isChatGuideKey(key)) {
                sendChatGuide(s, true);
                return;
            }
            sendChat(s, key, params);
        }
    }

    /**
     * Forced CHAT: deliver language.serverAnnouncement once per connection as a chat line before the
     * first guide. Forced CHAT never opens the GUI, so the Challenge.welcome field alone is not
     * visible to chat players. {player} is replaced, {prefix} cleared, & codes rendered with the
     * standard chat prefix. AUTO/GUI and protocol-incompatible legacy sessions keep Challenge.welcome.
     */
    private void sendForcedChatAnnouncement(Session s) {
        if (!LoginModePolicy.shouldSendForcedAnnouncement(cfg.loginMode, s.incompatible, s.mode,
                cfg.chatLoginShowChat, s.chatAnnouncementSent)) {
            return;
        }
        s.chatAnnouncementSent = true;
        String announcement = cfg.serverAnnouncement;
        if (announcement == null || announcement.isEmpty()) {
            return;
        }
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        try {
            String rendered = LoginModePolicy.renderAnnouncement(announcement, s.username);
            String colored = I18n.withChatPrefix(rendered);
            p.sendSystemMessage(McText.renderColored(i18n, s.locale, colored));
        } catch (Throwable t) {
            LOG.warn("UniLogin: failed to send server announcement to {} ({})", s.username, t.getClass().getSimpleName());
        }
    }

    private String guideButton(Session s) {
        if (!LoginModePolicy.chatGuideButtonEnabled(cfg.loginMode)) {
            // Forced CHAT disables GUI login: never show the clickable [Window login] guide button.
            return "";
        }
        if (s.hello && s.clientCompatible && (s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING)) {
            return i18n.template(s.locale, "unilogin.chat.button.gui");
        }
        return "";
    }

    // ------------------------------------------------------------------ UX standard §3 reminders / title

    /**
     * Initial chat guide for an unauthenticated episode (exactly one short message): REGISTER ->
     * /register guide (no /login hint), LOGIN -> /login guide + clickable [Window login]. Also
     * arms periodic reminders: persistent coloured title/subtitle (default display=title) or a
     * short chat line every interval seconds (display=chat); interval 0 sends only this guide.
     */
        private void sendChatGuide(Session s, boolean chatModeSwitch) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, String> params = reminderParams(s);
        String key = ClientViewPolicy.chatGuideKey(chatModeSwitch, s.form == Protocol.FORM_REGISTER);
        s.mode = Protocol.MODE_CHAT;
        if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode)) {
            if (cfg.chatLoginShowChat) {
                if (isFirstChatGuideKey(key)) {
                    sendForcedChatAnnouncement(s);
                }
                if (!cfg.chatLoginChatText.isEmpty()) {
                    sendCustomChat(s, cfg.chatLoginChatText);
                } else {
                    sendChat(s, key, params);
                }
            }
            int interval = cfg.chatReminderIntervalSeconds;
            if (cfg.chatLoginShowTitle) {
                if (!s.titleShown || s.titleForm != s.form) {
                    sendPersistentTitleStart(s, p);
                }
            } else {
                clearTitle(s, p);
                s.nextReminderAt = 0;
            }
            s.nextChatReminderAt = (cfg.chatLoginShowChat && interval > 0) ? now + interval * 1000L : 0;
            return;
        }
        sendChat(s, key, params);
        int interval = cfg.chatReminderIntervalSeconds;
        if (!ClientViewPolicy.reminderEnabled(interval)) {
            s.nextReminderAt = 0;
            clearTitle(s, p);
            return;
        }
        if (ReminderStyle.persistentTitleEnabled(cfg.chatReminderDisplay, interval)) {
            sendPersistentTitleStart(s, p);
        } else {
            clearTitle(s, p);
            s.nextReminderAt = now + interval * 1000L;
        }
    }

    /** Keys whose output belongs to the chat login channel (first guide / periodic / re-guide). */
    private static boolean isChatGuideKey(String key) {
        return "unilogin.chat.guide.login".equals(key)
                || "unilogin.chat.guide.register".equals(key)
                || "unilogin.chat.guide.reminder".equals(key)
                || "unilogin.chat.guide.reminderRegister".equals(key)
                || "unilogin.chat.guide.chatMode".equals(key);
    }
    /** Guide keys that count as the first chat guide (periodic reminders do not carry the announcement). */
    private static boolean isFirstChatGuideKey(String key) {
        return "unilogin.chat.guide.login".equals(key)
                || "unilogin.chat.guide.register".equals(key)
                || "unilogin.chat.guide.chatMode".equals(key);
    }


    /**
     * Sends ui.chatLogin.chatText rendered with the current session values and the standard chat
     * prefix. Nothing is replaced for error lines, /logout feedback, protocol mismatch, kicks or
     * serverAnnouncement.
     */
    private void sendCustomChat(Session s, String template) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        try {
            String rendered = LoginModePolicy.renderChatText(template, s.username,
                    remainingTimeoutSeconds(s),
                    ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts),
                    cfg.minPasswordLength, cfg.maxPasswordLength);
            String colored = I18n.withChatPrefix(rendered);
            p.sendSystemMessage(McText.renderColored(i18n, s.locale, colored));
        } catch (Throwable t) {
            LOG.warn("UniLogin: failed to send custom chat message to {} ({})", s.username, t.getClass().getSimpleName());
        }
    }

    private Map<String, String> reminderParams(Session s) {
        Map<String, String> params = new java.util.HashMap<>();
        params.put("guiButton", guideButton(s));
        params.put("seconds", Integer.toString(remainingTimeoutSeconds(s)));
        params.put("attempts", Integer.toString(Math.max(0, s.remainingAttempts)));
        params.put("min", Integer.toString(cfg.minPasswordLength));
        params.put("max", Integer.toString(cfg.maxPasswordLength));
        return params;
    }

    /** Periodic reminder dispatcher (display=title -> subtitle refresh every second; chat -> short line). */
    private void sendReminder(Session s, long now) {
        ServerPlayer p = player(s.uuid);
        if (p == null || s.state != State.UNAUTHENTICATED) {
            s.nextReminderAt = 0;
            return;
        }
        int interval = cfg.chatReminderIntervalSeconds;
        if (!ClientViewPolicy.reminderEnabled(interval)) {
            s.nextReminderAt = 0;
            return;
        }
        if (ClientViewPolicy.persistentTitleEnabled(cfg.chatReminderDisplay, interval)) {
            if (s.mode != Protocol.MODE_CHAT) {
                s.nextReminderAt = 0;
                return;
            }
            if (s.titleShown && s.titleForm == s.form) {
                sendTitleActionbarRefresh(s, p, remainingTimeoutSeconds(s),
                        ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts));
            } else {
                clearTitle(s, p);
                sendPersistentTitleStart(s, p);
            }
            return;
        }
        if (s.mode != Protocol.MODE_CHAT) {
            s.nextReminderAt = 0;
            return;
        }
        String key = s.form == Protocol.FORM_REGISTER ? "unilogin.chat.guide.reminderRegister" : "unilogin.chat.guide.reminder";
        sendChat(s, key, reminderParams(s));
        s.nextReminderAt = now + interval * 1000L;
    }

    /**
     * Vanilla v2: the whole "[ Register ]" / "[ Login ]" title (brackets included) is a single
     * gold #FFAA00, bold, with the vanilla shadow. No gradient. Method name is kept for the
     * reminder call site / source pins.
     */
    private Component reminderTitleComponent(Session s, boolean register) {
        if (LoginModePolicy.titleOn(cfg.loginMode, cfg.chatLoginShowTitle, s.incompatible, s.mode)
                && !cfg.chatLoginTitleText.isEmpty()) {
            String colored = LoginModePolicy.titleTemplateForRender(cfg.chatLoginTitleText, s.username);
            return McText.renderColored(i18n, s.locale, colored);
        }
        String key = register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login";
        String word = i18n.plain(s.locale, key, java.util.Collections.emptyMap()).trim();
        if (word.isEmpty()) {
            word = register ? "Register" : "Login";
        }
        String full = "[" + " " + word + " " + "]";
        return Component.literal(full).withStyle(Style.EMPTY
                .withColor(TextColor.fromRgb(0xFFAA00)).withBold(true));
    }

    /** Command-only subtitle: coloured command hint, no seconds/attempts (those live in the actionbar). */
    private Component reminderSubtitleComponent(Session s) {
        boolean register = s.form == Protocol.FORM_REGISTER;
        String key = register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login";
        return McText.chat(i18n, s.locale, key, java.util.Collections.emptyMap());
    }

    /**
     * Actionbar (the smallest title, above the hotbar): localized Time left + Attempts left, labels
     * gray and numbers gold bold (via &-codes in the i18n template). Attempts come from the real
     * server-side remainingAttempts (3-&gt;2-&gt;1 after wrong passwords); sent for every
     * unauthenticated CHAT player including no-mod/no-hello/vanilla clients.
     */
    private Component reminderActionbarComponent(Session s, int seconds, int attempts) {
        Map<String, String> args = new java.util.HashMap<>();
        args.put("seconds", Integer.toString(seconds));
        args.put("attempts", Integer.toString(attempts));
        return McText.chat(i18n, s.locale, "unilogin.reminder.actionbar", args);
    }

    /**
     * Persistent title start: title + huge stay + command-only subtitle + actionbar. Later updates
     * resend only the actionbar (and the static title/subtitle on form change), never resetting the
     * title fade.
     */
    private void sendPersistentTitleStart(Session s, ServerPlayer p) {
        if (p == null || p.connection == null) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean register = s.form == Protocol.FORM_REGISTER;
        int sec = remainingTimeoutSeconds(s);
        int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
        try {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(ReminderStyle.TITLE_FADE_IN_TICKS,
                    ReminderStyle.TITLE_STAY_TICKS, ReminderStyle.TITLE_FADE_OUT_TICKS));
            p.connection.send(new ClientboundSetTitleTextPacket(reminderTitleComponent(s, register)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(reminderSubtitleComponent(s)));
            p.connection.send(new ClientboundSetActionBarTextPacket(reminderActionbarComponent(s, sec, attempts)));
        } catch (Throwable t) {
            LOG.debug("UniLogin: persistent title send failed ({})", t.getClass().getSimpleName());
            return;
        }
        s.titleShown = true;
        s.titleForm = s.form;
        s.titleSeconds = sec;
        s.titleAttempts = attempts;
        s.nextReminderAt = now + ReminderStyle.ACTIONBAR_REFRESH_MS;
    }

    /**
     * Per-second actionbar refresh: only the overlay message (title/subtitle stay, fade/stay timer
     * untouched). Also called immediately when seconds or real remaining attempts change.
     */
    private void sendTitleActionbarRefresh(Session s, ServerPlayer p, int seconds, int attempts) {
        if (p == null || p.connection == null) {
            return;
        }
        try {
            p.connection.send(new ClientboundSetActionBarTextPacket(reminderActionbarComponent(s, seconds, attempts)));
        } catch (Throwable t) {
            LOG.debug("UniLogin: actionbar refresh failed ({})", t.getClass().getSimpleName());
            return;
        }
        s.titleShown = true;
        s.titleForm = s.form;
        s.titleSeconds = seconds;
        s.titleAttempts = attempts;
        s.nextReminderAt = System.currentTimeMillis() + ReminderStyle.ACTIONBAR_REFRESH_MS;
    }

    /**
     * Clears the persistent title/subtitle AND the actionbar when present (auth success, GUI open,
     * logout-to-GUI, display=chat, interval=0, kick/timeout/disconnect): ClearTitle(true) + empty overlay.
     */
    private void clearTitle(Session s, ServerPlayer p) {
        boolean wasShown = s.titleShown;
        s.titleShown = false;
        s.titleForm = -1;
        s.titleSeconds = -1;
        s.titleAttempts = -1;
        if (wasShown && p != null && p.connection != null) {
            try {
                p.connection.send(new ClientboundClearTitlesPacket(true));
                p.connection.send(new ClientboundSetActionBarTextPacket(Component.empty()));
            } catch (Throwable t) {
                LOG.debug("UniLogin: clear title/actionbar failed ({})", t.getClass().getSimpleName());
            }
        }
    }

    /**
     * Single short /logout chat line (CHAT compatible: "Logged out." + clickable [Window login];
     * vanilla/no-hello: "Logged out." + /login usage hint); GUI-mode clients get no chat line.
     */
    private void sendLogoutLine(Session s, ServerPlayer p, ClientViewPolicy.LogoutChat kind) {
        if (p == null || kind == ClientViewPolicy.LogoutChat.NONE) {
            return;
        }
        try {
            String raw = i18n.colored(s.locale, "unilogin.chat.logout.success", java.util.Collections.emptyMap());
            if (kind == ClientViewPolicy.LogoutChat.WINDOW_BUTTON) {
                String button = i18n.template(s.locale, "unilogin.chat.button.gui");
                if (button != null && !button.isEmpty()) {
                    raw = raw + "  " + button;
                }
            } else {
                String usage = i18n.template(s.locale, "unilogin.cmd.usage.login");
                if (usage != null && !usage.isEmpty()) {
                    raw = raw + " &7" + usage;
                }
            }
            p.sendSystemMessage(McText.renderColored(i18n, s.locale, I18n.withChatPrefix(raw)));
        } catch (Throwable t) {
            LOG.debug("UniLogin: logout chat line failed ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * Reload: apply reminder display/interval changes to online episodes immediately (title -> chat
     * clears the persistent title and restarts the chat schedule; chat -> title starts the title;
     * interval 0 clears it; GUI/authenticated sessions never keep a title).
     */
    private void onReminderConfigChanged() {
        long now = System.currentTimeMillis();
        int interval = cfg.chatReminderIntervalSeconds;
        boolean titleMode = ReminderStyle.persistentTitleEnabled(cfg.chatReminderDisplay, interval);
        for (Session s : sessions.values()) {
            if (s.state == State.CLOSED) {
                continue;
            }
            ServerPlayer p = player(s.uuid);
            if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode)
                    && (s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING)) {
                if (cfg.chatLoginShowTitle) {
                    sendPersistentTitleStart(s, p);
                } else {
                    clearTitle(s, p);
                    s.nextReminderAt = 0;
                }
                s.nextChatReminderAt = (cfg.chatLoginShowChat && interval > 0) ? now + interval * 1000L : 0;
                continue;
            }
            s.nextChatReminderAt = 0;
            boolean eligible = s.state == State.UNAUTHENTICATED && s.mode == Protocol.MODE_CHAT;
            if (!eligible) {
                clearTitle(s, p);
                s.nextReminderAt = 0;
                continue;
            }
            if (interval <= 0) {
                clearTitle(s, p);
                s.nextReminderAt = 0;
            } else if (titleMode) {
                clearTitle(s, p);
                sendPersistentTitleStart(s, p);
            } else {
                clearTitle(s, p);
                s.nextReminderAt = now + interval * 1000L;
            }
        }
    }

    private static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                sb.append((char) (c + 32));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean asciiEqualsIgnoreCase(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        return asciiLower(a).equals(asciiLower(b));
    }

    // ------------------------------------------------------------------ ClientHello / ModeSwitch

    private void handleClientHello(Session s, byte[] appFrame) {
        Messages.ClientHello hello;
        try {
            hello = Messages.ClientHello.decode(appFrame);
        } catch (Messages.BadFrame bf) {
            countViolation(s);
            maybeKickViolation(s);
            return;
        }
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            return;
        }
        if (s.hello) {
            // duplicate hello: ignore, idempotently resend current MODE_STATE
            if (s.mode != 0) {
                sendModeState(s, s.mode, 0, 4);
            }
            return;
        }
        s.hello = true;
        s.clientCompatible = true;
        s.incompatible = false;
        s.lastClientVersion = hello.clientModVersion;
        if (cfg.useClientLocale) {
            String loc = normLocale(hello.locale);
            if (loc.matches("[a-z0-9_]{2,32}")) {
                s.locale = loc;
            }
        }
        s.graceDelivered = false;
        s.graceStartTick = -1;

        // AUTO keeps the legacy preference semantics; forced GUI/CHAT ignore the preference and
        // report SERVER_DEFAULT (4).
        int effectiveMode = LoginModePolicy.resolveMode(cfg.loginMode, hello.preferredUiMode, cfg.isGuiDefault());
        int reason = LoginModePolicy.entryReason(cfg.loginMode, hello.preferredUiMode);
        s.mode = effectiveMode;

        boolean canOpen = effectiveMode == Protocol.MODE_GUI;
        sendModeState(s, effectiveMode, canOpen ? 1 : 0, reason);
        if (effectiveMode == Protocol.MODE_GUI) {
            if (s.rsaKeyPair == null || s.currentNonce == null) {
                // Rare: RSA not ready yet. The key-installed callback will send the OPEN_GUI once ready.
                if (s.rsaKeyPair != null) {
                    issueChallenge(s, false);
                }
                s.nextReminderAt = 0;
                return;
            }
            sendOpenGui(s, s.form, 0);
            s.nextReminderAt = 0;
        } else {
            sendChatGuide(s, false);
        }
    }

    private void handleModeSwitch(Session s, byte[] appFrame) {
        Messages.ModeSwitch ms;
        try {
            ms = Messages.ModeSwitch.decode(appFrame);
        } catch (Messages.BadFrame bf) {
            countViolation(s);
            maybeKickViolation(s);
            return;
        }
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            sendError(s, Protocol.ERR_ALREADY_AUTHENTICATED, 0);
            return;
        }
        if (!s.hello || s.state != State.UNAUTHENTICATED) {
            sendError(s, Protocol.ERR_INVALID_STATE, 0);
            return;
        }
        long now = System.currentTimeMillis();
        if (ms.requestedMode == Protocol.MODE_CHAT) {
            if (LoginModePolicy.guiForced(cfg.loginMode)) {
                // Forced GUI: reject CHAT. Keep GUI, clear any chat reminder, re-open the GUI
                // immediately (no cooldown waiting, no chat guide).
                s.mode = Protocol.MODE_GUI;
                clearTitle(s, player(s.uuid));
                s.nextReminderAt = 0;
                s.nextChatReminderAt = 0;
                sendModeState(s, Protocol.MODE_GUI, 1, LoginModePolicy.REASON_SERVER_DEFAULT);
                sendOpenGui(s, s.form, LoginModePolicy.OPEN_GUI_CLIENT_REQUEST);
                return;
            }
            s.mode = Protocol.MODE_CHAT;
            s.lastGuiOpenAt = now;
            sendModeState(s, Protocol.MODE_CHAT, 0, 2);
            sendChatGuide(s, true);
            return;
        }
        // requested GUI
        if (LoginModePolicy.chatForced(cfg.loginMode)) {
            // Forced CHAT: reject GUI, stay CHAT, never send OpenGui. showChat controls whether
            // the chat guide is re-sent; title stays as configured.
            s.mode = Protocol.MODE_CHAT;
            sendModeState(s, Protocol.MODE_CHAT, 0, LoginModePolicy.REASON_SERVER_DEFAULT);
            if (cfg.chatLoginShowChat) {
                sendGuide(s, ClientViewPolicy.chatGuideKey(true, s.form == Protocol.FORM_REGISTER));
            }
            return;
        }
        long cooldown = cfg.guiReopenCooldownMs;
        if (cooldown > 0 && s.lastGuiOpenAt > 0 && now < s.lastGuiOpenAt + cooldown) {
            // Cooldown: do not reopen; keep chat mode.
            sendModeState(s, s.mode == 0 ? Protocol.MODE_CHAT : s.mode, 0, 2);
            return;
        }
        s.mode = Protocol.MODE_GUI;
        if (s.rsaKeyPair == null || s.currentNonce == null) {
            sendModeState(s, Protocol.MODE_GUI, 0, 2);
            if (s.rsaKeyPair != null) {
                issueChallenge(s, false);
            }
            return;
        }
        if (now >= s.challengeExpiresAt && !s.inFlight) {
            issueChallenge(s, true);
        }
        sendModeState(s, Protocol.MODE_GUI, 1, 2);
        sendOpenGui(s, s.form, 2);
        s.nextReminderAt = 0;
    }

    // ------------------------------------------------------------------ AuthSubmit

    private void handleAuthSubmit(Session s, byte[] appFrame) {
        Messages.AuthSubmit sub;
        try {
            sub = Messages.AuthSubmit.decode(appFrame);
        } catch (Messages.BadFrame bf) {
            countViolation(s);
            if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
                sendAuthResult(s, 0, bf.hasRequestId ? bf.requestId : 0L, Protocol.ERR_ALREADY_AUTHENTICATED, 255, 0, 0, 0);
            } else if (bf.hasRequestId && s.state != State.CLOSED) {
                sendAuthResult(s, 0, bf.requestId, Protocol.ERR_BAD_REQUEST, s.remainingAttempts, 0, 0, 0);
            } else {
                sendError(s, Protocol.ERR_BAD_REQUEST, 0);
            }
            maybeKickViolation(s);
            return;
        }
        long clearId = sub.requestId;
        long now = System.currentTimeMillis();
        if (s.state == State.AUTHENTICATED || s.state == State.EXEMPT) {
            sendAuthResult(s, 0, clearId, Protocol.ERR_ALREADY_AUTHENTICATED, 255, 0, 0, 0);
            return;
        }
        if (s.state == State.CLOSED) {
            return;
        }
        if (s.state == State.AUTHENTICATING || s.inFlight) {
            sendAuthResult(s, 0, clearId, Protocol.ERR_REQUEST_IN_FLIGHT, s.remainingAttempts, 250, 0, 0);
            return;
        }
        if (!s.hello) {
            sendError(s, Protocol.ERR_INVALID_STATE, 0);
            return;
        }
        if (s.rsaKeyPair == null || s.currentNonce == null) {
            sendAuthResult(s, 0, clearId, Protocol.ERR_SERVER_BUSY, s.remainingAttempts, 1000, 0, 0);
            return;
        }
        if (cfg.minSubmitIntervalMs > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + cfg.minSubmitIntervalMs) {
            long retry = clamp(s.lastAcceptedAt + cfg.minSubmitIntervalMs - now, 1, 5000);
            sendAuthResult(s, 0, clearId, Protocol.ERR_RATE_LIMITED, s.remainingAttempts, retry, 0, 0);
            return;
        }

        // Phase A step 4: atomically occupy the single in-flight slot (main thread).
        s.inFlight = true;
        s.state = State.AUTHENTICATING;
        s.attemptToken++;
        final long token = s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingRequestId = clearId;
        s.pendingAction = 0;
        final KeyPair keyPair = s.rsaKeyPair;
        final int epoch = s.authEpoch;

        boolean accepted = submitCrypto(() -> cryptoDecrypt(s, token, epoch, sub, keyPair));
        if (!accepted) {
            s.inFlight = false;
            s.state = State.UNAUTHENTICATED;
            sendAuthResult(s, 0, clearId, Protocol.ERR_SERVER_BUSY, s.remainingAttempts, 1000, 0, 0);
        }
    }

    private void cryptoDecrypt(Session s, long token, int epoch, Messages.AuthSubmit sub, KeyPair keyPair) {
        byte[] aesKey = null;
        byte[] plaintext = null;
        try {
            aesKey = CryptoUtil.rsaOaepDecrypt(keyPair.getPrivate(), sub.rsaCiphertext);
            if (aesKey == null || aesKey.length != CryptoUtil.AES_KEY_LENGTH) {
                postToMain(() -> onSubmitDecryptFailed(s, token, sub.requestId, false));
                return;
            }
            byte[] aad = CryptoUtil.aad(sub.requestId);
            plaintext = CryptoUtil.aesGcmDecrypt(aesKey, sub.iv, aad, sub.ciphertext);
            Messages.AuthPlaintext p;
            try {
                p = Messages.AuthPlaintext.decode(plaintext);
            } catch (Messages.BadFrame bf) {
                postToMain(() -> onSubmitDecryptFailed(s, token, sub.requestId, true));
                return;
            }
            if (p.requestId != sub.requestId) {
                postToMain(() -> onSubmitDecryptFailed(s, token, sub.requestId, true));
                return;
            }
            final Messages.AuthPlaintext fp = p;
            postToMain(() -> onSubmitDecrypted(s, token, epoch, sub.requestId, fp));
        } catch (CryptoUtil.CryptoException e) {
            postToMain(() -> onSubmitDecryptFailed(s, token, sub.requestId, false));
        } catch (Throwable t) {
            LOG.error("UniLogin: unexpected crypto error ({}); fail-closed", t.getClass().getSimpleName());
            postToMain(() -> onSubmitDecryptFailed(s, token, sub.requestId, false));
        } finally {
            CryptoUtil.wipe(aesKey);
            CryptoUtil.wipe(plaintext);
        }
    }

    private void onSubmitDecryptFailed(Session s, long token, long clearRequestId, boolean badRequest) {
        if (s.state != State.AUTHENTICATING || s.attemptToken != token || sessions.get(s.uuid) != s) {
            return;
        }
        s.inFlight = false;
        s.state = State.UNAUTHENTICATED;
        s.pendingRequestId = 0;
        s.pendingAction = 0;
        int code = badRequest ? Protocol.ERR_BAD_REQUEST : Protocol.ERR_DECRYPT_FAILED;
        if (badRequest) {
            countViolation(s);
            if (s.violations >= Protocol.MAX_VIOLATIONS) {
                sendAuthResult(s, 0, clearRequestId, code, s.remainingAttempts, 0, 0, 0);
                sendKickPacket(s, Protocol.ERR_PROTOCOL_VIOLATION, 0);
                disconnect(s, "unilogin.kick.generic", java.util.Collections.emptyMap());
                cleanupSession(s, true);
                return;
            }
        }
        sendAuthResult(s, 0, clearRequestId, code, s.remainingAttempts, 0, 0, 0);
        issueChallenge(s, true);
    }

    private void onSubmitDecrypted(Session s, long token, int epoch, long clearRequestId, Messages.AuthPlaintext p) {
        if (s.state != State.AUTHENTICATING || s.attemptToken != token || s.authEpoch != epoch || sessions.get(s.uuid) != s) {
            return;
        }
        long now = System.currentTimeMillis();
        // nonce ledger validation and atomic consumption (main thread; single in-flight slot)
        String nk = CryptoUtil.hex(p.nonce);
        NonceEntry entry = s.nonceLedger.get(nk);
        int nonceCode = 0;
        if (entry == null) {
            nonceCode = Protocol.ERR_NONCE_INVALID;
        } else if (entry.consumed) {
            nonceCode = Protocol.ERR_NONCE_REPLAYED;
        } else if (now >= entry.expiresAt || now >= s.authDeadline) {
            nonceCode = Protocol.ERR_NONCE_EXPIRED;
        } else {
            entry.consumed = true;
        }
        if (nonceCode != 0) {
            s.inFlight = false;
            s.state = State.UNAUTHENTICATED;
            s.pendingRequestId = 0;
            sendAuthResult(s, 0, clearRequestId, nonceCode, s.remainingAttempts, 0, 0, 0);
            if (nonceCode == Protocol.ERR_NONCE_REPLAYED) {
                // keep the current challenge untouched; do not rotate
                return;
            }
            if (nonceCode == Protocol.ERR_NONCE_EXPIRED && now >= s.authDeadline) {
                timeoutSession(s);
                return;
            }
            issueChallenge(s, true);
            return;
        }
        if (p.action != Protocol.ACTION_LOGIN && p.action != Protocol.ACTION_REGISTER) {
            s.inFlight = false;
            s.state = State.UNAUTHENTICATED;
            s.pendingAction = p.action;
            sendAuthResult(s, p.action, clearRequestId, Protocol.ERR_UNSUPPORTED_ACTION, s.remainingAttempts, 0, 0, 0);
            issueChallenge(s, true);
            return;
        }
        if (!asciiEqualsIgnoreCase(p.username, s.username)) {
            s.inFlight = false;
            s.state = State.UNAUTHENTICATED;
            s.pendingAction = p.action;
            if (p.action == Protocol.ACTION_REGISTER) {
                int remaining = AuthLogic.registerFailureRemaining(s.remainingAttempts, Protocol.ERR_USERNAME_MISMATCH);
                s.remainingAttempts = remaining;
                sendAuthResult(s, p.action, clearRequestId, Protocol.ERR_USERNAME_MISMATCH, remaining, 0, 0, 0);
                if (remaining == 0) {
                    sendKickPacket(s, Protocol.ERR_TOO_MANY_ATTEMPTS, 0);
                    disconnect(s, "unilogin.kick.tooManyAttempts", java.util.Collections.emptyMap());
                    cleanupSession(s, true);
                    return;
                }
                issueChallenge(s, true);
                return;
            }
            sendAuthResult(s, p.action, clearRequestId, Protocol.ERR_USERNAME_MISMATCH, s.remainingAttempts, 0, 0, 0);
            issueChallenge(s, true);
            return;
        }
        s.pendingAction = p.action;
        final Config cfgSnapshot = cfg;
        final int remainingBefore = s.remainingAttempts;
        final long lastAccepted = s.lastAcceptedAt;
        final Arrival arrival = s.arrival;
        final long nowFinal = now;
        boolean submitted = submitAuth(() -> {
            AuthLogic.SubmitResult result;
            try {
                result = AuthLogic.processSubmit(storage, cfgSnapshot, pendingMigrations, arrival, preAuthGate, p, p.action,
                        remainingBefore, lastAccepted, nowFinal);
            } catch (Throwable t) {
                LOG.error("UniLogin: submit task failed ({}); fail-closed", t.getClass().getSimpleName());
                result = new AuthLogic.SubmitResult();
                result.kind = AuthLogic.SubmitResult.Kind.INTERNAL;
                result.code = Protocol.ERR_INTERNAL;
                result.action = p.action;
                result.remainingAttemptsAfter = remainingBefore;
            } finally {
                CryptoUtil.wipe(p.passwordBytes);
            }
            final AuthLogic.SubmitResult fr = result;
            postToMain(() -> onSubmitResult(s, token, clearRequestId, fr));
        });
        if (!submitted) {
            s.inFlight = false;
            s.state = State.UNAUTHENTICATED;
            s.pendingRequestId = 0;
            sendAuthResult(s, p.action, clearRequestId, Protocol.ERR_SERVER_BUSY, s.remainingAttempts, 1000, 0, 0);
            issueChallenge(s, true);
        }
    }

    private void onSubmitResult(Session s, long token, long clearRequestId, AuthLogic.SubmitResult result) {
        if (s.state != State.AUTHENTICATING || s.attemptToken != token || sessions.get(s.uuid) != s) {
            return;
        }
        s.inFlight = false;
        s.pendingRequestId = 0;
        s.pendingAction = 0;
        switch (result.kind) {
            case SUCCESS_PASSWORD:
            case REGISTERED_AND_LOGGED_IN: {
                if (result.auditEvent != null) {
                    auditSubmitEvent(s, result);
                }
                if (result.registerEvent) {
                    auditRegisterSelf(s, result.account, result.source);
                }
                s.remainingAttempts = 255;
                RegistrationTrigger trigger = result.registerEvent ? RegistrationTrigger.SELF_REGISTER : null;
                AuthMethod method = result.method == null ? AuthMethod.PASSWORD : result.method;
                finalizeAuthenticated(s, result.account, method, result.source, trigger,
                        new SubmitNotification(result.action == 0 ? Protocol.ACTION_LOGIN : result.action, clearRequestId),
                        true);
                return;
            }
            case REGISTERED_ONLY: {
                s.remainingAttempts = cfg.maxFailuresPerConnection;
                s.form = Protocol.FORM_LOGIN;
                s.state = State.UNAUTHENTICATED;
                if (result.registerEvent) {
                    auditRegisterSelf(s, result.account, result.source);
                }
                dispatchRegister(s, result.account, AuthSource.OFFLINE, RegistrationTrigger.SELF_REGISTER);
                if (s.arrival != null && !s.arrival.offlineArrival) {
                    // UNKNOWN registration-only is not possible (autoLogin is the only path); handled generically
                }
                sendAuthResult(s, Protocol.ACTION_REGISTER, clearRequestId, Protocol.OK, 255, 0, 0, 0);
                issueChallenge(s, true);
                if (s.mode == Protocol.MODE_GUI) {
                    sendOpenGui(s, Protocol.FORM_LOGIN, 0);
                } else {
                    sendChat(s, "unilogin.chat.register.successLoginRequired", java.util.Collections.emptyMap());
                }
                return;
            }
            case BUSY: {
                s.state = State.UNAUTHENTICATED;
                sendAuthResult(s, result.action, clearRequestId, Protocol.ERR_SERVER_BUSY, s.remainingAttempts, 1000, 0, 0);
                issueChallenge(s, true);
                return;
            }
            case INTERNAL: {
                s.state = State.UNAUTHENTICATED;
                sendAuthResult(s, result.action == 0 ? 0 : result.action, clearRequestId, result.code == 0 ? Protocol.ERR_INTERNAL : result.code,
                        s.remainingAttempts, 0, 0, 0);
                issueChallenge(s, true);
                return;
            }
            case FAILURE:
            default:
                break;
        }

        // FAILURE path
        int code = result.code;
        s.remainingAttempts = Math.max(0, Math.min(255, result.remainingAttemptsAfter));
        applyRegisterFailureBudget(s, result);
        if (result.failureReason != null) {
            dispatchAuthFailure(s, result.failureReason, AuthMethod.PASSWORD, result.failedAttempts, result.banRemainingMs);
        }
        if (result.auditEvent != null) {
            auditSubmitEvent(s, result);
        }
        sendAuthResult(s, result.action, clearRequestId, code, s.remainingAttempts, result.retryAfterMs,
                result.banRemainingMs, 0);
        if (result.kick) {
            int kickReason = code;
            if (result.kickTooMany) {
                kickReason = Protocol.ERR_TOO_MANY_ATTEMPTS;
            }
            sendKickPacket(s, kickReason, result.banRemainingMs);
            String key;
            Map<String, String> params = new java.util.HashMap<>();
            if (kickReason == Protocol.ERR_ACCOUNT_TEMP_BANNED) {
                key = "unilogin.kick.accountTempBanned";
                params.put("minutes", Long.toString(Math.max(1L, (result.banRemainingMs + 59_999L) / 60_000L)));
            } else if (kickReason == Protocol.ERR_IP_TEMP_BANNED) {
                key = "unilogin.kick.ipTempBanned";
                params.put("minutes", Long.toString(Math.max(1L, (result.banRemainingMs + 59_999L) / 60_000L)));
            } else if (kickReason == Protocol.ERR_TOO_MANY_ATTEMPTS) {
                key = "unilogin.kick.tooManyAttempts";
            } else if (kickReason == Protocol.ERR_IDENTITY_CONFLICT) {
                key = result.failureReason == AuthFailureReason.PREMIUM_BOUND_OFFLINE
                        ? "unilogin.kick.premiumBoundOffline" : "unilogin.kick.identityConflict";
            } else if (kickReason == Protocol.ERR_PREAUTH_DENIED) {
                key = "unilogin.kick.preauthDenied";
            } else if (kickReason == Protocol.ERR_STORAGE_UNAVAILABLE) {
                key = "unilogin.kick.storageUnavailable";
            } else if (kickReason == Protocol.ERR_INTERNAL) {
                key = "unilogin.kick.internalError";
            } else {
                key = "unilogin.kick.generic";
            }
            disconnect(s, key, params);
            cleanupSession(s, true);
            return;
        }
        // Non-terminal failure: rotate challenge; update form when the account state requires it.
        s.state = State.UNAUTHENTICATED;
        if (result.newForm == Protocol.FORM_REGISTER) {
            s.form = Protocol.FORM_REGISTER;
            s.setPasswordOnly = false;
        } else if (result.newForm == Protocol.FORM_LOGIN) {
            s.form = Protocol.FORM_LOGIN;
        }
        issueChallenge(s, true);
        if (result.newForm != 0 && s.mode == Protocol.MODE_GUI) {
            sendOpenGui(s, s.form, 0);
        }
    }

    /**
     * RUNTIME §8 REGISTER event for a successful self-registration (chat command, GUI AuthSubmit, or
     * protocol auto-login-on-register): action=self, target=username, detail.authSource/registerIp.
     * Never includes password material; actor is the registering player.
     */
    private void auditRegisterSelf(Session s, Account account, AuthSource source) {
        if (account == null) {
            return;
        }
        Map<String, Object> detail = new java.util.LinkedHashMap<>();
        detail.put("authSource", (source == null ? AuthLogic.sourceOf(account) : source).name());
        detail.put("registerIp", account.registerIp);
        audit.record("REGISTER", "INFO", s.username, s.uuid == null ? null : s.uuid.toString(),
                s.arrival == null ? null : s.arrival.effectiveIp, "self", account.usernameCanonical,
                account.uuid, "SUCCESS", null, detail);
    }

    private void auditSubmitEvent(Session s, AuthLogic.SubmitResult result) {
        Map<String, Object> detail = new java.util.LinkedHashMap<>();
        detail.put("reason", Protocol.resultName(result.code));
        detail.put("failedAttempts", result.failedAttempts);
        if (result.banUntil > 0) {
            detail.put("banUntil", result.banUntil);
            detail.put("threshold", "account".equals(result.auditAction) ? cfg.accountBanThreshold : cfg.ipBanThreshold);
            detail.put("configuredWindowSeconds", "account".equals(result.auditAction) ? cfg.accountBanWindowSeconds : cfg.ipBanWindowSeconds);
            detail.put("configuredBanSeconds", "account".equals(result.auditAction) ? cfg.accountBanSeconds : cfg.ipBanSeconds);
        }
        String target = "ip".equals(result.auditAction) ? s.arrival.effectiveIp : s.username;
        audit.record(result.auditEvent, "WARN", "SYSTEM", null, null, result.auditAction, target,
                null, "SUCCESS", result.code == 0 ? null : Protocol.resultName(result.code), detail);
    }

    private static final class SubmitNotification {
        final int action;
        final long requestId;

        SubmitNotification(int action, long requestId) {
            this.action = action;
            this.requestId = requestId;
        }
    }

    // ------------------------------------------------------------------ success / failure events

    private void dispatchRegister(Session s, Account account, AuthSource source, RegistrationTrigger trigger) {
        String name = account != null ? account.usernameCanonical : s.username;
        ApiBridge.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), s.uuid, name, source, trigger));
    }

    private void dispatchAuthFailure(Session s, AuthFailureReason reason, AuthMethod method, int failedAttempts, long banRemainingMs) {
        try {
            ApiBridge.dispatch(new UniLoginAuthFailureEvent(System.currentTimeMillis(), s.uuid, s.username,
                    method == null ? AuthMethod.PASSWORD : method, reason, failedAttempts, Math.max(0, banRemainingMs)));
        } catch (Throwable t) {
            LOG.warn("UniLogin: failure event dispatch error ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * Completes a successful authentication: restores pending_restore (fail-closed), updates state,
     * dispatches Register (if any) then AuthSuccess, sends the success notification if requested,
     * clears episode secrets and lifts protection.
     */
    private void finalizeAuthenticated(Session s, Account account, AuthMethod method, AuthSource source,
                                       RegistrationTrigger registerTrigger, SubmitNotification notify,
                                       boolean sendChatSuccess) {
        if (s.state == State.CLOSED || sessions.get(s.uuid) != s || account == null) {
            return;
        }
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            cleanupSession(s, true);
            return;
        }
        // pending_restore recovery is fail-closed and must complete before AUTHENTICATED.
        if (protection.hasPendingRestore(s)) {
            if (!protection.restoreBeforeAuthenticated(s, p)) {
                dispatchAuthFailure(s, AuthFailureReason.RESTORE_FAILED, method, 0, 0);
                sendAuthResult(s, notify == null ? 0 : notify.action, notify == null ? 0L : notify.requestId,
                        Protocol.ERR_RESTORE_FAILED, 0, 0, 0, 0);
                sendKickPacket(s, Protocol.ERR_RESTORE_FAILED, 0);
                disconnect(s, "unilogin.kick.restoreFailed", java.util.Collections.emptyMap());
                cleanupSession(s, true);
                return;
            }
        }
        boolean bypassedPreVoid = preVoidGates.remove(s.uuid) && !s.isolationVoidActive;
        s.state = State.AUTHENTICATED;
        s.inFlight = false;
        s.apiSource = source == null ? AuthLogic.sourceOf(account) : source;
        s.accountId = account.id;
        s.authenticatedSessionEpoch = account.sessionEpoch;
        s.authenticatedSessionExpiry = account.sessionExpireTime;
        s.remainingAttempts = 255;
        s.attemptToken++;
        s.pendingRequestId = 0;
        s.nextReminderAt = 0;
        s.violations = 0;
        s.authenticatedOnce = true;
        boolean hadChallenge = s.challengeSent;
        destroyKeys(s);
        s.challengeSent = false;
        s.inFlight = false;

        // Register before AuthSuccess
        if (registerTrigger != null) {
            dispatchRegister(s, account, s.apiSource, registerTrigger);
        }
        ApiBridge.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), s.uuid, account.usernameCanonical,
                s.apiSource, method));

        if (notify != null) {
            sendAuthResult(s, notify.action, notify.requestId, Protocol.OK, 255, 0, 0, method.getProtocolValue());
        } else if (hadChallenge && s.hello) {
            // Non-AuthSubmit success path on a client that received a Challenge: proactive OK.
            sendAuthResult(s, 0, 0L, Protocol.OK, 255, 0, 0, method.getProtocolValue());
        }
        // UX standard §3: authentication success clears the persistent title and sends one green
        // confirmation line (GUI/AuthSubmit, auto and chat-command paths all converge here).
        clearTitle(s, p);
        try {
            protection.onAuthenticated(s, p);
        } catch (Throwable t) {
            LOG.error("UniLogin: protection unlock failed for {} ({})", s.username, t.getClass().getSimpleName());
        }
        if (bypassedPreVoid) {
            resyncWorldAfterPreVoidBypass(p);
        }
        // task-82/94: restore full player list + team/scoreboard/bossbar state after auth.
        try {
            clearClientMetadataBeforeRestore(p);
            resyncPlayerListAfterAuth(p);
            resyncScoreboardAndBossBarsAfterAuth(p);
        } catch (Throwable t) {
            LOG.debug("UniLogin: auth metadata resync failed ({})", t.getClass().getSimpleName());
        }
        if (sendChatSuccess) {
            boolean registered = registerTrigger != null
                    || (notify != null && notify.action == Protocol.ACTION_REGISTER);
            sendChat(s, ClientViewPolicy.authSuccessChatKey(registered), java.util.Collections.emptyMap());
        }
    }

    /** Applies a non-AuthSubmit success path (chat command, admin forcelogin, etc.). */
    public void completeNonSubmitSuccess(Session s, Account account, AuthMethod method, boolean sendChatSuccess) {
        if (s == null || s.state == State.CLOSED || account == null) {
            return;
        }
        boolean bypassedPreVoid = preVoidGates.remove(s.uuid) && !s.isolationVoidActive;
        s.state = State.AUTHENTICATED;
        s.inFlight = false;
        s.apiSource = AuthLogic.sourceOf(account);
        s.accountId = account.id;
        s.authenticatedSessionEpoch = account.sessionEpoch;
        s.authenticatedSessionExpiry = account.sessionExpireTime;
        s.remainingAttempts = 255;
        s.attemptToken++;
        s.pendingRequestId = 0;
        s.nextReminderAt = 0;
        s.violations = 0;
        s.authenticatedOnce = true;
        boolean hadChallenge = s.challengeSent;
        destroyKeys(s);
        s.challengeSent = false;
        ServerPlayer p = player(s.uuid);
        if (p != null) {
            clearTitle(s, p);
        }
        ApiBridge.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), s.uuid, account.usernameCanonical,
                s.apiSource, method));
        if (hadChallenge && s.hello) {
            sendAuthResult(s, 0, 0L, Protocol.OK, 255, 0, 0, method.getProtocolValue());
        }
        if (sendChatSuccess) {
            sendChat(s, "unilogin.chat.login.success", java.util.Collections.emptyMap());
        }
        p = player(s.uuid);
        if (p != null) {
            try {
                protection.onAuthenticated(s, p);
            } catch (Throwable t) {
                LOG.error("UniLogin: protection unlock failed for {} ({})", s.username, t.getClass().getSimpleName());
            }
            if (bypassedPreVoid) {
                resyncWorldAfterPreVoidBypass(p);
            }
            try {
                clearClientMetadataBeforeRestore(p);
                resyncPlayerListAfterAuth(p);
                resyncScoreboardAndBossBarsAfterAuth(p);
            } catch (Throwable t) {
                LOG.debug("UniLogin: auth metadata resync failed ({})", t.getClass().getSimpleName());
            }
        }
    }

    // ------------------------------------------------------------------ disconnect / cleanup

    private void disconnect(Session s, String kickKey, Map<String, String> params) {
        ServerPlayer p = player(s.uuid);
        if (p == null) {
            return;
        }
        preVoidGates.remove(s.uuid);
        try {
            // UX standard §5: never persist a relocked player in unilogin:void on timeout/kick/admin paths.
            protection.restoreFromVoid(s, p);
        } catch (Throwable ignored) {
            // best effort; onDisconnect mixin also restores before vanilla saves
        }
        try {
            Map<String, String> safeParams = params == null ? java.util.Collections.emptyMap() : params;
            p.connection.disconnect(McText.kick(i18n, s.locale, kickKey, safeParams));
        } catch (Throwable t) {
            LOG.warn("UniLogin: failed to disconnect {} ({})", s.username, t.getClass().getSimpleName());
            try {
                p.disconnect();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    private void safeDisconnect(ServerPlayer p, String kickKey) {
        preVoidGates.remove(p.getUUID());
        try {
            Session s = sessions.get(p.getUUID());
            if (s != null) {
                protection.restoreFromVoid(s, p);
            }
        } catch (Throwable ignored) {
            // best effort
        }
        try {
            String locale = resolveInitialLocale(p);
            p.connection.disconnect(McText.kick(i18n, locale, kickKey, java.util.Collections.emptyMap()));
        } catch (Throwable t) {
            try {
                p.disconnect();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    /** Idempotent per-session cleanup; removes from the registry and clears all secrets. */
    public void cleanupSession(Session s, boolean removeFromMap) {
        if (s == null) {
            return;
        }
        preVoidGates.remove(s.uuid);
        ServerPlayer p = player(s.uuid);
        if (p != null) {
            clearTitle(s, p);
        }
        s.suppressNextChatGuide = false;
        s.attemptToken++;
        s.authEpoch++;
        s.state = State.CLOSED;
        s.deadlineActive = false;
        s.inFlight = false;
        s.hello = false;
        s.clientCompatible = false;
        s.incompatible = false;
        s.challengeSent = false;
        s.rsaPending = false;
        s.pendingRequestId = 0;
        s.pendingAction = 0;
        s.nextReminderAt = 0;
        s.isolationVoidFailed = false;
        s.isolationListSyncBypass = false;
        destroyKeys(s);
        try {
            protection.onCleanup(s);
        } catch (Throwable ignored) {
            // ignore
        }
        if (removeFromMap) {
            sessions.remove(s.uuid, s);
        }
    }

    public void onPlayerLogout(ServerPlayer player) {
        if (player == null) {
            return;
        }
        preVoidGates.remove(player.getUUID());
        Session s = sessions.get(player.getUUID());
        if (s != null) {
            cleanupSession(s, true);
        }
        try {
            protection.onPlayerLeft(player.getUUID());
        } catch (Throwable ignored) {
            // ignore
        }
    }

    /**
     * Called from the HEAD of {@code ServerGamePacketListenerImpl.onDisconnect} (server Mixin) before
     * vanilla removes/saves the player: return a void-isolated player to their real anchor/gamemode
     * and clear any persistent reminder title, so even an abrupt disconnect never saves unilogin:void
     * position/gamemode. Idempotent and never throws into vanilla disconnect handling.
     */
    public void onPreDisconnectRestore(ServerPlayer player) {
        if (player == null) {
            return;
        }
        preVoidGates.remove(player.getUUID());
        try {
            Session s = sessions.get(player.getUUID());
            if (s != null) {
                protection.restoreFromVoid(s, player);
                clearTitle(s, player);
            }
        } catch (Throwable ignored) {
            // never let isolation/protection cleanup fault propagate into vanilla disconnect handling
        }
    }

    // ------------------------------------------------------------------ task-79 security: join->void gate / outbound filter

    /**
     * Called from the RETURN of the {@code ServerGamePacketListenerImpl} constructor, before
     * {@code PlayerList.placeNewPlayer} sends the login/world packets. For a new non-exempt
     * connection that will be locked under void isolation, arm the pre-void outbound gate so the
     * initial overworld chunks/entities/position are suppressed until the player has entered
     * {@code unilogin:void}. Exempt/dormant/singleplayer/LAN joins and explicit lockdown are never
     * gated. Runs on the server thread; never throws into vanilla networking.
     */
    public void onConnectionCreated(ServerPlayer player) {
        if (player == null || isFakePlayer(player)) {
            return;
        }
        try {
            if (server == null || shuttingDown || drainRequested || cfg == null) {
                return;
            }
            GameProfile profile = player.getGameProfile();
            if (profile == null || profile.getId() == null || profile.getName() == null
                    || !validUsername(profile.getName())) {
                return;
            }
            if (isExemptLogin(server, profile)) {
                return;
            }
            // Only arm when void isolation is actually going to be used for this join; explicit
            // lockdown or strict-option fallback keeps the legacy visible-world behavior.
            if (!protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
                return;
            }
            preVoidGates.add(profile.getId());
        } catch (Throwable t) {
            LOG.debug("UniLogin: pre-void gate arm failed for {} ({})",
                    player.getGameProfile() == null ? "?" : player.getGameProfile().getName(),
                    t.getClass().getSimpleName());
        }
    }

    /**
     * Called from the HEAD of {@code ServerGamePacketListenerImpl.send(Packet)}. True only for a
     * gated new connection (or an existing locked session) that is still in a non-void dimension
     * and has neither entered void nor failed into lockdown. Once the gate is consumed (episode
     * starts / void entered / exempt / reject / disconnect) it returns false forever.
     */
    public boolean shouldFilterPreVoidOutbound(ServerPlayer player) {
        if (player == null || preVoidGates.isEmpty()) {
            return false;
        }
        UUID id = player.getUUID();
        if (!preVoidGates.contains(id)) {
            return false;
        }
        if (cfg == null || server == null || shuttingDown) {
            preVoidGates.remove(id);
            return false;
        }
        if (!protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            preVoidGates.remove(id);
            return false;
        }
        boolean inVoid;
        try {
            inVoid = player.level() != null
                    && IsolationPolicy.isVoidDimension(player.level().dimension().location().toString());
        } catch (Throwable t) {
            inVoid = false;
        }
        if (inVoid) {
            preVoidGates.remove(id);
            return false;
        }
        Session s = sessions.get(id);
        if (s == null) {
            // Connection created but the join event has not created the session yet: still filter.
            return true;
        }
        boolean locked = s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING;
        boolean filter = IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, s.state == State.CLOSED,
                s.isolationVoidActive, false, locked, false);
        if (!filter) {
            preVoidGates.remove(id);
        }
        return filter;
    }

    // ------------------------------------------------------------------ task-82/91/94: locked metadata (team/scoreboard/bossbar/player list)

    /**
     * C-10 safety: when a player who was gated in preVoidGates resolves via an exempt/auto-auth
     * path without entering/restoring from void, resync position, world border, level info, and
     * chunks so the client never stalls on terrain loading or spawns into an empty void.
     */
    private void resyncWorldAfterPreVoidBypass(ServerPlayer player) {
        if (player == null || player.connection == null || server == null) {
            return;
        }
        try {
            ServerLevel level = player.serverLevel();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
            player.connection.send(new ClientboundInitializeBorderPacket(level.getWorldBorder()));
            server.getPlayerList().sendLevelInfo(player, level);
            level.getChunkSource().removeEntity(player);
            level.getChunkSource().addEntity(player);
        } catch (Throwable t) {
            LOG.debug("UniLogin: pre-void bypass world resync failed ({})", t.getClass().getSimpleName());
        }
    }

    private void resyncMetadataForBypass(ServerPlayer player) {
        try {
            clearClientMetadataBeforeRestore(player);
            resyncPlayerListAfterAuth(player);
            resyncScoreboardAndBossBarsAfterAuth(player);
        } catch (Throwable t) {
            LOG.debug("UniLogin: pre-void bypass metadata resync failed ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * task-82/94: true for the whole locked void episode (pre-void join window and while inside
     * unilogin:void): other players' player-list entries, other player info channels (team,
     * bossbar, scoreboard, other chat, join/leave messages) are suppressed. Authenticated players,
     * explicit lockdown, exempt sessions and void-failed lockdown fallbacks are never filtered.
     */
    public boolean shouldFilterLockedInfo(ServerPlayer player) {
        if (player == null || cfg == null || server == null
                || !protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            return false;
        }
        Session s = sessions.get(player.getUUID());
        if (s == null || s.state == State.CLOSED || s.isolationVoidFailed) {
            return false;
        }
        return s.state == State.UNAUTHENTICATED || s.state == State.AUTHENTICATING;
    }

    /** task-82/91/94: true while the server intentionally sends a player-list/team/scoreboard/bossbar sync packet. */
    public boolean isIsolationListSyncBypass(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        Session s = sessions.get(player.getUUID());
        return s != null && s.isolationListSyncBypass;
    }

    /**
     * task-232 (sec-auditor task-222 RISK-B): metadata-only synchronous pre-clear at the auth
     * resync entry, BEFORE any team/objective/display/bossbar packet is re-sent. Join-time
     * pre-existing client metadata objects (team/objective/score/display/bossbar already known to
     * the client) would otherwise collide with the restore's create packets ("existing team" /
     * "objective already exists" -> Network Protocol Error). Removes every client-side metadata
     * object for the current server state; the restore that follows is then idempotent.
     * Deliberately metadata-only: no player-list / Tab header-footer / server-state mutation and
     * no beginMetadataSync (that is the /logout relock path). Best-effort per object; called on
     * the server thread right before resyncPlayerListAfterAuth/resyncScoreboardAndBossBarsAfterAuth.
     */
    private void clearClientMetadataBeforeRestore(ServerPlayer player) {
        if (player == null || server == null || cfg == null
                || !protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            return;
        }
        try {
            ServerScoreboard sb = server.getScoreboard();
            if (sb != null) {
                for (PlayerTeam team : sb.getPlayerTeams()) {
                    try {
                        player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (Objective objective : sb.getObjectives()) {
                    try {
                        for (Score score : sb.getPlayerScores(objective)) {
                            // Mojmap constructor order: (method, objectiveName, owner, score)
                            player.connection.send(new ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE,
                                    objective.getName(), score.getOwner(), 0));
                        }
                    } catch (Throwable ignored) {
                        // best-effort score reset
                    }
                    try {
                        player.connection.send(new ClientboundSetObjectivePacket(objective, 1));
                    } catch (Throwable ignored) {
                        // best-effort objective remove
                    }
                }
                for (int slot = 0; slot < 19; slot++) {
                    try {
                        player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, null));
                    } catch (Throwable ignored) {
                        // best-effort display slot clear
                    }
                }
            }
            CustomBossEvents bbm = server.getCustomBossEvents();
            if (bbm != null) {
                for (CustomBossEvent bar : bbm.getEvents()) {
                    try {
                        if (bar != null && bar.getPlayers().contains(player)) {
                            player.connection.send(ClientboundBossEventPacket.createRemovePacket(bar.getId()));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: metadata pre-clear before restore failed ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * task-82: restore the complete player list (Tab: all online players) after successful
     * authentication in void mode, because the locked episode only delivered the player's own entry.
     */
    public void resyncPlayerListAfterAuth(ServerPlayer player) {
        if (player == null || server == null || cfg == null
                || !protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            return;
        }
        try {
            List<ServerPlayer> online = new ArrayList<>(server.getPlayerList().getPlayers());
            if (online.isEmpty()) {
                return;
            }
            Session s = sessions.get(player.getUUID());
            boolean bypass = s != null && s.isolationListSyncBypass;
            if (s != null) {
                s.isolationListSyncBypass = true;
            }
            try {
                player.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(online));
            } finally {
                if (s != null) {
                    s.isolationListSyncBypass = bypass;
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: player list resync after auth failed ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * task-82/94: after authentication, re-send the current server state just like vanilla
     * PlayerList.sendScoreboard + CustomBossEvents.onPlayerConnect do on join: every team, every
     * displayed objective's tracking packets, and every command boss bar the player is a viewer of.
     * The locked episode dropped all of these (initial locked has no meta); /logout clears them.
     */
    public void resyncScoreboardAndBossBarsAfterAuth(ServerPlayer player) {
        if (player == null || server == null || cfg == null
                || !protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            return;
        }
        Session s = sessions.get(player.getUUID());
        boolean bypass = s != null && s.isolationListSyncBypass;
        if (s != null) {
            s.isolationListSyncBypass = true;
        }
        try {
            ServerScoreboard sb = server.getScoreboard();
            if (sb != null) {
                for (PlayerTeam team : sb.getPlayerTeams()) {
                    try {
                        player.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                java.util.Set<Objective> seen = new HashSet<>();
                for (int slot = 0; slot < 19; slot++) {
                    Objective objective = sb.getDisplayObjective(slot);
                    if (objective != null && seen.add(objective)) {
                        try {
                            for (net.minecraft.network.protocol.Packet<?> packet : sb.getStartTrackingPackets(objective)) {
                                player.connection.send(packet);
                            }
                        } catch (Throwable ignored) {
                            // best-effort objective resync
                        }
                    }
                }
            }
            CustomBossEvents bbm = server.getCustomBossEvents();
            if (bbm != null) {
                try {
                    bbm.onPlayerConnect(player);
                } catch (Throwable ignored) {
                    // continue with direct resend below
                }
                for (CustomBossEvent bar : bbm.getEvents()) {
                    try {
                        if (bar != null && bar.getPlayers().contains(player)) {
                            player.connection.send(ClientboundBossEventPacket.createAddPacket(bar));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: scoreboard/bossbar resync after auth failed ({})", t.getClass().getSimpleName());
        } finally {
            if (s != null) {
                s.isolationListSyncBypass = bypass;
            }
        }
    }

    /**
     * task-82: /logout relock removes all other online players from the locked player's Tab (the
     * locked view only contains self again). Other-player info channels are dropped by the
     * locked-info outbound filter; auth resync re-adds everyone.
     */
    private void hideOtherPlayersInList(ServerPlayer player) {
        if (player == null || server == null || cfg == null
                || !protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            return;
        }
        try {
            List<UUID> others = new ArrayList<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p != null && !p.getUUID().equals(player.getUUID())) {
                    others.add(p.getUUID());
                }
            }
            if (others.isEmpty()) {
                return;
            }
            Session s = sessions.get(player.getUUID());
            boolean bypass = s != null && s.isolationListSyncBypass;
            if (s != null) {
                s.isolationListSyncBypass = true;
            }
            try {
                player.connection.send(new ClientboundPlayerInfoRemovePacket(others));
            } finally {
                if (s != null) {
                    s.isolationListSyncBypass = bypass;
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: hide other players on relock failed ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * task-94 (Fabric task-91): when an authenticated player is relocked (/logout), the outbound
     * filter only suppresses NEW Team/Scoreboard/BossBar packets — metadata already on the client
     * from the authenticated phase (sidebar, teams, boss bars) would remain visible. Actively clear
     * the client's model (server state untouched; auth resync re-sends it):
     *  - all teams: ClientboundSetPlayerTeamPacket.createRemovePacket(team);
     *  - all objectives: explicit ClientboundSetScorePacket(REMOVE) for every known score, then
     *    ClientboundSetObjectivePacket(objective, 1) (remove);
     *  - all 19 display slots: ClientboundSetDisplayObjectivePacket(slot, null);
     *  - every command boss bar the player is a viewer of: ClientboundBossEventPacket.createRemovePacket(id)
     *    (server viewers are NOT removed, so the auth resync's createAddPacket re-shows the bar).
     * Uses isolationListSyncBypass so these deliberate clear packets pass the locked-info filter
     * while any subsequent new metadata packets stay filtered.
     */
    private void clearScoreboardTeamBossBarForLocked(ServerPlayer player) {
        if (player == null || server == null || cfg == null
                || !protection.isVoidIsolationEnabled() || !protection.isVoidWorldLoaded()) {
            return;
        }
        Session s = sessions.get(player.getUUID());
        boolean bypass = s != null && s.isolationListSyncBypass;
        if (s != null) {
            s.isolationListSyncBypass = true;
        }
        try {
            ServerScoreboard sb = server.getScoreboard();
            if (sb != null) {
                for (PlayerTeam team : sb.getPlayerTeams()) {
                    try {
                        player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (Objective objective : sb.getObjectives()) {
                    try {
                        for (Score score : sb.getPlayerScores(objective)) {
                            // Mojmap constructor order: (method, objectiveName, owner, score)
                            player.connection.send(new ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE,
                                    objective.getName(), score.getOwner(), 0));
                        }
                    } catch (Throwable ignored) {
                        // best-effort score reset
                    }
                    try {
                        player.connection.send(new ClientboundSetObjectivePacket(objective, 1));
                    } catch (Throwable ignored) {
                        // best-effort objective remove
                    }
                }
                for (int slot = 0; slot < 19; slot++) {
                    try {
                        player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, null));
                    } catch (Throwable ignored) {
                        // best-effort display slot clear
                    }
                }
            }
            CustomBossEvents bbm = server.getCustomBossEvents();
            if (bbm != null) {
                for (CustomBossEvent bar : bbm.getEvents()) {
                    try {
                        if (bar != null && bar.getPlayers().contains(player)) {
                            player.connection.send(ClientboundBossEventPacket.createRemovePacket(bar.getId()));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: clear locked metadata failed ({})", t.getClass().getSimpleName());
        } finally {
            if (s != null) {
                s.isolationListSyncBypass = bypass;
            }
        }
    }

    /** Called from the RETURN of {@code handleClientInformation}: immediate late-locale refresh. */
    public void onClientInformation(ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            Session s = sessions.get(player.getUUID());
            if (s != null && s.state != State.CLOSED) {
                refreshLocale(s);
            }
        } catch (Throwable ignored) {
            // locale refresh is cosmetic; never disturb vanilla ClientSettings handling
        }
    }

    /** Look-only movement packet while locked: allowed through vanilla, anchor yaw/pitch follow it. */
    public void onLockedLook(ServerPlayer player, float yaw, float pitch) {
        if (player == null) {
            return;
        }
        try {
            protection.onLockedLook(player, yaw, pitch);
        } catch (Throwable ignored) {
            // tick enforcement remains authoritative
        }
    }

    /**
     * task-182: returns true when the move packet must be cancelled (the position actually changed
     * and was snapped back / lockdown-cancelled). Unchanged PosRot / look-only returns false so
     * vanilla applies the rotation.
     */
    public boolean onLockedMove(ServerPlayer player, double x, double y, double z, float yaw, float pitch) {
        if (player == null) {
            return false;
        }
        try {
            return protection.onLockedMove(player, x, y, z, yaw, pitch);
        } catch (Throwable ignored) {
            // tick enforcement remains authoritative; fail-closed: cancel the packet
            return true;
        }
    }

    // ------------------------------------------------------------------ PreAuth gate

    /** Public wrapper used by admin commands to dispatch a PreAuth event from the main thread. */
    public boolean dispatchPreAuthPublic(UUID playerId, String username, AuthSource source, AuthMethod method,
                                         boolean registrationAttempt) {
        return dispatchPreAuthNow(playerId, username, source, method, registrationAttempt);
    }

    private boolean dispatchPreAuthBlocking(UUID playerId, String username, AuthSource source, AuthMethod method,
                                            boolean registrationAttempt) {
        MinecraftServer srv = server;
        if (srv == null) {
            return true; // no server attached (unit-test/business logic use): allow
        }
        if (srv.isSameThread()) {
            return dispatchPreAuthNow(playerId, username, source, method, registrationAttempt);
        }
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        try {
            srv.execute(() -> {
                try {
                    f.complete(dispatchPreAuthNow(playerId, username, source, method, registrationAttempt));
                } catch (Throwable t) {
                    f.complete(false);
                }
            });
        } catch (RejectedExecutionException e) {
            return false;
        }
        try {
            Boolean r = f.get(2, TimeUnit.SECONDS);
            return Boolean.TRUE.equals(r);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean dispatchPreAuthNow(UUID playerId, String username, AuthSource source, AuthMethod method,
                                       boolean registrationAttempt) {
        UniLoginPreAuthEvent ev = new UniLoginPreAuthEvent(System.currentTimeMillis(), playerId, username,
                source == null ? AuthSource.UNKNOWN : source, method == null ? AuthMethod.PASSWORD : method,
                registrationAttempt);
        ApiBridge.dispatch(ev);
        return !ev.isCancelled();
    }

    // ------------------------------------------------------------------ reload

    /** Atomic config reload. Never changes storage/threads; returns diagnostics and applies language. */
    public ConfigLoader.ReloadOutcome reloadConfig() {
        ConfigLoader.ReloadOutcome out = ConfigLoader.reload(gameDir, cfg, LOG);
        if (out.ok) {
            this.cfg = out.config;
            this.i18n.reload(out.config);
            this.audit.reconfigure(out.config);
            this.reconnectDelayMs = out.config.reconnectInitialDelayMs;
            LOG.info("UniLogin: configuration reloaded ({} invalid key(s) kept old/default values, {} restart-required group(s))",
                    out.invalidKeys.size(), out.restartRequired.size());
            try {
                onReminderConfigChanged();
            } catch (Throwable t) {
                LOG.warn("UniLogin: reminder reload update failed ({})", t.getClass().getSimpleName());
            }
            try {
                protection.onConfigReloaded();
            } catch (Throwable t) {
                LOG.warn("UniLogin: isolation reload update failed ({})", t.getClass().getSimpleName());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ API Backend implementation

    @Override
    public boolean isAuthenticated(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && (s.state == State.AUTHENTICATED || s.state == State.EXEMPT);
    }

    @Override
    public boolean isAuthenticatedByName(String usernameLower) {
        for (Session s : sessions.values()) {
            if (s.usernameLower.equals(usernameLower)) {
                return s.state == State.AUTHENTICATED || s.state == State.EXEMPT;
            }
        }
        return false;
    }

    @Override
    public boolean isRegistered(String usernameLower) {
        try {
            return storage.read(c -> AccountDao.existsByName(c, cfg.tablePrefix, usernameLower));
        } catch (StorageException e) {
            throw new UniLoginApiException("Storage unavailable during isRegistered", e);
        }
    }

    @Override
    public CompletableFuture<Boolean> isRegisteredAsync(String usernameLower) {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        boolean submitted;
        try {
            submitted = submitAuth(() -> {
                try {
                    f.complete(storage.read(c -> AccountDao.existsByName(c, cfg.tablePrefix, usernameLower)));
                } catch (Throwable t) {
                    f.completeExceptionally(new UniLoginApiException("Storage unavailable during isRegisteredAsync", t));
                }
            });
        } catch (Throwable t) {
            f.completeExceptionally(new UniLoginApiException("Storage unavailable during isRegisteredAsync", t));
            return f;
        }
        if (!submitted) {
            f.completeExceptionally(new UniLoginApiException("Authentication pool is saturated"));
        }
        return f;
    }

    @Override
    public AuthSource getAuthSource(UUID playerId) {
        Session s = sessions.get(playerId);
        return s == null ? AuthSource.UNKNOWN : s.apiSource;
    }

    @Override
    public AuthState getAuthState(UUID playerId) {
        Session s = sessions.get(playerId);
        if (s == null) {
            return AuthState.UNAUTHENTICATED;
        }
        switch (s.state) {
            case AUTHENTICATED:
                return AuthState.AUTHENTICATED;
            case EXEMPT:
                return AuthState.EXEMPT;
            case AUTHENTICATING:
                return AuthState.AUTHENTICATING;
            case UNAUTHENTICATED:
            case CLOSED:
            default:
                return AuthState.UNAUTHENTICATED;
        }
    }

    @Override
    public UUID getPlayerUuid(String username) {
        if (username == null || username.isEmpty()) {
            return null;
        }
        String lower = username.toLowerCase(Locale.ROOT);
        if (lower.length() > 32) {
            return null;
        }
        for (int i = 0; i < username.length(); i++) {
            char c = username.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return null;
            }
        }
        for (Session s : sessions.values()) {
            if (s.usernameLower.equals(lower)) {
                return s.uuid;
            }
        }
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public boolean isServerThread() {
        MinecraftServer srv = server;
        if (srv != null) {
            try {
                return srv.isSameThread();
            } catch (Throwable ignored) {
                // fall through
            }
        }
        return "Server thread".equals(Thread.currentThread().getName());
    }

    @Override
    public void registerPremiumVerifier(PremiumVerifier verifier) {
        // actual storage handled by ApiBridge; nothing further needed here
    }

    @Override
    public void unregisterPremiumVerifier(String providerId) {
        // actual storage handled by ApiBridge
    }

    // ------------------------------------------------------------------ command support

    /** Returns the online session by canonical/lower name, or null. */
    public Session sessionByName(String name) {
        if (name == null) {
            return null;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (Session s : sessions.values()) {
            if (s.usernameLower.equals(lower)) {
                return s;
            }
        }
        return null;
    }

    /** Re-locks an authenticated player in place (chat command logout / admin relock). */
    public void relockAfterLogout(Session s, LogoutReason reason, boolean sendChatLogout, boolean kick) {
        if (s == null || s.state == State.CLOSED) {
            return;
        }
        ServerPlayer p = player(s.uuid);
        boolean wasAuthenticated = s.state == State.AUTHENTICATED;
        final boolean wasCompatible = s.hello && s.clientCompatible;
        final int prevMode = s.mode;
        // UX standard §2/§3: /logout returns a registered account to the Login form (persistent
        // [ Login ] title + /login subtitle + GUI Login form); self-unregister returns to Register.
        if (reason == LogoutReason.SELF_UNREGISTER) {
            s.form = Protocol.FORM_REGISTER;
        } else if (reason == LogoutReason.COMMAND_LOGOUT) {
            s.form = Protocol.FORM_LOGIN;
        }
        s.state = State.UNAUTHENTICATED;
        s.apiSource = AuthSource.UNKNOWN;
        s.remainingAttempts = cfg.maxFailuresPerConnection;
        s.authEpoch++;
        s.attemptToken++;
        s.inFlight = false;
        s.pendingRequestId = 0;
        s.pendingAction = 0;
        s.challengeSent = false;
        s.currentNonce = null;
        s.nonceLedger.clear();
        destroyKeys(s);
        s.accountId = null;
        long now = System.currentTimeMillis();
        s.episodeStart = now;
        s.deadlineActive = true;
        s.authDeadline = now + cfg.authTimeoutSeconds * 1000L;
        s.lastAcceptedAt = 0;
        s.graceStartTick = -1;
        s.graceDelivered = false;
        s.nextReminderAt = 0;
        s.nextChatReminderAt = 0;
        s.suppressNextChatGuide = false;
        s.isolationListSyncBypass = false;
        s.isolationVoidFailed = false;
        clearTitle(s, p);
        if (wasAuthenticated) {
            ApiBridge.dispatch(new UniLoginLogoutEvent(now, s.uuid, s.username, reason));
        }
        if (kick) {
            sendKickPacket(s, Protocol.ERR_ADMIN_DISCONNECT, 0);
            return;
        }
        if (p == null) {
            return;
        }
        try {
            protection.onLockStarted(s);
        } catch (Throwable ignored) {
            // ignore
        }
        preVoidGates.remove(s.uuid);
        // task-82/94: hide other players and actively clear metadata already received while
        // authenticated (new locked metadata packets stay filtered; auth resync restores them).
        try {
            hideOtherPlayersInList(p);
            clearScoreboardTeamBossBarForLocked(p);
        } catch (Throwable t) {
            LOG.debug("UniLogin: relock metadata cleanup failed ({})", t.getClass().getSimpleName());
        }
        int forcedMode = LoginModePolicy.forcedMode(cfg.loginMode);
        if (!wasCompatible) {
            s.mode = 0;
        } else if (forcedMode != 0) {
            s.mode = forcedMode;
        }
        requestRsa(s, s.authEpoch);
        boolean compatible = s.hello && s.clientCompatible;
        boolean guiMode = s.mode == Protocol.MODE_GUI;
        if (sendChatLogout) {
            // UX standard §3: GUI compatible -> no chat line (GUI reopens directly); CHAT compatible
            // -> exactly one "Logged out. [Window login]" line; vanilla -> one line + /login hint.
            ClientViewPolicy.LogoutChat kind = ClientViewPolicy.logoutChat(compatible, guiMode);
            sendLogoutLine(s, p, kind);
            if (kind == ClientViewPolicy.LogoutChat.NONE) {
                s.nextReminderAt = 0;
                s.nextChatReminderAt = 0;
            } else {
                s.suppressNextChatGuide = true; // no extra guide when the fresh RSA key installs
                s.graceDelivered = true; // nohello/vanilla: the logout line itself is the only guide
                if (!compatible) {
                    s.mode = Protocol.MODE_CHAT;
                }
                int interval = cfg.chatReminderIntervalSeconds;
                if (LoginModePolicy.forcedChatChannels(cfg.loginMode, s.incompatible, s.mode)) {
                    if (cfg.chatLoginShowTitle) {
                        sendPersistentTitleStart(s, p);
                    } else {
                        clearTitle(s, p);
                        s.nextReminderAt = 0;
                    }
                    s.nextChatReminderAt = (cfg.chatLoginShowChat && interval > 0)
                            ? System.currentTimeMillis() + interval * 1000L : 0;
                } else if (ClientViewPolicy.reminderEnabled(interval)) {
                    if (ReminderStyle.persistentTitleEnabled(cfg.chatReminderDisplay, interval)) {
                        sendPersistentTitleStart(s, p);
                    } else {
                        s.nextReminderAt = System.currentTimeMillis() + interval * 1000L;
                    }
                }
            }
        }
    }

    /** Kicks an online player with an admin-disconnect reason and localized key. */
    public void adminKick(Session s, String key, LogoutReason logoutReason, boolean dispatchLogout) {
        if (s == null) {
            return;
        }
        boolean wasAuthenticated = s.state == State.AUTHENTICATED;
        if (wasAuthenticated && dispatchLogout && logoutReason != null) {
            ApiBridge.dispatch(new UniLoginLogoutEvent(System.currentTimeMillis(), s.uuid, s.username, logoutReason));
        }
        sendKickPacket(s, Protocol.ERR_ADMIN_DISCONNECT, 0);
        disconnect(s, key, java.util.Collections.emptyMap());
        cleanupSession(s, true);
    }

    /** Called when the RSA key is ready on the main thread for an episode that had a pending Hello in GUI mode. */
    public void onRsaInstalledForSession(Session s) {
        // currently handled inline in requestRsa's main callback
    }

    public boolean submitAuth(Runnable r) {
        try {
            authPool.execute(r);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    public boolean submitCrypto(Runnable r) {
        try {
            cryptoPool.execute(r);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    public void postToMain(Runnable r) {
        MinecraftServer srv = server;
        if (srv == null) {
            r.run();
            return;
        }
        try {
            srv.execute(r);
        } catch (RejectedExecutionException e) {
            // server is stopping: drop callback (sessions are being cleaned up)
        }
    }

    /** Pool sizes for diagnostics/tests. */
    public int authPoolQueueRemaining() {
        return authPool.getQueue().remainingCapacity();
    }

    public int cryptoPoolQueueRemaining() {
        return cryptoPool.getQueue().remainingCapacity();
    }
}
