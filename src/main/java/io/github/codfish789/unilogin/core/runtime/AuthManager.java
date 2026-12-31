package io.github.codfish789.unilogin.core.runtime;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.LogoutReason;
import io.github.codfish789.unilogin.api.RegistrationTrigger;
import io.github.codfish789.unilogin.api.event.UniLoginAuthFailureEvent;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.ApiBackend;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.password.PasswordPolicy;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.PendingRestore;
import io.github.codfish789.unilogin.core.storage.Storage;
import io.github.codfish789.unilogin.core.storage.StorageException;
import io.github.codfish789.unilogin.core.util.StrictUtf8;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side authentication state machine, account logic, chat-command handling, admin
 * operations, audit and public API backend. All player state is keyed by {@link UUID}; no
 * Minecraft player object is ever retained.
 */
public final class AuthManager implements ApiBackend {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    // Local (non-wire) command error codes, above the wire ResultCode range 0..37.
    private static final int E_TARGET_NOT_FOUND = 101;
    private static final int E_INVALID_ARGUMENT = 102;
    private static final int E_UUID_ALREADY_BOUND = 103;
    private static final int E_UUID_IN_USE = 104;
    private static final int E_NO_PENDING_MIGRATION = 105;
    private static final int E_NOT_SUPPORTED = 106;
    private static final int E_TARGET_NOT_ONLINE = 107;
    private static final int E_PLAYER_ONLY = 108;
    private static final int E_COMMAND_NOT_ALLOWED = 109;
    private static final int E_CONFIRM_REQUIRED = 110;
    private static final int E_PURGE_MIN_DAYS = 111;
    private static final int E_NO_PERMISSION = 112;

    static String errKey(int code) {
        switch (code) {
            case E_TARGET_NOT_FOUND: return "unilogin.error.target_not_found";
            case E_INVALID_ARGUMENT: return "unilogin.error.invalid_argument";
            case E_UUID_ALREADY_BOUND: return "unilogin.error.uuid_already_bound";
            case E_UUID_IN_USE: return "unilogin.error.uuid_in_use";
            case E_NO_PENDING_MIGRATION: return "unilogin.error.no_pending_migration";
            case E_NOT_SUPPORTED: return "unilogin.error.not_supported";
            case E_TARGET_NOT_ONLINE: return "unilogin.error.target_not_online";
            case E_PLAYER_ONLY: return "unilogin.error.player_only";
            case E_COMMAND_NOT_ALLOWED: return "unilogin.error.command_not_allowed";
            case E_CONFIRM_REQUIRED: return "unilogin.error.confirm_required";
            case E_PURGE_MIN_DAYS: return "unilogin.error.purge_min_days";
            case E_NO_PERMISSION: return "unilogin.error.no_permission";
            default: return ResultCode.errorKey(code);
        }
    }

    static String errName(int code) {
        switch (code) {
            case E_TARGET_NOT_FOUND: return "ERR_TARGET_NOT_FOUND";
            case E_INVALID_ARGUMENT: return "ERR_INVALID_ARGUMENT";
            case E_UUID_ALREADY_BOUND: return "ERR_UUID_ALREADY_BOUND";
            case E_UUID_IN_USE: return "ERR_UUID_IN_USE";
            case E_NO_PENDING_MIGRATION: return "ERR_NO_PENDING_MIGRATION";
            case E_NOT_SUPPORTED: return "ERR_NOT_SUPPORTED";
            case E_TARGET_NOT_ONLINE: return "ERR_TARGET_NOT_ONLINE";
            case E_PLAYER_ONLY: return "ERR_PLAYER_ONLY";
            case E_COMMAND_NOT_ALLOWED: return "ERR_COMMAND_NOT_ALLOWED";
            case E_CONFIRM_REQUIRED: return "ERR_CONFIRM_REQUIRED";
            case E_PURGE_MIN_DAYS: return "ERR_PURGE_MIN_DAYS";
            case E_NO_PERMISSION: return "ERR_NO_PERMISSION";
            default: return code >= 0 && code <= 37 ? ResultCode.name(code) : "ERR_UNKNOWN";
        }
    }

    public static final class Actor {
        public final UUID uuid;
        public final String name;
        public final String ip;
        public final boolean console;
        public final int opLevel;

        public Actor(UUID uuid, String name, String ip, boolean console, int opLevel) {
            this.uuid = uuid;
            this.name = name;
            this.ip = ip;
            this.console = console;
            this.opLevel = opLevel;
        }
    }

    private static final class NonceEntry {
        long expiresAt;
        boolean consumed;
    }

    private static final class PendingMigration {
        final String uuid;
        final long seenAt;
        final long accountId;
        final String oldLower;

        PendingMigration(String uuid, long seenAt, long accountId, String oldLower) {
            this.uuid = uuid;
            this.seenAt = seenAt;
            this.accountId = accountId;
            this.oldLower = oldLower;
        }
    }

    private static final class PendingPurge {
        final int days;
        final long expireAt;

        PendingPurge(int days, long expireAt) {
            this.days = days;
            this.expireAt = expireAt;
        }
    }

    private static final class Ctx {
        UUID key;
        String username;
        String lower;
        String incomingUuid;
        String offlineUuid;
        boolean offlineArrival;
        boolean strongPremium;
        String ip;
        boolean ipConfirmed;
        int remainingAttempts;
        String pendingKey;
    }

    private static final class Outcome {
        int code = 33;
        int action;
        int authMethod;
        boolean authenticated;
        boolean newAccount;
        boolean firstSet;
        boolean migrated;
        boolean premiumAuto;
        boolean ipSession;
        AuthSource source = AuthSource.UNKNOWN;
        AuthSource oldSource;
        long accountId;
        String boundUuid;
        int remainingAttempts = -1;
        long banRemainingMs;
        long retryAfterMs;
        Account account;
        boolean conflict;
        String conflictAction;
        boolean terminal;
        int failedAttempts;
    }

    /** Per-connection authentication state. Mutable fields are touched on the server main thread. */
    public static final class Session {
        public final UUID key;
        public final String username;
        public final String usernameLower;
        public final String offlineUuid;
        public final String incomingUuid;
        public final boolean offlineArrival;
        public volatile AuthState state = AuthState.UNAUTHENTICATED;
        public volatile AuthSource authSource = AuthSource.UNKNOWN;
        public volatile boolean loaded;
        /** 1.19.4: filter-only session created at placeNewPlayer HEAD; promoted by onPlayerJoin. */
        public boolean earlyPlaceholder;
        public boolean exempt;
        public boolean hello;
        public boolean clientCompatible;
        public boolean incompatible;
        public volatile int mode = 0;
        public volatile boolean closed;
        private LockedVitals vitals;
        public int pendingPostChallenge;
        public int form = Protocol.FORM_LOGIN;
        public String clientLocale;
        public String clientModVersion;
        public long joinedAt;
        public long authDeadline;
        public long challengeExpiresAt = Long.MAX_VALUE;
        public long graceDeadline;
        public long lastAcceptedAt;
        public long lastGuiOpenAt;
        public long lastReminderAt;
        public int remainingAttempts;
        public int violations;
        public boolean challengeSent;
        public long epoch;
        public long attemptToken;
        public boolean inFlight;
        public int authOpToken;
        public long pendingRequestId;
        public byte[] nonce;
        public KeyPair keyPair;
        public byte[] rsaPublicKeyDer;
        public boolean rsaReady;
        public long rsaToken;
        public boolean strongPremium;
        public boolean renameNeeded;
        public boolean migrationNeeded;
        public boolean restoring;
        public PendingRestore pendingRow;
        public String anchorDim;
        public double anchorX;
        public double anchorY;
        public double anchorZ;
        public float anchorYaw;
        public float anchorPitch;
        public boolean anchorSet;
        public boolean chatGuided;
        /** Forced-CHAT serverAnnouncement chat line is sent at most once per connection. */
        public boolean chatAnnouncementSent;
        // UX_STANDARD reminder/title state
        public long lastGuidanceAt;
        public boolean reminderActive;
        public long nextReminderAt;
        public boolean titleActive;
        public long nextTitleRefreshAt;
        // task-78: last actionbar values (per-second countdown + real attempts), -1 = none yet
        public int titleSeconds = -1;
        public int titleAttempts = -1;
        // UX_STANDARD void isolation state (return anchor + original game mode)
        public boolean inVoid;
        public boolean voidIsolationFailed;
        public boolean returningFromVoid;
        public boolean listSyncBypass;
        public long lastCorrectionAt;
        public String returnDim;
        public double returnX;
        public double returnY;
        public double returnZ;
        public float returnYaw;
        public float returnPitch;
        public int returnGameMode;
        public boolean returnAnchorSet;
        public final LinkedHashMap<String, NonceEntry> nonces = new LinkedHashMap<>();
        public volatile long lastActivityAt;

        Session(UUID key, String username, String incomingUuid, String offlineUuid, boolean offlineArrival) {
            this.key = key;
            this.username = username;
            this.usernameLower = username.toLowerCase(Locale.ROOT);
            this.incomingUuid = incomingUuid;
            this.offlineUuid = offlineUuid;
            this.offlineArrival = offlineArrival;
            this.joinedAt = System.currentTimeMillis();
        }
    }

    private volatile Config config;
    private final Path configPath;
    private final Path gameDir;
    private volatile I18n i18n;
    private volatile AuditLog audit;
    private final Storage storage;
    private final RuntimeBridge bridge;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, PendingMigration> pendingMigrations = Collections.synchronizedMap(
            new LinkedHashMap<String, PendingMigration>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PendingMigration> eldest) {
                    return size() > 1024;
                }
            });
    private final Map<String, PendingPurge> pendingPurges = Collections.synchronizedMap(
            new LinkedHashMap<String, PendingPurge>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PendingPurge> eldest) {
                    return size() > 256;
                }
            });
    private final CopyOnWriteArrayList<UniLoginEventListener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, PremiumVerifier> premiumVerifiers = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor authPool;
    private final ThreadPoolExecutor cryptoPool;
    private volatile boolean stopping;
    private volatile long pendingRestoreWarnAt;

    public AuthManager(Config config, Path configPath, Path gameDir, I18n i18n, AuditLog audit, Storage storage,
                       RuntimeBridge bridge) {
        this.config = config;
        this.configPath = configPath;
        this.gameDir = gameDir;
        this.i18n = i18n;
        this.audit = audit;
        this.storage = storage;
        this.bridge = bridge;
        int cpus = Runtime.getRuntime().availableProcessors();
        int authSize = config.threads.authPoolSize > 0 ? config.threads.authPoolSize : Math.max(2, Math.min(4, cpus));
        int cryptoSize = config.threads.cryptoPoolSize > 0 ? config.threads.cryptoPoolSize : Math.max(2, Math.min(4, cpus));
        this.authPool = pool("UniLogin-Auth", authSize, config.threads.authQueueCapacity);
        this.cryptoPool = pool("UniLogin-Crypto", cryptoSize, config.threads.cryptoQueueCapacity);
    }

    private static ThreadPoolExecutor pool(final String prefix, int size, int capacity) {
        final AtomicInteger n = new AtomicInteger();
        ThreadFactory tf = new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, prefix + "-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
        return new ThreadPoolExecutor(size, size, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(Math.max(16, capacity)), tf, new ThreadPoolExecutor.AbortPolicy());
    }

    public Config config() {
        return config;
    }

    public Storage storage() {
        return storage;
    }

    public I18n i18n() {
        return i18n;
    }

    public RuntimeBridge bridge() {
        return bridge;
    }

    /** Sends a localized system message using the player's current resolved locale (thread-safe). */
    public void sendLocalized(UUID playerId, String key, Object... args) {
        Session s = sessions.get(playerId);
        String loc = s != null ? locale(s) : config.language.defaultLocale;
        bridge.chat(playerId, i18n.text(loc, key, args));
    }

    public String prefix(UUID playerId) {
        Session s = sessions.get(playerId);
        String loc = s != null ? locale(s) : config.language.defaultLocale;
        return i18n.text(loc, "unilogin.chat.prefix");
    }

    public void closeAudit() {
        AuditLog a = audit;
        if (a != null) {
            a.close();
        }
    }

    /** True until auth, exemption, or quit, including a pending disconnect. */
    public boolean isLocked(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && !s.exempt && s.state != AuthState.AUTHENTICATED && s.state != AuthState.EXEMPT;
    }

    /** task-78: true when a live session for this UUID already exists (early join prepared it). */
    public boolean hasSession(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && !s.closed;
    }

    /**
     * true when only a pre-void filter placeholder exists for this connection (1.19.4 Forge: the
     * placeholder is created at {@code PlayerList.placeNewPlayer} HEAD and promoted by
     * {@link #onPlayerJoin} from {@code PlayerLoggedInEvent}, once the player is in the PlayerList
     * and its connection exists).
     */
    public boolean hasPendingEarlyJoin(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && !s.closed && s.earlyPlaceholder;
    }

    /**
     * 1.19.4 Forge P1-2: filter-only placeholder installed before vanilla sends the Login packet's
     * overworld chunks/entities/positions. It makes the pre-void outbound and locked-info filters
     * active for the whole join window; the full join (storage lookup, void teleport, Challenge,
     * guide) runs from {@code PlayerLoggedInEvent} when the player is really online. The placeholder
     * is removed/replaced by {@link #onPlayerJoin} (promotion); it is not a usable auth session.
     */
    public void onPlayerEarlyJoin(UUID playerId, String name) {
        if (stopping || playerId == null || name == null) {
            return;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.length() > 16 || lower.length() > 32 || hasControl(name)) {
            return;
        }
        Session existing = sessions.get(playerId);
        if (existing != null && !existing.closed) {
            return;
        }
        for (Session other : sessions.values()) {
            if (!other.key.equals(playerId) && other.usernameLower.equals(lower)) {
                return; // duplicate name: the normal login/join guard rejects this connection
            }
        }
        Session s = new Session(playerId, name, playerId.toString(), offlineUuid(name), true);
        s.epoch = 1;
        s.joinedAt = now();
        s.lastActivityAt = s.joinedAt;
        s.state = AuthState.UNAUTHENTICATED;
        s.clientCompatible = false;
        s.remainingAttempts = Math.max(1, config.auth.maxFailuresPerConnection);
        s.earlyPlaceholder = true;
        sessions.put(playerId, s);
    }

    public double[] anchor(UUID playerId) {
        Session s = sessions.get(playerId);
        if (s == null || !s.anchorSet) {
            return null;
        }
        return new double[]{s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch};
    }

    public String anchorDimension(UUID playerId) {
        Session s = sessions.get(playerId);
        return s == null ? null : s.anchorDim;
    }

    /** task-78: true while a locked session is void-isolated (hard movement freeze applies). */
    public boolean isVoidLocked(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && !s.closed && !s.exempt && s.inVoid
                && s.state != AuthState.AUTHENTICATED && s.state != AuthState.EXEMPT;
    }

    /** task-78: look-only packets stay allowed; keep the anchor rotation in sync with the camera. */
    public void onLookPacket(UUID playerId, float yaw, float pitch) {
        Session s = sessions.get(playerId);
        if (s != null && s.anchorSet && Float.isFinite(yaw) && Float.isFinite(pitch)) {
            s.anchorYaw = yaw;
            s.anchorPitch = pitch;
        }
    }

    /**
     * task-78 P1-2: whether outbound world-data packets must be suppressed for this player because
     * they are locked and still in the pre-void join window. False for authenticated/exempt/closed
     * sessions, explicit lockdown, already-in-void, returning from void, or when the void dimension
     * is unavailable (the failed fallback is plain lockdown and must deliver world data).
     */
    public boolean shouldFilterPreVoidOutbound(UUID playerId, String playerDimension) {
        Session s = sessions.get(playerId);
        if (s == null) {
            return false;
        }
        boolean locked = !s.exempt && !s.closed && s.state != AuthState.AUTHENTICATED && s.state != AuthState.EXEMPT;
        return IsolationPolicy.shouldFilterPreVoidOutbound(voidEffective(), bridge.voidDimensionLoaded(), true,
                s.closed, s.inVoid, s.returningFromVoid, s.voidIsolationFailed, locked,
                IsolationPolicy.isVoidDimension(playerDimension));
    }

    /** Metadata stays hidden during lockdown, void, and asynchronous restore, even on fallback. */
    public boolean shouldFilterLockedInfo(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && !s.closed && !s.exempt
                && (s.state == AuthState.UNAUTHENTICATED || s.state == AuthState.AUTHENTICATING);
    }

    /** task-82/93: true while the server intentionally sends a resync/hide/clear packet. */
    public boolean isListSyncBypass(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && s.listSyncBypass;
    }

    public void setListSyncBypass(UUID playerId, boolean bypass) {
        Session s = sessions.get(playerId);
        if (s != null) {
            s.listSyncBypass = bypass;
        }
    }

    /** Called after a locked player respawns so the anchor follows the respawn point. */
    public void onRespawn(UUID playerId) {
        Session s = sessions.get(playerId);
        if (s == null || s.exempt || s.closed || s.state == AuthState.AUTHENTICATED) {
            return;
        }
        releaseLockedVitals(s);
        updateLockedVitals(s);
        double[] pos = bridge.position(playerId);
        if (pos != null && pos.length >= 5) {
            s.anchorDim = bridge.dimension(playerId);
            s.anchorX = pos[0];
            s.anchorY = pos[1];
            s.anchorZ = pos[2];
            s.anchorYaw = (float) pos[3];
            s.anchorPitch = (float) pos[4];
            s.anchorSet = true;
        }
    }

    public boolean isStopping() {
        return stopping;
    }

    private long now() {
        return bridge.now();
    }

    // ------------------------------------------------------------------ helpers

    private String locale(Session s) {
        if (s != null && config.language.useClientLocale && s.clientLocale != null) {
            return s.clientLocale;
        }
        return config.language.defaultLocale;
    }

    private void chat(Session s, String key, Object... args) {
        String loc = locale(s);
        // Central formatting: every chat/system feedback template that references {prefix} (or
        // {guiButton}) gets those defaults injected unless the caller already supplied them. This
        // prevents literal "{prefix}" leaking into player-visible command feedback.
        String template = i18n.template(loc, key);
        List<Object> all = new ArrayList<>(Arrays.asList(args));
        if (template.contains("{prefix}") && !hasArg(all, "prefix")) {
            all.add("prefix");
            all.add(i18n.text(loc, "unilogin.chat.prefix"));
        }
        if (template.contains("{guiButton}") && !hasArg(all, "guiButton")) {
            all.add("guiButton");
            all.add(i18n.text(loc, "unilogin.chat.button.gui"));
        }
                // Never leak raw placeholders in player-visible chat feedback: fill any missing
        // numeric argument from the live config/session (mirrors the GUI errorText helper).
        if (template.contains("{min}") && !hasArg(all, "min")) {
            all.add("min");
            all.add(config.security.password.minLength);
        }
        if (template.contains("{max}") && !hasArg(all, "max")) {
            all.add("max");
            all.add(config.security.password.maxLength);
        }
        if (template.contains("{limit}") && !hasArg(all, "limit")) {
            all.add("limit");
            all.add(config.registration.maxAccountsPerIp);
        }
        if (template.contains("{millis}") && !hasArg(all, "millis")) {
            int minInterval = Math.max(0, config.protocol.minSubmitIntervalMs);
            all.add("millis");
            all.add(Math.max(1L, s.lastAcceptedAt + minInterval - now()));
        }        bridge.chat(s.key, i18n.text(loc, key, all.toArray()));
    }

    private static boolean hasArg(List<Object> args, String name) {
        for (int i = 0; i + 1 < args.size(); i += 2) {
            if (name.equals(args.get(i))) {
                return true;
            }
        }
        return false;
    }

    private void send(Session s, int type, byte[] frame) {
        bridge.sendFrame(s.key, type, frame);
    }

    private void sendError(Session s, int code) {
        send(s, Protocol.S2C_ERROR, ProtocolCodec.error(code, Protocol.VERSION, 0L));
    }

    private void sendAuthResult(Session s, int action, long requestId, int code, int remaining, long retryAfterMs,
                                long banRemainingMs, int authMethod) {
        int rem = Math.max(0, Math.min(255, remaining));
        send(s, Protocol.S2C_AUTH_RESULT, ProtocolCodec.authResult(action, requestId, code, rem, retryAfterMs,
                banRemainingMs, authMethod));
    }

    private void sendModeState(Session s, int guiOpen, int reason) {
        sendModeState(s, s.mode, guiOpen, reason);
    }

    private void sendModeState(Session s, int mode, int guiOpen, int reason) {
        send(s, Protocol.S2C_MODE_STATE, ProtocolCodec.modeState(mode == 0 ? Protocol.UI_MODE_CHAT : mode, guiOpen,
                reason, remainingSeconds(s)));
    }

    private int remainingSeconds(Session s) {
        return (int) Math.max(1L, (s.authDeadline - now() + 999L) / 1000L);
    }

    private void audit(String level, String event, String actor, String actorUuid, String actorIp, String action,
                       String target, String targetUuid, String result, String reason, Map<String, Object> detail) {
        AuditLog a = audit;
        if (a != null) {
            a.record(level, event, actor, actorUuid, actorIp, action, target, targetUuid, result, reason, detail);
        }
    }

    private void auditSystem(String event, String action, String target, String result, String reason,
                             Map<String, Object> detail) {
        audit("INFO", event, "SYSTEM", null, null, action, target, null, result, reason, detail);
    }

    private void fire(UniLoginEvent event) {
        for (UniLoginEventListener l : listeners) {
            try {
                l.onUniLoginEvent(event);
            } catch (Throwable t) {
                LOG.warn("UniLogin API listener threw {} (isolated)", t.getClass().getSimpleName());
            }
        }
    }

    private boolean firePreAuth(Session s, AuthSource source, AuthMethod method, boolean registrationAttempt) {
        UniLoginPreAuthEvent ev = new UniLoginPreAuthEvent(s.key, s.username, source, method, registrationAttempt);
        fire(ev);
        return !ev.isCancelled();
    }

    private String kickKey(int code) {
        switch (code) {
            case ResultCode.ERR_ACCOUNT_TEMP_BANNED:
                return "unilogin.kick.accountTempBanned";
            case ResultCode.ERR_IP_TEMP_BANNED:
                return "unilogin.kick.ipTempBanned";
            case ResultCode.ERR_TOO_MANY_ATTEMPTS:
                return "unilogin.kick.tooManyAttempts";
            case ResultCode.ERR_IDLE_TIMEOUT:
                return "unilogin.kick.timeout";
            case ResultCode.ERR_IDENTITY_CONFLICT:
                return "unilogin.kick.identityConflict";
            case ResultCode.ERR_STORAGE_UNAVAILABLE:
                return "unilogin.kick.storageUnavailable";
            case ResultCode.ERR_SHUTTING_DOWN:
                return "unilogin.kick.shuttingDown";
            case ResultCode.ERR_RESTORE_FAILED:
                return "unilogin.kick.restoreFailed";
            case ResultCode.ERR_ADMIN_DISCONNECT:
                return "unilogin.kick.adminDisconnect";
            case ResultCode.ERR_REGISTER_DISABLED:
                return "unilogin.kick.registerDisabled";
            case ResultCode.ERR_PROTOCOL_VERSION:
                return "unilogin.kick.protocolMismatch";
            case ResultCode.ERR_PREAUTH_DENIED:
                return "unilogin.kick.preauthDenied";
            case ResultCode.ERR_INTERNAL:
                return "unilogin.kick.internalError";
            default:
                return "unilogin.kick.generic";
        }
    }

    private void kickDisconnect(Session s, int code, long banRemainingMs, String messageKey, Object... extraArgs) {
        String text;
        if (messageKey != null) {
            List<Object> args = new ArrayList<>();
            args.add("minutes");
            args.add(Math.max(1L, (banRemainingMs + 59999L) / 60000L));
            if (extraArgs != null) {
                args.addAll(Arrays.asList(extraArgs));
            }
            text = i18n.text(locale(s), messageKey, args.toArray());
        } else {
            String key = kickKey(code);
            if (ResultCode.ERR_IDLE_TIMEOUT == code) {
                text = i18n.text(locale(s), key, "seconds", config.protocol.authTimeoutSeconds);
            } else if (ResultCode.ERR_ACCOUNT_TEMP_BANNED == code || ResultCode.ERR_IP_TEMP_BANNED == code) {
                text = i18n.text(locale(s), key, "minutes", Math.max(1L, (banRemainingMs + 59999L) / 60000L));
            } else {
                text = i18n.text(locale(s), key);
            }
        }
        bridge.disconnect(s.key, text);
        closeSession(s);
    }

    private boolean isTerminalCode(int code) {
        return code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || code == ResultCode.ERR_IP_TEMP_BANNED
                || code == ResultCode.ERR_TOO_MANY_ATTEMPTS || code == ResultCode.ERR_IDENTITY_CONFLICT
                || code == ResultCode.ERR_STORAGE_UNAVAILABLE;
    }

    // ------------------------------------------------------------------ join / quit / tick

    /**
     * Early anti-impersonation admission check for the platform layer. It is called before the
     * vanilla player list touches any existing connection, so a duplicate login (same UUID or
     * same case-insensitive username, whether the existing session is locked or authenticated)
     * is refused at the earliest point and the online player is never kicked or overwritten.
     *
     * <p>This method only inspects the in-memory session table and writes one audit record; it
     * never mutates a session, touches storage or sends a protocol frame. Platform layers must
     * skip this check when authentication is dormant/exempt (RUNTIME §3.6), as they do for the
     * regular join path.</p>
     *
     * @return the localized disconnect text when this join must be refused, otherwise {@code null}
     */
    public String preJoinReject(UUID playerId, String name, UUID incomingUuid) {
        if (stopping || playerId == null || name == null || name.isEmpty()) {
            return null;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        String incoming = incomingUuid == null ? null : incomingUuid.toString();
        Session existingKey = sessions.get(playerId);
        if (existingKey != null) {
            // Same UUID as an online session (locked or authenticated): refuse the newcomer only.
            // actorIp is null: at this pre-Play stage the newcomer is not a player yet, and the
            // bridge can only resolve the IP of the existing (online) session sharing this UUID.
            audit("WARN", "ALREADY_ONLINE", name, playerId.toString(), null, "deny_online",
                    existingKey.username, existingKey.incomingUuid, "DENIED", "ERR_ALREADY_ONLINE",
                    AuditLog.detail("incomingUuid", incoming));
            return i18n.text(config.language.defaultLocale, "unilogin.kick.alreadyOnline");
        }
        boolean offlineArrival = incoming == null || incoming.equals(offlineUuid(name));
        for (Session other : sessions.values()) {
            if (other.key.equals(playerId)) {
                continue;
            }
            if (other.usernameLower.equals(lower)
                    || (!offlineArrival && incoming != null && incoming.equals(other.incomingUuid))) {
                audit("WARN", "ALREADY_ONLINE", name, playerId.toString(), null, "deny_online",
                        other.username, other.incomingUuid, "DENIED", "ERR_ALREADY_ONLINE",
                        AuditLog.detail("incomingUuid", incoming));
                return i18n.text(config.language.defaultLocale, "unilogin.kick.alreadyOnline");
            }
        }
        return null;
    }

    public void onPlayerJoin(UUID playerId, String name, UUID incomingUuid, boolean exempt, boolean strongPremium) {
        if (stopping) {
            bridge.disconnect(playerId, i18n.text(locale(null), "unilogin.kick.shuttingDown"));
            return;
        }
        long now = now();
        // UX_STANDARD §5.2: stale playerdata left in unilogin:void (crash/force-kill) is rescued to
        // the overworld spawn with a normal game mode before the regular join flow starts.
        if (IsolationPolicy.isVoidDimension(bridge.dimension(playerId)) && !rescueStaleVoid(playerId)) {
            bridge.disconnect(playerId, i18n.text(locale(null), "unilogin.kick.restoreFailed"));
            return;
        }
        String offlineDerived = offlineUuid(name);
        String incoming = incomingUuid == null ? null : incomingUuid.toString();
        boolean offlineArrival = incoming == null || incoming.equals(offlineDerived);
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (name == null || name.isEmpty() || name.length() > 16 || lower.length() > 32 || hasControl(name)) {
            bridge.disconnect(playerId, i18n.text(locale(null), "unilogin.kick.generic"));
            return;
        }
        Session existingKey = sessions.get(playerId);
        if (existingKey != null && !exempt) {
            if (existingKey.earlyPlaceholder && !existingKey.closed) {
                // 1.19.4 Forge: promote the pre-void filter placeholder created at placeNewPlayer
                // HEAD into the real session (player is now in the PlayerList with a connection).
                sessions.remove(playerId, existingKey);
            } else {
                // Same UUID already locked/online: never kick the existing connection.
                bridge.disconnect(playerId, i18n.text(locale(null), "unilogin.kick.alreadyOnline"));
                return;
            }
        }
        for (Session other : sessions.values()) {
            if (other.key.equals(playerId)) {
                continue;
            }
            if (other.usernameLower.equals(lower) || (!offlineArrival && incoming != null && incoming.equals(other.incomingUuid))) {
                String msg = i18n.text(config.language.defaultLocale, "unilogin.kick.alreadyOnline");
                audit("WARN", "ALREADY_ONLINE", name, playerId.toString(), bridge.playerIp(playerId), "deny_online", other.username,
                        other.incomingUuid, "DENIED", "ERR_ALREADY_ONLINE", AuditLog.detail("incomingUuid", incoming));
                bridge.disconnect(playerId, msg);
                return;
            }
        }
        Session s = new Session(playerId, name, incoming, offlineDerived, offlineArrival);
        s.epoch = 1;
        s.joinedAt = now;
        s.lastActivityAt = now;
        s.exempt = exempt;
        s.strongPremium = strongPremium && !offlineArrival;
        s.clientCompatible = false;
        s.remainingAttempts = Math.max(1, config.auth.maxFailuresPerConnection);
        if (exempt) {
            s.state = AuthState.EXEMPT;
            s.loaded = true;
            s.authSource = s.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.OFFLINE;
            sessions.put(playerId, s);
            return;
        }
        s.state = AuthState.UNAUTHENTICATED;
        s.authDeadline = now + config.protocol.authTimeoutSeconds * 1000L;
        s.graceDeadline = now + Math.max(0, config.protocol.noClientGraceTicks) * 50L;
        sessions.put(playerId, s);
        updateLockedVitals(s);
        final long epoch = s.epoch;

        CompletableFuture<Optional<Account>> byName = storage.findByName(lower);
        CompletableFuture<Optional<Account>> byUuid = offlineArrival ? CompletableFuture.completedFuture(Optional.empty())
                : storage.findByUuid(incoming);
        final boolean offline = offlineArrival;
        byName.thenCombine(byUuid, (n, u) -> {
            Object[] pair = new Object[]{n, u};
            return pair;
        }).whenComplete((pair, err) -> bridge.runOnMain(() -> {
            if (!isCurrent(s, epoch)) {
                return;
            }
            if (err != null) {
                LOG.error("UniLogin storage read failed during join: {}", rootName(err));
                failClosedJoin(s, ResultCode.ERR_STORAGE_UNAVAILABLE);
                return;
            }
            @SuppressWarnings("unchecked")
            Optional<Account> nameAcc = (Optional<Account>) pair[0];
            @SuppressWarnings("unchecked")
            Optional<Account> uuidAcc = (Optional<Account>) pair[1];
            finishJoin(s, epoch, nameAcc.orElse(null), uuidAcc.orElse(null), offline);
        }));
    }

    private static String rootName(Throwable t) {
        Throwable c = t;
        while (c instanceof CompletionException && c.getCause() != null) {
            c = c.getCause();
        }
        return c.getClass().getSimpleName();
    }

    private static boolean hasControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }

    public static String offlineUuid(String username) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private boolean isCurrent(Session s, long epoch) {
        return sessions.get(s.key) == s && s.epoch == epoch && !s.closed && !stopping;
    }

    /** Backward-compatible no-op kept for potential external callers; all state is tick-driven. */
    private void finishJoin(Session s, long epoch, Account nameAcc, Account uuidAcc, boolean offlineArrival) {
        long now = now();
        // Strong-premium evidence (SPI; Forge layer also checks online-mode and TrueUUID) is evaluated
        // before resolution because rename/auto-provision decisions depend on it.
        if (!s.offlineArrival && !s.strongPremium) {
            s.strongPremium = checkSpi(s);
        }
        Account account = null;
        boolean renameNeeded = false;
        boolean migrationNeeded = false;
        String conflictAction = null;
        if (offlineArrival) {
            if (nameAcc != null && !AuthSource.OFFLINE.name().equals(nameAcc.authSource)) {
                denyConflict(s, "premium_bound_offline", uuidAcc);
                return;
            }
            account = nameAcc;
        } else {
            if (uuidAcc != null) {
                if (!uuidAcc.usernameLower.equals(s.usernameLower)) {
                    boolean canRename = s.strongPremium
                            && (AuthSource.PREMIUM_VERIFIED.name().equals(uuidAcc.authSource)
                            || AuthSource.UNKNOWN.name().equals(uuidAcc.authSource));
                    if (!canRename) {
                        denyConflict(s, "uuid_conflict", uuidAcc);
                        return;
                    }
                    if (nameAcc != null && nameAcc.id != uuidAcc.id) {
                        denyConflict(s, "rename_conflict", uuidAcc);
                        return;
                    }
                    renameNeeded = true;
                }
                account = uuidAcc;
            } else if (nameAcc != null) {
                if (AuthSource.OFFLINE.name().equals(nameAcc.authSource)) {
                    rememberPendingMigration(s, nameAcc);
                    if ("REQUIRE_MIGRATION".equals(config.premium.conflictPolicy)) {
                        migrationNeeded = true;
                        account = nameAcc;
                    } else {
                        audit("WARN", "IDENTITY_CONFLICT", "SYSTEM", null, null, "deny_conflict", s.username,
                                s.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT",
                                AuditLog.detail("policy", config.premium.conflictPolicy, "existingSource", nameAcc.authSource));
                        denyConflict(s, "deny_conflict", nameAcc);
                        return;
                    }
                } else {
                    rememberPendingMigration(s, nameAcc);
                    audit("WARN", "IDENTITY_CONFLICT", "SYSTEM", null, null, "uuid_conflict", s.username,
                            s.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT",
                            AuditLog.detail("policy", config.premium.conflictPolicy, "existingSource", nameAcc.authSource));
                    denyConflict(s, "uuid_conflict", nameAcc);
                    return;
                }
            }
        }
        if (account != null && account.banUntil > now) {
            long rem = account.banUntil - now;
            broadcastAuditBanMaybe(account, now);
            bridge.sendFrame(s.key, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_ACCOUNT_TEMP_BANNED, rem));
            kickDisconnect(s, ResultCode.ERR_ACCOUNT_TEMP_BANNED, rem, null);
            return;
        }
        // SCHEMA §3.3.2: strongly trusted premium arrival without an account auto-provisions a
        // PREMIUM_VERIFIED row (password_hash NULL). Without strong evidence nothing is provisioned.
        if (account == null && !offlineArrival && s.strongPremium) {
            beginPremiumProvision(s, epoch, now);
            return;
        }
        if (account != null && !account.hasPassword() && !s.strongPremium) {
            // SCHEMA §3.3.1: a PREMIUM_VERIFIED row without password cannot be used (or given a
            // password) without strong evidence; Fail-Closed.
            denyConflict(s, "premium_unverified", account);
            return;
        }
        if (account == null && !config.registration.allowRegistration) {
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.registerDisabled"));
            closeSession(s);
            return;
        }
        s.renameNeeded = renameNeeded;
        s.migrationNeeded = migrationNeeded;
        if (account != null) {
            s.authSource = AuthSource.valueOf(account.authSource);
            s.form = account.hasPassword() ? Protocol.FORM_LOGIN : Protocol.FORM_REGISTER;
        } else {
            s.authSource = AuthSource.UNKNOWN;
            s.form = Protocol.FORM_REGISTER;
        }
        final Account resolved = account;
        prepareJoin(s, resolved, false, () -> {
            startEpisode(s, now());
            maybeAutoLogin(s, resolved, now());
        });
    }

    /**
     * Auto-provisions a strongly trusted premium account on first join (SCHEMA §3.3.2). The DB write
     * runs on the bounded auth pool; the session stays locked (loaded=false, no Challenge) until it
     * completes. PREMIUM_AUTO_PASS/PREMIUM_OPTIONAL authenticate immediately without a password;
     * REQUIRE_ALL keeps the player locked and opens the first-set-password (REGISTER) flow.
     */
    private void beginPremiumProvision(final Session s, final long epoch, long now) {
        final boolean requireAll = "REQUIRE_ALL".equals(config.premium.policy);
        if (requireAll && !config.registration.allowRegistration) {
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.registerDisabled"));
            closeSession(s);
            return;
        }
        final String ip = bridge.playerIp(s.key);
        s.loaded = false;
        try {
            authPool.execute(() -> {
                try {
                    Storage.NewAccount na = new Storage.NewAccount();
                    na.usernameLower = s.usernameLower;
                    na.usernameCanonical = s.username;
                    na.uuid = s.incomingUuid;
                    na.offlineUuid = s.offlineUuid;
                    na.authSource = AuthSource.PREMIUM_VERIFIED.name();
                    na.passwordHash = null;
                    na.registerIp = ip;
                    na.registerTime = now();
                    na.lastLoginTime = 0L;
                    na.lastLoginIp = null;
                    na.passwordUpdatedAt = 0L;
                    na.sessionEpoch = 0L;
                    final long id = Storage.now(storage.insertAccount(na));
                    if (!requireAll) {
                        long n = now();
                        if (!Storage.now(storage.recordLoginSuccessGuarded(id, n, ip, false, null, 0L, null, null))) {
                            throw new StorageException("premium account changed during provisioning");
                        }
                    }
                    Account created = Storage.now(storage.findById(id)).orElse(null);
                    if (created == null) {
                        throw new StorageException("provisioned account vanished");
                    }
                    bridge.runOnMain(() -> {
                        if (!isCurrent(s, epoch) || s.closed) {
                            return;
                        }
                        s.strongPremium = true;
                        s.authSource = AuthSource.PREMIUM_VERIFIED;
                        s.renameNeeded = false;
                        s.migrationNeeded = false;
                        if (!requireAll) {
                            prepareJoin(s, created, true, () -> finishRestore(s, () -> {
                                // Passwordless auto pass: no Challenge was sent, so no proactive AR is needed.
                                s.epoch++;
                                s.attemptToken++;
                                s.inFlight = false;
                                s.state = AuthState.AUTHENTICATED;
                                releaseLockedVitals(s);
                                bridge.onAuthInfoResync(s.key);
                                s.remainingAttempts = 0xFF;
                                s.form = Protocol.FORM_LOGIN;
                                s.nonces.clear();
                                s.nonce = null;
                                s.keyPair = null;
                                s.rsaPublicKeyDer = null;
                                s.rsaReady = false;
                                s.challengeSent = false;
                                s.challengeExpiresAt = Long.MAX_VALUE;
                                auditSystem("REGISTER", "premium_auto", s.username, "SUCCESS", null,
                                        AuditLog.detail("authSource", "PREMIUM_VERIFIED", "registerIp", ip));
                                fire(new UniLoginRegisterEvent(s.key, s.username, AuthSource.PREMIUM_VERIFIED,
                                        RegistrationTrigger.PREMIUM_AUTO_PROVISION));
                                fire(new UniLoginAuthSuccessEvent(s.key, s.username, AuthSource.PREMIUM_VERIFIED,
                                        AuthMethod.PREMIUM_AUTO));
                                auditSystem("AUTH_SUCCESS", "premium_auto", s.username, "SUCCESS", null,
                                        AuditLog.detail("method", "PREMIUM_AUTO", "policy", config.premium.policy));
                            }, () -> { }));
                        } else {
                            s.form = Protocol.FORM_REGISTER;
                            prepareJoin(s, created, false, () -> startEpisode(s, now()));
                        }
                    });
                } catch (StorageException e) {
                    if (e.isUniqueViolation()) {
                        // Lost a race: reload the existing account and continue as a normal join.
                        bridge.runOnMain(() -> {
                            if (!isCurrent(s, epoch) || s.closed) {
                                return;
                            }
                            storage.findByName(s.usernameLower).whenComplete((opt, err) -> bridge.runOnMain(() -> {
                                if (!isCurrent(s, epoch) || s.closed) {
                                    return;
                                }
                                if (err != null || !opt.isPresent()) {
                                    failClosedJoin(s, ResultCode.ERR_STORAGE_UNAVAILABLE);
                                    return;
                                }
                                Account acc = opt.get();
                                s.strongPremium = s.strongPremium || checkSpi(s);
                                if (!acc.hasPassword() && !s.strongPremium) {
                                    denyConflict(s, "premium_unverified", acc);
                                    return;
                                }
                                s.authSource = AuthSource.valueOf(acc.authSource);
                                s.form = acc.hasPassword() ? Protocol.FORM_LOGIN : Protocol.FORM_REGISTER;
                                prepareJoin(s, acc, false, () -> {
                                    startEpisode(s, now());
                                    maybeAutoLogin(s, acc, now());
                                });
                            }));
                        });
                    } else {
                        LOG.error("UniLogin premium provisioning failed: {}", e.getMessage());
                        bridge.runOnMain(() -> {
                            if (isCurrent(s, epoch) && !s.closed) {
                                failClosedJoin(s, ResultCode.ERR_STORAGE_UNAVAILABLE);
                            }
                        });
                    }
                } catch (Throwable t) {
                    LOG.error("UniLogin premium provisioning failed: {}", t.getClass().getSimpleName());
                    bridge.runOnMain(() -> {
                        if (isCurrent(s, epoch) && !s.closed) {
                            failClosedJoin(s, ResultCode.ERR_STORAGE_UNAVAILABLE);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.storageUnavailable"));
            closeSession(s);
        }
    }

    private void rememberPendingMigration(Session s, Account nameAcc) {
        synchronized (pendingMigrations) {
            pendingMigrations.put(s.usernameLower, new PendingMigration(s.incomingUuid, now(), nameAcc.id,
                    nameAcc.usernameLower));
        }
    }

    private boolean checkSpi(Session s) {
        for (PremiumVerifier v : premiumVerifiers.values()) {
            try {
                PremiumStatus status = v.getStatus(UUID.fromString(s.incomingUuid), s.username);
                if (status != null && status.isPremium()) {
                    return true;
                }
            } catch (Throwable t) {
                LOG.warn("UniLogin premium verifier {} failed: {}", v.id(), t.getClass().getSimpleName());
            }
        }
        return false;
    }

    private void broadcastAuditBanMaybe(Account account, long now) {
        // TEMP_BAN is audited when the ban is triggered; here we only keep WARN-level visibility.
    }

    private void denyConflict(Session s, String action, Account account) {
        audit("WARN", "IDENTITY_CONFLICT", s.username, s.key.toString(), bridge.playerIp(s.key), action, s.username,
                s.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT",
                AuditLog.detail("policy", config.premium.conflictPolicy, "existingUuid", account == null ? null : account.uuid,
                        "incomingUuid", s.incomingUuid));
        bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.identityConflict"));
        closeSession(s);
    }

    private void failClosedJoin(Session s, int code) {
        bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.storageUnavailable"));
        closeSession(s);
    }

    private void prepareJoin(Session s, Account account, boolean autoPass, Runnable ready) {
        // Even with both options disabled a previous server may still hold the player's items.
        s.loaded = false;
        final long epoch = s.epoch;
        storage.findPendingRestore(s.key.toString()).whenComplete((found, error) -> bridge.runOnMain(() -> {
            if (!isCurrent(s, epoch) || !bridge.isOnline(s.key)) {
                return;
            }
            if (error != null) {
                restoreFailure(s, "lookup_failed");
                return;
            }
            Config.Protection protection = config.protection;
            boolean inventory = !autoPass && protection != null && protection.inventoryBackup != null
                    && protection.inventoryBackup.enabled;
            boolean spawn = !autoPass && protection != null && protection.safeSpawn != null && protection.safeSpawn.enabled;
            if (found.isPresent()) {
                lockWithSnapshot(s, found.get(), spawn, ready);
                return;
            }
            if (!inventory && !spawn) {
                if (!autoPass) {
                    beginLockIsolation(s);
                }
                s.loaded = true;
                ready.run();
                return;
            }
            try {
                double[] pos = bridge.position(s.key);
                String dim = bridge.dimension(s.key);
                if (pos == null || pos.length < 5 || dim == null || dim.isEmpty()) {
                    restoreFailure(s, "missing_position");
                    return;
                }
                byte[] backup = inventory ? bridge.captureInventoryGzip(s.key) : null;
                if (inventory && backup == null) {
                    restoreFailure(s, "capture_failed");
                    return;
                }
                long created = now();
                PendingRestore row = new PendingRestore(s.key.toString(), account == null ? null : account.id,
                        dim, pos[0], pos[1], pos[2], (float) pos[3], (float) pos[4], backup,
                        backup == null ? null : "unilogin:nbt-gzip-v1", backup == null ? null : sha256Hex(backup),
                        created, created);
                if (!validSnapshot(s, row)) {
                    restoreFailure(s, "invalid_capture");
                    return;
                }
                // No challenge, inventory mutation or teleport before the durable commit completes.
                storage.claimPendingRestore(row).whenComplete((saved, failure) -> bridge.runOnMain(() -> {
                    if (!isCurrent(s, epoch) || !bridge.isOnline(s.key)) {
                        return;
                    }
                    if (failure != null || saved == null) {
                        restoreFailure(s, "write_failed");
                        return;
                    }
                    lockWithSnapshot(s, saved, spawn, ready);
                }));
            } catch (RuntimeException ex) {
                restoreFailure(s, "capture_failed");
            }
        }));
    }

    private void lockWithSnapshot(Session s, PendingRestore row, boolean spawn, Runnable ready) {
        if (!validSnapshot(s, row)) {
            restoreFailure(s, "invalid_snapshot");
            return;
        }
        s.pendingRow = row;
        try {
            // A previous restore may have saved the player before a failed SQL delete.
            // The validated row still owns those items even if new backups were disabled.
            if (row.inventoryBackup != null && !bridge.clearInventory(s.key)) {
                restoreFailure(s, "clear_failed");
                return;
            }
            if (spawn && !bridge.teleportToSafeSpawn(s.key)) {
                restoreFailure(s, "safe_spawn_failed");
                return;
            }
            // Keep void active when a snapshot survives a change of protection settings.
            beginLockIsolation(s);
        } catch (RuntimeException ex) {
            restoreFailure(s, "isolation_failed");
            return;
        }
        s.loaded = true;
        ready.run();
    }

    private void anchorAtPlayer(Session s) {
        double[] pos = bridge.position(s.key);
        if (pos != null && pos.length >= 5) {
            s.anchorDim = bridge.dimension(s.key);
            s.anchorX = pos[0];
            s.anchorY = pos[1];
            s.anchorZ = pos[2];
            s.anchorYaw = (float) pos[3];
            s.anchorPitch = (float) pos[4];
            s.anchorSet = true;
        }
    }

    // A stale vanilla player file can be rescued to spawn, but a pending row must have a real
    // destination. Do not replace or consume the only record of an invalid return location.
    private boolean validSnapshot(Session s, PendingRestore row) {
        if (row == null || !s.key.toString().equals(row.playerKey) || row.dimension == null || row.dimension.isEmpty()
                || IsolationPolicy.isVoidDimension(row.dimension)
                || !Double.isFinite(row.posX) || !Double.isFinite(row.posY) || !Double.isFinite(row.posZ)
                || !Float.isFinite(row.yaw) || !Float.isFinite(row.pitch)) {
            return false;
        }
        if (row.inventoryBackup == null) {
            return row.backupFormat == null && row.backupSha256 == null;
        }
        if (!"unilogin:nbt-gzip-v1".equals(row.backupFormat) || row.backupSha256 == null
                || row.backupSha256.length() != 64 || !sha256Hex(row.inventoryBackup).equals(row.backupSha256)) {
            return false;
        }
        try {
            validateInventoryGzip(row.inventoryBackup);
            return bridge.validateInventoryGzip(s.key, row.inventoryBackup);
        } catch (Exception ex) {
            return false;
        }
    }

    private void restoreFailure(Session s, String reason) {
        LOG.error("UniLogin pending_restore failed for {}: {}", s.username, reason);
        audit("ERROR", "RESTORE_FAILURE", "SYSTEM", null, null, "restore", s.username, s.key.toString(),
                "ERROR", "ERR_RESTORE_FAILED", AuditLog.detail("reasonCategory", reason));
        if (s.challengeSent) {
            send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_RESTORE_FAILED, 0L));
        }
        bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.restoreFailed"));
        closeSession(s);
    }

    private static String sha256Hex(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private void startEpisode(Session s, long now) {
        s.rsaReady = false;
        s.challengeSent = false;
        s.nonces.clear();
        s.nonce = null;
        s.challengeExpiresAt = Long.MAX_VALUE;
        s.state = AuthState.UNAUTHENTICATED;
        s.authDeadline = now + config.protocol.authTimeoutSeconds * 1000L;
        s.graceDeadline = now + Math.max(0, config.protocol.noClientGraceTicks) * 50L;
        s.lastReminderAt = 0;
        s.lastGuiOpenAt = 0;
        s.chatGuided = false;
        s.lastGuidanceAt = 0;
        s.reminderActive = false;
        s.nextReminderAt = 0;
        if (s.titleActive) {
            clearTitle(s);
        }
        s.remainingAttempts = Math.max(1, config.auth.maxFailuresPerConnection);
        // Fresh join (pendingPostChallenge == 0) starts with no client knowledge. A relock
        // (/logout, /unregister) preserves the compatible client's hello/mode so the post-Challenge
        // OPEN_GUI (GUI mode) or chat guide (CHAT mode) can be delivered correctly.
        if (s.pendingPostChallenge == 0) {
            s.hello = false;
            s.clientCompatible = false;
            s.incompatible = false;
            s.mode = 0;
        }
        final long token = ++s.rsaToken;
        final long epoch = s.epoch;
        try {
            cryptoPool.execute(() -> {
                try {
                    KeyPair kp = Crypto.generateRsaKeyPair();
                    byte[] der = Crypto.encodeSpki(kp.getPublic());
                    bridge.runOnMain(() -> {
                        if (!isCurrent(s, epoch) || s.rsaToken != token || s.state == AuthState.AUTHENTICATED
                                || s.state == AuthState.EXEMPT || s.exempt) {
                            return;
                        }
                        s.keyPair = kp;
                        s.rsaPublicKeyDer = der;
                        s.rsaReady = true;
                        rotateChallenge(s, false);
                    });
                } catch (Throwable t) {
                    LOG.error("UniLogin RSA key generation failed: {}", t.getClass().getSimpleName());
                    bridge.runOnMain(() -> {
                        if (isCurrent(s, epoch) && s.state != AuthState.AUTHENTICATED) {
                            chat(s, "unilogin.error.internal_error");
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            LOG.error("UniLogin crypto queue saturated during episode start");
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.storageUnavailable"));
        }
    }

    private void rotateChallenge(Session s, boolean announce) {
        if (s.rsaPublicKeyDer == null) {
            return;
        }
        long now = now();
        for (NonceEntry e : s.nonces.values()) {
            if (!e.consumed) {
                e.expiresAt = Math.min(e.expiresAt, now);
            }
        }
        while (s.nonces.size() >= 32) {
            Iterator<String> it = s.nonces.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            } else {
                break;
            }
        }
        byte[] nonce = Crypto.randomBytes(Protocol.NONCE_LENGTH);
        long expires = Math.min(now + Math.max(1000, config.protocol.challengeTtlMs), s.authDeadline);
        NonceEntry entry = new NonceEntry();
        entry.expiresAt = expires;
        entry.consumed = false;
        s.nonces.put(hex(nonce), entry);
        s.nonce = nonce;
        s.challengeExpiresAt = expires;
        s.challengeSent = true;
        int ttlSec = (int) Math.max(1L, (Math.min(expires, s.authDeadline) - now + 999L) / 1000L);
        int authSec = remainingSeconds(s);
        int defaultMode = LoginModePolicy.challengeDefaultUiMode(config.ui.loginMode, config.defaultUiIsGui());
        // RUNTIME §2.1 / I18N_KEYS §4.4: title = localized unilogin.gui.title plain projection (<=128 B);
        // welcome = language.serverAnnouncement plain projection ({player} replaced, & codes stripped,
        // newlines kept, <=512 B; empty announcement -> zero bytes).
        String title = StrictUtf8.truncateUtf8(i18n.plain(locale(s), "unilogin.gui.title"), 128);
        if (title == null) {
            title = "";
        }
        // Forced CHAT with the chat channel disabled must not surface serverAnnouncement either.
        // Incompatible sessions stay on the legacy chat fallback and keep the announcement.
        String welcome = LoginModePolicy.forcedChat(config.ui.loginMode) && !config.ui.chatLogin.showChat
                && !s.incompatible ? "" : plainAnnouncementProjection(config.language.serverAnnouncement, s.username);
        byte[] frame;
        try {
            frame = ProtocolCodec.challenge(nonce, s.rsaPublicKeyDer, defaultMode, ttlSec, authSec,
                    s.remainingAttempts, config.security.password.minLength, config.security.password.maxLength,
                    config.security.password.whitelistRegex, title, welcome);
        } catch (RuntimeException e) {
            LOG.error("UniLogin failed to build challenge frame: {}", e.getClass().getSimpleName());
            return;
        }
        send(s, Protocol.S2C_AUTH_CHALLENGE, frame);
        if (s.pendingPostChallenge != 0) {
            int kind = s.pendingPostChallenge;
            s.pendingPostChallenge = 0;
            if (kind == 2 && s.hello && s.clientCompatible
                    && !LoginModePolicy.forcedChat(config.ui.loginMode)) {
                s.mode = Protocol.UI_MODE_GUI;
                s.lastGuiOpenAt = now;
                sendModeState(s, 1, Protocol.REASON_REAUTH);
                send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(s.form, remainingSeconds(s), Protocol.GUI_REASON_REAUTH));
            } else if (kind == 1) {
                sendGuide(s, false);
            }
        }
    }

    /**
     * Pure-text projection of {@code language.serverAnnouncement}: {@code {player}} replaced with the
     * player's canonical name, valid {@code &} formatting codes removed, newlines preserved, result
     * truncated on a UTF-8 code-point boundary to 512 bytes. Empty/null input yields "".
     */
    static String plainAnnouncementProjection(String announcement, String player) {
        if (announcement == null || announcement.isEmpty()) {
            return "";
        }
        String replaced = player == null ? announcement : announcement.replace("{player}", player);
        StringBuilder sb = new StringBuilder(replaced.length());
        for (int i = 0; i < replaced.length(); i++) {
            char c = replaced.charAt(i);
            if (c == '\r') {
                continue;
            }
            if (c == '&' && i + 1 < replaced.length() && I18n.isFormatCode(replaced.charAt(i + 1))) {
                i++;
                continue;
            }
            sb.append(c);
        }
        String out = StrictUtf8.truncateUtf8(sb.toString(), 512);
        return out == null ? "" : out;
    }

    private static String hex(byte[] data) {
        char[] out = new char[data.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < data.length; i++) {
            out[i * 2] = digits[(data[i] >> 4) & 0xf];
            out[i * 2 + 1] = digits[data[i] & 0xf];
        }
        return new String(out);
    }

    private void maybeAutoLogin(Session s, Account account, long now) {
        if (account == null || s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            return;
        }
        if (account.banUntil > now) {
            return;
        }
        boolean strong = s.strongPremium;
        boolean premiumAuto = false;
        boolean ipSession = false;
        if (strong && account.hasPassword() == false && AuthSource.PREMIUM_VERIFIED.name().equals(account.authSource)
                && !"REQUIRE_ALL".equals(config.premium.policy)) {
            premiumAuto = true;
        } else if (strong && "PREMIUM_AUTO_PASS".equals(config.premium.policy)
                && AuthSource.PREMIUM_VERIFIED.name().equals(account.authSource)) {
            premiumAuto = true;
        } else if (strong && "PREMIUM_OPTIONAL".equals(config.premium.policy) && !account.hasPassword()
                && AuthSource.PREMIUM_VERIFIED.name().equals(account.authSource)) {
            premiumAuto = true;
        }
        if (!premiumAuto && account.hasPassword() == false) {
            return;
        }
        if (!premiumAuto && config.session.ipSession.enabled && AuthSource.OFFLINE.name().equals(account.authSource)) {
            String ip = bridge.playerIp(s.key);
            if (ip != null && bridge.isIpConfirmed(s.key) && ip.equals(account.sessionIp)
                    && account.sessionExpireTime > now && account.banUntil <= now) {
                ipSession = true;
            }
        }
        if (!premiumAuto && !ipSession) {
            return;
        }
        final boolean usePremium = premiumAuto;
        final boolean useSession = ipSession;
        if (!firePreAuth(s, usePremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.OFFLINE,
                usePremium ? AuthMethod.PREMIUM_AUTO : AuthMethod.IP_SESSION, false)) {
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        final long token = ++s.attemptToken;
        final String ip = bridge.playerIp(s.key);
        final boolean confirmed = bridge.isIpConfirmed(s.key);
        final long deadline = s.authDeadline;
        try {
            authPool.execute(() -> {
                Outcome o;
                try {
                    long n = now();
                    Account fresh = Storage.now(storage.findById(account.id)).orElse(null);
                    o = new Outcome();
                    o.action = 0;
                    if (fresh == null) {
                        o.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    } else if (fresh.banUntil > n) {
                        o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                        o.banRemainingMs = fresh.banUntil - n;
                        o.terminal = true;
                    } else if (usePremium) {
                        boolean stillAllowed = s.strongPremium && AuthSource.PREMIUM_VERIFIED.name().equals(fresh.authSource)
                                && (!"REQUIRE_ALL".equals(config.premium.policy))
                                && ("PREMIUM_AUTO_PASS".equals(config.premium.policy) || !fresh.hasPassword());
                        if (!stillAllowed) {
                            o.code = ResultCode.ERR_INVALID_STATE;
                        } else if (!storageSuccessGuarded(fresh, n, ip, confirmed, false, null, fresh.passwordHash, o)) {
                            Account latest = Storage.now(storage.findById(fresh.id)).orElse(null);
                            long checkNow = now();
                            if (latest != null && latest.banUntil > checkNow) {
                                o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                                o.banRemainingMs = latest.banUntil - checkNow;
                                o.terminal = true;
                            } else {
                                o.code = ResultCode.ERR_INVALID_STATE;
                            }
                        } else {
                            o.code = 0;
                            o.authenticated = true;
                            o.authMethod = Protocol.AUTH_METHOD_PREMIUM_AUTO;
                            o.premiumAuto = true;
                            o.source = AuthSource.PREMIUM_VERIFIED;
                            o.account = fresh;
                        }
                    } else {
                        boolean stillAllowed = config.session.ipSession.enabled
                                && AuthSource.OFFLINE.name().equals(fresh.authSource) && ip != null && confirmed
                                && ip.equals(fresh.sessionIp) && fresh.sessionExpireTime > n && fresh.banUntil <= n;
                        if (!stillAllowed) {
                            o.code = ResultCode.ERR_INVALID_STATE;
                        } else if (!storageSuccessGuarded(fresh, n, ip, confirmed, true, null, fresh.passwordHash, o)) {
                            Account latest = Storage.now(storage.findById(fresh.id)).orElse(null);
                            long checkNow = now();
                            if (latest != null && latest.banUntil > checkNow) {
                                o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                                o.banRemainingMs = latest.banUntil - checkNow;
                                o.terminal = true;
                            } else {
                                o.code = ResultCode.ERR_INVALID_STATE;
                            }
                        } else {
                            o.code = 0;
                            o.authenticated = true;
                            o.authMethod = Protocol.AUTH_METHOD_IP_SESSION;
                            o.ipSession = true;
                            o.source = AuthSource.OFFLINE;
                            o.account = fresh;
                        }
                    }
                } catch (StorageException e) {
                    o = new Outcome();
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    o.terminal = true;
                } catch (Throwable t) {
                    o = new Outcome();
                    o.code = ResultCode.ERR_INTERNAL;
                }
                final Outcome out = o;
                bridge.runOnMain(() -> {
                    if (!isCurrent(s, s.epoch) || s.attemptToken != token || !s.inFlight) {
                        return;
                    }
                    try {
                        applyOutcome(s, token, 0, Protocol.ACTION_LOGIN, out, false, false);
                    } catch (Throwable t) {
                        LOG.error("UniLogin auto-login apply failed: {}", t.getClass().getSimpleName());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
        }
    }

    /** Atomic guarded success write that refuses to overwrite a concurrent ban or password change. */
    private boolean storageSuccessGuarded(Account fresh, long now, String ip, boolean confirmed, boolean signSession,
                                          String newHash, String expectedHash, Outcome o) {
        boolean issue = signSession && config.session.ipSession.enabled
                && AuthSource.OFFLINE.name().equals(fresh.authSource) && ip != null && confirmed;
        long expire = issue ? now + config.session.ipSession.ttlSeconds * 1000L : 0L;
        boolean updatedRow = Storage.now(storage.recordLoginSuccessGuarded(fresh.id, now, ip, issue, ip, expire,
                newHash, expectedHash));
        if (!updatedRow) {
            return false;
        }
        Account updated = Storage.now(storage.findById(fresh.id)).orElse(fresh);
        o.account = updated;
        o.accountId = fresh.id;
        o.source = AuthSource.valueOf(fresh.authSource);
        return true;
    }

    public void onPlayerQuit(UUID playerId) {
        bridge.onInfoDisconnect(playerId);
        Session s = sessions.remove(playerId);
        if (s != null) {
            releaseLockedVitals(s);
            if (s.titleActive) {
                clearTitle(s);
            }
            if (s.inVoid) {
                leaveVoidIsolation(s, true);
            }
            s.epoch++;
            s.attemptToken++;
            s.inFlight = false;
            s.nonces.clear();
            s.keyPair = null;
            s.rsaPublicKeyDer = null;
            s.state = AuthState.UNAUTHENTICATED;
        }
        for (Map.Entry<UUID, Session> e : sessions.entrySet()) {
            if (e.getValue().usernameLower.equals(playerId == null ? "\u0000" : "")) {
                // never reached; placeholder for clarity
            }
        }
    }

    public void onLocaleUpdate(UUID playerId, String locale) {
        Session s = sessions.get(playerId);
        if (s == null || locale == null) {
            return;
        }
        String normalized = I18n.normalize(locale);
        boolean changed = !normalized.equals(s.clientLocale);
        s.clientLocale = normalized;
        if (!changed || !config.language.useClientLocale || s.closed || s.exempt || s.incompatible) {
            return;
        }
        // task-71/task-78: late ClientSettings locale change refreshes the whole reminder group
        // (title + subtitle + actionbar) immediately in the new locale, without touching the
        // authDeadline, remainingAttempts, guide or Challenge. Never for GUI/chat-display/interval=0.
        // titleActive means a persistent-title reminder episode is live; for no-hello/vanilla CHAT
        // clients after /logout the session mode may still be the unknown default (0), NOT
        // UI_MODE_CHAT(2), so do not require mode==CHAT here. GUI episodes never have titleActive.
        if (s.state != AuthState.UNAUTHENTICATED || !s.titleActive || s.incompatible
                || (s.hello && s.clientCompatible && s.mode == Protocol.UI_MODE_GUI)) {
            return;
        }
        // Forced-CHAT title follows showTitle only (never chatReminderDisplay/interval), so a late
        // locale change refreshes the whole group whenever the title is actually live.
        if (LoginModePolicy.titleOn(config.ui.loginMode, s.mode, s.incompatible, config.ui.chatLogin.showTitle)) {
            startPersistentTitle(s, now());
            return;
        }
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        boolean persistent = ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval);
        if (ReminderStyle.refreshTitleOnLocaleChange(true, true, true, s.titleActive, persistent, interval > 0)) {
            startPersistentTitle(s, now());
        }
    }

    /**
     * task-71/raw69-zh (1.19.4 Forge): a compatible UniLogin client sent ClientHello with its locale,
     * which is authoritative for that session. The server-tick poll of {@code ServerPlayer
     * .getLanguage()} must not override it with the vanilla ClientSettings default (a raw/offline
     * hello client auto-sends en_US settings after login, which used to flash the whole reminder
     * group to English). Late ClientSettings changes still refresh through the dedicated
     * {@code handleClientInformation} hook (ForgeIsolationGuard.onClientSettings → onLocaleUpdate).
     */
    public boolean usesClientHelloLocale(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && !s.closed && s.hello && s.clientCompatible && !s.incompatible;
    }

    public void tick() {
        if (sessions.isEmpty()) {
            return;
        }
        long now = now();
        for (Session s : new ArrayList<>(sessions.values())) {
            try {
                tickSession(s, now);
            } catch (Throwable t) {
                LOG.error("UniLogin tick error for {}: {}", s.username, t.getClass().getSimpleName());
            }
        }
    }

    private void updateLockedVitals(Session s) {
        try {
            if (s.vitals == null) {
                s.vitals = bridge.createLockedVitals(s.key);
            }
            if (s.vitals != null) {
                s.vitals.enforce(config.protection);
            }
        } catch (RuntimeException ex) {
            // A platform hook must never prevent authentication or timeout handling.
            LOG.warn("UniLogin protection update failed for {}: {}", s.username, ex.getClass().getSimpleName());
        }
    }

    private void releaseLockedVitals(Session s) {
        LockedVitals previous = s.vitals;
        s.vitals = null;
        if (previous != null) {
            try {
                previous.release();
            } catch (RuntimeException ex) {
                LOG.warn("UniLogin protection release failed for {}: {}", s.username, ex.getClass().getSimpleName());
            }
        }
    }

    private void tickSession(Session s, long now) {
        if (s==null || s.exempt || s.closed || s.state == AuthState.EXEMPT) {
            return;
        }
        if (s.earlyPlaceholder) {
            return; // filter-only placeholder; the real join starts from PlayerLoggedInEvent
        }
        if (s.state == AuthState.AUTHENTICATED) {
            if (s.titleActive) {
                clearTitle(s);
            }
            return;
        }
        updateLockedVitals(s);
        if (!s.loaded || s.restoring) {
            if (now >= s.authDeadline) {
                timeoutKick(s);
            }
            return;
        }
        if (now >= s.authDeadline) {
            timeoutKick(s);
            return;
        }
        // UX_STANDARD §5: isolationMode reload takes effect for locked sessions.
        boolean wantVoid = voidEffective();
        if (wantVoid != s.inVoid) {
            if (wantVoid) {
                enterVoidIsolation(s);
            } else {
                leaveVoidIsolation(s, true);
            }
        }
        if (s.state == AuthState.UNAUTHENTICATED && s.rsaReady && s.challengeSent && now >= s.challengeExpiresAt
                && !s.inFlight) {
            rotateChallenge(s, true);
        }
        boolean guiMode = s.hello && s.clientCompatible && s.mode == Protocol.UI_MODE_GUI && !s.incompatible;
        if (guiMode) {
            if (s.titleActive) {
                clearTitle(s);
            }
            return;
        }
        // Grace degradation is one-shot: chatGuided guards against re-sending the first guide
        // every tick while the player never sends a ClientHello.
        if (!s.hello && !s.incompatible && !s.chatGuided && now >= s.graceDeadline) {
            s.clientCompatible = false;
            s.mode = Protocol.UI_MODE_CHAT;
            sendGuide(s, false);
        } else if (!s.chatGuided && s.hello && s.mode == Protocol.UI_MODE_CHAT) {
            sendGuide(s, false);
        }
        if (LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible)) {
            tickForcedChatChannels(s, now);
            return;
        }
        if (!s.chatGuided || s.incompatible) {
            return;
        }
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        if (interval <= 0) {
            if (s.titleActive) {
                clearTitle(s);
            }
            s.reminderActive = false;
            return;
        }
        s.reminderActive = true;
        if (ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval)) {
            if (s.state != AuthState.UNAUTHENTICATED) {
                return;
            }
            if (!s.titleActive) {
                startPersistentTitle(s, now);
            } else {
                int sec = remainingSeconds(s);
                int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
                if (now >= s.nextTitleRefreshAt || sec != s.titleSeconds || attempts != s.titleAttempts) {
                    refreshTitleActionbar(s, now, sec, attempts);
                }
            }
        } else if (now >= s.nextReminderAt && s.state == AuthState.UNAUTHENTICATED) {
            s.nextReminderAt = now + interval * 1000L;
            sendChatReminder(s);
        }
    }

    private void timeoutKick(Session s) {
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            return;
        }
        boolean hadChallenge = s.challengeSent;
        clearTitle(s);
        if (s.inVoid) {
            leaveVoidIsolation(s, true);
        }
        if (hadChallenge) {
            send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_IDLE_TIMEOUT, 0L));
        }
        bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.timeout", "seconds",
                config.protocol.authTimeoutSeconds));
        closeSession(s);
    }

    private void closeSession(Session s) {
        releaseLockedVitals(s);
        if (s.titleActive) {
            clearTitle(s);
        }
        if (s.inVoid) {
            leaveVoidIsolation(s, true);
        }
        s.closed = true;
        s.epoch++;
        s.attemptToken++;
        s.inFlight = false;
        s.nonces.clear();
        s.nonce = null;
        s.keyPair = null;
        s.rsaPublicKeyDer = null;
        s.rsaReady = false;
        s.challengeSent = false;
        s.state = AuthState.UNAUTHENTICATED;
    }

    private void sendGuide(Session s, boolean reminder) {
        if (s.incompatible || s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            return;
        }
        if (s.hello && s.clientCompatible && s.mode == Protocol.UI_MODE_GUI) {
            return;
        }
        long now = now();
        if (LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible)) {
            if (!s.chatGuided) {
                sendForcedChatEntry(s, now);
            } else if (reminder && forcedChatOn(s)
                    && config.protocol.chatReminderIntervalSeconds > 0) {
                sendForcedChatLine(s, true);
                s.nextReminderAt = now + config.protocol.chatReminderIntervalSeconds * 1000L;
            }
            return;
        }
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        boolean register = s.form == Protocol.FORM_REGISTER;
        String loc = locale(s);
        if (!s.chatGuided) {
            // UX_STANDARD §3: exactly one initial short chat guide; title-mode reminders are then
            // persistent (title + per-second subtitle) and chat-mode reminders every interval.
            s.chatGuided = true;
            s.lastGuidanceAt = now;
            s.lastReminderAt = now;
            s.nextReminderAt = now + interval * 1000L;
            s.reminderActive = interval > 0;
            String key = ClientViewPolicy.chatGuideKey(s.hello && s.mode == Protocol.UI_MODE_CHAT, register);
            String prefix = i18n.text(loc, "unilogin.chat.prefix");
            String button = (s.hello && s.clientCompatible) ? i18n.text(loc, "unilogin.chat.button.gui") : "";
            bridge.chat(s.key, i18n.text(loc, key, "prefix", prefix, "guiButton", button));
            if (ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval)) {
                startPersistentTitle(s, now);
            } else {
                clearTitle(s);
            }
            return;
        }
        if (!reminder) {
            return;
        }
        if (interval <= 0) {
            clearTitle(s);
            s.reminderActive = false;
            return;
        }
        if (ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval)) {
            if (!s.titleActive) {
                startPersistentTitle(s, now);
            } else {
                refreshTitleActionbar(s, now, remainingSeconds(s),
                        ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts));
            }
        } else {
            s.nextReminderAt = now + interval * 1000L;
            sendChatReminder(s);
        }
    }

    private void sendChatReminder(Session s) {
        String loc = locale(s);
        boolean register = s.form == Protocol.FORM_REGISTER;
        String key = register ? "unilogin.chat.guide.reminderRegister" : "unilogin.chat.guide.reminder";
        bridge.chat(s.key, i18n.text(loc, key, "prefix", i18n.text(loc, "unilogin.chat.prefix"),
                "seconds", remainingSeconds(s)));
        s.lastReminderAt = now();
    }

    // ------------------------------------------------------------------ forced CHAT title/chat channels

    private boolean forcedChatChannels(Session s) {
        return LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible);
    }

    private boolean forcedTitleOn(Session s) {
        return LoginModePolicy.titleOn(config.ui.loginMode, s.mode, s.incompatible, config.ui.chatLogin.showTitle);
    }

    private boolean forcedChatOn(Session s) {
        return LoginModePolicy.chatOn(config.ui.loginMode, s.mode, s.incompatible, config.ui.chatLogin.showChat);
    }

    /** Renders the forced-CHAT guide/reminder line (custom chatText or the built-in localization). */
    private String forcedChatLine(Session s, boolean reminder) {
        String loc = locale(s);
        boolean register = s.form == Protocol.FORM_REGISTER;
        String custom = config.ui.chatLogin.chatText;
        if (custom != null && !custom.isEmpty()) {
            String rendered = LoginModePolicy.renderChat(custom, s.username, remainingSeconds(s),
                    ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts),
                    config.security.password.minLength, config.security.password.maxLength);
            return LoginModePolicy.applyChatPrefix(rendered, i18n.text(loc, "unilogin.chat.prefix"));
        }
        String prefix = i18n.text(loc, "unilogin.chat.prefix");
        int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
        if (reminder) {
            String key = register ? "unilogin.chat.guide.reminderRegister" : "unilogin.chat.guide.reminder";
            return i18n.text(loc, key, "prefix", prefix, "seconds", remainingSeconds(s),
                    "attempts", attempts, "min", config.security.password.minLength,
                    "max", config.security.password.maxLength);
        }
        // Forced CHAT has no GUI, so the built-in guide's optional Window login button is empty.
        String key = register ? "unilogin.chat.guide.register" : "unilogin.chat.guide.login";
        return i18n.text(loc, key, "prefix", prefix, "guiButton", "");
    }

    private void sendForcedChatLine(Session s, boolean reminder) {
        bridge.chat(s.key, forcedChatLine(s, reminder));
        s.lastReminderAt = now();
    }

    /** Sends language.serverAnnouncement once per connection, before the first forced-CHAT guide. */
    private void maybeSendForcedAnnouncement(Session s) {
        if (s.chatAnnouncementSent || !forcedChatOn(s)) {
            return;
        }
        s.chatAnnouncementSent = true;
        String announcement = config.language.serverAnnouncement;
        if (announcement == null || announcement.isEmpty()) {
            return;
        }
        String rendered = LoginModePolicy.renderAnnouncement(announcement, s.username);
        if (rendered.isEmpty()) {
            return;
        }
        bridge.chat(s.key, LoginModePolicy.applyChatPrefix(rendered,
                i18n.text(locale(s), "unilogin.chat.prefix")));
    }

    /** Enters/re-enters the forced-CHAT title+chat channels (hello, mode switch, grace, relock). */
    private void sendForcedChatEntry(Session s, long now) {
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        boolean titleOn = forcedTitleOn(s);
        boolean chatOn = forcedChatOn(s);
        s.chatGuided = true;
        s.lastGuidanceAt = now;
        s.lastReminderAt = now;
        if (chatOn) {
            maybeSendForcedAnnouncement(s);
            sendForcedChatLine(s, false);
        }
        if (titleOn) {
            startPersistentTitle(s, now);
        } else {
            clearTitle(s);
        }
        s.nextReminderAt = chatOn && interval > 0 ? now + interval * 1000L : 0;
        s.reminderActive = LoginModePolicy.reminderActive(config.ui.loginMode, s.mode, s.incompatible,
                config.ui.chatLogin.showTitle, config.ui.chatLogin.showChat, interval);
    }

    /** Forced-CHAT tick: title is independent of interval; chat reminders follow showChat + interval. */
    private void tickForcedChatChannels(Session s, long now) {
        if (s.state != AuthState.UNAUTHENTICATED) {
            return;
        }
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        boolean titleOn = forcedTitleOn(s);
        boolean chatOn = forcedChatOn(s);
        if (titleOn) {
            if (!s.titleActive) {
                startPersistentTitle(s, now);
            } else {
                int sec = remainingSeconds(s);
                int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
                if (now >= s.nextTitleRefreshAt || sec != s.titleSeconds || attempts != s.titleAttempts) {
                    refreshTitleActionbar(s, now, sec, attempts);
                }
            }
        } else if (s.titleActive) {
            clearTitle(s);
        }
        if (chatOn && interval > 0 && now >= s.nextReminderAt) {
            sendForcedChatLine(s, true);
            s.nextReminderAt = now + interval * 1000L;
        }
        s.reminderActive = LoginModePolicy.reminderActive(config.ui.loginMode, s.mode, s.incompatible,
                config.ui.chatLogin.showTitle, config.ui.chatLogin.showChat, interval);
    }

    /** Reload of showTitle/showChat/titleText/chatText: immediate, without emitting a new guide. */
    private void applyForcedChatReload(Session s, long now) {
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        boolean titleOn = forcedTitleOn(s);
        boolean chatOn = forcedChatOn(s);
        s.chatGuided = true;
        s.lastGuidanceAt = now;
        s.lastReminderAt = now;
        if (titleOn) {
            startPersistentTitle(s, now);
        } else {
            clearTitle(s);
        }
        s.nextReminderAt = chatOn && interval > 0 ? now + interval * 1000L : 0;
        s.reminderActive = LoginModePolicy.reminderActive(config.ui.loginMode, s.mode, s.incompatible,
                config.ui.chatLogin.showTitle, config.ui.chatLogin.showChat, interval);
    }

    /** CHAT -> AUTO/GUI reload: online CHAT sessions fall back to the unchanged legacy logic. */
    private void releaseForcedChatOnReload(Session s, long now) {
        clearTitle(s);
        int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
        s.chatGuided = true;
        s.lastGuidanceAt = now;
        s.lastReminderAt = now;
        s.nextReminderAt = interval > 0 ? now + interval * 1000L : 0;
        s.reminderActive = interval > 0;
    }

    /** adminReload hook: forced chatLogin.* changes apply immediately to online unauthenticated CHAT sessions. */
    private void onLoginModeReload(Config old) {
        long now = now();
        for (Session s : new ArrayList<>(sessions.values())) {
            if (s.closed || s.exempt || s.state != AuthState.UNAUTHENTICATED) {
                continue;
            }
            boolean nowForced = LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible);
            boolean wasForced = LoginModePolicy.forcedChatChannels(old.ui.loginMode, s.mode, s.incompatible);
            if (nowForced) {
                applyForcedChatReload(s, now);
            } else if (wasForced) {
                releaseForcedChatOnReload(s, now);
            }
        }
    }

    private String reminderSubtitle(Session s, String loc, boolean register) {
        // task-78: subtitle is the command hint ONLY; the countdown + attempts live in the actionbar.
        return i18n.text(loc, register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login");
    }

    private String reminderActionbar(Session s, String loc, int seconds, int attempts) {
        return i18n.text(loc, "unilogin.reminder.actionbar", "seconds", seconds, "attempts", attempts);
    }

    private void startPersistentTitle(Session s, long now) {
        if (s.incompatible) {
            return;
        }
        String loc = locale(s);
        boolean register = s.form == Protocol.FORM_REGISTER;
        String plainTitle = i18n.plain(loc, register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login");
        int sec = remainingSeconds(s);
        int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
        String custom = config.ui.chatLogin.titleText;
        if (LoginModePolicy.titleOn(config.ui.loginMode, s.mode, s.incompatible, config.ui.chatLogin.showTitle)
                && custom != null && !custom.isEmpty()) {
            bridge.reminderTitleCustom(s.key, LoginModePolicy.renderTitle(custom, s.username),
                    reminderSubtitle(s, loc, register));
        } else {
            bridge.reminderTitle(s.key, plainTitle, reminderSubtitle(s, loc, register));
        }
        bridge.reminderActionbar(s.key, reminderActionbar(s, loc, sec, attempts));
        s.titleActive = true;
        s.titleSeconds = sec;
        s.titleAttempts = attempts;
        s.nextTitleRefreshAt = now + ReminderStyle.ACTIONBAR_REFRESH_MS;
    }

    /** task-78: only the actionbar (overlay) is re-sent every second; title/subtitle stay visible. */
    private void refreshTitleActionbar(Session s, long now, int seconds, int attempts) {
        if (s.incompatible) {
            return;
        }
        bridge.reminderActionbar(s.key, reminderActionbar(s, locale(s), seconds, attempts));
        s.titleSeconds = seconds;
        s.titleAttempts = attempts;
        s.nextTitleRefreshAt = now + ReminderStyle.ACTIONBAR_REFRESH_MS;
    }

    private void clearTitle(Session s) {
        if (s.titleActive) {
            bridge.clearReminderTitle(s.key);
            s.titleActive = false;
            s.titleSeconds = -1;
            s.titleAttempts = -1;
        }
    }

    // ------------------------------------------------------------------ UX_STANDARD isolation / logout

    /** void is effective only when configured and compatible protection options are off. */
    private boolean voidEffective() {
        Config.Protection p = config.protection;
        boolean safe = p != null && p.safeSpawn != null && p.safeSpawn.enabled;
        boolean inv = p != null && p.inventoryBackup != null && p.inventoryBackup.enabled;
        return IsolationPolicy.voidUsable(config.protocol.isolationMode, safe, inv);
    }

    private void beginLockIsolation(Session s) {
        if (voidEffective()) {
            if (enterVoidIsolation(s)) {
                return;
            }
            LOG.warn("UniLogin void isolation unavailable for {}; falling back to lockdown", s.username);
        }
        anchorAtPlayer(s);
    }

    /**
     * UX_STANDARD §5.2: moves a locked session into the empty {@code unilogin:void} dimension as
     * SPECTATOR at this UUID's deterministic spot, remembering the original dimension/position/
     * rotation/game mode for auth success and disconnect fallback.
     */
    private boolean enterVoidIsolation(Session s) {
        if (s.inVoid) {
            return true;
        }
        try {
            String curDim = bridge.dimension(s.key);
            if (curDim == null) {
                return false;
            }
            IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(s.key);
            if (IsolationPolicy.isVoidDimension(curDim)) {
                s.inVoid = true;
                s.voidIsolationFailed = false;
                s.returningFromVoid = false;
                s.returnDim = IsolationPolicy.OVERWORLD_DIMENSION;
                // Stale playerdata / crash left the player in void: authenticate back to the
                // overworld shared spawn in SURVIVAL (never remain in the void dimension).
                double[] sp = bridge.overworldSpawn(s.key);
                if (sp == null) {
                    s.returnAnchorSet = false;
                    return false;
                }
                s.returnX = sp[0];
                s.returnY = sp[1];
                s.returnZ = sp[2];
                s.returnYaw = (float) sp[3];
                s.returnPitch = (float) sp[4];
                s.returnGameMode = 0;
                s.returnAnchorSet = true;
                s.anchorDim = IsolationPolicy.VOID_DIMENSION;
                s.anchorX = spot.x();
                s.anchorY = spot.y();
                s.anchorZ = spot.z();
                s.anchorYaw = 0f;
                s.anchorPitch = 0f;
                s.anchorSet = true;
                return true;
            }
            double[] pos = bridge.position(s.key);
            int gm = bridge.gameMode(s.key);
            s.returnDim = IsolationPolicy.returnDimension(curDim);
            s.returnX = pos != null && pos.length >= 5 ? pos[0] : 0.5;
            s.returnY = pos != null && pos.length >= 5 ? pos[1] : 64.0;
            s.returnZ = pos != null && pos.length >= 5 ? pos[2] : 0.5;
            s.returnYaw = pos != null && pos.length >= 5 ? (float) pos[3] : 0f;
            s.returnPitch = pos != null && pos.length >= 5 ? (float) pos[4] : 0f;
            s.returnGameMode = gm;
            s.returnAnchorSet = true;
            s.voidIsolationFailed = false;
            s.returningFromVoid = false;
            // task-78 P1-2: stop the pre-void outbound filter BEFORE the game-mode change and
            // dimension teleport, so Respawn/PositionLook/void chunks are delivered normally.
            s.inVoid = true;
            s.anchorDim = IsolationPolicy.VOID_DIMENSION;
            s.anchorX = spot.x();
            s.anchorY = spot.y();
            s.anchorZ = spot.z();
            s.anchorYaw = 0f;
            s.anchorPitch = 0f;
            s.anchorSet = true;
            bridge.setGameMode(s.key, 3); // SPECTATOR: cannot break/place/interact or take damage
            boolean tp = bridge.teleport(s.key, IsolationPolicy.VOID_DIMENSION, spot.x(), spot.y(), spot.z(), 0f, 0f);
            if (!tp) {
                s.inVoid = false;
                s.voidIsolationFailed = true;
                bridge.setGameMode(s.key, gm);
                s.returnAnchorSet = false;
                return false;
            }
            bridge.setGameMode(s.key, 3);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin enter void isolation failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Leaves void isolation, restoring the original game mode and (optionally) the saved anchor.
     * If the restore fails, falls back to the overworld shared spawn with SURVIVAL so a player is
     * never stranded in the void dimension.
     */
    private boolean leaveVoidIsolation(Session s, boolean restoreAnchor) {
        if (!s.inVoid) {
            return true;
        }
        // Hardening §2.1 defense-in-depth: a void restore mutates world/game-mode/player data and
        // must only run on the server thread. Forge void paths are audited main-thread today
        // (applyOutcome runs via bridge.runOnMain; timeout/quit/kick come from server events/ticks),
        // but a stray off-thread caller (e.g. a loader disconnect callback) must never race the
        // tick: defer the restore to the server thread and leave state untouched here.
        if (!bridge.isServerThread()) {
            LOG.warn("UniLogin void restore requested off the server thread; deferring to server thread");
            bridge.runOnMain(() -> leaveVoidIsolation(s, restoreAnchor));
            return false;
        }
        // task-78 P1-2: the pre-void filter must stay off while the return teleport/chunks are sent.
        s.inVoid = false;
        s.returningFromVoid = true;
        boolean ok = true;
        try {
            int gm = s.returnAnchorSet ? s.returnGameMode : 0;
            ok = bridge.gameMode(s.key) == gm || bridge.setGameMode(s.key, gm);
            if (restoreAnchor) {
                ok &= s.returnAnchorSet && teleportFromVoid(s, IsolationPolicy.returnDimension(s.returnDim),
                        s.returnX, s.returnY, s.returnZ, s.returnYaw, s.returnPitch);
            }
            if (!ok) {
                double[] sp = bridge.overworldSpawn(s.key);
                ok = bridge.gameMode(s.key) == 0 || bridge.setGameMode(s.key, 0);
                ok &= sp != null && teleportFromVoid(s, IsolationPolicy.OVERWORLD_DIMENSION, sp[0], sp[1], sp[2],
                        (float) sp[3], (float) sp[4]);
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin leave void isolation failed: {}", t.getClass().getSimpleName());
            ok = false;
        } finally {
            s.returningFromVoid = false;
        }
        s.inVoid = !ok; // Retain the return point if a disconnect retry is needed.
        return ok;
    }

    private boolean teleportFromVoid(Session s, String dim, double x, double y, double z, float yaw, float pitch) {
        if (!bridge.teleport(s.key, dim, x, y, z, yaw, pitch)) {
            return false;
        }
        // A kicked player stays locked until vanilla removes and saves them. The next movement
        // correction must keep the restored position, including when we fell back to spawn.
        s.anchorDim = dim;
        s.anchorX = x;
        s.anchorY = y;
        s.anchorZ = z;
        s.anchorYaw = yaw;
        s.anchorPitch = pitch;
        s.anchorSet = true;
        return true;
    }

    /** Auth success: return to the saved original position/dimension and game mode. */
    private boolean leaveVoidOnAuth(Session s) {
        if (s.inVoid && !leaveVoidIsolation(s, true)) {
            return false;
        }
        s.returnAnchorSet = false;
        return true;
    }

    /** Crash/force-kill fallback: a player found in unilogin:void is returned to the overworld spawn. */
    private boolean rescueStaleVoid(UUID playerId) {
        try {
            double[] sp = bridge.overworldSpawn(playerId);
            if (sp == null) {
                return false;
            }
            boolean restored = bridge.gameMode(playerId) == 0 || bridge.setGameMode(playerId, 0);
            restored &= bridge.teleport(playerId, IsolationPolicy.OVERWORLD_DIMENSION, sp[0], sp[1], sp[2],
                    (float) sp[3], (float) sp[4]);
            if (!restored || !IsolationPolicy.OVERWORLD_DIMENSION.equals(bridge.dimension(playerId))) {
                LOG.warn("UniLogin stale-void rescue could not restore survival at overworld spawn");
                return false;
            }
            audit("WARN", "VOID_RESCUE", "SYSTEM", null, null, "stale_void_rescue", null, playerId.toString(),
                    "SUCCESS", null, AuditLog.detail("reasonCategory", "VOID_STALE"));
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin stale-void rescue failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    private ClientViewPolicy.LogoutChat logoutKind(Session s) {
        boolean compatible = s.hello && s.clientCompatible;
        return ClientViewPolicy.logoutChat(compatible, compatible && s.mode == Protocol.UI_MODE_GUI);
    }

    /** UX_STANDARD §3: /logout emits at most one short chat line (none for a GUI-mode client). */
    private void sendLogoutLine(Session s, ClientViewPolicy.LogoutChat kind) {
        if (kind == null || kind == ClientViewPolicy.LogoutChat.NONE) {
            return;
        }
        String loc = locale(s);
        String line = i18n.text(loc, "unilogin.chat.logout.success", "prefix",
                i18n.text(loc, "unilogin.chat.prefix"));
        if (kind == ClientViewPolicy.LogoutChat.WINDOW_BUTTON) {
            line = line + " " + i18n.text(loc, "unilogin.chat.button.gui");
        } else {
            String usage = i18n.text(loc, "unilogin.cmd.usage.login");
            if (!usage.isEmpty()) {
                line = line + " &7" + usage;
            }
        }
        bridge.chat(s.key, line);
    }

    // ------------------------------------------------------------------ protocol frames

    public void handleClientFrame(UUID playerId, int index, byte[] appFrame) {
        Session s = sessions.get(playerId);
        if (s == null || appFrame == null || s.closed) {
            return;
        }
        if (s.earlyPlaceholder) {
            return;
        }
        if (s.exempt || s.state == AuthState.EXEMPT) {
            if (index == Protocol.C2S_AUTH_SUBMIT) {
                sendErrorByKey(s, ResultCode.ERR_ALREADY_AUTHENTICATED);
            }
            return;
        }
        if (s.incompatible) {
            return;
        }
        if (!Protocol.isRegisteredType(index)) {
            return;
        }
        if (Protocol.isS2C(index)) {
            // Registered but wrong direction: application-level violation.
            violation(s, index, appFrame);
            return;
        }
        ProtocolCodec.HeaderStatus hs = ProtocolCodec.checkHeader(appFrame, index);
        if (hs == ProtocolCodec.HeaderStatus.VERSION_MISMATCH) {
            handleVersionMismatch(s, appFrame);
            return;
        }
        if (hs != ProtocolCodec.HeaderStatus.OK) {
            violation(s, index, appFrame);
            return;
        }
        if (appFrame.length > config.effectiveMaxInbound()) {
            violation(s, index, appFrame);
            return;
        }
        switch (index) {
            case Protocol.C2S_CLIENT_HELLO:
                onClientHello(s, appFrame);
                break;
            case Protocol.C2S_MODE_SWITCH:
                onModeSwitch(s, appFrame);
                break;
            case Protocol.C2S_AUTH_SUBMIT:
                onAuthSubmit(s, appFrame);
                break;
            default:
                break;
        }
    }

    private void sendErrorByKey(Session s, int code) {
        if (s.challengeSent || s.hello) {
            send(s, Protocol.S2C_ERROR, ProtocolCodec.error(code, Protocol.VERSION, 0L));
        }
    }

    private void handleVersionMismatch(Session s, byte[] appFrame) {
        int clientVersion = appFrame != null && appFrame.length >= 6 ? (((appFrame[4] & 0xff) << 8) | (appFrame[5] & 0xff)) : 0;
        if (!s.incompatible) {
            clearTitle(s);
            s.incompatible = true;
            s.clientCompatible = false;
            s.mode = Protocol.UI_MODE_CHAT;
            send(s, Protocol.S2C_ERROR, ProtocolCodec.error(ResultCode.ERR_PROTOCOL_VERSION, Protocol.VERSION, 0L));
            chat(s, "unilogin.chat.protocolMismatch", "clientVersion", clientVersion, "serverVersion", Protocol.VERSION);
            sendGuide(s, false);
        }
    }

    /** Handles protocol violations (8 strikes → Kick 31 + disconnect). */
    private void violation(Session s, int index, byte[] appFrame) {
        s.violations++;
        if (s.violations >= Protocol.MAX_VIOLATIONS) {
            send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_PROTOCOL_VIOLATION, 0L));
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.error.protocol_violation"));
            closeSession(s);
            return;
        }
        if (index == Protocol.C2S_AUTH_SUBMIT) {
            Long rid = ProtocolCodec.readClearRequestId(appFrame);
            if (rid != null) {
                sendAuthResult(s, 0, rid, ResultCode.ERR_BAD_REQUEST, s.remainingAttempts, 0, 0, 0);
                s.inFlight = false;
                if (s.state == AuthState.AUTHENTICATING) {
                    s.state = AuthState.UNAUTHENTICATED;
                }
                rotateChallenge(s, true);
                return;
            }
        }
        send(s, Protocol.S2C_ERROR, ProtocolCodec.error(ResultCode.ERR_BAD_REQUEST, Protocol.VERSION, 0L));
    }

    private void onClientHello(Session s, byte[] appFrame) {
        Messages.ClientHello hello;
        try {
            hello = ProtocolCodec.parseClientHello(appFrame);
        } catch (ProtocolFormatException e) {
            violation(s, Protocol.C2S_CLIENT_HELLO, appFrame);
            return;
        }
        if (s.state == AuthState.AUTHENTICATED) {
            return;
        }
        if (s.hello) {
            int mode = LoginModePolicy.duplicateHelloMode(config.ui.loginMode, s.mode, s.clientCompatible,
                    config.defaultUiIsGui());
            if (mode == Protocol.UI_MODE_GUI && s.form == Protocol.FORM_REGISTER
                    && !config.registration.allowRegistration) {
                mode = Protocol.UI_MODE_CHAT;
            }
            sendModeState(s, mode, mode == Protocol.UI_MODE_GUI && s.clientCompatible && !s.incompatible ? 1 : 0,
                    LoginModePolicy.duplicateHelloReason(config.ui.loginMode));
            return;
        }
        if (!s.loaded) {
            return;
        }
        s.hello = true;
        s.clientCompatible = true;
        s.incompatible = false;
        s.clientLocale = I18n.normalize(hello.locale);
        s.clientModVersion = hello.clientModVersion;
        int effective = LoginModePolicy.helloMode(config.ui.loginMode, hello.preferredUiMode, config.defaultUiIsGui());
        if (s.form == Protocol.FORM_REGISTER && !config.registration.allowRegistration) {
            effective = Protocol.UI_MODE_CHAT;
        }
        s.mode = effective;
        int reason = LoginModePolicy.helloModeReason(config.ui.loginMode, hello.preferredUiMode);
        long now = now();
        if (effective == Protocol.UI_MODE_GUI) {
            clearTitle(s);
            s.reminderActive = false;
            sendModeState(s, 1, reason);
            send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(s.form, remainingSeconds(s), Protocol.GUI_REASON_INITIAL));
            s.lastGuiOpenAt = now;
        } else {
            sendModeState(s, 0, reason);
            // Late ClientHello(CHAT): replace the generic guide state with the single chat-mode
            // guide (clickable [Window login]) and (re)start the reminder cycle for this mode.
            s.chatGuided = false;
            s.lastReminderAt = 0;
            s.nextReminderAt = 0;
            sendGuide(s, false);
        }
    }

    private void onModeSwitch(Session s, byte[] appFrame) {
        Messages.ModeSwitch ms;
        try {
            ms = ProtocolCodec.parseModeSwitch(appFrame);
        } catch (ProtocolFormatException e) {
            violation(s, Protocol.C2S_MODE_SWITCH, appFrame);
            return;
        }
        if (s.state == AuthState.AUTHENTICATED) {
            sendErrorByKey(s, ResultCode.ERR_ALREADY_AUTHENTICATED);
            return;
        }
        if (!s.hello) {
            sendErrorByKey(s, ResultCode.ERR_INVALID_STATE);
            return;
        }
        if (ms.requestedMode == Protocol.UI_MODE_CHAT) {
            boolean forcedGui = LoginModePolicy.forcedGui(config.ui.loginMode);
            boolean registrationFallback = forcedGui && s.form == Protocol.FORM_REGISTER
                    && !config.registration.allowRegistration;
            if (forcedGui && !registrationFallback) {
                // Forced GUI rejects the CHAT switch: keep GUI, no shutdown cooldown, reopen directly.
                long now = now();
                ensureChallenge(s);
                clearTitle(s);
                s.reminderActive = false;
                s.mode = Protocol.UI_MODE_GUI;
                s.lastGuiOpenAt = now;
                sendModeState(s, 1, Protocol.REASON_SERVER_DEFAULT);
                send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(s.form, remainingSeconds(s),
                        Protocol.GUI_REASON_CLIENT_REQUEST));
                return;
            }
            s.mode = Protocol.UI_MODE_CHAT;
            s.lastGuiOpenAt = now();
            sendModeState(s, 0, LoginModePolicy.forced(config.ui.loginMode)
                    ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_CLIENT_MODE_SWITCH);
            ensureChallenge(s);
            s.chatGuided = false;
            s.lastReminderAt = 0;
            s.nextReminderAt = 0;
            sendGuide(s, false);
        } else if (ms.requestedMode == Protocol.UI_MODE_GUI) {
            if (LoginModePolicy.forcedChat(config.ui.loginMode)) {
                // Forced CHAT rejects GUI switches: keep CHAT, never OpenGui; an optional guide
                // returns the client to the chat display (switched off with showChat=false).
                s.mode = Protocol.UI_MODE_CHAT;
                sendModeState(s, 0, Protocol.REASON_SERVER_DEFAULT);
                if (LoginModePolicy.chatOn(config.ui.loginMode, s.mode, s.incompatible,
                        config.ui.chatLogin.showChat)) {
                    sendForcedChatLine(s, false);
                }
                return;
            }
            openGuiRequest(s, Protocol.GUI_REASON_CLIENT_REQUEST);
        }
    }

    private void ensureChallenge(Session s) {
        if (s.rsaPublicKeyDer != null && (s.nonce == null || now() >= s.challengeExpiresAt)) {
            rotateChallenge(s, true);
        }
    }

    private void openGuiRequest(Session s, int reason) {
        long now = now();
        if (LoginModePolicy.forcedChat(config.ui.loginMode) && reason == Protocol.GUI_REASON_COMMAND) {
            // /login gui, /l gui, /unilogin gui and /ul gui all funnel here: forced CHAT only replies.
            chat(s, "unilogin.cmd.gui.disabled");
            return;
        }
        if (LoginModePolicy.forcedChat(config.ui.loginMode) && reason == Protocol.GUI_REASON_CLIENT_REQUEST) {
            // Defensive path if a caller bypasses onModeSwitch: keep CHAT and never send OpenGui.
            s.mode = Protocol.UI_MODE_CHAT;
            sendModeState(s, 0, Protocol.REASON_SERVER_DEFAULT);
            if (LoginModePolicy.chatOn(config.ui.loginMode, s.mode, s.incompatible,
                    config.ui.chatLogin.showChat)) {
                sendForcedChatLine(s, false);
            }
            return;
        }
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            chat(s, "unilogin.cmd.gui.alreadyAuthenticated");
            return;
        }
        if (!s.hello || !s.clientCompatible || s.incompatible) {
            String prefix = i18n.text(locale(s), "unilogin.chat.prefix");
            chat(s, "unilogin.cmd.gui.unavailable", "prefix", prefix);
            return;
        }
        if (s.lastGuiOpenAt > 0 && now < s.lastGuiOpenAt + config.protocol.guiReopenCooldownMs) {
            chat(s, "unilogin.chat.wait");
            return;
        }
        ensureChallenge(s);
        clearTitle(s);
        s.reminderActive = false;
        s.mode = Protocol.UI_MODE_GUI;
        s.lastGuiOpenAt = now;
        int guiOpen = 1;
        // ModeState reason: COMMAND for /login gui, CLIENT_MODE_SWITCH for MODE_SWITCH(GUI)
        // (PROTOCOL §6.7); OpenGui keeps the caller's GUI reason (COMMAND/CLIENT_REQUEST/REAUTH).
        int modeReason = reason == Protocol.GUI_REASON_CLIENT_REQUEST ? Protocol.REASON_CLIENT_MODE_SWITCH
                : (reason == Protocol.GUI_REASON_COMMAND ? Protocol.REASON_COMMAND : reason);
        if (LoginModePolicy.forcedGui(config.ui.loginMode)) {
            // Forced modes advertise SERVER_DEFAULT on ModeState; OpenGui keeps its own reason.
            modeReason = Protocol.REASON_SERVER_DEFAULT;
        }
        sendModeState(s, guiOpen, modeReason);
        send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(s.form, remainingSeconds(s), reason));
    }

    private void onAuthSubmit(Session s, byte[] appFrame) {
        Messages.AuthSubmit sub;
        try {
            sub = ProtocolCodec.parseAuthSubmit(appFrame);
        } catch (ProtocolFormatException e) {
            violation(s, Protocol.C2S_AUTH_SUBMIT, appFrame);
            return;
        }
        long rid = sub.requestId;
        long now = now();
        if (s.state == AuthState.AUTHENTICATED) {
            sendAuthResult(s, 0, rid, ResultCode.ERR_ALREADY_AUTHENTICATED, 0xFF, 0, 0, 0);
            return;
        }
        if (s.inFlight || s.state == AuthState.AUTHENTICATING) {
            sendAuthResult(s, 0, rid, ResultCode.ERR_REQUEST_IN_FLIGHT, s.remainingAttempts, 250L, 0, 0);
            return;
        }
        if (!s.hello) {
            send(s, Protocol.S2C_ERROR, ProtocolCodec.error(ResultCode.ERR_INVALID_STATE, Protocol.VERSION, 0L));
            return;
        }
        if (s.state != AuthState.UNAUTHENTICATED || !s.rsaReady || s.keyPair == null) {
            send(s, Protocol.S2C_ERROR, ProtocolCodec.error(ResultCode.ERR_INVALID_STATE, Protocol.VERSION, 0L));
            return;
        }
        int minInterval = Math.max(0, config.protocol.minSubmitIntervalMs);
        if (minInterval > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + minInterval) {
            long retry = Math.max(1L, Math.min(5000L, s.lastAcceptedAt + minInterval - now));
            sendAuthResult(s, 0, rid, ResultCode.ERR_RATE_LIMITED, s.remainingAttempts, retry, 0, 0);
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        final long token = ++s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingRequestId = rid;
        final KeyPair kp = s.keyPair;
        final byte[] rsa = sub.rsaCiphertext;
        final byte[] iv = sub.iv;
        final byte[] cipher = sub.ciphertext;
        try {
            cryptoPool.execute(() -> {
                AuthSubmitCrypto.Opened opened = null;
                int fail = 0;
                try {
                    opened = AuthSubmitCrypto.open(kp.getPrivate(), rid, rsa, iv, cipher);
                } catch (AuthSubmitCrypto.DecryptFailure e) {
                    fail = ResultCode.ERR_DECRYPT_FAILED;
                } catch (AuthSubmitCrypto.PlaintextMalformed e) {
                    fail = ResultCode.ERR_BAD_REQUEST;
                } catch (Throwable t) {
                    fail = ResultCode.ERR_DECRYPT_FAILED;
                }
                final AuthSubmitCrypto.Opened op = opened;
                final int failure = fail;
                bridge.runOnMain(() -> {
                    if (!isCurrent(s, s.epoch) || s.attemptToken != token || !s.inFlight) {
                        if (op != null) {
                            op.wipe();
                        }
                        return;
                    }
                    if (failure != 0) {
                        sendAuthResult(s, 0, rid, failure, s.remainingAttempts, 0, 0, 0);
                        releaseToLocked(s, true);
                        return;
                    }
                    handleOpened(s, token, rid, op);
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            sendAuthResult(s, 0, rid, ResultCode.ERR_SERVER_BUSY, s.remainingAttempts, 1000L, 0, 0);
        }
    }

    private int checkNonce(Session s, byte[] nonce, long now) {
        if (nonce == null || nonce.length != Protocol.NONCE_LENGTH) {
            return ResultCode.ERR_NONCE_INVALID;
        }
        NonceEntry entry = s.nonces.get(hex(nonce));
        if (entry == null) {
            return ResultCode.ERR_NONCE_INVALID;
        }
        if (entry.consumed) {
            return ResultCode.ERR_NONCE_REPLAYED;
        }
        if (now >= entry.expiresAt || now >= s.authDeadline) {
            return ResultCode.ERR_NONCE_EXPIRED;
        }
        entry.consumed = true;
        return 0;
    }

    private void handleOpened(Session s, long token, long rid, AuthSubmitCrypto.Opened op) {
        long now = now();
        int action = op.action;
        int nonceCode = checkNonce(s, op.nonce, now);
        if (nonceCode != 0) {
            op.wipe();
            sendAuthResult(s, 0, rid, nonceCode, s.remainingAttempts, 0, 0, 0);
            releaseToLocked(s, nonceCode != ResultCode.ERR_NONCE_REPLAYED);
            return;
        }
        if (action != Protocol.ACTION_LOGIN && action != Protocol.ACTION_REGISTER) {
            sendAuthResult(s, action, rid, ResultCode.ERR_UNSUPPORTED_ACTION, s.remainingAttempts, 0, 0, 0);
            op.wipe();
            releaseToLocked(s, true);
            return;
        }
        if (op.username == null || !op.username.equalsIgnoreCase(s.username)) {
            int mismatchRemaining = s.remainingAttempts;
            if (action == Protocol.ACTION_REGISTER) {
                mismatchRemaining = Math.max(0, s.remainingAttempts - 1);
                s.remainingAttempts = mismatchRemaining;
            }
            sendAuthResult(s, action, rid, ResultCode.ERR_USERNAME_MISMATCH, mismatchRemaining, 0, 0, 0);
            op.wipe();
            if (action == Protocol.ACTION_REGISTER && mismatchRemaining == 0) {
                clearTitle(s);
                send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
                if (s.inVoid) {
                    leaveVoidIsolation(s, true);
                }
                bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
                closeSession(s);
                return;
            }
            releaseToLocked(s, true);
            return;
        }
        // Copy the password BEFORE wiping the decrypted buffers (Opened.wipe zeroes op.password).
        byte[] password = op.password == null ? new byte[0] : op.password.clone();
        op.wipe();
        AuthSource expected = expectedSource(s);
        if (!firePreAuth(s, expected, AuthMethod.PASSWORD, action == Protocol.ACTION_REGISTER)) {
            sendAuthResult(s, action, rid, ResultCode.ERR_PREAUTH_DENIED, s.remainingAttempts, 0, 0, 0);
            releaseToLocked(s, true);
            return;
        }
        submitBusiness(s, token, rid, action, password, true);
    }

    private AuthSource expectedSource(Session s) {
        if (s.offlineArrival) {
            return AuthSource.OFFLINE;
        }
        return s.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN;
    }

    private void releaseToLocked(Session s, boolean rotate) {
        s.inFlight = false;
        if (s.state != AuthState.AUTHENTICATED && s.state != AuthState.EXEMPT) {
            s.state = AuthState.UNAUTHENTICATED;
        }
        s.pendingRequestId = 0;
        if (rotate) {
            rotateChallenge(s, true);
        }
    }

    // ------------------------------------------------------------------ auth business

    private Ctx context(Session s) {
        Ctx c = new Ctx();
        c.key = s.key;
        c.username = s.username;
        c.lower = s.usernameLower;
        c.incomingUuid = s.incomingUuid;
        c.offlineUuid = s.offlineUuid;
        c.offlineArrival = s.offlineArrival;
        c.strongPremium = s.strongPremium;
        c.ip = bridge.playerIp(s.key);
        c.ipConfirmed = bridge.isIpConfirmed(s.key);
        c.remainingAttempts = s.remainingAttempts;
        c.pendingKey = s.key.toString();
        return c;
    }

    private void submitBusiness(Session s, long token, long rid, int action, byte[] password, boolean viaProtocol) {
        final Ctx ctx = context(s);
        final String pendingKey = s.key.toString();
        try {
            authPool.execute(() -> {
                Outcome o;
                try {
                    o = action == Protocol.ACTION_REGISTER ? businessRegister(ctx, password) : businessLogin(ctx, password);
                    o.action = action;
                } catch (StorageException e) {
                    o = new Outcome();
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    o.action = action;
                    o.terminal = true;
                } catch (Throwable t) {
                    LOG.error("UniLogin auth business failed: {}", t.getClass().getSimpleName());
                    o = new Outcome();
                    o.code = ResultCode.ERR_INTERNAL;
                    o.action = action;
                    o.terminal = true;
                } finally {
                    Arrays.fill(password, (byte) 0);
                }
                final Outcome out = o;
                bridge.runOnMain(() -> {
                    if (viaProtocol) {
                        if (!isCurrent(s, s.epoch) || s.attemptToken != token || !s.inFlight) {
                            return;
                        }
                        applyOutcome(s, token, rid, action, out, true, false);
                    } else {
                        if (!isCurrent(s, s.epoch) || s.attemptToken != token || !s.inFlight) {
                            return;
                        }
                        applyOutcome(s, token, rid, action, out, false, false);
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            if (viaProtocol) {
                sendAuthResult(s, action, rid, ResultCode.ERR_SERVER_BUSY, s.remainingAttempts, 1000L, 0, 0);
                rotateChallenge(s, true);
            } else {
                chat(s, "unilogin.error.server_busy");
            }
        }
    }

    /** Resolves an account for the arriving identity; returns [account, code, renameNeeded, migrate]. */
    private Object[] resolve(Ctx c, Account nameAcc, Account uuidAcc, boolean forRegister) {
        boolean offline = c.offlineArrival;
        if (offline) {
            if (nameAcc != null && !AuthSource.OFFLINE.name().equals(nameAcc.authSource)) {
                return new Object[]{null, ResultCode.ERR_IDENTITY_CONFLICT, false, false, "premium_bound_offline"};
            }
            return new Object[]{nameAcc, 0, false, false, null};
        }
        if (uuidAcc != null) {
            if (!uuidAcc.usernameLower.equals(c.lower)) {
                boolean canRename = c.strongPremium && (AuthSource.PREMIUM_VERIFIED.name().equals(uuidAcc.authSource)
                        || AuthSource.UNKNOWN.name().equals(uuidAcc.authSource));
                if (!canRename) {
                    return new Object[]{null, ResultCode.ERR_IDENTITY_CONFLICT, false, false, "uuid_conflict"};
                }
                if (nameAcc != null && nameAcc.id != uuidAcc.id) {
                    return new Object[]{null, ResultCode.ERR_IDENTITY_CONFLICT, false, false, "rename_conflict"};
                }
                return new Object[]{uuidAcc, 0, true, false, null};
            }
            return new Object[]{uuidAcc, 0, false, false, null};
        }
        if (nameAcc != null) {
            if (AuthSource.OFFLINE.name().equals(nameAcc.authSource)) {
                if ("REQUIRE_MIGRATION".equals(config.premium.conflictPolicy) && !forRegister) {
                    return new Object[]{nameAcc, 0, false, true, null};
                }
                return new Object[]{null, ResultCode.ERR_IDENTITY_CONFLICT, false, false, "deny_conflict"};
            }
            return new Object[]{null, ResultCode.ERR_IDENTITY_CONFLICT, false, false, "uuid_conflict"};
        }
        return new Object[]{null, 0, false, false, null};
    }

    private Account[] loadAccounts(Ctx c) {
        Account nameAcc = Storage.now(storage.findByName(c.lower)).orElse(null);
        Account uuidAcc = c.offlineArrival || c.incomingUuid == null ? null
                : Storage.now(storage.findByUuid(c.incomingUuid)).orElse(null);
        return new Account[]{nameAcc, uuidAcc};
    }

    private boolean ipFailureEnabled(Ctx c) {
        return c.ip != null && c.ipConfirmed && config.bans.ip.enabled;
    }

    private boolean isLoopbackIp(String ip) {
        if (ip == null) {
            return true;
        }
        return ip.startsWith("127.") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1") || ip.equals("localhost");
    }

    private Outcome businessLogin(Ctx c, byte[] password) {
        long now = now();
        Outcome o = new Outcome();
        Account[] accs = loadAccounts(c);
        Object[] r = resolve(c, accs[0], accs[1], false);
        Account account = (Account) r[0];
        int code = (Integer) r[1];
        boolean rename = (Boolean) r[2];
        boolean migrate = (Boolean) r[3];
        if (code != 0) {
            o.code = code;
            o.conflict = true;
            o.conflictAction = (String) r[4];
            o.terminal = true;
            audit("WARN", "IDENTITY_CONFLICT", c.username, c.key.toString(), c.ip, o.conflictAction, c.username,
                    c.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT",
                    AuditLog.detail("policy", config.premium.conflictPolicy));
            return o;
        }
        if (account == null) {
            o.code = ResultCode.ERR_NOT_REGISTERED;
            o.source = AuthSource.UNKNOWN;
            if (ipFailureEnabled(c)) {
                Storage.FailureOutcome f = Storage.now(storage.recordFailure(0, c.ip, now, false, 0, 0, 0,
                        true, config.bans.ip.threshold, config.bans.ip.windowSeconds, config.bans.ip.banSeconds));
                if (f.ipBanned) {
                    o.code = ResultCode.ERR_IP_TEMP_BANNED;
                    o.banRemainingMs = f.ipBanUntil - now;
                    o.terminal = true;
                    auditSystem("TEMP_BAN", "ip", c.ip, "SUCCESS", "ERR_IP_TEMP_BANNED",
                            AuditLog.detail("failedAttempts", f.ipFailed, "threshold", config.bans.ip.threshold,
                                    "windowSeconds", config.bans.ip.windowSeconds, "banSeconds", config.bans.ip.banSeconds,
                                    "banUntil", f.ipBanUntil));
                }
            }
            return o;
        }
        o.accountId = account.id;
        o.oldSource = AuthSource.valueOf(account.authSource);
        o.source = o.oldSource;
        if (account.banUntil > now) {
            o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
            o.banRemainingMs = account.banUntil - now;
            o.terminal = true;
            return o;
        }
        if (!account.hasPassword()) {
            o.code = ResultCode.ERR_IDENTITY_CONFLICT;
            o.terminal = true;
            return o;
        }
        if (!PasswordHasher.isValidFormat(account.passwordHash)) {
            LOG.error("UniLogin account {} has a corrupt password hash format; refusing login", account.usernameLower);
            o.code = ResultCode.ERR_INTERNAL;
            return o;
        }
        boolean ok;
        try {
            ok = PasswordHasher.verify(password, account.passwordHash);
        } catch (RuntimeException e) {
            LOG.error("UniLogin password verification failed internally: {}", e.getClass().getSimpleName());
            o.code = ResultCode.ERR_INTERNAL;
            return o;
        }
        if (!ok) {
            return handleLoginFailure(c, account, o, now);
        }
        // Success path; authoritative re-read and recompute transaction under DB serialisation.
        Account fresh = Storage.now(storage.findById(account.id)).orElse(null);
        if (fresh == null || !fresh.passwordHash.equals(account.passwordHash)) {
            o.code = ResultCode.ERR_INVALID_PASSWORD;
            return o;
        }
        if (fresh.banUntil > now) {
            o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
            o.banRemainingMs = fresh.banUntil - now;
            o.terminal = true;
            return o;
        }
        final String expectedHash = fresh.passwordHash;
        String newHash = null;
        if (config.security.hash.autoUpgrade && PasswordHasher.needsUpgrade(fresh.passwordHash, config.security.hash.bcryptCost)) {
            newHash = PasswordHasher.hash(password, config.security.hash.bcryptCost);
        }
        AuthSource newSource = o.oldSource;
        if (rename && c.strongPremium) {
            if (AuthSource.UNKNOWN.name().equals(fresh.authSource)) {
                newSource = AuthSource.PREMIUM_VERIFIED;
            }
            try {
                Storage.now(storage.bindUuid(fresh.id, c.incomingUuid, newSource.name(), c.lower, c.username,
                        c.offlineUuid, now));
            } catch (StorageException e) {
                if (e.isUniqueViolation()) {
                    o.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    o.terminal = true;
                    audit("WARN", "IDENTITY_CONFLICT", c.username, c.key.toString(), c.ip, "rename_conflict", c.username,
                            c.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT", AuditLog.detail("policy", config.premium.conflictPolicy));
                    return o;
                }
                throw e;
            }
            auditSystem("PREMIUM_RENAME", "premium_rename", c.username, "SUCCESS", null,
                    AuditLog.detail("oldUsername", fresh.usernameCanonical, "newUsername", c.username));
        } else if (migrate) {
            newSource = c.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN;
            boolean migratedOk;
            try {
                Storage.now(storage.bindUuid(fresh.id, c.incomingUuid, newSource.name(), c.lower, c.username,
                        c.offlineUuid, now));
                migratedOk = true;
            } catch (StorageException e) {
                if (e.isUniqueViolation()) {
                    o.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    o.terminal = true;
                    audit("WARN", "IDENTITY_CONFLICT", c.username, c.key.toString(), c.ip, "uuid_conflict", c.username,
                            c.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT", AuditLog.detail("policy", config.premium.conflictPolicy));
                    return o;
                }
                throw e;
            }
            if (migratedOk) {
                o.migrated = true;
                synchronized (pendingMigrations) {
                    pendingMigrations.remove(c.lower);
                }
                auditSystem("MIGRATION", "auto_password", c.username, "SUCCESS", null,
                        AuditLog.detail("oldSource", fresh.authSource, "newSource", newSource.name(), "boundUuid", c.incomingUuid));
            }
        } else {
            // Strong premium with rules that allow passwordless login may upgrade on password success.
            if (fresh.authSource.equals(AuthSource.UNKNOWN.name()) && c.strongPremium) {
                newSource = AuthSource.PREMIUM_VERIFIED;
                Storage.now(storage.bindUuid(fresh.id, c.incomingUuid, newSource.name(), null, null, null, now));
            }
        }
        Account current = Storage.now(storage.findById(fresh.id)).orElse(fresh);
        if (!storageSuccessGuarded(current, now(), c.ip, c.ipConfirmed, true, newHash, expectedHash, o)) {
            Account latest = Storage.now(storage.findById(fresh.id)).orElse(null);
            long checkNow = now();
            if (latest != null && latest.banUntil > checkNow) {
                o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                o.banRemainingMs = latest.banUntil - checkNow;
                o.terminal = true;
            } else {
                o.code = ResultCode.ERR_INVALID_PASSWORD;
            }
            return o;
        }
        o.code = 0;
        o.authMethod = Protocol.AUTH_METHOD_PASSWORD;
        o.authenticated = true;
        o.source = newSource;
        o.terminal = false;
        return o;
    }

    private Outcome handleLoginFailure(Ctx c, Account account, Outcome o, long now) {
        boolean ipEnabled = ipFailureEnabled(c);
        boolean accEnabled = config.bans.account.enabled;
        Storage.FailureOutcome f;
        try {
            f = Storage.now(storage.recordFailure(account.id, ipEnabled ? c.ip : null, now, accEnabled,
                    config.bans.account.threshold, config.bans.account.windowSeconds, config.bans.account.banSeconds,
                    ipEnabled, config.bans.ip.threshold, config.bans.ip.windowSeconds, config.bans.ip.banSeconds));
        } catch (StorageException e) {
            o.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
            o.terminal = true;
            return o;
        }
        o.remainingAttempts = Math.max(0, c.remainingAttempts - 1);
        o.code = ResultCode.ERR_INVALID_PASSWORD;
        o.source = o.oldSource;
        if (f.accountBanned) {
            o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
            o.banRemainingMs = Math.max(0, f.accountBanUntil - now);
            o.terminal = true;
            o.remainingAttempts = 0;
            auditSystem("TEMP_BAN", "account", c.username, "SUCCESS", "ERR_ACCOUNT_TEMP_BANNED",
                    AuditLog.detail("failedAttempts", f.accountFailed, "threshold", config.bans.account.threshold,
                            "windowSeconds", config.bans.account.windowSeconds, "banSeconds", config.bans.account.banSeconds,
                            "banUntil", f.accountBanUntil));
        } else if (f.ipBanned) {
            o.code = ResultCode.ERR_IP_TEMP_BANNED;
            o.banRemainingMs = Math.max(0, f.ipBanUntil - now);
            o.terminal = true;
            auditSystem("TEMP_BAN", "ip", c.ip, "SUCCESS", "ERR_IP_TEMP_BANNED",
                    AuditLog.detail("failedAttempts", f.ipFailed, "threshold", config.bans.ip.threshold,
                            "windowSeconds", config.bans.ip.windowSeconds, "banSeconds", config.bans.ip.banSeconds,
                            "banUntil", f.ipBanUntil));
        } else if (o.remainingAttempts <= 0) {
            o.terminal = true;
        }
        o.failedAttempts = 0;
        return o;
    }

    private Outcome businessRegister(Ctx c, byte[] password) {
        long now = now();
        Outcome o = new Outcome();
        Account[] accs = loadAccounts(c);
        Object[] r = resolve(c, accs[0], accs[1], true);
        Account account = (Account) r[0];
        int code = (Integer) r[1];
        boolean rename = (Boolean) r[2];
        if (code != 0) {
            o.code = code;
            o.conflict = true;
            o.terminal = true;
            audit("WARN", "IDENTITY_CONFLICT", c.username, c.key.toString(), c.ip, (String) r[4], c.username,
                    c.incomingUuid, "DENIED", "ERR_IDENTITY_CONFLICT",
                    AuditLog.detail("policy", config.premium.conflictPolicy));
            return o;
        }
        if (!config.registration.allowRegistration) {
            o.code = ResultCode.ERR_REGISTER_DISABLED;
            return o;
        }
        if (account != null) {
            o.accountId = account.id;
            o.oldSource = AuthSource.valueOf(account.authSource);
            o.source = o.oldSource;
            boolean firstSet = !account.hasPassword() && c.strongPremium
                    && AuthSource.PREMIUM_VERIFIED.name().equals(account.authSource);
            if (!firstSet) {
                o.code = ResultCode.ERR_ALREADY_REGISTERED;
                return o;
            }
            int policy = PasswordPolicy.checkNewPassword(c.username, password, config.security.password.whitelistRegex,
                    config.security.password.minLength, config.security.password.maxLength,
                    config.security.password.forbidUsername, config.security.password.weakPasswordBlacklist);
            if (policy != 0) {
                o.code = policy;
                return o;
            }
            String hash = PasswordHasher.hash(password, config.security.hash.bcryptCost);
            boolean set = Storage.now(storage.setFirstPassword(account.id, hash, now));
            if (!set) {
                o.code = ResultCode.ERR_ALREADY_REGISTERED;
                return o;
            }
            if (!storageSuccessGuarded(account, now(), c.ip, c.ipConfirmed, false, null, hash, o)) {
                o.code = ResultCode.ERR_INVALID_STATE;
                return o;
            }
            o.code = 0;
            o.authMethod = Protocol.AUTH_METHOD_PASSWORD;
            o.authenticated = true;
            o.firstSet = true;
            o.source = AuthSource.PREMIUM_VERIFIED;
            return o;
        }
        // New account registration.
        // RUNTIME §2.7: per-IP registration limit only applies to a confirmed real IP; loopback and
        // unconfirmed proxy connections skip it entirely (not just a warning).
        if (config.registration.maxAccountsPerIp > 0 && c.ipConfirmed && !ipWhitelisted(c.ip)) {
            long count = Storage.now(storage.countAccountsByIp(c.ip));
            if (count >= config.registration.maxAccountsPerIp) {
                o.code = ResultCode.ERR_REGISTER_IP_LIMIT;
                return o;
            }
        }
        int policy = PasswordPolicy.checkNewPassword(c.username, password, config.security.password.whitelistRegex,
                config.security.password.minLength, config.security.password.maxLength,
                config.security.password.forbidUsername, config.security.password.weakPasswordBlacklist);
        if (policy != 0) {
            o.code = policy;
            return o;
        }
        String hash = PasswordHasher.hash(password, config.security.hash.bcryptCost);
        AuthSource source = c.offlineArrival ? AuthSource.OFFLINE
                : (c.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN);
        boolean autoLogin = config.registration.autoLoginOnRegister;
        boolean issueSession = autoLogin && config.session.ipSession.enabled && source == AuthSource.OFFLINE
                && c.ip != null && c.ipConfirmed && !isLoopbackIp(c.ip);
        Storage.NewAccount na = new Storage.NewAccount();
        na.usernameLower = c.lower;
        na.usernameCanonical = c.username;
        na.uuid = source == AuthSource.OFFLINE ? null : c.incomingUuid;
        na.offlineUuid = c.offlineUuid;
        na.authSource = source.name();
        na.passwordHash = hash;
        na.registerIp = c.ip;
        na.registerTime = now;
        na.lastLoginTime = autoLogin ? now : 0L;
        na.lastLoginIp = autoLogin ? c.ip : null;
        na.passwordUpdatedAt = now;
        na.sessionIp = issueSession ? c.ip : null;
        na.sessionExpireTime = issueSession ? now + config.session.ipSession.ttlSeconds * 1000L : 0L;
        na.sessionEpoch = autoLogin ? 1L : 0L;
        long id;
        try {
            id = Storage.now(storage.insertAccount(na));
        } catch (StorageException e) {
            if (e.isUniqueViolation()) {
                o.code = ResultCode.ERR_ALREADY_REGISTERED;
                return o;
            }
            throw e;
        }
        try {
            Storage.now(storage.updatePendingRestoreAccount(c.pendingKey, id, now));
        } catch (StorageException ignored) {
            // pending restore row may not exist
        }
        o.accountId = id;
        o.code = 0;
        o.action = Protocol.ACTION_REGISTER;
        audit("INFO", "REGISTER", c.username, c.key.toString(), c.ip, "self", c.username, c.incomingUuid, "SUCCESS", null,
                AuditLog.detail("authSource", source.name(), "registerIp", c.ip));
        o.newAccount = true;
        o.authenticated = autoLogin;
        o.authMethod = autoLogin ? Protocol.AUTH_METHOD_PASSWORD : 0;
        o.source = source;
        o.account = Storage.now(storage.findById(id)).orElse(null);
        return o;
    }

    private boolean ipWhitelisted(String ip) {
        if (ip == null) {
            return false;
        }
        for (String entry : config.registration.ipWhitelist) {
            if (entry == null || entry.isEmpty()) {
                continue;
            }
            if (entry.equals(ip)) {
                return true;
            }
            if (entry.contains("/") && cidrMatch(ip, entry)) {
                return true;
            }
        }
        return false;
    }

    private static boolean cidrMatch(String ip, String cidr) {
        try {
            String[] parts = cidr.split("/", 2);
            java.net.InetAddress target = java.net.InetAddress.getByName(ip);
            java.net.InetAddress base = java.net.InetAddress.getByName(parts[0]);
            byte[] a = target.getAddress();
            byte[] b = base.getAddress();
            if (a.length != b.length) {
                return false;
            }
            int bits = Integer.parseInt(parts[1]);
            for (int i = 0; i < a.length; i++) {
                int rem = bits - i * 8;
                if (rem >= 8) {
                    if (a[i] != b[i]) {
                        return false;
                    }
                } else if (rem > 0) {
                    int mask = 0xff << (8 - rem);
                    if ((a[i] & mask) != (b[i] & mask)) {
                        return false;
                    }
                } else {
                    break;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ applying outcomes


    /**
     * Hardening §1: only policy/registration-state failures consume the shared per-connection
     * attempt budget. Infrastructure, ledger/state and usage errors never count.
     */
    static boolean registerFailureCounts(int code) {
        switch (code) {
            case ResultCode.ERR_PASSWORD_TOO_SHORT:
            case ResultCode.ERR_PASSWORD_TOO_LONG:
            case ResultCode.ERR_PASSWORD_CHARSET:
            case ResultCode.ERR_PASSWORD_EQUALS_USERNAME:
            case ResultCode.ERR_PASSWORD_WEAK:
            case ResultCode.ERR_CONFIRM_MISMATCH:
            case ResultCode.ERR_USERNAME_MISMATCH:
            case ResultCode.ERR_ALREADY_REGISTERED:
            case ResultCode.ERR_REGISTER_DISABLED:
            case ResultCode.ERR_REGISTER_IP_LIMIT:
                return true;
            default:
                return false;
        }
    }

    private void applyOutcome(Session s, long token, long rid, int action, Outcome o, boolean viaProtocol,
                              boolean admin) {
        if (!isCurrent(s, s.epoch) || s.attemptToken != token) {
            return;
        }
        if (o.code == 0 && o.authenticated && s.pendingRow != null) {
            finishRestore(s, () -> applyOutcome(s, token, rid, action, o, viaProtocol, admin), () -> { });
            return;
        }
        s.inFlight = false;
        s.pendingRequestId = 0;
        if (o.remainingAttempts >= 0) {
            s.remainingAttempts = o.remainingAttempts;
        }
        if (o.code == 0 && o.authenticated) {
            if (!leaveVoidOnAuth(s)) {
                o.code = ResultCode.ERR_RESTORE_FAILED;
                o.authenticated = false;
                o.terminal = true;
            } else {
                clearTitle(s);
                s.state = AuthState.AUTHENTICATED;
                releaseLockedVitals(s);
                // task-93: state is AUTHENTICATED now (locked-info filter off); replay buffered info,
                // full player list and current Team/Scoreboard/BossBar state (restores after logout clear).
                bridge.onAuthInfoResync(s.key);
                s.authSource = o.source;
                s.remainingAttempts = 0xFF;
                s.nonces.clear();
                s.nonce = null;
                s.keyPair = null;
                s.rsaPublicKeyDer = null;
                s.challengeSent = false;
                s.restoring = false;
                if (o.newAccount) {
                    fire(new UniLoginRegisterEvent(s.key, s.username, o.source, RegistrationTrigger.SELF_REGISTER));
                }
                fire(new UniLoginAuthSuccessEvent(s.key, s.username, o.source,
                        o.authMethod == Protocol.AUTH_METHOD_PREMIUM_AUTO ? AuthMethod.PREMIUM_AUTO
                                : (o.authMethod == Protocol.AUTH_METHOD_IP_SESSION ? AuthMethod.IP_SESSION
                                : AuthMethod.PASSWORD)));
                if (viaProtocol) {
                    sendAuthResult(s, o.action == 0 ? action : o.action, rid, 0, 0xFF, 0, 0, o.authMethod);
                    // UX_STANDARD §2/§3: one green confirmation line after GUI / protocol auth success.
                    chat(s, ClientViewPolicy.authSuccessChatKey(action == Protocol.ACTION_REGISTER));
                } else {
                    if (s.hello && s.clientCompatible) {
                        sendAuthResult(s, 0, 0, 0, 0xFF, 0, 0, o.authMethod);
                    }
                    if (o.premiumAuto) {
                        chat(s, "unilogin.chat.login.success");
                    } else if (o.ipSession) {
                        chat(s, "unilogin.chat.login.success");
                    } else if (action == Protocol.ACTION_REGISTER) {
                        chat(s, "unilogin.chat.register.success");
                    } else {
                        chat(s, "unilogin.chat.login.success");
                    }
                }
                return;
            }
        }
        if (o.code == 0) {
            // Registration without auto-login.
            s.state = AuthState.UNAUTHENTICATED;
            s.authSource = o.source != null ? o.source : expectedSource(s);
            s.form = Protocol.FORM_LOGIN;
            s.remainingAttempts = Math.max(1, config.auth.maxFailuresPerConnection);
            fire(new UniLoginRegisterEvent(s.key, s.username, o.source, RegistrationTrigger.SELF_REGISTER));
            if (viaProtocol) {
                sendAuthResult(s, Protocol.ACTION_REGISTER, rid, 0, 0xFF, 0, 0, 0);
            } else {
                chat(s, "unilogin.chat.register.successLoginRequired");
            }
            rotateChallenge(s, true);
            if (s.hello && s.mode == Protocol.UI_MODE_GUI) {
                sendModeState(s, 1, LoginModePolicy.forcedGui(config.ui.loginMode)
                        ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_UNSPECIFIED);
                send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(Protocol.FORM_LOGIN, remainingSeconds(s),
                        Protocol.GUI_REASON_INITIAL));
            } else {
                if (forcedChatChannels(s)) {
                    s.chatGuided = false;
                    s.lastReminderAt = 0;
                    s.nextReminderAt = 0;
                }
                sendGuide(s, false);
            }
            return;
        }
        // Hardening §1: failed registration consumes the same per-connection attempt budget as a
        // failed login. The decrement happens before the viaProtocol/chat split so both paths
        // report/observe the same remaining count (chat errors also show attempts where relevant).
        if (action == Protocol.ACTION_REGISTER && registerFailureCounts(o.code)) {
            int remaining = Math.max(0, s.remainingAttempts - 1);
            s.remainingAttempts = remaining;
            o.remainingAttempts = remaining;
        }
        // Error path.
        if (o.code == ResultCode.ERR_NOT_REGISTERED || o.code == ResultCode.ERR_ALREADY_REGISTERED) {
            s.form = o.code == ResultCode.ERR_NOT_REGISTERED ? Protocol.FORM_REGISTER : Protocol.FORM_LOGIN;
        }
        boolean terminal = o.terminal || o.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED
                || o.code == ResultCode.ERR_IP_TEMP_BANNED || o.code == ResultCode.ERR_STORAGE_UNAVAILABLE;
        if (viaProtocol) {
            int arAction = (o.code == ResultCode.ERR_NOT_REGISTERED || o.code == ResultCode.ERR_ALREADY_REGISTERED
                    || (o.code >= 4 && o.code <= 8)) ? action : 0;
            if (o.code == ResultCode.ERR_INVALID_PASSWORD || o.code == ResultCode.ERR_TOO_MANY_ATTEMPTS) {
                arAction = action;
            }
            if (o.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || o.code == ResultCode.ERR_IP_TEMP_BANNED) {
                arAction = 0;
            }
            int remaining = s.remainingAttempts;
            if (action == Protocol.ACTION_REGISTER && registerFailureCounts(o.code) && remaining == 0) {
                // Normal error feedback first (original error code + remaining 0), then KICK 25 +
                // localized disconnect, mirroring the login-exhausted path; close the session once.
                sendAuthResult(s, arAction, rid, o.code, 0, o.retryAfterMs, o.banRemainingMs, 0);
                fireFailureEvent(s, o, o.code, action);
                clearTitle(s);
                send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
                if (s.inVoid) {
                    leaveVoidIsolation(s, true);
                }
                bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
                closeSession(s);
                return;
            }
            if (o.code == ResultCode.ERR_INVALID_PASSWORD && remaining == 0) {
                sendAuthResult(s, action, rid, ResultCode.ERR_INVALID_PASSWORD, 0, 0, 0, 0);
                fireFailureEvent(s, o, ResultCode.ERR_INVALID_PASSWORD, action);
                clearTitle(s);
                send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
                if (s.inVoid) {
                    leaveVoidIsolation(s, true);
                }
                bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
                closeSession(s);
                return;
            }
            sendAuthResult(s, arAction, rid, o.code, remaining, o.retryAfterMs, o.banRemainingMs, 0);
            fireFailureEvent(s, o, o.code, action);
            if (terminal) {
                clearTitle(s);
                if (s.inVoid) {
                    leaveVoidIsolation(s, true);
                }
                if (o.code == ResultCode.ERR_STORAGE_UNAVAILABLE) {
                    bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.storageUnavailable"));
                } else if (o.code == ResultCode.ERR_IDENTITY_CONFLICT) {
                    send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_IDENTITY_CONFLICT, 0L));
                    bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.identityConflict"));
                } else {
                    send(s, Protocol.S2C_KICK, ProtocolCodec.kick(o.code, o.banRemainingMs));
                    bridge.disconnect(s.key, i18n.text(locale(s), kickKey(o.code), "minutes",
                            Math.max(1L, (o.banRemainingMs + 59999L) / 60000L)));
                }
                closeSession(s);
                return;
            }
            releaseToLocked(s, true);
            if (forcedChatChannels(s) && (o.code == ResultCode.ERR_NOT_REGISTERED
                    || o.code == ResultCode.ERR_ALREADY_REGISTERED)) {
                // Form changed (REGISTER <-> LOGIN): restart the forced-CHAT guide/title for the new form.
                s.chatGuided = false;
                clearTitle(s);
                sendGuide(s, false);
            } else if (s.hello && s.mode == Protocol.UI_MODE_GUI && (o.code == ResultCode.ERR_NOT_REGISTERED
                    || o.code == ResultCode.ERR_ALREADY_REGISTERED)) {
                send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(s.form, remainingSeconds(s),
                        Protocol.GUI_REASON_INITIAL));
            } else if (!s.hello || s.mode != Protocol.UI_MODE_GUI) {
                if (o.code == ResultCode.ERR_NOT_REGISTERED) {
                    sendGuide(s, false);
                }
            }
            return;
        }
        // Chat-command path errors.
        fireFailureEvent(s, o, o.code, action);
        chat(s, errKey(o.code), "attempts", Math.max(0, s.remainingAttempts),
                "limit", config.registration.maxAccountsPerIp,
                "minutes", Math.max(1L, (o.banRemainingMs + 59_999L) / 60_000L),
                "millis", Math.max(1L, o.retryAfterMs));
        if (forcedChatChannels(s) && (o.code == ResultCode.ERR_NOT_REGISTERED
                || o.code == ResultCode.ERR_ALREADY_REGISTERED)) {
            s.chatGuided = false;
            clearTitle(s);
            sendGuide(s, false);
        } else if (o.code == ResultCode.ERR_NOT_REGISTERED) {
            if (s.form == Protocol.FORM_REGISTER) {
                s.chatGuided = false;
                clearTitle(s);
                sendGuide(s, false);
            }
        }
        if (o.code == ResultCode.ERR_ALREADY_REGISTERED) {
            chat(s, "unilogin.chat.wait");
        }
        // Chat-command path: the last allowed wrong password must end the connection the same way
        // the GUI/protocol path does (KICK 25 ERR_TOO_MANY_ATTEMPTS + disconnect). handleLoginFailure
        // also marks the outcome terminal once remainingAttempts reaches zero, so this case must be
        // handled BEFORE the generic terminal branch; otherwise that branch closes the session
        // without ever sending KICK 25 and the client stays connected (raw fail3 regression).
        // Account/IP temporary bans produced by the same failure keep their own KICK 23/24 path in
        // the generic terminal block below (their o.code is not ERR_INVALID_PASSWORD).
        if (o.code == ResultCode.ERR_INVALID_PASSWORD && s.remainingAttempts == 0) {
            clearTitle(s);
            send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
            if (s.inVoid) {
                leaveVoidIsolation(s, true);
            }
            closeSession(s);
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
            return;
        }
        if (action == Protocol.ACTION_REGISTER && registerFailureCounts(o.code) && s.remainingAttempts == 0) {
            clearTitle(s);
            send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0L));
            if (s.inVoid) {
                leaveVoidIsolation(s, true);
            }
            closeSession(s);
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.tooManyAttempts"));
            return;
        }
        if (terminal) {
            clearTitle(s);
            if (s.inVoid) {
                leaveVoidIsolation(s, true);
            }
            if (o.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || o.code == ResultCode.ERR_IP_TEMP_BANNED) {
                send(s, Protocol.S2C_KICK, ProtocolCodec.kick(o.code, o.banRemainingMs));
                bridge.disconnect(s.key, i18n.text(locale(s), kickKey(o.code), "minutes",
                        Math.max(1L, (o.banRemainingMs + 59999L) / 60000L)));
            } else if (o.code == ResultCode.ERR_IDENTITY_CONFLICT) {
                bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.identityConflict"));
            } else if (o.code == ResultCode.ERR_STORAGE_UNAVAILABLE) {
                bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.storageUnavailable"));
            }
            closeSession(s);
            return;
        }
        s.state = AuthState.UNAUTHENTICATED;
        rotateChallenge(s, true);
        if (s.hello && s.mode == Protocol.UI_MODE_GUI) {
            sendModeState(s, 1, LoginModePolicy.forcedGui(config.ui.loginMode)
                    ? Protocol.REASON_SERVER_DEFAULT : Protocol.REASON_UNSPECIFIED);
            send(s, Protocol.S2C_OPEN_GUI, ProtocolCodec.openGui(s.form, remainingSeconds(s), Protocol.GUI_REASON_INITIAL));
        } else if (o.code == ResultCode.ERR_NOT_REGISTERED && s.hello && s.mode == Protocol.UI_MODE_CHAT) {
            sendGuide(s, false);
        }
    }

    private void fireFailureEvent(Session s, Outcome o, int code, int action) {
        if (code == ResultCode.ERR_INVALID_PASSWORD || code == ResultCode.ERR_ACCOUNT_TEMP_BANNED
                || code == ResultCode.ERR_IP_TEMP_BANNED || code == ResultCode.ERR_NOT_REGISTERED
                || code == ResultCode.ERR_ALREADY_REGISTERED) {
            AuthFailureReason reason = ResultCode.toFailureReason(code);
            fire(new UniLoginAuthFailureEvent(s.key, s.username, AuthMethod.PASSWORD, reason, o.failedAttempts,
                    o.banRemainingMs));
        }
    }

    /** Stay locked through the final database read, synchronous player save, and guarded deletion. */
    private void finishRestore(Session s, Runnable success, Runnable failure) {
        PendingRestore expected = s.pendingRow;
        if (expected == null) {
            success.run();
            return;
        }
        final long epoch = s.epoch;
        final long token = s.attemptToken;
        s.restoring = true;
        s.inFlight = true;
        storage.findPendingRestore(s.key.toString()).whenComplete((found, error) -> bridge.runOnMain(() -> {
            if (!isCurrent(s, epoch) || s.attemptToken != token || !bridge.isOnline(s.key)) {
                return;
            }
            PendingRestore row = error == null && found != null ? found.orElse(null) : null;
            if (!expected.sameSnapshot(row) || !validSnapshot(s, row)) {
                restoreFailure(s, "snapshot_changed");
                failure.run();
                return;
            }
            try {
                // Restore the game mode before saving. The durable row, not the temporary
                // lock position, supplies the final return coordinates.
                if (s.inVoid && !leaveVoidIsolation(s, true)) {
                    restoreFailure(s, "void_return_failed");
                    failure.run();
                    return;
                }
                // Permit the authoritative teleport and chunk stream until the database
                // confirms removal. Otherwise the client cannot acknowledge its destination.
                s.returningFromVoid = true;
                if (row.inventoryBackup != null && !bridge.restoreInventoryGzip(s.key, row.inventoryBackup)) {
                    restoreFailure(s, "apply_failed");
                    failure.run();
                    return;
                }
                boolean moved = bridge.teleport(s.key, row.dimension, row.posX, row.posY, row.posZ,
                        row.yaw, row.pitch);
                if (!moved || IsolationPolicy.isVoidDimension(bridge.dimension(s.key))) {
                    restoreFailure(s, "return_failed");
                    failure.run();
                    return;
                }
                anchorAtPlayer(s);
                if (!bridge.savePlayerData(s.key)) {
                    restoreFailure(s, "save_failed");
                    failure.run();
                    return;
                }
            } catch (RuntimeException ex) {
                restoreFailure(s, "apply_or_save_failed");
                failure.run();
                return;
            }
            storage.deletePendingRestoreIfUnchanged(row).whenComplete((ignored, deleteError) -> bridge.runOnMain(() -> {
                if (!isCurrent(s, epoch) || s.attemptToken != token || !bridge.isOnline(s.key)) {
                    return;
                }
                if (deleteError != null) {
                    restoreFailure(s, "delete_failed");
                    failure.run();
                    return;
                }
                s.pendingRow = null;
                s.returningFromVoid = false;
                s.restoring = false;
                s.inFlight = false;
                success.run();
            }));
        }));
    }

    private static void validateInventoryGzip(byte[] data) throws Exception {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            byte[] buffer = new byte[4096];
            int remaining = 16 * 1024 * 1024;
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (count > remaining) {
                    throw new IllegalStateException("restore too large");
                }
                remaining -= count;
            }
        }
    }

    static byte[] gzip(byte[] data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(data);
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ self commands

    public void handleSelfCommand(UUID playerId, String root, String args) {
        Session s = sessions.get(playerId);
        if (s == null || s.state == AuthState.EXEMPT || s.earlyPlaceholder) {
            return;
        }
        String r = root == null ? "" : root.toLowerCase(Locale.ROOT);
        String raw = args == null ? "" : args;
        switch (r) {
            case "login":
            case "l":
                cmdLogin(s, raw);
                break;
            case "register":
            case "reg":
                cmdRegister(s, raw);
                break;
            case "changepassword":
            case "cp":
                cmdChangePassword(s, raw);
                break;
            case "logout":
                cmdLogout(s);
                break;
            case "unregister":
                cmdUnregister(s, raw);
                break;
            default:
                chat(s, "unilogin.error.command_not_allowed");
                break;
        }
    }

    private static String[] tokens(String raw) {
        if (raw == null || raw.isEmpty()) {
            return new String[0];
        }
        return raw.split(" ", -1);
    }

    private boolean requireAuthenticated(Session s) {
        if (s.state == AuthState.AUTHENTICATED) {
            return true;
        }
        chat(s, "unilogin.error.not_authenticated");
        return false;
    }

    private void cmdLogin(Session s, String raw) {
        if ("gui".equals(raw)) {
            openGuiRequest(s, Protocol.GUI_REASON_COMMAND);
            return;
        }
        if (s.state == AuthState.AUTHENTICATED) {
            chat(s, "unilogin.error.already_authenticated");
            return;
        }
        String[] t = tokens(raw);
        if (t.length != 1 || t[0].isEmpty()) {
            chat(s, "unilogin.cmd.usage.login");
            return;
        }
        if (!selfAuthGuard(s)) {
            return;
        }
        byte[] pw = t[0].getBytes(StandardCharsets.UTF_8);
        submitCommandAuth(s, Protocol.ACTION_LOGIN, pw);
    }

    private void cmdRegister(Session s, String raw) {
        String[] t = tokens(raw);
        if (s.state == AuthState.AUTHENTICATED) {
            Object[] bind = tryBindPassword(s, t);
            if (bind != null) {
                return;
            }
            chat(s, "unilogin.error.already_registered");
            return;
        }
        if (t.length != 2 || t[0].isEmpty() || t[1].isEmpty()) {
            chat(s, "unilogin.cmd.usage.register");
            return;
        }
        if (!t[0].equals(t[1])) {
            chat(s, "unilogin.error.confirm_mismatch");
            return;
        }
        if (!selfAuthGuard(s)) {
            return;
        }
        submitCommandAuth(s, Protocol.ACTION_REGISTER, t[0].getBytes(StandardCharsets.UTF_8));
    }

    /** Optional bind flow for already-authenticated PREMIUM_VERIFIED accounts without a password. */
    private Object[] tryBindPassword(Session s, String[] t) {
        if (!config.registration.allowRegistration) {
            return null;
        }
        if (s.authSource != AuthSource.PREMIUM_VERIFIED) {
            return null;
        }
        if (t.length != 2 || t[0].isEmpty() || !t[0].equals(t[1])) {
            return null;
        }
        byte[] pw = t[0].getBytes(StandardCharsets.UTF_8);
        if (s.inFlight) {
            chat(s, "unilogin.chat.wait");
            return new Object[0];
        }
        s.inFlight = true;
        final long token = ++s.attemptToken;
        final Ctx c = context(s);
        try {
            authPool.execute(() -> {
                Outcome o = new Outcome();
                try {
                    Account nameAcc = Storage.now(storage.findByName(c.lower)).orElse(null);
                    Account uuidAcc = c.offlineArrival ? null : Storage.now(storage.findByUuid(c.incomingUuid)).orElse(null);
                    Account acc = uuidAcc != null ? uuidAcc : nameAcc;
                    if (acc == null || !AuthSource.PREMIUM_VERIFIED.name().equals(acc.authSource)) {
                        o.code = ResultCode.ERR_NOT_REGISTERED;
                    } else if (acc.hasPassword()) {
                        o.code = ResultCode.ERR_ALREADY_REGISTERED;
                    } else {
                        int policy = PasswordPolicy.checkNewPassword(c.username, pw, config.security.password.whitelistRegex,
                                config.security.password.minLength, config.security.password.maxLength,
                                config.security.password.forbidUsername, config.security.password.weakPasswordBlacklist);
                        if (policy != 0) {
                            o.code = policy;
                        } else {
                            String hash = PasswordHasher.hash(pw, config.security.hash.bcryptCost);
                            Storage.now(storage.changePassword(acc.id, hash, now(), false));
                            o.code = 0;
                            o.action = -1;
                        }
                    }
                } catch (StorageException e) {
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    o.code = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(pw, (byte) 0);
                }
                final Outcome out = o;
                bridge.runOnMain(() -> {
                    s.inFlight = false;
                    if (!isCurrent(s, s.epoch) || s.attemptToken != token) {
                        return;
                    }
                    if (out.action == -1 && out.code == 0) {
                        audit("INFO", "ADMIN_CMD", s.username, s.key.toString(), bridge.playerIp(s.key), "bindpassword",
                                s.username, s.incomingUuid, "SUCCESS", null, AuditLog.detail("actorSelf", true));
                        chat(s, "unilogin.chat.bindpassword.success");
                    } else {
                        chat(s, errKey(out.code));
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            chat(s, "unilogin.error.server_busy");
        }
        return new Object[0];
    }

    private boolean selfAuthGuard(Session s) {
        if (s.inFlight || s.state == AuthState.AUTHENTICATING) {
            chat(s, "unilogin.chat.wait");
            return false;
        }
        if (!s.loaded) {
            chat(s, "unilogin.chat.wait");
            return false;
        }
        long now = now();
        int minInterval = Math.max(0, config.protocol.minSubmitIntervalMs);
        if (minInterval > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + minInterval) {
            chat(s, "unilogin.error.rate_limited");
            return false;
        }
        return true;
    }

    private void submitCommandAuth(Session s, int action, byte[] password) {
        if (!firePreAuth(s, expectedSource(s), AuthMethod.PASSWORD, action == Protocol.ACTION_REGISTER)) {
            Arrays.fill(password, (byte) 0);
            chat(s, "unilogin.error.preauth_denied");
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        final long token = ++s.attemptToken;
        s.lastAcceptedAt = now();
        submitBusiness(s, token, 0L, action, password, false);
    }

    private void cmdChangePassword(Session s, String raw) {
        if (!config.commands.changepassword.enabled) {
            chat(s, "unilogin.error.command_not_allowed");
            return;
        }
        if (!requireAuthenticated(s)) {
            return;
        }
        String[] t = tokens(raw);
        if (t.length != 2 || t[0].isEmpty() || t[1].isEmpty()) {
            chat(s, "unilogin.cmd.usage.changepassword");
            return;
        }
        if (s.inFlight) {
            chat(s, "unilogin.chat.wait");
            return;
        }
        s.inFlight = true;
        final long token = ++s.attemptToken;
        final Ctx c = context(s);
        final byte[] oldPw = t[0].getBytes(StandardCharsets.UTF_8);
        final byte[] newPw = t[1].getBytes(StandardCharsets.UTF_8);
        try {
            authPool.execute(() -> {
                Outcome o = new Outcome();
                try {
                    Account acc = Storage.now(storage.findByName(c.lower)).orElse(null);
                    if (acc == null || !acc.hasPassword() || !PasswordHasher.verify(oldPw, acc.passwordHash)) {
                        o.code = ResultCode.ERR_INVALID_PASSWORD;
                    } else {
                        int policy = PasswordPolicy.checkNewPassword(c.username, newPw,
                                config.security.password.whitelistRegex, config.security.password.minLength,
                                config.security.password.maxLength, config.security.password.forbidUsername,
                                config.security.password.weakPasswordBlacklist);
                        if (policy != 0) {
                            o.code = policy;
                        } else {
                            String hash = PasswordHasher.hash(newPw, config.security.hash.bcryptCost);
                            Storage.now(storage.changePassword(acc.id, hash, now(), false));
                            o.code = 0;
                        }
                    }
                } catch (StorageException e) {
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    o.code = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(oldPw, (byte) 0);
                    Arrays.fill(newPw, (byte) 0);
                }
                final Outcome out = o;
                bridge.runOnMain(() -> {
                    s.inFlight = false;
                    if (!isCurrent(s, s.epoch) || s.attemptToken != token) {
                        return;
                    }
                    if (out.code == 0) {
                        audit("INFO", "PASSWORD_CHANGE", s.username, s.key.toString(), bridge.playerIp(s.key), "self",
                                s.username, s.key.toString(), "SUCCESS", null, AuditLog.detail("actorSelf", true));
                        chat(s, "unilogin.chat.changepassword.success");
                    } else {
                        chat(s, errKey(out.code));
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            chat(s, "unilogin.error.server_busy");
        }
    }

    private void cmdLogout(Session s) {
        if (!config.commands.logout.enabled) {
            chat(s, "unilogin.error.command_not_allowed");
            return;
        }
        if (!requireAuthenticated(s)) {
            return;
        }
        if (s.inFlight) {
            chat(s, "unilogin.chat.wait");
            return;
        }
        s.inFlight = true;
        final long epoch = s.epoch;
        Account cached = null;
        final String lower = s.usernameLower;
        try {
            authPool.execute(() -> {
                boolean ok;
                try {
                    Account acc = Storage.now(storage.findByName(lower)).orElse(null);
                    if (acc != null) {
                        Storage.now(storage.logout(acc.id, now()));
                    }
                    ok = true;
                } catch (StorageException e) {
                    ok = false;
                }
                final boolean success = ok;
                bridge.runOnMain(() -> {
                    if (!isCurrent(s, epoch)) {
                        return;
                    }
                    s.inFlight = false;
                    if (!success) {
                        chat(s, "unilogin.error.storage_unavailable");
                        return;
                    }
                    s.form = Protocol.FORM_LOGIN;
                    sendLogoutLine(s, logoutKind(s));
                    relockAfterLogout(s, LogoutReason.COMMAND_LOGOUT, true);
                    audit("INFO", "LOGOUT", s.username, s.key.toString(), bridge.playerIp(s.key), "COMMAND_LOGOUT",
                            s.username, s.key.toString(), "SUCCESS", null, AuditLog.detail("reason", "COMMAND_LOGOUT"));
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            chat(s, "unilogin.error.server_busy");
        }
    }

    /** Re-enters a fresh unauthenticated episode in place (no inventory backup/safe spawn). */
    private void relockAfterLogout(Session s, LogoutReason reason, boolean newKeyRequired) {
        // 1.19.4 Forge: the first re-entry into void can synchronously load the void spot's chunk
        // (~1-2s). Chat-reminder spacing must be measured from the /logout event itself, not from
        // after the teleport, or display=chat reminders would arrive later than the 10s interval.
        long relockAt = now();
        s.epoch++;
        s.attemptToken++;
        s.authOpToken++;
        s.inFlight = false;
        s.state = AuthState.UNAUTHENTICATED;
        releaseLockedVitals(s);
        updateLockedVitals(s);
        s.authSource = AuthSource.UNKNOWN;
        s.hello = s.hello;
        boolean compatibleBefore = s.hello && s.clientCompatible && !s.incompatible;
        int reauthMode = LoginModePolicy.reauthMode(config.ui.loginMode, s.mode, s.hello, s.clientCompatible,
                s.incompatible, config.defaultUiIsGui());
        s.form = s.form == Protocol.FORM_REGISTER ? Protocol.FORM_REGISTER : Protocol.FORM_LOGIN;
        if (reauthMode == Protocol.UI_MODE_GUI && LoginModePolicy.forcedGui(config.ui.loginMode)
                && s.form == Protocol.FORM_REGISTER && !config.registration.allowRegistration) {
            reauthMode = Protocol.UI_MODE_CHAT;
        }
        s.mode = reauthMode;
        s.pendingRow = null;
        boolean guiRelock = compatibleBefore && s.mode == Protocol.UI_MODE_GUI;
        if (guiRelock) {
            clearTitle(s);
        }
        // task-93: hide other players and actively clear the client-side Team/Scoreboard/BossBar
        // model already delivered during the authenticated phase (new updates stay filtered).
        // 1.19.4 Forge: send these clears BEFORE entering void. The first void re-entry can
        // synchronously load the void spot's chunk (~1-2s); sending the clears after the teleport
        // delayed them past a client's lock-screen transition (raw91 stateful check failed when the
        // chunk was cold, then passed on the second logout). The bypass lets the clears pass the
        // pre-void + locked-info filters; the filter stays active for everything afterwards.
        bridge.onRelockInfoHide(s.key);
        // UX_STANDARD §5.2: /logout and /unregister of an authenticated player re-enter void when
        // configured; the current position/game mode becomes the new return anchor. Lockdown keeps
        // its current-position anchor (do not trigger pending restore or teleport on /logout).
        if (!(voidEffective() && enterVoidIsolation(s))) {
            double[] pos = bridge.position(s.key);
            if (pos != null && pos.length >= 5) {
                s.anchorDim = bridge.dimension(s.key);
                s.anchorX = pos[0];
                s.anchorY = pos[1];
                s.anchorZ = pos[2];
                s.anchorYaw = (float) pos[3];
                s.anchorPitch = (float) pos[4];
                s.anchorSet = true;
            }
        }
        // 2 = compatible GUI client: reopen GUI after Challenge; 3 = compatible chat / no client:
        // no additional guide line after /logout (single short logout line), reminders restart.
        s.pendingPostChallenge = guiRelock ? 2 : 3;
        fire(new UniLoginLogoutEvent(s.key, s.username, reason));
        if (newKeyRequired) {
            s.remainingAttempts = Math.max(1, config.auth.maxFailuresPerConnection);
            s.lastAcceptedAt = 0;
            startEpisode(s, now());
        }
        if (!guiRelock) {
            long now = now();
            if (LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible)) {
                int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
                if (reason == LogoutReason.COMMAND_LOGOUT) {
                    // /logout keeps a single logout line: re-hook title/reminders, no extra first guide.
                    boolean titleOn = forcedTitleOn(s);
                    boolean chatOn = forcedChatOn(s);
                    s.chatGuided = true;
                    s.lastGuidanceAt = relockAt;
                    s.lastReminderAt = relockAt;
                    s.nextReminderAt = chatOn && interval > 0 ? relockAt + interval * 1000L : 0;
                    s.reminderActive = LoginModePolicy.reminderActive(config.ui.loginMode, s.mode, s.incompatible,
                            config.ui.chatLogin.showTitle, config.ui.chatLogin.showChat, interval);
                    if (titleOn) {
                        startPersistentTitle(s, now);
                    } else {
                        clearTitle(s);
                    }
                } else {
                    // /unregister and non-logout relocks: guide follows showChat, title follows showTitle.
                    s.chatGuided = false;
                    s.lastGuidanceAt = 0;
                    s.lastReminderAt = 0;
                    s.nextReminderAt = 0;
                    sendGuide(s, false);
                }
            } else if (LoginModePolicy.forcedChat(config.ui.loginMode) && s.mode == 0 && !s.incompatible) {
                // no-hello/vanilla forced CHAT relock: defer to the grace fallback, which enters CHAT.
                clearTitle(s);
                s.chatGuided = false;
                s.lastGuidanceAt = 0;
                s.lastReminderAt = 0;
                s.nextReminderAt = 0;
                s.reminderActive = false;
            } else {
                int interval = Math.max(0, config.protocol.chatReminderIntervalSeconds);
                s.chatGuided = true;
                s.lastGuidanceAt = relockAt;
                s.lastReminderAt = relockAt;
                s.nextReminderAt = relockAt + interval * 1000L;
                s.reminderActive = interval > 0;
                if (ReminderStyle.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval)) {
                    startPersistentTitle(s, now);
                }
            }
        }
    }

    private void cmdUnregister(Session s, String raw) {
        if (!config.commands.unregister.enabled) {
            chat(s, "unilogin.error.command_not_allowed");
            return;
        }
        if (!requireAuthenticated(s)) {
            return;
        }
        String[] t = tokens(raw);
        if (t.length != 1 || t[0].isEmpty()) {
            chat(s, "unilogin.cmd.usage.unregister");
            return;
        }
        if (s.inFlight) {
            chat(s, "unilogin.chat.wait");
            return;
        }
        s.inFlight = true;
        final long epoch = s.epoch;
        final Ctx c = context(s);
        final byte[] pw = t[0].getBytes(StandardCharsets.UTF_8);
        try {
            authPool.execute(() -> {
                int code = 0;
                try {
                    Account acc = Storage.now(storage.findByName(c.lower)).orElse(null);
                    if (acc == null || !acc.hasPassword() || !PasswordHasher.verify(pw, acc.passwordHash)) {
                        code = ResultCode.ERR_INVALID_PASSWORD;
                    } else {
                        Storage.now(storage.deleteAccount(acc.id));
                    }
                } catch (StorageException e) {
                    code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(pw, (byte) 0);
                }
                final int result = code;
                bridge.runOnMain(() -> {
                    if (!isCurrent(s, epoch)) {
                        return;
                    }
                    s.inFlight = false;
                    if (result != 0) {
                        chat(s, errKey(result));
                        return;
                    }
                    s.form = Protocol.FORM_REGISTER;
                    s.remainingAttempts = Math.max(1, config.auth.maxFailuresPerConnection);
                    s.lastAcceptedAt = 0;
                    relockAfterLogout(s, LogoutReason.SELF_UNREGISTER, true);
                    audit("INFO", "LOGOUT", s.username, s.key.toString(), bridge.playerIp(s.key), "SELF_UNREGISTER",
                            s.username, s.key.toString(), "SUCCESS", null, AuditLog.detail("reason", "SELF_UNREGISTER"));
                    chat(s, "unilogin.chat.unregister.success");
                });
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            chat(s, "unilogin.error.server_busy");
        }
    }

    // ------------------------------------------------------------------ admin commands

    public void handleAdminCommand(Actor actor, String rawArgs) {
        String raw = rawArgs == null ? "" : rawArgs;
        String[] t = tokens(raw);
        String sub = t.length == 0 ? "help" : t[0].toLowerCase(Locale.ROOT);
        Session actorSession = actor.console ? null : sessions.get(actor.uuid);
        if ("gui".equals(sub)) {
            if (actor.console) {
                bridge.chat(null, i18n.text(config.language.defaultLocale, "unilogin.error.player_only"));
                return;
            }
            if (actorSession == null) {
                return;
            }
            openGuiRequest(actorSession, Protocol.GUI_REASON_COMMAND);
            return;
        }
        boolean admin = actor.console;
        if (!actor.console) {
            if (actorSession == null || (actorSession.state != AuthState.AUTHENTICATED && actorSession.state != AuthState.EXEMPT)) {
                admin = false;
            } else {
                admin = actor.opLevel >= config.commands.adminOpLevel;
            }
        }
        if ("help".equals(sub)) {
            if (actor.console || (actorSession != null && (actorSession.state == AuthState.AUTHENTICATED
                    || actorSession.state == AuthState.EXEMPT))) {
                bridge.chat(actor.uuid, i18n.text(actor.console ? config.language.defaultLocale : locale(actorSession),
                        "unilogin.cmd.help"));
            } else {
                bridge.chat(actor.uuid, i18n.text(config.language.defaultLocale, "unilogin.error.command_not_allowed"));
            }
            return;
        }
        if (!admin) {
            audit("WARN", "ADMIN_CMD", actor.console ? "CONSOLE" : actor.name, actor.uuid == null ? null : actor.uuid.toString(),
                    actor.ip, sub, null, null, "DENIED", "ERR_NO_PERMISSION", AuditLog.detail("authenticated", false));
            bridge.chat(actor.uuid, i18n.text(actor.console ? config.language.defaultLocale
                    : (actorSession == null ? config.language.defaultLocale : locale(actorSession)), "unilogin.error.no_permission"));
            return;
        }
        switch (sub) {
            case "register":
                adminRegister(actor, t);
                break;
            case "unregister":
                adminUnregister(actor, t);
                break;
            case "changepassword":
                adminChangePassword(actor, t);
                break;
            case "forcelogin":
                adminForceLogin(actor, t);
                break;
            case "unban":
                adminUnban(actor, t);
                break;
            case "info":
                adminInfo(actor, t);
                break;
            case "binduuid":
                adminBindUuid(actor, t);
                break;
            case "migrate":
                adminMigrate(actor, t);
                break;
            case "reload":
                adminReload(actor, t);
                break;
            case "purge":
                adminPurge(actor, t);
                break;
            default:
                adminUsage(actor);
                audit("WARN", "ADMIN_CMD", actorName(actor), actorUuid(actor), actor.ip, sub, null, null, "DENIED",
                        "ERR_INVALID_ARGUMENT", AuditLog.detail());
                break;
        }
    }

    private String actorName(Actor a) {
        return a.console ? "CONSOLE" : a.name;
    }

    private String actorUuid(Actor a) {
        return a.console || a.uuid == null ? null : a.uuid.toString();
    }

    private void reply(Actor a, String key, Object... args) {
        String loc = a.console ? config.language.defaultLocale : (a.uuid == null ? config.language.defaultLocale
                : locale(sessions.get(a.uuid)));
        bridge.chat(a.uuid, i18n.text(loc, key, args));
    }

    private void replyText(Actor a, String legacy) {
        bridge.chat(a.uuid, legacy);
    }

    private void adminUsage(Actor a) {
        reply(a, "unilogin.cmd.usage.admin");
    }

    private boolean validPlayerName(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) {
            return false;
        }
        if (name.toLowerCase(Locale.ROOT).length() > 32) {
            return false;
        }
        return !hasControl(name);
    }

    private void adminAudit(Actor a, String sub, String target, String targetUuid, String result, String reason,
                            Map<String, Object> detail, String level) {
        audit(level, "ADMIN_CMD", actorName(a), actorUuid(a), a.ip, sub, target, targetUuid, result, reason, detail);
    }

    private void adminRegister(Actor actor, String[] t) {
        if (t.length != 3 || !validPlayerName(t[1]) || t[2].isEmpty()) {
            adminUsage(actor);
            adminAudit(actor, "register", t.length > 1 ? t[1] : null, null, "DENIED", "ERR_INVALID_ARGUMENT",
                    AuditLog.detail(), "WARN");
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        final byte[] pw = t[2].getBytes(StandardCharsets.UTF_8);
        try {
            authPool.execute(() -> {
                int code = 0;
                String reason = null;
                try {
                    if (Storage.now(storage.findByName(lower)).isPresent()) {
                        code = ResultCode.ERR_ALREADY_REGISTERED;
                    } else {
                        int policy = PasswordPolicy.checkNewPassword(target, pw, config.security.password.whitelistRegex,
                                config.security.password.minLength, config.security.password.maxLength,
                                config.security.password.forbidUsername, config.security.password.weakPasswordBlacklist);
                        if (policy != 0) {
                            code = policy;
                        } else {
                            Storage.NewAccount na = new Storage.NewAccount();
                            na.usernameLower = lower;
                            na.usernameCanonical = target;
                            na.uuid = null;
                            na.offlineUuid = offlineUuid(target);
                            na.authSource = AuthSource.OFFLINE.name();
                            na.passwordHash = PasswordHasher.hash(pw, config.security.hash.bcryptCost);
                            na.registerIp = "ADMIN";
                            na.registerTime = now();
                            na.lastLoginTime = 0;
                            na.lastLoginIp = null;
                            na.passwordUpdatedAt = na.registerTime;
                            na.sessionEpoch = 0;
                            long id = Storage.now(storage.insertAccount(na));
                            code = 0;
                            final long accountId = id;
                            bridge.runOnMain(() -> {
                                fire(new UniLoginRegisterEvent(actor.uuid, target, AuthSource.OFFLINE,
                                        RegistrationTrigger.ADMIN_REGISTER));
                                audit("INFO", "REGISTER", actorName(actor), actorUuid(actor), actor.ip, "admin", target,
                                        null, "SUCCESS", null, AuditLog.detail("authSource", "OFFLINE", "registerIp", "ADMIN",
                                                "accountId", accountId));
                            });
                        }
                    }
                } catch (StorageException e) {
                    code = e.isUniqueViolation() ? ResultCode.ERR_ALREADY_REGISTERED : ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(pw, (byte) 0);
                }
                final int res = code;
                bridge.runOnMain(() -> {
                    if (res == 0) {
                        adminAudit(actor, "register", target, null, "SUCCESS", null,
                                AuditLog.detail("authSource", "OFFLINE"), "INFO");
                        reply(actor, "unilogin.cmd.register.success", "player", target);
                    } else {
                        adminAudit(actor, "register", target, null, "ERROR", errName(res),
                                AuditLog.detail(), "WARN");
                        reply(actor, errKey(res));
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private void adminUnregister(Actor actor, String[] t) {
        if (t.length != 2 || !validPlayerName(t[1])) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            authPool.execute(() -> {
                int code = 0;
                UUID onlineUuid = null;
                try {
                    Account acc = Storage.now(storage.findByName(lower)).orElse(null);
                    if (acc == null) {
                        code = E_TARGET_NOT_FOUND;
                    } else {
                        Storage.now(storage.deleteAccount(acc.id));
                    }
                } catch (StorageException e) {
                    code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                }
                final int res = code;
                bridge.runOnMain(() -> {
                    if (res != 0) {
                        adminAudit(actor, "unregister", target, null, "ERROR", errName(res), AuditLog.detail(), "WARN");
                        reply(actor, errKey(res));
                        return;
                    }
                    Session targetSession = null;
                    for (Session s : sessions.values()) {
                        if (s.usernameLower.equals(lower)) {
                            targetSession = s;
                            break;
                        }
                    }
                    if (targetSession != null) {
                        boolean wasAuth = targetSession.state == AuthState.AUTHENTICATED;
                        // Disconnect may complete later. Keep the closed session locked until quit.
                        targetSession.state = AuthState.UNAUTHENTICATED;
                        closeSession(targetSession);
                        send(targetSession, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_ADMIN_DISCONNECT, 0L));
                        bridge.disconnect(targetSession.key, i18n.text(locale(targetSession), "unilogin.kick.unregistered"));
                        if (wasAuth) {
                            fire(new UniLoginLogoutEvent(targetSession.key, targetSession.username, LogoutReason.ADMIN_RESET));
                        }
                    }
                    adminAudit(actor, "unregister", target, targetSession == null ? null : targetSession.key.toString(),
                            "SUCCESS", null, AuditLog.detail("online", targetSession != null), "INFO");
                    reply(actor, "unilogin.cmd.unregister.success", "player", target);
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private void adminChangePassword(Actor actor, String[] t) {
        if (t.length != 3 || !validPlayerName(t[1]) || t[2].isEmpty()) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        final byte[] pw = t[2].getBytes(StandardCharsets.UTF_8);
        try {
            authPool.execute(() -> {
                int code = 0;
                String targetUuid = null;
                try {
                    Account acc = Storage.now(storage.findByName(lower)).orElse(null);
                    if (acc == null) {
                        code = E_TARGET_NOT_FOUND;
                    } else {
                        targetUuid = acc.uuid;
                        int policy = PasswordPolicy.checkNewPassword(target, pw, config.security.password.whitelistRegex,
                                config.security.password.minLength, config.security.password.maxLength,
                                config.security.password.forbidUsername, config.security.password.weakPasswordBlacklist);
                        if (policy != 0) {
                            code = policy;
                        } else {
                            String hash = PasswordHasher.hash(pw, config.security.hash.bcryptCost);
                            Storage.now(storage.changePassword(acc.id, hash, now(), true));
                        }
                    }
                } catch (StorageException e) {
                    code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(pw, (byte) 0);
                }
                final int res = code;
                final String tUuid = targetUuid;
                bridge.runOnMain(() -> {
                    if (res != 0) {
                        adminAudit(actor, "changepassword", target, tUuid, "ERROR", errName(res), AuditLog.detail(), "WARN");
                        reply(actor, errKey(res));
                        return;
                    }
                    Session targetSession = null;
                    for (Session s : sessions.values()) {
                        if (s.usernameLower.equals(lower)) {
                            targetSession = s;
                            break;
                        }
                    }
                    if (targetSession != null && !targetSession.key.equals(actor.uuid)) {
                        boolean wasAuth = targetSession.state == AuthState.AUTHENTICATED;
                        send(targetSession, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_ADMIN_DISCONNECT, 0L));
                        bridge.disconnect(targetSession.key, i18n.text(locale(targetSession), "unilogin.kick.passwordChanged"));
                        closeSession(targetSession);
                        targetSession.closed = true;
                        if (wasAuth) {
                            fire(new UniLoginLogoutEvent(targetSession.key, targetSession.username,
                                    LogoutReason.ADMIN_PASSWORD_CHANGE));
                        }
                    }
                    adminAudit(actor, "changepassword", target, tUuid, "SUCCESS", null,
                            AuditLog.detail("actorSelf", targetSession != null && targetSession.key.equals(actor.uuid)), "INFO");
                    reply(actor, "unilogin.cmd.changepassword.success", "player", target);
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private void adminForceLogin(Actor actor, String[] t) {
        if (t.length != 2 || !validPlayerName(t[1])) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        // Resolve online target on the main thread first; never hold the player reference.
        Session targetSession = null;
        for (Session s : sessions.values()) {
            if (s.usernameLower.equals(lower)) {
                targetSession = s;
                break;
            }
        }
        if (targetSession == null) {
            adminAudit(actor, "forcelogin", target, null, "DENIED", "ERR_TARGET_NOT_FOUND",
                    AuditLog.detail("online", false), "WARN");
            reply(actor, "unilogin.error.target_not_online");
            return;
        }
        final Session session = targetSession;
        if (session.state == AuthState.AUTHENTICATED || session.exempt) {
            adminAudit(actor, "forcelogin", target, session.key.toString(), "NOOP", "ERR_ALREADY_AUTHENTICATED",
                    AuditLog.detail("online", true), "WARN");
            reply(actor, "unilogin.error.already_authenticated");
            return;
        }
        if (session.closed || !session.loaded || session.inFlight || stopping
                || session.state != AuthState.UNAUTHENTICATED || !bridge.isOnline(session.key)) {
            adminAudit(actor, "forcelogin", target, session.key.toString(), "DENIED", "ERR_INVALID_STATE",
                    AuditLog.detail("online", true), "WARN");
            reply(actor, "unilogin.error.invalid_argument");
            return;
        }
        if (!firePreAuth(session, expectedSource(session), AuthMethod.FORCE_LOGIN, false)) {
            adminAudit(actor, "forcelogin", target, session.key.toString(), "DENIED", "ERR_PREAUTH_DENIED",
                    AuditLog.detail(), "WARN");
            reply(actor, "unilogin.error.preauth_denied");
            return;
        }
        final long epoch = session.epoch;
        final long attemptToken = ++session.attemptToken;
        session.inFlight = true;
        final String ip = bridge.playerIp(session.key);
        try {
            authPool.execute(() -> {
                int code = 0;
                String source = null;
                try {
                    Account acc = Storage.now(storage.findByName(lower)).orElse(null);
                    if (acc == null) {
                        code = E_TARGET_NOT_FOUND;
                    } else if (acc.banUntil > now()) {
                        code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                    } else {
                        boolean updated = Storage.now(storage.recordLoginSuccessGuarded(
                                acc.id, now(), ip, false, null, 0L, null, acc.passwordHash));
                        if (!updated) {
                            Account latest = Storage.now(storage.findById(acc.id)).orElse(null);
                            code = (latest != null && latest.banUntil > now())
                                    ? ResultCode.ERR_ACCOUNT_TEMP_BANNED : ResultCode.ERR_INVALID_STATE;
                        } else {
                            source = acc.authSource;
                        }
                    }
                } catch (StorageException e) {
                    code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                }
                final int res = code;
                final String src = source;
                bridge.runOnMain(() -> {
                    if (!isCurrent(session, epoch) || session.attemptToken != attemptToken) {
                        adminAudit(actor, "forcelogin", target, session.key.toString(), "DENIED", "ERR_INVALID_STATE",
                                AuditLog.detail("online", true), "WARN");
                        reply(actor, "unilogin.error.invalid_argument");
                        return;
                    }
                    session.inFlight = false;
                    if (session.state != AuthState.UNAUTHENTICATED || !bridge.isOnline(session.key)) {
                        reply(actor, "unilogin.error.invalid_argument");
                        return;
                    }
                    if (res != 0 || src == null) {
                        adminAudit(actor, "forcelogin", target, session.key.toString(), "ERROR", errName(res),
                                AuditLog.detail("online", true), "WARN");
                        reply(actor, errKey(res));
                        return;
                    }
                    finishRestore(session, () -> {
                        if (!leaveVoidOnAuth(session)) {
                            clearTitle(session);
                            if (session.inVoid) { leaveVoidIsolation(session, true); }
                            send(session, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_RESTORE_FAILED, 0L));
                            bridge.disconnect(session.key, i18n.text(locale(session), "unilogin.kick.restoreFailed"));
                            closeSession(session);
                            adminAudit(actor, "forcelogin", target, session.key.toString(), "ERROR", "ERR_RESTORE_FAILED",
                                    AuditLog.detail("online", true), "ERROR");
                            reply(actor, errKey(ResultCode.ERR_RESTORE_FAILED));
                            return;
                        }
                        AuthSource authSource = AuthSource.valueOf(src);
                        clearTitle(session);
                        session.epoch++;
                        session.attemptToken++;
                        session.state = AuthState.AUTHENTICATED;
                        releaseLockedVitals(session);
                        session.authSource = authSource;
                        session.remainingAttempts = 0xFF;
                        session.nonces.clear();
                        session.nonce = null;
                        session.keyPair = null;
                        session.rsaPublicKeyDer = null;
                        session.challengeSent = false;
                        session.restoring = false;
                        bridge.onAuthInfoResync(session.key);
                        sendAuthResult(session, 0, 0, 0, 0xFF, 0, 0, Protocol.AUTH_METHOD_FORCE_LOGIN);
                        fire(new UniLoginAuthSuccessEvent(session.key, session.username, authSource, AuthMethod.FORCE_LOGIN));
                        adminAudit(actor, "forcelogin", target, session.key.toString(), "SUCCESS", null,
                                AuditLog.detail("online", true), "INFO");
                        auditSystem("AUTH_SUCCESS", "forcelogin", target, "SUCCESS", null,
                                AuditLog.detail("method", "FORCE_LOGIN"));
                        reply(actor, "unilogin.cmd.forcelogin.success", "player", target);
                    }, () -> {
                        adminAudit(actor, "forcelogin", target, session.key.toString(), "ERROR", "ERR_RESTORE_FAILED",
                                AuditLog.detail("online", true), "ERROR");
                        reply(actor, errKey(ResultCode.ERR_RESTORE_FAILED));
                    });
                });
            });
        } catch (RejectedExecutionException e) {
            session.inFlight = false;
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private boolean isIpLiteral(String s) {
        if (s == null || s.isEmpty() || s.length() > 45) {
            return false;
        }
        if (!s.matches("[0-9a-fA-F:.]+")) {
            return false;
        }
        try {
            // InetAddress.getByName parses literals only (no DNS for numeric/colon strings, but guard anyway).
            java.net.InetAddress a = java.net.InetAddress.getByName(s);
            return a.getHostAddress().equalsIgnoreCase(s) || s.contains(":");
        } catch (Exception e) {
            return false;
        }
    }

    private void adminUnban(Actor actor, String[] t) {
        if (t.length != 2 || t[1].isEmpty()) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        try {
            authPool.execute(() -> {
                int code = 0;
                boolean ipTarget = false;
                try {
                    if (isIpLiteral(target)) {
                        ipTarget = true;
                        Storage.now(storage.unbanIp(target));
                    } else {
                        long now = now();
                        int n = Storage.now(storage.unbanAccount(target.toLowerCase(Locale.ROOT), now));
                        if (n == 0) {
                            code = E_TARGET_NOT_FOUND;
                        }
                    }
                } catch (StorageException e) {
                    code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                }
                final int res = code;
                final boolean isIp = ipTarget;
                bridge.runOnMain(() -> {
                    if (res != 0) {
                        adminAudit(actor, "unban", target, null, "ERROR", errName(res),
                                AuditLog.detail("targetType", isIp ? "IP" : "ACCOUNT"), "WARN");
                        reply(actor, errKey(res));
                        return;
                    }
                    audit("INFO", "UNBAN", actorName(actor), actorUuid(actor), actor.ip, isIp ? "ip" : "account", target,
                            null, "SUCCESS", null, AuditLog.detail("targetType", isIp ? "IP" : "ACCOUNT"));
                    adminAudit(actor, "unban", target, null, "SUCCESS", null,
                            AuditLog.detail("targetType", isIp ? "IP" : "ACCOUNT"), "INFO");
                    if (isIp) {
                        reply(actor, "unilogin.cmd.unban.ip.success", "ip", target);
                    } else {
                        reply(actor, "unilogin.cmd.unban.account.success", "player", target);
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private String formatTime(long ms) {
        if (ms <= 0) {
            return i18n.text(config.language.defaultLocale, "unilogin.cmd.value.never");
        }
        return java.time.format.DateTimeFormatter.ISO_INSTANT.withZone(java.time.ZoneOffset.UTC)
                .format(java.time.Instant.ofEpochMilli(ms));
    }

    private void adminInfo(Actor actor, String[] t) {
        if (t.length != 2 || !validPlayerName(t[1])) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            authPool.execute(() -> {
                Account acc = null;
                int code = 0;
                try {
                    acc = Storage.now(storage.findByName(lower)).orElse(null);
                    if (acc == null) {
                        code = E_TARGET_NOT_FOUND;
                    }
                } catch (StorageException e) {
                    code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                }
                final Account a = acc;
                final int res = code;
                bridge.runOnMain(() -> {
                    String loc = actor.console ? config.language.defaultLocale : locale(sessions.get(actor.uuid));
                    if (res != 0 || a == null) {
                        adminAudit(actor, "info", target, null, "ERROR", errName(res), AuditLog.detail(), "WARN");
                        reply(actor, errKey(res));
                        return;
                    }
                    List<String> lines = new ArrayList<>();
                    lines.add(i18n.text(loc, "unilogin.cmd.info.header", "player", a.usernameCanonical));
                    lines.add(i18n.text(loc, "unilogin.cmd.info.registered", "value",
                            i18n.text(loc, "unilogin.cmd.value.yes")));
                    lines.add(i18n.text(loc, "unilogin.cmd.info.source", "value", a.authSource));
                    String uuid = a.uuid != null ? a.uuid : (a.offlineUuid != null ? a.offlineUuid : i18n.text(loc, "unilogin.cmd.value.none"));
                    lines.add(i18n.text(loc, "unilogin.cmd.info.uuid", "value", uuid));
                    lines.add(i18n.text(loc, "unilogin.cmd.info.register", "time", formatTime(a.registerTime),
                            "ip", a.registerIp == null ? "?" : a.registerIp));
                    lines.add(i18n.text(loc, "unilogin.cmd.info.lastLogin", "time", formatTime(a.lastLoginTime),
                            "ip", a.lastLoginIp == null ? "?" : a.lastLoginIp));
                    lines.add(i18n.text(loc, "unilogin.cmd.info.failures", "count", a.failedAttempts));
                    String ban;
                    if (a.banUntil > now()) {
                        ban = i18n.text(loc, "unilogin.cmd.value.banRemaining", "minutes",
                                Math.max(1L, (a.banUntil - now() + 59999L) / 60000L));
                    } else {
                        ban = i18n.text(loc, "unilogin.cmd.value.no");
                    }
                    lines.add(i18n.text(loc, "unilogin.cmd.info.ban", "value", ban));
                    String sess;
                    if (a.sessionExpireTime > now() && a.sessionIp != null) {
                        sess = i18n.text(loc, "unilogin.cmd.value.sessionActive", "time", formatTime(a.sessionExpireTime));
                    } else {
                        sess = i18n.text(loc, "unilogin.cmd.value.sessionNone");
                    }
                    lines.add(i18n.text(loc, "unilogin.cmd.info.session", "value", sess));
                    for (String line : lines) {
                        replyText(actor, line);
                    }
                    adminAudit(actor, "info", target, a.uuid, "SUCCESS", null,
                            AuditLog.detail("registered", true, "source", a.authSource, "banned", a.banUntil > now()), "INFO");
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private void adminBindUuid(Actor actor, String[] t) {
        if (t.length != 3 || !validPlayerName(t[1]) || t[2].isEmpty()) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        final String uuidStr = t[2].toLowerCase(Locale.ROOT);
        UUID parsed;
        try {
            parsed = UUID.fromString(uuidStr);
            if (!parsed.toString().equals(uuidStr)) {
                throw new IllegalArgumentException("non-canonical");
            }
        } catch (Exception e) {
            reply(actor, "unilogin.error.invalid_argument");
            adminAudit(actor, "binduuid", target, null, "DENIED", "ERR_INVALID_ARGUMENT", AuditLog.detail(), "WARN");
            return;
        }
        try {
            authPool.execute(() -> {
                int code = 0;
                String detailUuid = null;
                Account targetAcc = null;
                try {
                    targetAcc = Storage.now(storage.findByName(lower)).orElse(null);
                    if (targetAcc == null) {
                        code = E_TARGET_NOT_FOUND;
                    } else if (uuidStr.equals(offlineUuid(targetAcc.usernameCanonical))) {
                        code = E_INVALID_ARGUMENT;
                    } else if (targetAcc.uuid != null && targetAcc.uuid.equals(uuidStr)) {
                        code = 0;
                    } else if (targetAcc.uuid != null) {
                        code = E_UUID_ALREADY_BOUND;
                    } else {
                        Account occupied = Storage.now(storage.findByUuid(uuidStr)).orElse(null);
                        if (occupied != null && occupied.id != targetAcc.id) {
                            code = E_UUID_IN_USE;
                        } else {
                            Storage.now(storage.bindUuid(targetAcc.id, uuidStr, AuthSource.PREMIUM_VERIFIED.name(),
                                    null, null, null, now()));
                        }
                    }
                    detailUuid = targetAcc.uuid;
                } catch (StorageException e) {
                    code = e.isUniqueViolation() ? E_UUID_IN_USE : ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                }
                final int res = code;
                final String tUuid = detailUuid;
                final Account accFinal = targetAcc;
                bridge.runOnMain(() -> {
                    if (res == 0) {
                        audit("INFO", "MIGRATION", actorName(actor), actorUuid(actor), actor.ip, "admin_binduuid", target,
                                uuidStr, "SUCCESS", null, AuditLog.detail("oldSource", accFinal == null ? null : accFinal.authSource,
                                        "newSource", "PREMIUM_VERIFIED", "boundUuid", uuidStr));
                        adminAudit(actor, "binduuid", target, uuidStr, "SUCCESS", null,
                                AuditLog.detail("boundUuid", uuidStr), "INFO");
                        reply(actor, "unilogin.cmd.binduuid.success", "player", target, "uuid", uuidStr);
                    } else {
                        adminAudit(actor, "binduuid", target, tUuid, "ERROR", errName(res),
                                AuditLog.detail(), "WARN");
                        reply(actor, errKey(res));
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private void adminMigrate(Actor actor, String[] t) {
        if (t.length != 2 || !validPlayerName(t[1])) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            authPool.execute(() -> {
                int code = 0;
                String bound = null;
                try {
                    PendingMigration pm;
                    synchronized (pendingMigrations) {
                        pm = pendingMigrations.get(lower);
                    }
                    long ttl = Math.max(1, config.premium.migration.pendingTtlMinutes) * 60000L;
                    if (pm == null || now() - pm.seenAt > ttl) {
                        code = E_NO_PENDING_MIGRATION;
                    } else {
                        Account acc = pm.accountId > 0 ? Storage.now(storage.findById(pm.accountId)).orElse(null) : null;
                        if (acc == null) {
                            code = E_TARGET_NOT_FOUND;
                        } else if (acc.uuid != null) {
                            code = E_UUID_ALREADY_BOUND;
                        } else {
                            Account occupied = Storage.now(storage.findByUuid(pm.uuid)).orElse(null);
                            if (occupied != null && occupied.id != acc.id) {
                                code = E_UUID_IN_USE;
                            } else {
                                Storage.now(storage.bindUuid(acc.id, pm.uuid, AuthSource.PREMIUM_VERIFIED.name(), null,
                                        null, null, now()));
                                bound = pm.uuid;
                                synchronized (pendingMigrations) {
                                    pendingMigrations.remove(lower);
                                }
                            }
                        }
                    }
                } catch (StorageException e) {
                    code = e.isUniqueViolation() ? E_UUID_IN_USE : ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (Throwable e) {
                    code = ResultCode.ERR_INTERNAL;
                }
                final int res = code;
                final String u = bound;
                bridge.runOnMain(() -> {
                    if (res == 0) {
                        audit("INFO", "MIGRATION", actorName(actor), actorUuid(actor), actor.ip, "admin_migrate", target,
                                u, "SUCCESS", null, AuditLog.detail("oldSource", "OFFLINE",
                                        "newSource", "PREMIUM_VERIFIED", "boundUuid", u));
                        adminAudit(actor, "migrate", target, u, "SUCCESS", null, AuditLog.detail("boundUuid", u), "INFO");
                        reply(actor, "unilogin.cmd.migrate.success", "player", target, "uuid", u);
                    } else {
                        adminAudit(actor, "migrate", target, null, "ERROR", errName(res), AuditLog.detail(), "WARN");
                        reply(actor, errKey(res));
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    private void adminReload(Actor actor, String[] t) {
        if (t.length != 1) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        ConfigLoader.ReloadResult result;
        try {
            result = ConfigLoader.reload(configPath, config);
        } catch (Throwable e) {
            adminAudit(actor, "reload", null, null, "ERROR", "ERR_INTERNAL", AuditLog.detail(), "ERROR");
            reply(actor, "unilogin.error.internal_error");
            return;
        }
        if (result.applied && result.config != null) {
            Config old = config;
            Config next = result.config;
            this.config = next;
            if (next.language.defaultLocale != null && !next.language.defaultLocale.equals(old.language.defaultLocale)) {
                this.i18n = new I18n(next.language.defaultLocale, gameDir, next.language.customLangDirectory);
            }
            onLoginModeReload(old);
            boolean auditChanged = next.audit.enabled != old.audit.enabled || next.audit.maxFileSizeMb != old.audit.maxFileSizeMb
                    || next.audit.maxBackupFiles != old.audit.maxBackupFiles || !next.audit.path.equals(old.audit.path)
                    || !next.audit.rotation.equals(old.audit.rotation);
            if (auditChanged) {
                AuditLog oldAudit = this.audit;
                this.audit = new AuditLog(gameDir, next.audit.enabled, next.audit.path, next.audit.rotation,
                        next.audit.maxFileSizeMb, next.audit.maxBackupFiles);
                if (oldAudit != null) {
                    oldAudit.close();
                }
            }
        }
        String loc = actor.console ? config.language.defaultLocale : locale(sessions.get(actor.uuid));
        java.util.Map<String, Object> detail = AuditLog.detail("applied", result.applied,
                "ignoredCount", result.ignored.size(), "restartRequiredCount", result.restartRequired.size());
        if (!result.restartRequired.isEmpty()) {
            detail.put("restartRequired", String.join(",", result.restartRequired));
        }
        adminAudit(actor, "reload", null, null, "SUCCESS", null, detail, "INFO");
        replyText(actor, i18n.text(loc, "unilogin.cmd.reload.success"));
        if (!result.applied && result.errors != null && !result.errors.isEmpty()) {
            replyText(actor, "&c" + String.join("; ", result.errors));
        }
        if (!result.ignored.isEmpty()) {
            replyText(actor, i18n.text(loc, "unilogin.cmd.reload.ignored", "count", result.ignored.size(),
                    "keys", String.join(", ", result.ignored)));
        }
        if (!result.restartRequired.isEmpty()) {
            replyText(actor, i18n.text(loc, "unilogin.cmd.reload.restartRequired", "keys",
                    String.join(", ", result.restartRequired)));
        }
    }

    private void adminPurge(Actor actor, String[] t) {
        if (t.length < 2 || t.length > 3) {
            adminUsage(actor);
            reply(actor, "unilogin.cmd.usage.admin");
            return;
        }
        int days;
        try {
            days = Integer.parseInt(t[1]);
        } catch (NumberFormatException e) {
            reply(actor, "unilogin.error.invalid_argument");
            return;
        }
        if (days < config.commands.purge.minDays) {
            reply(actor, "unilogin.error.purge_min_days");
            return;
        }
        String key = actor.console ? "CONSOLE" : actor.uuid.toString();
        long now = now();
        if (t.length == 2) {
            synchronized (pendingPurges) {
                pendingPurges.put(key, new PendingPurge(days, now + config.commands.confirmTimeoutSeconds * 1000L));
            }
            reply(actor, "unilogin.cmd.purge.prompt", "days", days, "seconds", config.commands.confirmTimeoutSeconds);
            adminAudit(actor, "purge", null, null, "PROMPT", null, AuditLog.detail("days", days), "INFO");
            return;
        }
        if (!"confirm".equalsIgnoreCase(t[2])) {
            reply(actor, "unilogin.error.invalid_argument");
            return;
        }
        PendingPurge pp;
        synchronized (pendingPurges) {
            pp = pendingPurges.get(key);
            if (pp != null && (pp.days != days || now > pp.expireAt)) {
                pp = null;
            }
            if (pp != null) {
                pendingPurges.remove(key);
            }
        }
        if (pp == null) {
            reply(actor, "unilogin.error.confirm_required");
            adminAudit(actor, "purge", null, null, "DENIED", "ERR_CONFIRM_REQUIRED", AuditLog.detail("days", days), "WARN");
            return;
        }
        final int d = days;
        final java.util.Set<String> onlineUsers = new java.util.HashSet<>();
        final java.util.Set<String> onlineKeys = new java.util.HashSet<>();
        for (Session s : sessions.values()) {
            if (s != null) {
                if (s.usernameLower != null) {
                    onlineUsers.add(s.usernameLower);
                }
                if (s.key != null) {
                    onlineKeys.add(s.key.toString());
                }
            }
        }
        try {
            authPool.execute(() -> {
                long cutoff = now() - d * 86400000L;
                long[] deleted;
                try {
                    deleted = Storage.now(storage.purge(cutoff, now(), onlineUsers, onlineKeys));
                } catch (StorageException e) {
                    bridge.runOnMain(() -> {
                        adminAudit(actor, "purge", null, null, "ERROR", "ERR_STORAGE_UNAVAILABLE",
                                AuditLog.detail("days", d), "ERROR");
                        reply(actor, "unilogin.error.storage_unavailable");
                    });
                    return;
                }
                final long accountCount = deleted[0];
                final long restoreCount = deleted[1];
                bridge.runOnMain(() -> {
                    if (accountCount == 0 && restoreCount == 0) {
                        reply(actor, "unilogin.cmd.purge.none");
                    } else {
                        reply(actor, "unilogin.cmd.purge.success", "accounts", accountCount, "restores", restoreCount);
                    }
                    adminAudit(actor, "purge", null, null, "SUCCESS", null,
                            AuditLog.detail("days", d, "cutoff", cutoff, "accountsDeleted", accountCount,
                                    "restoreRowsDeleted", restoreCount), "INFO");
                });
            });
        } catch (RejectedExecutionException e) {
            reply(actor, "unilogin.error.server_busy");
        }
    }

    // ------------------------------------------------------------------ shutdown

    public void kickAllUnauthenticatedForShutdown() {
        stopping = true;
        for (Session s : new ArrayList<>(sessions.values())) {
            if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT || s.exempt) {
                continue;
            }
            clearTitle(s);
            if (s.inVoid) {
                leaveVoidIsolation(s, true);
            }
            if (s.challengeSent) {
                send(s, Protocol.S2C_KICK, ProtocolCodec.kick(ResultCode.ERR_SHUTTING_DOWN, 0L));
            }
            closeSession(s);
            bridge.disconnect(s.key, i18n.text(locale(s), "unilogin.kick.shuttingDown"));
        }
    }

    public void shutdown() {
        stopping = true;
        for (Session s : new ArrayList<>(sessions.values())) {
            if (s == null || s.exempt || s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
                continue;
            }
            releaseLockedVitals(s);
            try {
                clearTitle(s);
                if (s.inVoid) {
                    leaveVoidIsolation(s, true);
                }
            } catch (Throwable t) {
                LOG.warn("UniLogin shutdown restore failed for {}: {}", s.username, t.getClass().getSimpleName());
            }
        }
        authPool.shutdown();
        cryptoPool.shutdown();
        try {
            if (!authPool.awaitTermination(3, TimeUnit.SECONDS)) {
                authPool.shutdownNow();
            }
            if (!cryptoPool.awaitTermination(3, TimeUnit.SECONDS)) {
                cryptoPool.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        sessions.clear();
    }

    public void forEachSessionName(java.util.function.BiConsumer<UUID, AuthState> consumer) {
        for (Session s : sessions.values()) {
            consumer.accept(s.key, s.state);
        }
    }

    // ------------------------------------------------------------------ API backend

    @Override
    public boolean isAuthenticated(UUID playerId) {
        Session s = sessions.get(playerId);
        return s != null && (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT);
    }

    @Override
    public boolean isAuthenticatedByName(String username) {
        if (username == null) {
            return false;
        }
        String lower = username.toLowerCase(Locale.ROOT);
        for (Session s : sessions.values()) {
            if (s.usernameLower.equals(lower)) {
                return s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT;
            }
        }
        return false;
    }

    @Override
    public boolean isRegistered(String username) {
        try {
            return Storage.now(isRegisteredAsync(username));
        } catch (RuntimeException e) {
            throw new io.github.codfish789.unilogin.api.UniLoginApiException("storage unavailable");
        }
    }

    @Override
    public CompletableFuture<Boolean> isRegisteredAsync(String username) {
        if (username == null || username.isEmpty() || username.length() > 16 || hasControl(username)) {
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<Boolean> out = new CompletableFuture<>();
        storage.findByName(username.toLowerCase(Locale.ROOT)).whenComplete((opt, err) -> {
            if (err != null) {
                out.completeExceptionally(new io.github.codfish789.unilogin.api.UniLoginApiException("storage unavailable"));
            } else {
                out.complete(opt.isPresent());
            }
        });
        return out;
    }

    @Override
    public AuthSource getAuthSource(UUID playerId) {
        Session s = sessions.get(playerId);
        if (s == null || s.state == AuthState.UNAUTHENTICATED || s.state == AuthState.AUTHENTICATING) {
            return AuthSource.UNKNOWN;
        }
        return s.authSource == null ? AuthSource.UNKNOWN : s.authSource;
    }

    @Override
    public AuthState getAuthState(UUID playerId) {
        Session s = sessions.get(playerId);
        return s == null ? AuthState.UNAUTHENTICATED : s.state;
    }

    @Override
    public UUID getPlayerUuid(String username) {
        if (username == null || username.isEmpty() || username.length() > 16 || hasControl(username)) {
            return null;
        }
        String lower = username.toLowerCase(Locale.ROOT);
        for (Session s : sessions.values()) {
            if (s.usernameLower.equals(lower) && s.incomingUuid != null) {
                return s.key;
            }
        }
        try {
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void addEventListener(UniLoginEventListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    @Override
    public void removeEventListener(UniLoginEventListener listener) {
        listeners.remove(listener);
    }

    @Override
    public void registerPremiumVerifier(PremiumVerifier verifier) {
        if (verifier == null) {
            return;
        }
        String id = verifier.id();
        if (id == null || id.isEmpty() || id.length() > 64 || !id.matches("[a-z0-9._-]+")) {
            throw new IllegalArgumentException("invalid premium verifier id");
        }
        premiumVerifiers.put(id, verifier);
    }

    @Override
    public void unregisterPremiumVerifier(String providerId) {
        if (providerId != null) {
            premiumVerifiers.remove(providerId);
        }
    }
}
