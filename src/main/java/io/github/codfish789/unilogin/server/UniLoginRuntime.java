package io.github.codfish789.unilogin.server;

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
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.audit.AuditLog;
import io.github.codfish789.unilogin.config.ConfigManager;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.ApiRegistry;
import io.github.codfish789.unilogin.core.BCryptSha256;
import io.github.codfish789.unilogin.core.FailureWindow;
import io.github.codfish789.unilogin.core.LoginModePolicy;
import io.github.codfish789.unilogin.core.PasswordPolicy;
import io.github.codfish789.unilogin.core.ReminderStyle;
import io.github.codfish789.unilogin.db.Records;
import io.github.codfish789.unilogin.db.Storage;
import io.github.codfish789.unilogin.db.StorageException;
import io.github.codfish789.unilogin.i18n.I18n;
import io.github.codfish789.unilogin.protocol.Crypto;
import io.github.codfish789.unilogin.protocol.Frames;
import io.github.codfish789.unilogin.protocol.ResultCode;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketPlayerListItem;
import net.minecraft.network.play.server.SPacketScoreboardObjective;
import net.minecraft.network.play.server.SPacketUpdateScore;
import net.minecraft.network.play.server.SPacketDisplayObjective;
import net.minecraft.network.play.server.SPacketTeams;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.network.play.server.SPacketUpdateBossInfo;
import net.minecraft.network.play.server.SPacketPlayerListHeaderFooter;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraft.util.text.event.HoverEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Server-side runtime: authentication episodes, protocol state machine, chat commands,
 * unauthenticated protection, audit logging and the public API backend.
 *
 * <p>All state transitions happen on the server main thread: inbound network/chat
 * packets are queued from Netty threads via {@link #runOnMain(Runnable)} and drained in
 * {@link #onServerTick()}. Slow work (RSA/AES, BCrypt, JDBC) runs on bounded daemon
 * pools; the results return to the main-thread queue and are validated against the
 * session's attempt token before being applied. No method uses Thread.sleep.</p>
 */
public final class UniLoginRuntime implements ApiRegistry.Backend, InboundGuard.Sink, OutboundGuard.Sink {

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    public static volatile UniLoginRuntime INSTANCE;

    private final File gameDir;
    private final ConfigManager configs;
    private volatile I18n i18n;
    private volatile AuditLog audit;
    private volatile Storage storage;
    private volatile String storageFailure = "not initialized";
    private volatile long nextStorageRetryAt;
    private volatile int storageRetryDelayMs;
    private volatile boolean shuttingDown;
    private volatile boolean proxyModeUnsupported;
    /** Retrofit 2026-12-25: one WARN per void-requested episode (reload away and back warns again). */
    private volatile boolean isolationVoidWarned;
    private volatile boolean ready;
    private volatile String serverThreadName = "Server thread";
    private long tickCount;

    private final ConcurrentHashMap<UUID, AuthSession> sessions = new ConcurrentHashMap<UUID, AuthSession>();
    /** 1.9.4 BossBar tracking: player uuid -> bar uuid -> latest ADD snapshot observed for it. */
    private final ConcurrentHashMap<UUID, Map<UUID, SPacketUpdateBossInfo>> bossBars =
            new ConcurrentHashMap<UUID, Map<UUID, SPacketUpdateBossInfo>>();
    private final ConcurrentHashMap<String, UUID> byLower = new ConcurrentHashMap<String, UUID>();
    private final MainThreadQueue mainQueue = new MainThreadQueue();
    private final ConcurrentHashMap<String, PendingMigration> pendingMigrations = new ConcurrentHashMap<String, PendingMigration>();
    private final ConcurrentHashMap<String, PendingPurge> pendingPurges = new ConcurrentHashMap<String, PendingPurge>();
    private final Map<String, String> aliasToRoot = new ConcurrentHashMap<String, String>();
    private final Map<String, String> rootAlias = new ConcurrentHashMap<String, String>();
    private final Set<String> canonicalRoots = new HashSet<String>(Arrays.asList(
            "login", "register", "logout", "changepassword", "unregister", "unilogin"));
    private volatile Set<String> preAuthWhitelist = new HashSet<String>();
    private volatile Set<String> allowedGuiCommands = new HashSet<String>();

    private ThreadPoolExecutor authPool;
    private ThreadPoolExecutor cryptoPool;
    private final AtomicInteger cryptoSeq = new AtomicInteger();

    private UniLoginRuntime(File gameDir) {
        this.gameDir = gameDir;
        this.configs = new ConfigManager(gameDir);
    }

    // ==================================================================
    // Lifecycle
    // ==================================================================

    public static synchronized UniLoginRuntime start(File gameDir) {
        if (INSTANCE != null) {
            return INSTANCE;
        }
        UniLoginRuntime rt = new UniLoginRuntime(gameDir);
        rt.init();
        INSTANCE = rt;
        return rt;
    }

    public static UniLoginRuntime get() {
        return INSTANCE;
    }

    /** Server stopping: drain and clear the runtime so a later integrated-server start is fresh. */
    public static synchronized void stop() {
        UniLoginRuntime rt = INSTANCE;
        INSTANCE = null;
        if (rt != null) {
            rt.shutdown();
        }
    }

    private void init() {
        serverThreadName = Thread.currentThread().getName();
        ConfigManager.ReloadResult rr = configs.loadInitial();
        rebuildLanguage();
        UniLoginConfig c = configs.get();
        audit = new AuditLog(gameDir, auditSettings(c));
        initPools(c);
        rebuildAliases(c);
        refreshProxyMode(c);
        refreshIsolationMode(c);
        tryOpenStorage();
        verifyRuntimeApi();
        ApiRegistry.install(this);
        ready = true;
        LOG.info("UniLogin runtime initialized (config keys valid, {} invalid; authTimeout={}s, storage={})",
                rr.invalidKeys.size(), c.protocol.authTimeoutSeconds, c.storage.type);
    }

    private void initPools(UniLoginConfig c) {
        int cpus = Runtime.getRuntime().availableProcessors();
        int authSize = c.threads.authPoolSize > 0 ? c.threads.authPoolSize : Math.max(2, Math.min(8, cpus / 2));
        int cryptoSize = c.threads.cryptoPoolSize > 0 ? c.threads.cryptoPoolSize : Math.max(2, Math.min(4, cpus / 4));
        authPool = newPool("UniLogin-Auth-", authSize, c.threads.authQueueCapacity);
        cryptoPool = newPool("UniLogin-Crypto-", cryptoSize, c.threads.cryptoQueueCapacity);
    }

    private static ThreadPoolExecutor newPool(final String prefix, int threads, int capacity) {
        final AtomicInteger seq = new AtomicInteger(1);
        return new ThreadPoolExecutor(threads, threads, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(capacity), new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, prefix + seq.getAndIncrement());
                t.setDaemon(true);
                return t;
            }
        }, new ThreadPoolExecutor.AbortPolicy());
    }

    private AuditLog.Settings auditSettings(UniLoginConfig c) {
        return new AuditLog.Settings(c.audit.enabled, c.audit.path, c.audit.rotation,
                c.audit.maxFileSizeMb, c.audit.maxBackupFiles);
    }

    private void rebuildLanguage() {
        UniLoginConfig c = configs.get();
        Set<String> guiCommands = new HashSet<String>();
        guiCommands.add("/login gui");
        guiCommands.add("/unilogin gui");
        String loginAlias = c.commands.aliases.login;
        String ulAlias = c.commands.aliases.unilogin;
        if (isValidAlias(loginAlias) && !loginAlias.equals("login") && !loginAlias.equals("unilogin")) {
            guiCommands.add("/" + loginAlias + " gui");
        }
        if (isValidAlias(ulAlias) && !ulAlias.equals("login") && !ulAlias.equals("unilogin")) {
            guiCommands.add("/" + ulAlias + " gui");
        }
        allowedGuiCommands = guiCommands;
        i18n = I18n.load(gameDir, c.language.defaultLocale, c.language.customLangDirectory, guiCommands);
    }

    private static boolean isValidAlias(String s) {
        return s != null && s.matches("^[a-z0-9_]{1,16}$");
    }

    /** Resolve aliases per RUNTIME section 2.11 (invalid/duplicate/reserved -> disabled). */
    private void rebuildAliases(UniLoginConfig c) {
        aliasToRoot.clear();
        rootAlias.clear();
        UniLoginConfig.Commands.Aliases a = c.commands.aliases;
        String[][] entries = {
                {"login", a.login}, {"register", a.register}, {"changepassword", a.changepassword},
                {"logout", a.logout}, {"unregister", a.unregister}, {"unilogin", a.unilogin}
        };
        Map<String, Integer> counts = new HashMap<String, Integer>();
        for (String[] e : entries) {
            if (e[1] != null && !e[1].isEmpty()) {
                Integer n = counts.get(e[1]);
                counts.put(e[1], n == null ? 1 : n + 1);
            }
        }
        for (String[] e : entries) {
            String root = e[0];
            String alias = e[1];
            if (alias == null || alias.isEmpty()) {
                continue;
            }
            if (!isValidAlias(alias) || canonicalRoots.contains(alias) || alias.equals("gui")) {
                LOG.warn("UniLogin config: alias '{}' for /{} is invalid or reserved; disabled", alias, root);
                continue;
            }
            if (counts.get(alias) != null && counts.get(alias) > 1) {
                LOG.warn("UniLogin config: alias '{}' is used by multiple commands; all uses disabled", alias);
                continue;
            }
            aliasToRoot.put(alias, root);
            rootAlias.put(root, alias);
        }
        Set<String> wl = new HashSet<String>();
        for (String s : c.commands.preAuthWhitelist) {
            if (s != null && s.matches("^[a-z0-9_.:-]{1,32}$")) {
                wl.add(s);
            }
        }
        preAuthWhitelist = wl;
    }

    /**
     * isolationMode=void (custom empty dimension) is NOT implemented on 1.8.9-Forge (see
     * VERIFICATION). The option is accepted by config validation for forward compatibility,
     * but the runtime keeps the fully-tested lockdown behaviour and logs an explicit ERROR so
     * operators are never silently misled.
     */
    private void refreshIsolationMode(UniLoginConfig c) {
        boolean voidRequested = "void".equals(c.protocol.isolationMode);
        if (voidRequested) {
            if (!isolationVoidWarned) {
                isolationVoidWarned = true;
                LOG.warn("UniLogin: protocol.isolationMode=void is not supported on 1.9.4-Forge "
                        + "(no datapack/custom-dimension mechanism; no Java dimension or vanilla-dimension "
                        + "substitute is used) — falling back to lockdown (fail-safe; see docs/VERIFICATION.md)");
            }
        } else {
            isolationVoidWarned = false;
        }
    }

    /** BUNGEE/VELOCITY forwarding is not implemented on this branch: fail closed to NONE semantics. */
    private void refreshProxyMode(UniLoginConfig c) {
        boolean unsupported = c.proxy.mode != null && !"NONE".equals(c.proxy.mode);
        proxyModeUnsupported = unsupported;
        if (unsupported) {
            LOG.error("UniLogin: proxy.mode={} is not implemented in this 1.9.4 build; running with NONE semantics "
                    + "and disabling all IP-dimension features (fail-closed)", c.proxy.mode);
        }
    }

    /**
     * Startup self-check for Minecraft 1.8.9 runtime methods used on the hot protection
     * path. RFG compiles against MCP names and reobfuscates to SRG; if a name/descriptor
     * does not exist in the actual Forge runtime we must know at boot (a missing method
     * previously surfaced only as a per-tick NoSuchMethodError). Logs the exact missing
     * member with class/method name; never throws.
     */
    private void verifyRuntimeApi() {
        String[][] checks = {
                {"net.minecraft.util.FoodStats", "func_75122_a", "(IF)V"},
                {"net.minecraft.entity.Entity", "func_70050_g", "(I)V"},
                {"net.minecraft.entity.Entity", "func_70015_d", "(I)V"},
                {"net.minecraft.entity.EntityLivingBase", "func_110143_aJ", "()F"},
                {"net.minecraft.entity.EntityLivingBase", "func_110138_aP", "()F"},
                {"net.minecraft.entity.EntityLivingBase", "func_70606_j", "(F)V"},
                {"net.minecraft.entity.player.EntityPlayer", "func_71024_bL", "()Lnet/minecraft/util/FoodStats;"},
                {"net.minecraft.entity.player.EntityPlayer", "func_184587_cr", "()Z"},
                {"net.minecraft.entity.player.EntityPlayer", "func_184602_cy", "()V"},
                {"net.minecraft.entity.player.EntityPlayerMP", "func_184204_a", "(I)Lnet/minecraft/entity/Entity;"},
                {"net.minecraft.entity.player.EntityPlayerMP", "func_71053_j", "()V"},
                {"net.minecraft.network.NetHandlerPlayServer", "func_147364_a", "(DDDFF)V"}
        };
        int missing = 0;
        for (String[] c : checks) {
            try {
                Class<?> cl = Class.forName(c[0]);
                boolean found = false;
                for (java.lang.reflect.Method m : cl.getMethods()) {
                    if (m.getName().equals(c[1]) && descriptor(m).equals(c[2])) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    missing++;
                    LOG.error("UniLogin runtime API missing: {}.{}{}", c[0], c[1], c[2]);
                }
            } catch (Throwable t) {
                missing++;
                LOG.error("UniLogin runtime API check failed: {}.{}{} ({})", c[0], c[1], c[2], t.toString());
            }
        }
        if (missing == 0) {
            LOG.info("UniLogin runtime API self-check passed ({} protection methods resolved)", checks.length);
        } else {
            LOG.error("UniLogin runtime API self-check found {} missing method(s); protection calls may fail", missing);
        }
    }

    private static String descriptor(java.lang.reflect.Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (Class<?> p : m.getParameterTypes()) {
            sb.append(typeDescriptor(p));
        }
        sb.append(')').append(typeDescriptor(m.getReturnType()));
        return sb.toString();
    }

    private static String typeDescriptor(Class<?> c) {
        if (c == void.class) return "V";
        if (c == boolean.class) return "Z";
        if (c == byte.class) return "B";
        if (c == char.class) return "C";
        if (c == short.class) return "S";
        if (c == int.class) return "I";
        if (c == long.class) return "J";
        if (c == float.class) return "F";
        if (c == double.class) return "D";
        if (c.isArray()) return c.getName().replace('.', '/');
        return "L" + c.getName().replace('.', '/') + ";";
    }

    private void tryOpenStorage() {
        UniLoginConfig c = configs.get();
        try {
            Storage s = Storage.open(c, gameDir);
            storage = s;
            storageFailure = null;
            storageRetryDelayMs = 0;
            LOG.info("UniLogin storage online ({})", s.getType());
        } catch (Throwable t) {
            storage = null;
            storageFailure = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            if (storageRetryDelayMs == 0) {
                storageRetryDelayMs = c.storage.reconnect.initialDelayMs;
            } else {
                storageRetryDelayMs = Math.min(c.storage.reconnect.maxDelayMs, storageRetryDelayMs * 2);
            }
            nextStorageRetryAt = System.currentTimeMillis() + storageRetryDelayMs;
            LOG.error("UniLogin storage unavailable ({}); authentication fails closed until reconnect", storageFailure);
            if (audit != null) {
                Map<String, Object> d = new HashMap<String, Object>();
                d.put("reasonCategory", storageFailure.startsWith("schema") ? "schema" : "connection");
                audit.log(new AuditLog.Event("SCHEMA_FAILURE", "ERROR", "SYSTEM", null, null, "startup",
                        null, null, "ERROR", null, d));
            }
        }
    }

    public boolean isReady() {
        return ready && !shuttingDown;
    }

    public boolean isStorageAvailable() {
        return storage != null && !storage.isClosed();
    }

    public ConfigManager getConfigManager() {
        return configs;
    }

    public UniLoginConfig config() {
        return configs.get();
    }

    public I18n i18n() {
        return i18n;
    }

    public void shutdown() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        ready = false;
        try {
            for (AuthSession s : sessions.values()) {
                if (s.vitalsSnapshotted) {
                    restoreVitals(onlinePlayer(s.uuid), s);
                }
                s.closed = true;
                s.state = AuthState.UNAUTHENTICATED;
                s.keyPair = null;
            }
            sessions.clear();
            byLower.clear();
            mainQueue.close();
            if (authPool != null) {
                authPool.shutdown();
                authPool.awaitTermination(config().storage.shutdownDrainTimeoutMs, TimeUnit.MILLISECONDS);
                authPool.shutdownNow();
            }
            if (cryptoPool != null) {
                cryptoPool.shutdown();
                cryptoPool.awaitTermination(2000, TimeUnit.MILLISECONDS);
                cryptoPool.shutdownNow();
            }
            if (storage != null) {
                storage.close();
                storage = null;
            }
            if (audit != null) {
                audit.close();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOG.error("UniLogin shutdown error ({})", e.getClass().getSimpleName());
        } finally {
            ApiRegistry.uninstall();
        }
        LOG.info("UniLogin runtime stopped");
    }

    // ==================================================================
    // Main-thread queue
    // ==================================================================

    public void runOnMain(Runnable r) {
        mainQueue.offerInput(r);
    }

    private void completeOnMain(Runnable result) {
        if (shuttingDown) {
            return;
        }
        if (isServerThread()) {
            // A rejected submission may already be on the thread that drains this queue.
            result.run();
        } else {
            mainQueue.complete(result);
        }
    }

    private void drainMainQueue(int max) {
        int n = 0;
        Runnable r;
        while (n++ < max && (r = mainQueue.poll()) != null) {
            try {
                r.run();
            } catch (Throwable t) {
                LOG.error("UniLogin main-thread task failed ({})", t.getClass().getSimpleName());
            }
        }
    }

    private boolean isServerThread() {
        return Thread.currentThread().getName().equals(serverThreadName);
    }

    /**
     * Initialise the auth/grace deadlines synchronously when the player enters Play, BEFORE
     * the asynchronous join precheck is submitted (P0 regression: the tick loop previously
     * observed authDeadline == 0 while precheck was pending and kicked the player instantly).
     * The auth window is measured from join; precheck latency never extends or bypasses it.
     */
    static void initJoinDeadlines(AuthSession s, long now, UniLoginConfig cfg) {
        s.authDeadline = now + cfg.protocol.authTimeoutSeconds * 1000L;
        s.graceDeadline = now + cfg.protocol.noClientGraceTicks * 50L;
    }

    /**
     * Per-session locked-state tick decision (pure, unit-testable):
     * 0 = skip, 1 = auth timeout kick, 2 = run locked-state tick.
     *
     * <p>While the async precheck is pending the locked-state tick MUST NOT run (deadline,
     * grace, challenge and session fields are not initialised yet). Only the overall auth
     * window measured from join is enforced; a precheck that never finishes therefore still
     * times out instead of waiting forever. After precheck, the normal deadline applies.</p>
     */
    static int lockedTickAction(AuthSession s, long now) {
        if (s == null || s.closed || s.exempt || s.state == AuthState.AUTHENTICATED) {
            return 0;
        }
        if (!s.lockedTickEligible()) {
            return s.precheckTimedOut(now) ? 1 : 0;
        }
        return now >= s.authDeadline ? 1 : 2;
    }

    public void onServerTick() {
        tickCount++;
        drainMainQueue(512);
        long now = System.currentTimeMillis();
        if (storage == null && now >= nextStorageRetryAt && !shuttingDown) {
            tryOpenStorage();
        }
        for (AuthSession s : sessions.values()) {
            if (shuttingDown) {
                break;
            }
            EntityPlayerMP p = onlinePlayer(s.uuid);
            if (p == null) {
                continue; // logout event will clean up; never hold player refs
            }
            int action = lockedTickAction(s, now);
            if (action == 0) {
                if (!s.closed && !s.exempt && s.state != AuthState.AUTHENTICATED && !s.lockedTickEligible()) {
                    try {
                        enforceProtection(p, s, config());
                    } catch (Throwable t) {
                        LOG.error("UniLogin precheck protection error ({})", t.getClass().getSimpleName());
                    }
                }
                continue;
            }
            if (action == 1) {
                // Auth window elapsed: either a normal locked-state timeout, or the async
                // join precheck did not finish within the deadline measured from join.
                try {
                    timeoutKick(s);
                } catch (Throwable t) {
                    LOG.error("UniLogin timeout error ({})", t.getClass().getSimpleName());
                }
                continue;
            }
            try {
                tickLocked(p, s, now);
            } catch (Throwable t) {
                LOG.error("UniLogin tick error for a locked player ({})", t.getClass().getSimpleName());
            }
        }
    }

    // ==================================================================
    // Player join / leave
    // ==================================================================

    private static boolean isLoginExempt(MinecraftServer server, boolean dedicated, boolean onlineMode,
                                         UniLoginConfig cfg, String name) {
        if (server == null || cfg == null || name == null) {
            return false;
        }
        if (dedicated) {
            return onlineMode && !cfg.auth.enableInOnlineMode;
        }
        return isIntegratedLoginExempt(server, cfg, server.getServerOwner(), name);
    }

    // Integrated servers can report online mode without verifying a remote LAN account.
    static boolean forceOnlineMode(boolean dedicated, boolean onlineMode, boolean enableInOnlineMode) {
        return dedicated && onlineMode && enableInOnlineMode;
    }

    // IntegratedServer belongs to the client distribution. Resolve its MCP/SRG getter
    // only on integrated servers and read the current value on each login.
    static boolean isIntegratedLoginExempt(Object server, UniLoginConfig cfg, String owner, String name) {
        if (!cfg.lan.authEnabled || (cfg.lan.hostBypass && owner != null && owner.equalsIgnoreCase(name))) {
            return true;
        }
        for (String getter : new String[]{"getPublic", "func_71344_c"}) {
            try {
                java.lang.reflect.Method method = server.getClass().getMethod(getter);
                if (method.getReturnType() == boolean.class && !java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                    // An unpublished singleplayer world is always exempt, even with hostBypass disabled.
                    return Boolean.FALSE.equals(method.invoke(server));
                }
            } catch (NoSuchMethodException missing) {
                // Try the other namespace.
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
        // An unknown publication state must not grant a remote login exemption.
        return false;
    }

    /** Called from PlayerLoggedInEvent on the server main thread. */
    public void onPlayerJoin(final EntityPlayerMP player) {
        if (player == null || player instanceof net.minecraftforge.common.util.FakePlayer) {
            return;
        }
        if (!ready || shuttingDown) {
            kickVanilla(player, "unilogin.kick.storageUnavailable");
            return;
        }
        final UUID uuid = player.getUniqueID();
        final String name = player.getName();
        if (uuid == null || name == null || name.isEmpty() || name.length() > 16
                || name.toLowerCase(Locale.ROOT).length() > 32 || containsControl(name)) {
            kickVanilla(player, "unilogin.kick.internalError");
            return;
        }
        final String lower = name.toLowerCase(Locale.ROOT);
        final String ip = resolveIp(player);
        final boolean confirmed = isIpConfirmed(ip);
        final MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        boolean dedicated = server != null && server.isDedicatedServer();
        boolean onlineMode = server != null && server.isServerInOnlineMode();
        UniLoginConfig cfg = config();
        boolean exempt = isLoginExempt(server, dedicated, onlineMode, cfg, name);
        // anti-collision: another live session with the same lowercase name or (non-offline) UUID
        AuthSession existingName = sessionByLower(lower);
        if (existingName != null && !existingName.uuid.equals(uuid)) {
            kickVanilla(player, "unilogin.kick.alreadyOnline");
            audit(actor("SYSTEM"), null, "join", name, null, "DENIED", "ERR_ALREADY_ONLINE", null);
            return;
        }
        AuthSession old = sessions.get(uuid);
        if (old != null && !old.closed) {
            // same UUID already tracked: stale entry, clean it
            removeSession(uuid);
        }
        final AuthSession s = new AuthSession(uuid, name);
        s.ip = ip;
        s.ipConfirmed = confirmed;
        s.ipProxied = false;
        // The auth window starts when the player enters Play. Initialise deadlines BEFORE the
        // asynchronous precheck is submitted: the tick loop must never see authDeadline == 0
        // (first-join/read-pool latency used to trigger an instant "Login timed out" kick).
        initJoinDeadlines(s, System.currentTimeMillis(), cfg);
        sessions.put(uuid, s);
        byLower.put(lower, uuid);
        if (exempt) {
            s.exempt = true;
            s.state = AuthState.EXEMPT;
            if (dedicated && onlineMode) {
                s.authSource = AuthSource.PREMIUM_VERIFIED;
            }
            LOG.info("UniLogin: {} joined in EXEMPT mode", name);
            return;
        }
        s.state = AuthState.UNAUTHENTICATED;
        if (!installInboundGuard(player, uuid, s)) {
            // Fail closed: without the per-connection inbound/outbound Netty guards the
            // unauthenticated player would reach vanilla handlers unprotected. Never run a
            // partially protected session; disconnect instead.
            s.precheckDone = true;
            kick(s.uuid, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
            return;
        }
        enforceProtection(player, s, cfg);
        // Metadata privacy from the first locked moment: hide other players (Tab), Teams,
        // Scoreboard/display slots and Tab header/footer; the outbound guard keeps them
        // hidden until authentication (and after /logout relock).
        lockHideMetadata(s);
        final boolean forcedOnlineMode = forceOnlineMode(dedicated, onlineMode, cfg.auth.enableInOnlineMode);
        try {
            authPool.execute(new Runnable() {
                @Override
                public void run() {
                    Precheck p;
                    try {
                        p = doPrecheck(s, forcedOnlineMode);
                    } catch (Throwable tt) {
                        LOG.error("UniLogin precheck failed ({})", tt.getClass().getSimpleName());
                        return;
                    }
                    completeOnMain(new Runnable() {
                        @Override
                        public void run() {
                            applyPrecheck(s, p);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            // Queue saturated: close the pending episode immediately instead of leaving it
            // without a precheck (fail-closed, never let an unverified player stay unlocked).
            s.precheckDone = true;
            kick(s.uuid, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
        }
    }

    public void onPlayerLeave(EntityPlayerMP player) {
        if (player == null || player instanceof net.minecraftforge.common.util.FakePlayer) {
            return;
        }
        UUID uuid = player.getUniqueID();
        if (uuid == null) {
            return;
        }
        String name = player.getName();
        io.netty.channel.Channel leavingChannel = findGuardChannel(player);
        AuthSession s = sessions.get(uuid);
        if (s != null) {
            if (s.guardChannel != null && s.guardChannel != leavingChannel
                    && (leavingChannel != null || guardRegistry.isInstalled(uuid))) {
                guardRegistry.onInactive(uuid, leavingChannel);
                return;
            }
            restoreVitals(player, s);
            s.closed = true;
            s.keyPair = null;
            s.nonces.clear();
            s.nonceLedgerCurrent = null;
            s.inFlight = false;
            removeSession(uuid);
        }
        try {
            if (leavingChannel != null) {
                guardRegistry.onInactive(uuid, leavingChannel);
            } else {
                io.netty.channel.Channel current = guardRegistry.current(uuid);
                if (current != null) {
                    guardRegistry.onInactive(uuid, current);
                }
            }
        } catch (Throwable ignored) {
            // channelInactive will also clean up
        }
        if (name != null) {
            pendingMigrations.remove(name.toLowerCase(Locale.ROOT));
            pendingPurges.remove("P:" + name.toLowerCase(Locale.ROOT));
        }
    }

    private void removeSession(UUID uuid) {
        bossBars.remove(uuid);
        AuthSession s = sessions.remove(uuid);
        if (s != null) {
            s.closed = true;
            byLower.remove(s.nameLower, uuid);
        }
    }

    private AuthSession sessionByLower(String lower) {
        UUID id = byLower.get(lower);
        if (id == null) {
            return null;
        }
        AuthSession s = sessions.get(id);
        if (s == null || s.closed) {
            byLower.remove(lower, id);
            return null;
        }
        return s;
    }

    /** 1.9.4 PlayerList public List accessor (getPlayerList -> func_177434_f). */
    private static List<EntityPlayerMP> playerList(MinecraftServer server) {
        try {
            List<EntityPlayerMP> v = server.getPlayerList().getPlayerList();
            return v == null ? Collections.<EntityPlayerMP>emptyList() : v;
        } catch (Throwable t) {
            return Collections.<EntityPlayerMP>emptyList();
        }
    }

    private EntityPlayerMP onlinePlayer(UUID uuid) {
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null || uuid == null) {
            return null;
        }
        try {
            // 1.9.4 PlayerList public API (SRG runtime): getPlayerByUUID -> func_177451_a.
            EntityPlayerMP p = server.getPlayerList().getPlayerByUUID(uuid);
            return p != null && !p.isDead ? p : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Thread-safe online-player lookup for netty guard threads. */
    public EntityPlayerMP findOnlinePlayer(UUID uuid) {
        return onlinePlayer(uuid);
    }

    /** True while the connection is locked (not authenticated / not exempt). */
    public boolean isLocked(UUID uuid) {
        AuthSession s = sessions.get(uuid);
        return s != null && !s.closed && !s.exempt && s.state != AuthState.AUTHENTICATED;
    }

    public boolean isGuardInstalled(UUID uuid) {
        return guardRegistry.isInstalled(uuid);
    }

    /**
     * Connection-bound guard registry (retrofit 2026-12-25): replaces the old UUID-keyed
     * {@code Set<UUID> guardInstalled}, whose stale membership after a same-UUID reconnect
     * skipped installing the guard on the new connection's pipeline.
     */
    private final GuardChannelRegistry guardRegistry = new GuardChannelRegistry();

    @Override
    public boolean isCurrentGuardChannel(UUID uuid, io.netty.channel.Channel ch) {
        return guardRegistry.isCurrent(uuid, ch);
    }

    @Override
    public void onGuardChannelInactive(UUID uuid, io.netty.channel.Channel ch) {
        guardRegistry.onInactive(uuid, ch);
    }

    /** Resolve the Netty channel of THIS EntityPlayerMP connection; null on any failure. */
    private static io.netty.channel.Channel findGuardChannel(EntityPlayerMP player) {
        try {
            Object nm = player.connection.netManager;
            if (nm == null) {
                return null;
            }
            java.lang.reflect.Field channelField = null;
            for (java.lang.reflect.Field f : nm.getClass().getDeclaredFields()) {
                if (io.netty.channel.Channel.class.isAssignableFrom(f.getType())) {
                    channelField = f;
                    break;
                }
            }
            if (channelField == null) {
                return null;
            }
            channelField.setAccessible(true);
            return (io.netty.channel.Channel) channelField.get(nm);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Install/verify the per-connection Netty inbound guard before {@code packet_handler} and
     * the outbound privacy filter before {@code encoder}.
     *
     * <p>The decision is made solely from THIS connection's pipeline. Every join (including
     * a same-UUID reconnect on a brand-new Netty channel) must have a guard in its own
     * pipeline; a previous session is never trusted for installation. On any failure the
     * player is kicked by onPlayerJoin (ERR_SERVER_BUSY, fail-closed) instead of running with
     * partial protection.</p>
     */
    private boolean installInboundGuard(EntityPlayerMP player, UUID uuid, AuthSession session) {
        io.netty.channel.Channel ch = findGuardChannel(player);
        if (ch == null) {
            LOG.error("UniLogin: Netty channel unavailable for packet guards; refusing to run a partially protected session (fail-closed)");
            return false;
        }
        boolean ok = guardRegistry.install(uuid, ch, this);
        if (ok) {
            try {
                if (ch.pipeline().get(OutboundGuard.HANDLER_NAME) == null) {
                    if (ch.pipeline().get(OutboundGuard.ENCODER_NAME) != null) {
                        ch.pipeline().addAfter(OutboundGuard.ENCODER_NAME, OutboundGuard.HANDLER_NAME,
                                new OutboundGuard(uuid, this));
                    } else {
                        // Integrated-server local channels pass packets directly without an encoder.
                        ch.pipeline().addBefore(InboundGuard.PACKET_HANDLER_NAME, OutboundGuard.HANDLER_NAME,
                                new OutboundGuard(uuid, this));
                    }
                }
                if (ch.pipeline().get(OutboundGuard.HANDLER_NAME) == null) {
                    ok = false;
                }
            } catch (Throwable t) {
                LOG.error("UniLogin: outbound packet guard unavailable ({}); refusing to run a partially protected session (fail-closed)",
                        t.getClass().getSimpleName());
                ok = false;
            }
        }
        if (!ok) {
            LOG.error("UniLogin: packet guards unavailable for current channel ({}); refusing to run a partially protected session (fail-closed)",
                    ch.isActive() ? "pipeline-add-failed" : "channel-inactive");
            return false;
        }
        if (session != null) {
            session.guardChannel = ch;
        }
        LOG.debug("UniLogin: packet guards installed for {} pipeline={}", uuid, ch.pipeline().names());
        return true;
    }

    private String resolveIp(EntityPlayerMP player) {
        try {
        SocketAddress sa = player.connection.netManager.getRemoteAddress();
            if (sa instanceof InetSocketAddress) {
                return normalizeIp(((InetSocketAddress) sa).getAddress().getHostAddress());
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return "0.0.0.0";
    }

    /**
     * Run a send task on the connection's Netty event loop.
     *
     * <p>1.9.4's {@code NetworkManager.sendPacket} schedules writes through the event loop, so
     * ThreadLocal bypass markers (own chat / metadata cleanup, including active BossBar
     * REMOVE/ADD) must be set ON the event loop. When called from the server thread the task is
     * dispatched fire-and-forget with {@code eventLoop().execute(task)}. <b>Never</b> block the
     * server thread on the event loop ({@code submit(...).syncUninterruptibly()}): that deadlocked
     * the real server — the server thread waited for the event loop while the event loop handled
     * an inbound movement packet (CPacketPlayer) that schedules a task on the main thread's
     * WorldServer queue and waits for its monitor. With concurrent C03 movement, an
     * authenticated /logout (lockHideMetadata -> bypass window) froze the whole server until the
     * watchdog killed it. The wrappers below install the bypass marker inside the event-loop
     * task itself, so fire-and-forget keeps the filter thread-consistent without any blocking.
     */
    private static void runSendOnEventLoop(EntityPlayerMP p, Runnable task) {
        try {
            io.netty.channel.Channel ch = findGuardChannel(p);
            if (ch != null && ch.eventLoop() != null) {
                if (ch.eventLoop().inEventLoop()) {
                    task.run();
                } else {
                    ch.eventLoop().execute(task);
                }
                return;
            }
        } catch (Throwable ignored) {
            // fall back to the calling thread
        }
        task.run();
    }

    private static void runMetaBypassOnEventLoop(final EntityPlayerMP p, final Runnable sends) {
        runSendOnEventLoop(p, new Runnable() {
            @Override
            public void run() {
                OutboundGuard.runWithMetaBypass(sends);
            }
        });
    }

    private static void runOwnChatOnEventLoop(final EntityPlayerMP p, final Runnable sends) {
        runSendOnEventLoop(p, new Runnable() {
            @Override
            public void run() {
                OutboundGuard.runWithOwnChat(sends);
            }
        });
    }

    // ==================================================================
    // Precheck (auth pool) and plan application (main thread)
    // ==================================================================

    private enum Plan {
        KICK_STORAGE, KICK_ACCOUNT_BANNED, KICK_IP_BANNED, KICK_IDENTITY, KICK_PREMIUM_BOUND_OFFLINE,
        KICK_REGISTER_DISABLED, NEED_PASSWORD, NEED_REGISTER, NEED_SET_PASSWORD, AUTO_LOGIN
    }

    private static final class Precheck {
        Plan plan;
        Records.Account account;
        boolean strong;
        boolean offlineArrival;
        boolean migration;
        boolean rename;
        String newLower;
        String newCanonical;
        String newOfflineUuid;
        AuthMethod autoMethod;
        long banUntil;
        RegistrationTrigger registerTrigger;
        String offlineUuidDerived;
    }

    private Precheck doPrecheck(AuthSession s, boolean forcedOnlineMode) {
        Precheck p = new Precheck();
        Storage st = storage;
        long now = System.currentTimeMillis();
        if (st == null) {
            p.plan = Plan.KICK_STORAGE;
            return p;
        }
        UniLoginConfig cfg = config();
        String derived = offlineUuid(s.name);
        p.offlineUuidDerived = derived;
        boolean offlineArrival = s.uuid == null || s.uuid.toString().equals(derived);
        p.offlineArrival = offlineArrival;
        try {
            Records.Account byName = st.findAccountByUsernameLower(s.nameLower);
            Records.Account byUuid = offlineArrival ? null : st.findAccountByUuid(s.uuid.toString());
            boolean strong = false;
            if (!offlineArrival) {
                if (forcedOnlineMode) {
                    strong = true;
                } else {
                    strong = strongPremiumSignal(s.uuid, s.name);
                    if (!strong && cfg.premium.trustNonOfflineUuidAsPremium) {
                        strong = heuristicTrust(s.uuid, cfg);
                    }
                }
            }
            p.strong = strong;
            // IP ban applies to every login path when IP dimension is enabled and IP is confirmed
            if (ipBanApplies(s, cfg)) {
                Records.IpBan ib = st.findIpBan(s.ip);
                if (ib != null && ib.banUntil > now) {
                    p.plan = Plan.KICK_IP_BANNED;
                    p.banUntil = ib.banUntil;
                    return p;
                }
            }
            if (offlineArrival) {
                if (byName == null) {
                    if (cfg.registration.allowRegistration) {
                        p.plan = Plan.NEED_REGISTER;
                    } else {
                        p.plan = Plan.KICK_REGISTER_DISABLED;
                    }
                    return p;
                }
                p.account = byName;
                if (!"OFFLINE".equals(byName.authSource)) {
                    p.plan = Plan.KICK_PREMIUM_BOUND_OFFLINE;
                    return p;
                }
                if (byName.banUntil > now) {
                    p.plan = Plan.KICK_ACCOUNT_BANNED;
                    p.banUntil = byName.banUntil;
                    return p;
                }
                if (cfg.session.ipSession.enabled && sessionEligible(s, byName, cfg, now)) {
                    p.plan = Plan.AUTO_LOGIN;
                    p.autoMethod = AuthMethod.IP_SESSION;
                    return p;
                }
                p.plan = Plan.NEED_PASSWORD;
                return p;
            }
            // non-offline arrival
            if (byUuid != null) {
                p.account = byUuid;
                if (byUuid.banUntil > now) {
                    p.plan = Plan.KICK_ACCOUNT_BANNED;
                    p.banUntil = byUuid.banUntil;
                    return p;
                }
                boolean nameMatches = byUuid.usernameLower.equals(s.nameLower);
                if (!nameMatches) {
                    if (!strong) {
                        p.plan = Plan.KICK_IDENTITY;
                        return p;
                    }
                    if (byName != null && byName.id != byUuid.id) {
                        p.plan = Plan.KICK_IDENTITY;
                        return p;
                    }
                    p.rename = true;
                    p.newLower = s.nameLower;
                    p.newCanonical = s.name;
                    p.newOfflineUuid = derived;
                }
                if (strong) {
                    if ("PREMIUM_AUTO_PASS".equals(cfg.premium.policy)) {
                        p.plan = Plan.AUTO_LOGIN;
                        p.autoMethod = AuthMethod.PREMIUM_AUTO;
                    } else if ("PREMIUM_OPTIONAL".equals(cfg.premium.policy) && !byUuid.hasPassword()) {
                        p.plan = Plan.AUTO_LOGIN;
                        p.autoMethod = AuthMethod.PREMIUM_AUTO;
                    } else if ("REQUIRE_ALL".equals(cfg.premium.policy) && !byUuid.hasPassword()) {
                        if (!cfg.registration.allowRegistration) {
                            p.plan = Plan.KICK_REGISTER_DISABLED;
                        } else {
                            p.plan = Plan.NEED_SET_PASSWORD;
                        }
                    } else {
                        p.plan = Plan.NEED_PASSWORD;
                    }
                } else {
                    if (byUuid.hasPassword()) {
                        p.plan = Plan.NEED_PASSWORD;
                    } else {
                        p.plan = Plan.KICK_IDENTITY;
                    }
                }
                return p;
            }
            if (byName != null) {
                if ("OFFLINE".equals(byName.authSource)) {
                    rememberMigration(s.nameLower, s.uuid.toString(), cfg);
                    if ("REQUIRE_MIGRATION".equals(cfg.premium.conflictPolicy)) {
                        if (byName.banUntil > now) {
                            p.plan = Plan.KICK_ACCOUNT_BANNED;
                            p.banUntil = byName.banUntil;
                            return p;
                        }
                        p.account = byName;
                        p.migration = true;
                        p.plan = Plan.NEED_PASSWORD;
                        return p;
                    }
                    p.plan = Plan.KICK_IDENTITY;
                    return p;
                }
                rememberMigration(s.nameLower, s.uuid.toString(), cfg);
                p.plan = Plan.KICK_IDENTITY;
                return p;
            }
            // no account at all
            if (strong) {
                if ("REQUIRE_ALL".equals(cfg.premium.policy)) {
                    if (!cfg.registration.allowRegistration) {
                        p.plan = Plan.KICK_REGISTER_DISABLED;
                        return p;
                    }
                    try {
                        Records.Registration r = new Records.Registration();
                        r.usernameLower = s.nameLower;
                        r.usernameCanonical = s.name;
                        r.uuid = s.uuid.toString();
                        r.offlineUuid = derived;
                        r.authSource = "PREMIUM_VERIFIED";
                        r.passwordHash = null;
                        r.registerIp = s.ip;
                        r.selfRegistration = false;
                        r.autoLogin = false;
                        r.now = now;
                        p.account = st.register(r);
                        p.registerTrigger = RegistrationTrigger.PREMIUM_AUTO_PROVISION;
                        p.plan = Plan.NEED_SET_PASSWORD;
                    } catch (StorageException e) {
                        Records.Account raced = st.findAccountByUuid(s.uuid.toString());
                        if (raced != null) {
                            p.account = raced;
                            p.plan = Plan.NEED_PASSWORD;
                        } else {
                            p.plan = Plan.KICK_STORAGE;
                        }
                    }
                    return p;
                }
                try {
                    Records.Registration r = new Records.Registration();
                    r.usernameLower = s.nameLower;
                    r.usernameCanonical = s.name;
                    r.uuid = s.uuid.toString();
                    r.offlineUuid = derived;
                    r.authSource = "PREMIUM_VERIFIED";
                    r.passwordHash = null;
                    r.registerIp = s.ip;
                    r.selfRegistration = false;
                    r.autoLogin = true;
                    r.now = now;
                    p.account = st.register(r);
                    p.registerTrigger = RegistrationTrigger.PREMIUM_AUTO_PROVISION;
                    p.plan = Plan.AUTO_LOGIN;
                    p.autoMethod = AuthMethod.PREMIUM_AUTO;
                } catch (StorageException e) {
                    Records.Account raced = st.findAccountByUuid(s.uuid.toString());
                    if (raced != null) {
                        p.account = raced;
                        p.plan = Plan.NEED_PASSWORD;
                    } else {
                        p.plan = Plan.KICK_STORAGE;
                    }
                }
                return p;
            }
            if (cfg.registration.allowRegistration) {
                p.plan = Plan.NEED_REGISTER;
            } else {
                p.plan = Plan.KICK_REGISTER_DISABLED;
            }
            return p;
        } catch (StorageException e) {
            LOG.error("UniLogin precheck storage failure ({})", e.kind);
            p.plan = Plan.KICK_STORAGE;
            return p;
        } catch (RuntimeException e) {
            LOG.error("UniLogin precheck failed ({})", e.getClass().getSimpleName());
            p.plan = Plan.KICK_STORAGE;
            return p;
        }
    }

    private boolean sessionEligible(AuthSession s, Records.Account a, UniLoginConfig cfg, long now) {
        if (!cfg.session.ipSession.enabled || !s.ipConfirmed) {
            return false;
        }
        if (!"OFFLINE".equals(a.authSource) || a.sessionIp == null || a.sessionExpireTime <= now) {
            return false;
        }
        return a.sessionIp.equals(s.ip) && a.banUntil <= now;
    }

    private boolean ipBanApplies(AuthSession s, UniLoginConfig cfg) {
        return cfg.bans.ip.enabled && s.ipConfirmed;
    }

    private void applyPrecheck(final AuthSession s, final Precheck p) {
        if (s.closed || sessions.get(s.uuid) != s) {
            return;
        }
        s.precheckDone = true;
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        switch (p.plan) {
            case KICK_STORAGE:
                auditEvent("ADMIN_CMD", "ERROR", "SYSTEM", null, null, "join", s.name, s.uuid.toString(), "ERROR",
                        "ERR_STORAGE_UNAVAILABLE", null);
                kick(s.uuid, "ERR_STORAGE_UNAVAILABLE", "unilogin.kick.storageUnavailable", 0);
                return;
            case KICK_ACCOUNT_BANNED:
                fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.ACCOUNT_TEMP_BANNED, 0, p.banUntil - now);
                kick(s.uuid, "ERR_ACCOUNT_TEMP_BANNED", "unilogin.kick.accountTempBanned", p.banUntil - now);
                return;
            case KICK_IP_BANNED:
                fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.IP_TEMP_BANNED, 0, p.banUntil - now);
                kick(s.uuid, "ERR_IP_TEMP_BANNED", "unilogin.kick.ipTempBanned", p.banUntil - now);
                return;
            case KICK_IDENTITY:
                auditIdentityConflict(s, "deny_conflict");
                fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.IDENTITY_CONFLICT, 0, 0);
                kick(s.uuid, "ERR_IDENTITY_CONFLICT", "unilogin.kick.identityConflict", 0);
                return;
            case KICK_PREMIUM_BOUND_OFFLINE:
                auditIdentityConflict(s, "premium_bound_offline");
                fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.PREMIUM_BOUND_OFFLINE, 0, 0);
                kick(s.uuid, "ERR_IDENTITY_CONFLICT", "unilogin.kick.premiumBoundOffline", 0);
                return;
            case KICK_REGISTER_DISABLED:
                fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.REGISTER_DISABLED, 0, 0);
                kick(s.uuid, "ERR_REGISTER_DISABLED", "unilogin.kick.registerDisabled", 0);
                return;
            default:
                break;
        }
        // common episode initialisation
        s.state = AuthState.UNAUTHENTICATED;
        s.authSource = AuthSession.toSource(p.account == null ? null : p.account.authSource);
        s.strongPremium = p.strong;
        s.offlineArrival = p.offlineArrival;
        s.migrationRequired = p.migration;
        s.renameToNewName = p.rename;
        s.newLowerName = p.newLower;
        s.newCanonicalName = p.newCanonical;
        s.newOfflineUuid = p.newOfflineUuid;
        s.accountExists = p.account != null;
        s.accountId = p.account == null ? 0 : p.account.id;
        if (s.authDeadline <= 0L) { // defensive fallback; onPlayerJoin already set it at join time
            s.authDeadline = now + cfg.protocol.authTimeoutSeconds * 1000L;
        }
        s.remainingAttempts = cfg.auth.maxFailuresPerConnection;
        s.graceDeadline = now + cfg.protocol.noClientGraceTicks * 50L;
        s.lastAcceptedAt = 0;
        s.hello = false;
        s.clientCompatible = false;
        s.incompatibleProtocol = false;
        s.uiMode = AuthSession.MODE_UNKNOWN;
        s.guiOpen = false;
        s.violations = 0;
        s.inFlight = false;
        s.pendingRequestId = 0;
        if (now >= s.authDeadline) {
            // precheck itself consumed the whole auth window: fail closed now
            timeoutKick(s);
            return;
        }
        if (p.plan == Plan.NEED_REGISTER || p.plan == Plan.NEED_SET_PASSWORD) {
            s.form = Frames.FORM_REGISTER;
        } else {
            s.form = Frames.FORM_LOGIN;
        }
        if (p.registerTrigger != null) {
            auditRegister(s.name, s.uuid.toString(), p.account == null ? "PREMIUM_VERIFIED" : p.account.authSource,
                    s.ip, p.registerTrigger == RegistrationTrigger.PREMIUM_AUTO_PROVISION ? "premium_auto" : "self");
            fireRegister(s, AuthSession.toSource(p.account == null ? "PREMIUM_VERIFIED" : p.account.authSource),
                    p.registerTrigger);
        }
        if (p.plan == Plan.AUTO_LOGIN) {
            startAutoLogin(s, p.autoMethod, p.account);
            return;
        }
        // all other plans need a Challenge (RSA keygen on the crypto pool)
        s.keyPairPending = true;
        final int epoch = ++s.attemptToken;
        try {
            cryptoPool.execute(new Runnable() {
                @Override
                public void run() {
                    KeyPair kp;
                    try {
                        kp = Crypto.generateRsaKeyPair();
                    } catch (Throwable t) {
                        LOG.error("UniLogin RSA key generation failed ({})", t.getClass().getSimpleName());
                        kp = null;
                    }
                    final KeyPair result = kp;
                    completeOnMain(new Runnable() {
                        @Override
                        public void run() {
                            if (s.closed || sessions.get(s.uuid) != s || s.attemptToken != epoch) {
                                return;
                            }
                            s.keyPairPending = false;
                            if (result == null) {
                                kick(s.uuid, "ERR_INTERNAL", "unilogin.kick.internalError", 0);
                                return;
                            }
                            s.keyPair = result;
                            sendChallenge(s);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            s.keyPairPending = false;
            kick(s.uuid, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
        }
    }

    private void startAutoLogin(final AuthSession s, final AuthMethod method, final Records.Account acc) {
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        AuthSource src = AuthSession.toSource(acc == null ? null : acc.authSource);
        if (method == AuthMethod.IP_SESSION) {
            src = AuthSource.OFFLINE;
        } else if (method == AuthMethod.PREMIUM_AUTO) {
            src = AuthSource.PREMIUM_VERIFIED;
        }
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, s.uuid, s.name, src, method, false))) {
            fireFailure(s, method, AuthFailureReason.PREAUTH_DENIED, 0, 0);
            kick(s.uuid, "ERR_PREAUTH_DENIED", "unilogin.kick.preauthDenied", 0);
            return;
        }
        final long accountId = s.accountId;
        final boolean offlineArrival = s.offlineArrival;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                final AuthOutcome out = new AuthOutcome();
                out.action = 0;
                out.method = method;
                try {
                    Storage st = storage;
                    if (st == null) {
                        throw new StorageException(StorageException.Kind.UNAVAILABLE, "storage unavailable");
                    }
                    Records.Account row = st.findAccountById(accountId);
                    long now = System.currentTimeMillis();
                    if (row == null) {
                        out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    } else if (row.banUntil > now) {
                        out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                        out.banRemaining = row.banUntil - now;
                    } else if (method == AuthMethod.IP_SESSION
                            && (!cfg.session.ipSession.enabled || !s.ipConfirmed || !"OFFLINE".equals(row.authSource)
                            || row.sessionIp == null || !row.sessionIp.equals(s.ip) || row.sessionExpireTime <= now)) {
                        out.code = ResultCode.ERR_INVALID_PASSWORD; // session no longer valid: fall back to password
                        out.noCount = true;
                    } else if (method == AuthMethod.PREMIUM_AUTO && !s.strongPremium) {
                        out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    } else {
                        Records.LoginUpdate u = new Records.LoginUpdate();
                        u.accountId = row.id;
                        u.loginIp = s.ip;
                        u.now = now;
                        if (method == AuthMethod.IP_SESSION) {
                            if (cfg.session.ipSession.enabled && s.ipConfirmed) {
                                u.sessionIp = s.ip;
                                u.sessionExpireTime = now + cfg.session.ipSession.ttlSeconds * 1000L;
                            }
                        }
                        if (method == AuthMethod.PREMIUM_AUTO && "UNKNOWN".equals(row.authSource)) {
                            u.newAuthSource = "PREMIUM_VERIFIED";
                        }
                        Records.Account after = st.recordLoginSuccess(u);
                        out.code = ResultCode.OK;
                        out.source = AuthSession.toSource(after.authSource);
                        out.accountId = after.id;
                    }
                } catch (StorageException e) {
                    out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    logStorageError("auto login", e);
                } catch (RuntimeException e) {
                    out.code = ResultCode.ERR_INTERNAL;
                    LOG.error("UniLogin auto-login failed ({})", e.getClass().getSimpleName());
                }
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        applyAutoOutcome(s, out, offlineArrival);
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (!s.closed && sessions.get(s.uuid) == s) {
                    sendChallengeAfterKey(s);
                }
            }
        });
    }

    private void applyAutoOutcome(final AuthSession s, final AuthOutcome out, final boolean offlineArrival) {
        if (s.closed || sessions.get(s.uuid) != s) {
            return;
        }
        s.bindAccount(out.accountId);
        if (out.code == ResultCode.OK) {
            // success; no AuthResult requestId to echo (server-initiated OK for compatible clients)
            finalizeSuccess(s, out.method, out.source == null ? s.authSource : out.source, 0, 0L, 0);
            return;
        }
        if (out.code == ResultCode.ERR_INVALID_PASSWORD && out.noCount) {
            // IP session vanished: normal password login remains available
            s.state = AuthState.UNAUTHENTICATED;
            s.form = Frames.FORM_LOGIN;
            s.authSource = AuthSource.OFFLINE;
            sendChallengeAfterKey(s);
            return;
        }
        fireFailure(s, out.method == null ? AuthMethod.PASSWORD : out.method, reasonFor(out.code, false), 0, out.banRemaining);
        if (out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || out.code == ResultCode.ERR_IP_TEMP_BANNED) {
            kick(s.uuid, out.code.name(), out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED
                    ? "unilogin.kick.accountTempBanned" : "unilogin.kick.ipTempBanned", out.banRemaining);
        } else if (out.code == ResultCode.ERR_STORAGE_UNAVAILABLE || out.code == ResultCode.ERR_INTERNAL) {
            sendChallengeAfterKey(s);
        } else {
            kick(s.uuid, out.code.name(), "unilogin.kick.identityConflict", 0);
        }
    }

    private void sendChallengeAfterKey(final AuthSession s) {
        s.keyPairPending = true;
        final int epoch = ++s.attemptToken;
        try {
            cryptoPool.execute(new Runnable() {
                @Override
                public void run() {
                    final KeyPair kp = Crypto.generateRsaKeyPair();
                    completeOnMain(new Runnable() {
                        @Override
                        public void run() {
                            if (s.closed || sessions.get(s.uuid) != s || s.attemptToken != epoch) {
                                return;
                            }
                            s.keyPairPending = false;
                            s.keyPair = kp;
                            sendChallenge(s);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            kick(s.uuid, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
        }
    }

    // ==================================================================
    // Challenge / nonce
    // ==================================================================

    private void sendChallenge(AuthSession s) {
        if (s.keyPair == null || s.closed || sessions.get(s.uuid) != s || s.state == AuthState.AUTHENTICATED) {
            return;
        }
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        byte[] nonce;
        do {
            nonce = Crypto.randomBytes(Crypto.NONCE_BYTES);
        } while (s.nonces.containsKey(new AuthSession.ByteKey(nonce)));
        long expiresAt = Math.min(now + cfg.protocol.challengeTtlMs, s.authDeadline);
        for (AuthSession.NonceEntry e : s.nonces.values()) {
            if (e.expiresAt > now) {
                e.expiresAt = now; // superseded nonces expire immediately
            }
        }
        while (s.nonces.size() >= 32) {
            java.util.Iterator<AuthSession.ByteKey> it = s.nonces.keySet().iterator();
            it.next();
            it.remove();
        }
        AuthSession.NonceEntry entry = new AuthSession.NonceEntry(now, expiresAt);
        s.nonces.put(new AuthSession.ByteKey(nonce), entry);
        s.nonceLedgerCurrent = nonce;
        s.challengeExpiresAt = expiresAt;
        try {
            RSAPublicKey pub = (RSAPublicKey) s.keyPair.getPublic();
            byte[] der = Crypto.publicKeyDer(pub);
            String locale = s.locale != null ? s.locale : cfg.language.defaultLocale;
            String title = i18n.plain(locale, "unilogin.gui.title", Collections.<String, String>emptyMap());
            String welcome = "";
            // Forced CHAT delivers serverAnnouncement with the first chat guide (chatOn only), except
            // protocol-incompatible legacy fallback sessions which keep the original welcome.
            if ((!LoginModePolicy.isForcedChat(cfg.ui.loginMode) || s.incompatibleProtocol)
                    && cfg.language.serverAnnouncement != null && !cfg.language.serverAnnouncement.isEmpty()) {
                Map<String, String> ph = new HashMap<String, String>();
                ph.put("player", s.name);
                welcome = i18n.plainProjection(cfg.language.serverAnnouncement, ph, 512);
            }
            Frames.Challenge ch = new Frames.Challenge(nonce, der,
                    LoginModePolicy.challengeDefaultUiMode(cfg.ui.loginMode, cfg.ui.defaultUiMode),
                    (int) Math.max(1, Math.min(3600, (expiresAt - now + 999) / 1000)),
                    (int) s.remainingSeconds(now), s.remainingAttempts,
                    cfg.security.password.minLength, cfg.security.password.maxLength,
                    cfg.security.password.whitelistRegex, title, welcome);
            sendWire(s.uuid, Frames.toWire(ch));
        } catch (RuntimeException e) {
            LOG.error("UniLogin: could not build Challenge ({})", e.getClass().getSimpleName());
            kick(s.uuid, "ERR_INTERNAL", "unilogin.kick.internalError", 0);
        }
    }

    private void rotateAndSendChallenge(AuthSession s) {
        if (s.closed || s.keyPair == null || s.state == AuthState.AUTHENTICATED) {
            return;
        }
        sendChallenge(s);
        if (s.uiMode == AuthSession.MODE_GUI && s.hello) {
            UniLoginConfig cfg = config();
            clearTitle(s);
            s.lastGuiOpenAt = System.currentTimeMillis();
            s.guiOpen = true;
            sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, true,
                    Frames.REASON_SERVER_DEFAULT, (int) s.remainingSeconds(System.currentTimeMillis()))));
            sendWire(s.uuid, Frames.toWire(new Frames.OpenGui(s.form,
                    (int) s.remainingSeconds(System.currentTimeMillis()), Frames.REASON_INITIAL)));
        }
    }

    private int clampRetry(long millis) {
        if (millis < 1) {
            return 1;
        }
        return millis > 5000 ? 5000 : (int) millis;
    }

    private void sendAuthResult(AuthSession s, int action, long requestId, ResultCode code, int remaining,
                                int retryAfterMs, long banRemainingMs, int authMethod) {
        sendAuthResult(s.uuid, action, requestId, code, remaining, retryAfterMs, banRemainingMs, authMethod);
    }

    /** Submit an auth-pool task; on saturation reject ONLY the caller via {@code onRejected}. */
    private void submitAuth(final Runnable r, final Runnable onRejected) {
        try {
            authPool.execute(r);
        } catch (RejectedExecutionException e) {
            LOG.warn("UniLogin auth queue saturated; rejecting current request only");
            if (onRejected != null) {
                completeOnMain(onRejected);
            }
        }
    }

    private void submitAuth(final Runnable r, final CmdSender cs) {
        submitAuth(r, new Runnable() {
            @Override
            public void run() {
                if (cs != null) {
                    replyErrorForCode(cs, ResultCode.ERR_SERVER_BUSY, config());
                }
            }
        });
    }

    private void sendAuthResult(UUID uuid, int action, long requestId, ResultCode code, int remaining,
                                int retryAfterMs, long banRemainingMs, int authMethod) {
        sendWire(uuid, Frames.toWire(new Frames.AuthResult(action, requestId, code, remaining,
                Math.max(0, Math.min(5000, retryAfterMs)), banRemainingMs, authMethod)));
    }

    private void sendAuthResult(AuthSession s, int action, long requestId, ResultCode code, int retryAfterMs,
                                long banRemainingMs, int authMethod) {
        sendAuthResult(s.uuid, action, requestId, code, s.remainingAttempts & 0xFF, retryAfterMs,
                banRemainingMs, authMethod);
    }

    // ==================================================================
    // Inbound protocol frames (called on main thread)
    // ==================================================================

    void onWire(UUID uuid, byte[] wire, EntityPlayerMP source) {
        // A packet queued before disconnect must never reach a replacement session.
        if (source == null || onlinePlayer(uuid) != source) {
            return;
        }
        AuthSession s = sessions.get(uuid);
        if (s == null || s.closed || s.exempt) {
            return;
        }
        if (!s.precheckDone) {
            return; // precheck pending: ignore early frames, never act on uninitialised state
        }
        Frames.FrameMessage msg;
        try {
            msg = Frames.decodeWire(wire, Frames.MAX_INBOUND_BYTES);
        } catch (Frames.FrameException e) {
            handleFrameError(s, e);
            return;
        }
        if (msg == null) {
            return; // unregistered discriminator: silently ignored
        }
        if (s.state == AuthState.AUTHENTICATED) {
            if (msg instanceof Frames.AuthSubmit) {
                sendAuthResult(s, 0, ((Frames.AuthSubmit) msg).requestId, ResultCode.ERR_ALREADY_AUTHENTICATED,
                        0, 0, 0);
            } else if (msg instanceof Frames.ClientHello) {
                // ignore
            } else {
                sendWire(s.uuid, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_ALREADY_AUTHENTICATED, 1, 0)));
            }
            return;
        }
        if (msg instanceof Frames.ClientHello) {
            handleClientHello(s, (Frames.ClientHello) msg);
        } else if (msg instanceof Frames.ModeSwitch) {
            handleModeSwitch(s, (Frames.ModeSwitch) msg);
        } else if (msg instanceof Frames.AuthSubmit) {
            handleAuthSubmit(s, (Frames.AuthSubmit) msg);
        } else {
            // S2C-only message sent by the client: direction violation
            violation(s);
        }
    }

    private void handleFrameError(AuthSession s, Frames.FrameException e) {
        if (e.unknownType) {
            return;
        }
        if (e.versionMismatch) {
            if (s.incompatibleProtocol) {
                return;
            }
            s.incompatibleProtocol = true;
            s.clientCompatible = false;
            s.uiMode = AuthSession.MODE_CHAT;
            s.hello = false;
            sendWire(s.uuid, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_PROTOCOL_VERSION, 1, 0)));
            sendGuide(s, "unilogin.chat.protocolMismatch", "unilogin.chat.guide.chatMode");
            long now = System.currentTimeMillis();
            scheduleReminders(s, now);
            return;
        }
        if (e.code == ResultCode.ERR_BAD_REQUEST && e.messageType == Frames.C2S_AUTH_SUBMIT) {
            if (e.hasRequestId) {
                sendAuthResult(s.uuid, 0, e.requestId, ResultCode.ERR_BAD_REQUEST, s.remainingAttempts,
                        0, 0, 0);
                rotateAndSendChallenge(s);
            } else {
                sendWire(s.uuid, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_BAD_REQUEST, 1, 0)));
            }
            violation(s);
            return;
        }
        sendWire(s.uuid, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_BAD_REQUEST, 1, 0)));
        violation(s);
    }

    private void violation(AuthSession s) {
        s.violations++;
        if (s.violations >= Frames.MAX_VIOLATIONS) {
            sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_PROTOCOL_VIOLATION, 0)));
            kick(s.uuid, "ERR_PROTOCOL_VIOLATION", "unilogin.kick.generic", 0);
        }
    }

    private void handleClientHello(AuthSession s, Frames.ClientHello hello) {
        UniLoginConfig cfg = config();
        if (s.hello) {
            if (s.uiMode != AuthSession.MODE_UNKNOWN) {
                int dupMode = LoginModePolicy.duplicateHelloMode(cfg.ui.loginMode, s.uiMode,
                        hello.preferredUiMode, cfg.ui.defaultUiMode, true);
                if (LoginModePolicy.isForcedGui(cfg.ui.loginMode)) {
                    s.uiMode = AuthSession.MODE_GUI;
                    dupMode = AuthSession.MODE_GUI;
                } else if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                    s.uiMode = AuthSession.MODE_CHAT;
                    s.guiOpen = false;
                    dupMode = AuthSession.MODE_CHAT;
                }
                sendWire(s.uuid, Frames.toWire(new Frames.ModeState(dupMode, s.guiOpen,
                        LoginModePolicy.duplicateHelloReason(cfg.ui.loginMode),
                        (int) s.remainingSeconds(System.currentTimeMillis()))));
            }
            return;
        }
        s.hello = true;
        s.clientCompatible = true;
        s.clientModVersion = hello.clientModVersion;
        String loc = I18n.normalizeLocale(hello.locale);
        if (loc != null) {
            s.locale = loc;
        }
        int mode = LoginModePolicy.selectHelloMode(cfg.ui.loginMode, hello.preferredUiMode,
                cfg.ui.defaultUiMode, true);
        int reason = LoginModePolicy.helloModeReason(cfg.ui.loginMode, hello.preferredUiMode);
        if (s.form == 0) {
            s.form = Frames.FORM_LOGIN;
        }
        long now = System.currentTimeMillis();
        s.uiMode = mode;
        s.guiOpen = mode == AuthSession.MODE_GUI;
        int remaining = (int) s.remainingSeconds(now);
        if (mode == AuthSession.MODE_GUI) {
            if (s.keyPair == null) {
                // no challenge yet: record GUI request; Challenge will arrive and OpenGui follows
                s.guiOpen = false;
                sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, false,
                        reason, remaining)));
                return;
            }
            s.lastGuiOpenAt = now;
            clearTitle(s);
            sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, true,
                    reason, remaining)));
            sendWire(s.uuid, Frames.toWire(new Frames.OpenGui(s.form, remaining, Frames.REASON_INITIAL)));
        } else {
            sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                    reason, remaining)));
            if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                sendForcedChatGuide(s, cfg);
                scheduleReminders(s, now);
            } else {
                sendGuide(s, null, "unilogin.chat.guide.chatMode");
                scheduleReminders(s, now);
            }
        }
    }
    private void handleModeSwitch(AuthSession s, Frames.ModeSwitch sw) {
        long now = System.currentTimeMillis();
        if (!s.hello) {
            sendWire(s.uuid, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_INVALID_STATE, 1, 0)));
            return;
        }
        UniLoginConfig cfg = config();
        if (sw.requestedMode == Frames.UI_CHAT) {
            if (LoginModePolicy.isForcedGui(cfg.ui.loginMode)) {
                // GUI is server-enforced: reject CHAT and immediately reopen the GUI without
                // waiting for the normal GUI-reopen cooldown or sending a chat guide.
                clearTitle(s);
                s.reminderActive = false;
                s.chatLoginNextAt = 0L;
                s.uiMode = AuthSession.MODE_GUI;
                s.guiOpen = true;
                s.lastGuiOpenAt = now;
                sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, true,
                        Frames.REASON_SERVER_DEFAULT, (int) s.remainingSeconds(now))));
                sendWire(s.uuid, Frames.toWire(new Frames.OpenGui(s.form,
                        (int) s.remainingSeconds(now), Frames.REASON_CLIENT_REQUEST)));
                return;
            }
            s.uiMode = AuthSession.MODE_CHAT;
            s.guiOpen = false;
            s.lastGuiModeAt = now;
            sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                    LoginModePolicy.isForcedChat(cfg.ui.loginMode) ? Frames.REASON_SERVER_DEFAULT
                            : Frames.REASON_CLIENT_MODE_SWITCH,
                    (int) s.remainingSeconds(now))));
            if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                sendForcedChatGuide(s, cfg);
                scheduleReminders(s, now);
            } else {
                sendGuide(s, null, "unilogin.chat.guide.chatMode");
                scheduleReminders(s, now);
            }
        } else {
            if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                // CHAT is server-enforced: reject GUI, stay in CHAT, never send OpenGui.
                s.uiMode = AuthSession.MODE_CHAT;
                s.guiOpen = false;
                sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                        Frames.REASON_SERVER_DEFAULT, (int) s.remainingSeconds(now))));
                if (cfg.ui.chatLogin.showChat) {
                    sendForcedChatGuide(s, cfg);
                }
                return;
            }
            clearTitle(s);
            boolean cooling = now < s.lastGuiOpenAt + cfg.protocol.guiReopenCooldownMs;
            s.uiMode = AuthSession.MODE_GUI;
            if (cooling || s.keyPair == null) {
                s.guiOpen = false;
                sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, false,
                        Frames.REASON_CLIENT_MODE_SWITCH, (int) s.remainingSeconds(now))));
                return;
            }
            s.lastGuiOpenAt = now;
            s.guiOpen = true;
            sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, true,
                    Frames.REASON_CLIENT_MODE_SWITCH, (int) s.remainingSeconds(now))));
            sendWire(s.uuid, Frames.toWire(new Frames.OpenGui(s.form, (int) s.remainingSeconds(now),
                    Frames.REASON_CLIENT_REQUEST)));
        }
    }
    private void handleAuthSubmit(final AuthSession s, final Frames.AuthSubmit sub) {
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        int disc = Frames.C2S_AUTH_SUBMIT;
        if (s.state == AuthState.AUTHENTICATED) {
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_ALREADY_AUTHENTICATED, 0, 0, 0);
            return;
        }
        if (s.inFlight) {
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_REQUEST_IN_FLIGHT, 250, 0, 0);
            return;
        }
        if (!s.hello) {
            sendWire(s.uuid, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_INVALID_STATE, 1, 0)));
            return;
        }
        if (s.incompatibleProtocol || s.uiMode != AuthSession.MODE_GUI) {
            // GUI submissions are only expected in GUI mode; still accept if hello was compatible
            if (s.incompatibleProtocol) {
                return;
            }
        }
        if (cfg.protocol.minSubmitIntervalMs > 0 && s.lastAcceptedAt > 0
                && now < s.lastAcceptedAt + cfg.protocol.minSubmitIntervalMs) {
            int retry = clampRetry(s.lastAcceptedAt + cfg.protocol.minSubmitIntervalMs - now);
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_RATE_LIMITED, retry, 0, 0);
            return;
        }
        if (sub.requestId == 0L) {
            sendAuthResult(s, 0, 0L, ResultCode.ERR_BAD_REQUEST, 0, 0, 0);
            rotateAndSendChallenge(s);
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.attemptToken++;
        final int token = s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingRequestId = sub.requestId;
        final KeyPair kp = s.keyPair;
        if (kp == null) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_SERVER_BUSY, 1000, 0, 0);
            rotateAndSendChallenge(s);
            return;
        }
        final byte[] rsaCt = sub.rsaCiphertext;
        final byte[] iv = sub.iv;
        final byte[] ct = sub.ciphertext;
        final long rid = sub.requestId;
        try {
            cryptoPool.execute(new Runnable() {
                @Override
                public void run() {
                    final Decrypted dec = decryptSubmit(kp, rid, rsaCt, iv, ct);
                    completeOnMain(new Runnable() {
                        @Override
                        public void run() {
                            handleDecrypted(s, token, rid, dec);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            sendAuthResult(s, 0, rid, ResultCode.ERR_SERVER_BUSY, 1000, 0, 0);
            rotateAndSendChallenge(s);
        }
    }

    private static final class Decrypted {
        ResultCode error;
        byte[] plaintext;
    }

    private static Decrypted decryptSubmit(KeyPair kp, long rid, byte[] rsaCt, byte[] iv, byte[] ct) {
        Decrypted d = new Decrypted();
        byte[] aesKey = null;
        byte[] aad = null;
        try {
            aesKey = Crypto.rsaDecryptAesKey((java.security.interfaces.RSAPrivateKey) kp.getPrivate(), rsaCt);
            aad = Crypto.buildAad(rid);
            d.plaintext = Crypto.aesGcmDecrypt(aesKey, iv, ct, aad);
        } catch (Throwable t) {
            d.error = ResultCode.ERR_DECRYPT_FAILED;
            d.plaintext = null;
        } finally {
            if (aesKey != null) {
                Arrays.fill(aesKey, (byte) 0);
            }
        }
        return d;
    }

    private void handleDecrypted(final AuthSession s, final int token, final long rid, final Decrypted dec) {
        if (s.closed || sessions.get(s.uuid) != s || s.attemptToken != token || s.state != AuthState.AUTHENTICATING) {
            if (dec.plaintext != null) {
                Arrays.fill(dec.plaintext, (byte) 0);
            }
            return;
        }
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        if (dec.error != null) {
            finishRetryable(s, 0, rid, ResultCode.ERR_DECRYPT_FAILED, 0, null, 0);
            violation(s);
            return;
        }
        Frames.AuthPlaintext pt = Frames.decodeAuthPlaintext(dec.plaintext);
        if (pt == null) {
            finishRetryable(s, 0, rid, ResultCode.ERR_BAD_REQUEST, 0, null, 0);
            violation(s);
            return;
        }
        if (pt.requestId != rid) {
            finishRetryable(s, 0, rid, ResultCode.ERR_BAD_REQUEST, 0, null, 0);
            violation(s);
            return;
        }
        // nonce ledger rules (PROTOCOL 5.7)
        AuthSession.ByteKey nk = new AuthSession.ByteKey(pt.nonce);
        AuthSession.NonceEntry ne = s.nonces.get(nk);
        if (ne == null) {
            finishRetryable(s, pt.action, rid, ResultCode.ERR_NONCE_INVALID, 0, null, 0);
            return;
        }
        if (ne.consumed) {
            // replay: KEEP current challenge, do not rotate, do not count
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            s.pendingRequestId = 0;
            sendAuthResult(s, 0, rid, ResultCode.ERR_NONCE_REPLAYED, 0, 0, 0);
            return;
        }
        if (now >= ne.expiresAt || now >= s.authDeadline) {
            if (now >= s.authDeadline) {
                timeoutKick(s);
                return;
            }
            finishRetryable(s, 0, rid, ResultCode.ERR_NONCE_EXPIRED, 0, null, 0);
            return;
        }
        ne.consumed = true; // atomic on the main thread
        if (pt.action != Frames.ACTION_LOGIN && pt.action != Frames.ACTION_REGISTER) {
            finishRetryable(s, pt.action, rid, ResultCode.ERR_UNSUPPORTED_ACTION, 0, null, 0);
            return;
        }
        if (!asciiEqualsIgnoreCase(pt.username, s.name)) {
            if (pt.action == Frames.ACTION_REGISTER) {
                s.remainingAttempts = registerFailureRemaining(s.remainingAttempts, pt.action,
                        ResultCode.ERR_USERNAME_MISMATCH);
                if (s.remainingAttempts <= 0) {
                    finishRegisterExhausted(s, pt.action, rid, ResultCode.ERR_USERNAME_MISMATCH);
                    return;
                }
            }
            finishRetryable(s, pt.action, rid, ResultCode.ERR_USERNAME_MISMATCH, 0, null, 0);
            return;
        }
        final byte[] password = pt.password;
        final int action = pt.action;
        // PreAuth (main thread, before verification or any write)
        AuthMethod method = AuthMethod.PASSWORD;
        AuthSource expectedSource;
        boolean registrationAttempt;
        if (action == Frames.ACTION_REGISTER) {
            expectedSource = s.offlineArrival ? AuthSource.OFFLINE
                    : (s.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN);
            registrationAttempt = true;
        } else {
            expectedSource = s.authSource;
            if (s.strongPremium && "PREMIUM_AUTO_PASS".equals(cfg.premium.policy)) {
                // strong premium with existing account should normally have auto-logged in; password path still allowed
                expectedSource = AuthSource.PREMIUM_VERIFIED;
            }
            registrationAttempt = false;
        }
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, s.uuid, s.name, expectedSource, method,
                registrationAttempt))) {
            finishTerminalFailure(s, action, rid, ResultCode.ERR_PREAUTH_DENIED, AuthFailureReason.PREAUTH_DENIED,
                    0, 0, "unilogin.kick.preauthDenied");
            return;
        }
        final AuthMethod preMethod = method;
        final AuthSource preSource = expectedSource;
        try {
            authPool.execute(new Runnable() {
                @Override
                public void run() {
                    final AuthOutcome out = action == Frames.ACTION_LOGIN
                            ? runLoginTask(s, password, preSource)
                            : runRegisterTask(s, password, preSource);
                    completeOnMain(new Runnable() {
                        @Override
                        public void run() {
                            applySubmitOutcome(s, token, action, rid, out);
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            finishRetryable(s, action, rid, ResultCode.ERR_SERVER_BUSY, 1000, null, 0);
        }
    }

    /** Counted registration failure codes per hardening spec §1 (shared with login budget). */
    static boolean registerFailureCounts(ResultCode code) {
        if (code == null) {
            return false;
        }
        switch (code) {
            case ERR_PASSWORD_TOO_SHORT:
            case ERR_PASSWORD_TOO_LONG:
            case ERR_PASSWORD_CHARSET:
            case ERR_PASSWORD_EQUALS_USERNAME:
            case ERR_PASSWORD_WEAK:
            case ERR_CONFIRM_MISMATCH:
            case ERR_USERNAME_MISMATCH:
            case ERR_ALREADY_REGISTERED:
            case ERR_REGISTER_DISABLED:
            case ERR_REGISTER_IP_LIMIT:
                return true;
            default:
                return false;
        }
    }

    /**
     * Applies one counted registration failure to the shared per-connection budget. Login
     * failures share the same {@code AuthSession.remainingAttempts} counter.
     */
    static int registerFailureRemaining(int currentRemaining, int action, ResultCode code) {
        if (action == Frames.ACTION_REGISTER && registerFailureCounts(code)) {
            return Math.max(0, currentRemaining - 1);
        }
        return currentRemaining;
    }

    /**
     * Protocol register path reaching zero: send the normal error AuthResult (original code,
     * remaining 0) first, then KICK(ERR_TOO_MANY_ATTEMPTS = 25) and the localized disconnect.
     * {@code kick()} closes and removes the session.
     */
    private void finishRegisterExhausted(AuthSession s, int action, long rid, ResultCode code) {
        s.state = AuthState.UNAUTHENTICATED;
        sendAuthResult(s, action, rid, code, 0, 0, 0, 0);
        sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
        kick(s.uuid, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
    }
    private void finishRetryable(AuthSession s, int action, long rid, ResultCode code, int retry,
                                 AuthFailureReason reason, long banMs) {
        s.inFlight = false;
        s.state = AuthState.UNAUTHENTICATED;
        s.pendingRequestId = 0;
        sendAuthResult(s, action, rid, code, retry, banMs, 0);
        if (reason != null) {
            fireFailure(s, AuthMethod.PASSWORD, reason, 0, banMs);
        }
        rotateAndSendChallenge(s);
    }

    private void finishTerminalFailure(AuthSession s, int action, long rid, ResultCode code,
                                       AuthFailureReason reason, long banMs, int remaining, String kickKey) {
        s.inFlight = false;
        s.pendingRequestId = 0;
        if (code != ResultCode.ERR_TOO_MANY_ATTEMPTS) {
            sendAuthResult(s, action, rid, code, remaining, 0, banMs, 0);
        }
        fireFailure(s, AuthMethod.PASSWORD, reason, 0, banMs);
        if (code.isKickCode()) {
            sendWire(s.uuid, Frames.toWire(new Frames.Kick(code, banMs)));
        }
        kick(s.uuid, code.name(), kickKey, banMs);
    }

    // ==================================================================
    // Auth business tasks (auth pool)
    // ==================================================================

    private static final class AuthOutcome {
        ResultCode code = ResultCode.ERR_INTERNAL;
        int action;
        AuthMethod method;
        AuthSource source;
        long banRemaining;
        int failedAttempts;
        boolean accountBanTriggered;
        boolean ipBanTriggered;
        boolean tooManyAttempts;
        boolean noCount;
        boolean newAccount;
        RegistrationTrigger registerTrigger;
        AuthSource registerSource;
        boolean renamed;
        String oldName;
        boolean migrated;
        AuthSource oldSource;
        /** Account row id resolved/created by the task; copied back into AuthSession (P0/P1). */
        long accountId;
    }

    private Records.Account findFresh(Storage st, AuthSession s, Records.Account hint) {
        if (hint != null && hint.id > 0) {
            Records.Account a = st.findAccountById(hint.id);
            if (a != null) {
                return a;
            }
        }
        Records.Account byName = st.findAccountByUsernameLower(s.nameLower);
        if (byName != null) {
            return byName;
        }
        if (!s.offlineArrival) {
            return st.findAccountByUuid(s.uuid.toString());
        }
        return null;
    }

    private AuthOutcome runLoginTask(AuthSession s, byte[] passwordBytes, AuthSource expectedSource) {
        AuthOutcome out = new AuthOutcome();
        out.action = Frames.ACTION_LOGIN;
        out.method = AuthMethod.PASSWORD;
        UniLoginConfig cfg = config();
        Storage st = storage;
        long now = System.currentTimeMillis();
        char[] pw = decodePassword(passwordBytes);
        if (pw == null) {
            out.code = ResultCode.ERR_PASSWORD_CHARSET; // impossible for valid UTF-8 (invalid -> 18 earlier)
            return out;
        }
        try {
            if (st == null) {
                out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                return out;
            }
            // resolve account fresh from the database (do not trust stale precheck snapshot)
            Records.Account acct = findFresh(st, s, null);
            if (acct == null) {
                out.code = ResultCode.ERR_NOT_REGISTERED;
                Records.FailureOutcome fo = st.recordLoginFailure(0, false, ipBanApplies(s, cfg), s.ip, now,
                        cfg.bans.account.threshold, cfg.bans.account.windowSeconds * 1000L,
                        cfg.bans.account.banSeconds * 1000L, cfg.bans.ip.threshold,
                        cfg.bans.ip.windowSeconds * 1000L, cfg.bans.ip.banSeconds * 1000L);
                if (fo.ipBanned) {
                    out.code = ResultCode.ERR_IP_TEMP_BANNED;
                    out.banRemaining = fo.ipBanUntil - now;
                    out.ipBanTriggered = true;
                    auditTempBan("ip", s.name, s.ip, fo, cfg);
                } else if (ipBanApplies(s, cfg) && fo.ipFailedAttempts >= cfg.bans.ip.threshold) {
                    out.code = ResultCode.ERR_IP_TEMP_BANNED;
                    out.banRemaining = fo.ipBanUntil - now;
                    out.ipBanTriggered = true;
                    auditTempBan("ip", s.name, s.ip, fo, cfg);
                }
                return out;
            }
            out.accountId = acct.id;
            // identity checks
            if (s.offlineArrival) {
                if (!"OFFLINE".equals(acct.authSource)) {
                    out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    auditIdentityConflict(s, "premium_bound_offline");
                    return out;
                }
            } else {
                if (acct.uuid == null) {
                    if (!"REQUIRE_MIGRATION".equals(cfg.premium.conflictPolicy)) {
                        out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                        auditIdentityConflict(s, "deny_conflict");
                        return out;
                    }
                } else if (!acct.uuid.equals(s.uuid.toString())) {
                    out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    auditIdentityConflict(s, "uuid_conflict");
                    return out;
                } else if (!acct.usernameLower.equals(s.nameLower)) {
                    s.renameToNewName = true;
                    s.newLowerName = s.nameLower;
                    s.newCanonicalName = s.name;
                    s.newOfflineUuid = offlineUuid(s.name);
                }
            }
            if (acct.banUntil > now) {
                out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                out.banRemaining = acct.banUntil - now;
                return out;
            }
            if (acct.passwordHash == null) {
                out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                return out;
            }
            BCryptSha256.Verification v = BCryptSha256.verify(pw, acct.passwordHash);
            if (v.isCorrupt()) {
                LOG.error("UniLogin: stored password hash for account '{}' is corrupt; refusing login (fail-closed)",
                        acct.usernameCanonical);
                out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                return out;
            }
            if (!v.isMatch()) {
                Records.FailureOutcome fo = st.recordLoginFailure(acct.id, cfg.bans.account.enabled,
                        ipBanApplies(s, cfg), s.ip, now,
                        cfg.bans.account.threshold, cfg.bans.account.windowSeconds * 1000L,
                        cfg.bans.account.banSeconds * 1000L, cfg.bans.ip.threshold,
                        cfg.bans.ip.windowSeconds * 1000L, cfg.bans.ip.banSeconds * 1000L);
                out.failedAttempts = fo.accountFailedAttempts;
                out.action = Frames.ACTION_LOGIN;
                if (fo.accountBanned) {
                    out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                    out.banRemaining = fo.accountBanUntil - now;
                    out.accountBanTriggered = fo.accountBanUntil > acct.banUntil || acct.banUntil <= now;
                    if (out.accountBanTriggered) {
                        auditTempBan("account", s.name, s.ip, fo, cfg);
                    }
                } else if (fo.ipBanned) {
                    out.code = ResultCode.ERR_IP_TEMP_BANNED;
                    out.banRemaining = fo.ipBanUntil - now;
                    out.ipBanTriggered = true;
                    auditTempBan("ip", s.name, s.ip, fo, cfg);
                } else {
                    out.code = ResultCode.ERR_INVALID_PASSWORD;
                }
                return out;
            }
            // password matched
            String newHash = null;
            if (cfg.security.hash.autoUpgrade && v.storedCost < cfg.security.hash.bcryptCost) {
                newHash = BCryptSha256.hash(pw, cfg.security.hash.bcryptCost);
            }
            Records.LoginUpdate u = new Records.LoginUpdate();
            u.accountId = acct.id;
            u.expectedPasswordHash = acct.passwordHash;
            u.newPasswordHash = newHash;
            u.loginIp = s.ip;
            u.now = now;
            boolean offlineAccount = "OFFLINE".equals(acct.authSource);
            boolean passwordMethod = true;
            AuthSource srcAfter = AuthSession.toSource(acct.authSource);
            if (!s.offlineArrival && acct.uuid == null) {
                // REQUIRE_MIGRATION: bind incoming non-offline UUID (offline old account -> premium/unknown)
                u.newUsernameLower = s.nameLower;
                u.newUsernameCanonical = s.name;
                u.newOfflineUuid = offlineUuid(s.name);
                u.newAuthSource = s.strongPremium ? "PREMIUM_VERIFIED" : "UNKNOWN";
                out.migrated = true;
                out.oldSource = AuthSource.OFFLINE;
                srcAfter = s.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN;
            } else if (s.renameToNewName) {
                u.newUsernameLower = s.newLowerName;
                u.newUsernameCanonical = s.newCanonicalName;
                u.newOfflineUuid = s.newOfflineUuid;
                if (s.strongPremium && "UNKNOWN".equals(acct.authSource)) {
                    u.newAuthSource = "PREMIUM_VERIFIED";
                    srcAfter = AuthSource.PREMIUM_VERIFIED;
                }
                out.renamed = true;
                out.oldName = acct.usernameCanonical;
            } else if (s.strongPremium && "UNKNOWN".equals(acct.authSource)) {
                u.newAuthSource = "PREMIUM_VERIFIED";
                srcAfter = AuthSource.PREMIUM_VERIFIED;
            }
            boolean issueSession = cfg.session.ipSession.enabled && s.ipConfirmed && offlineAccount && passwordMethod
                    && !out.migrated;
            if (issueSession) {
                u.sessionIp = s.ip;
                u.sessionExpireTime = now + cfg.session.ipSession.ttlSeconds * 1000L;
            }
            try {
                Records.Account after = st.recordLoginSuccess(u);
                out.code = ResultCode.OK;
                out.method = AuthMethod.PASSWORD;
                out.source = AuthSession.toSource(after.authSource);
                return out;
            } catch (StorageException e) {
                if (e.kind == StorageException.Kind.CREDENTIALS_CHANGED) {
                    out.code = ResultCode.ERR_INVALID_PASSWORD;
                    out.noCount = true;
                    return out;
                }
                if (e.kind == StorageException.Kind.BANNED) {
                    out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                    out.banRemaining = e.banUntil - now;
                    return out;
                }
                if (e.kind == StorageException.Kind.DUPLICATE) {
                    out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                    return out;
                }
                throw e;
            }
        } catch (StorageException e) {
            logStorageError("login", e);
            out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
            return out;
        } catch (RuntimeException e) {
            LOG.error("UniLogin login task failed ({})", e.getClass().getSimpleName());
            out.code = ResultCode.ERR_INTERNAL;
            return out;
        } finally {
            if (pw != null) {
                Arrays.fill(pw, '\0');
            }
            Arrays.fill(passwordBytes, (byte) 0);
        }
    }

    private AuthOutcome runRegisterTask(AuthSession s, byte[] passwordBytes, AuthSource expectedSource) {
        AuthOutcome out = new AuthOutcome();
        out.action = Frames.ACTION_REGISTER;
        UniLoginConfig cfg = config();
        Storage st = storage;
        long now = System.currentTimeMillis();
        char[] pw = decodePassword(passwordBytes);
        if (pw == null) {
            out.code = ResultCode.ERR_PASSWORD_CHARSET;
            return out;
        }
        try {
            if (st == null) {
                out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                return out;
            }
            Records.Account acct = findFresh(st, s, null);
            boolean firstPassword = false;
            if (acct != null) {
                // PREMIUM_VERIFIED + NULL hash + REQUIRE_ALL (or PREMIUM_OPTIONAL/REQUIRE_ALL voluntary bind) = set password
                boolean sameIdentity = s.offlineArrival ? "OFFLINE".equals(acct.authSource)
                        : (acct.uuid != null && acct.uuid.equals(s.uuid.toString()) && acct.usernameLower.equals(s.nameLower));
                boolean premiumNoPassword = !s.offlineArrival && acct.passwordHash == null
                        && "PREMIUM_VERIFIED".equals(acct.authSource) && acct.uuid != null
                        && acct.uuid.equals(s.uuid.toString()) && acct.usernameLower.equals(s.nameLower);
                if (!premiumNoPassword) {
                    if (!sameIdentity && !s.offlineArrival && acct.uuid == null
                            && "REQUIRE_MIGRATION".equals(cfg.premium.conflictPolicy)) {
                        out.code = ResultCode.ERR_ALREADY_REGISTERED;
                    } else if (!sameIdentity) {
                        out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                        auditIdentityConflict(s, "register_conflict");
                    } else {
                        out.code = ResultCode.ERR_ALREADY_REGISTERED;
                    }
                    return out;
                }
                firstPassword = true;
            }
            if (!cfg.registration.allowRegistration) {
                out.code = ResultCode.ERR_REGISTER_DISABLED;
                return out;
            }
            ResultCode policy = cfg.passwordPolicy().checkNewPassword(pw, s.name);
            if (policy != ResultCode.OK) {
                out.code = policy;
                return out;
            }
            String hash = BCryptSha256.hash(pw, cfg.security.hash.bcryptCost);
            if (firstPassword) {
                Records.LoginUpdate u = new Records.LoginUpdate();
                u.accountId = acct.id;
                u.newPasswordHash = hash;
                u.loginIp = s.ip;
                u.now = now;
                u.newAuthSource = "PREMIUM_VERIFIED";
                Records.Account after = st.recordLoginSuccess(u);
                out.code = ResultCode.OK;
                out.method = AuthMethod.PASSWORD;
                out.source = AuthSession.toSource(after.authSource);
                out.newAccount = false;
                out.accountId = acct.id;
                return out;
            }
            boolean autoLogin = cfg.registration.autoLoginOnRegister;
            Records.Registration r = new Records.Registration();
            r.usernameLower = s.nameLower;
            r.usernameCanonical = s.name;
            r.offlineUuid = offlineUuid(s.name);
            if (s.offlineArrival) {
                r.uuid = null;
                r.authSource = "OFFLINE";
            } else {
                r.uuid = s.uuid.toString();
                r.authSource = s.strongPremium ? "PREMIUM_VERIFIED" : "UNKNOWN";
            }
            r.passwordHash = hash;
            r.registerIp = s.ip;
            r.selfRegistration = true;
            r.enforceIpLimit = s.ipConfirmed && !cfg.registration.ipWhitelist.isEmpty() ? false : s.ipConfirmed;
            r.maxPerIp = cfg.registration.maxAccountsPerIp;
            r.ipWhitelisted = ipWhitelisted(s.ip, cfg.registration.ipWhitelist);
            r.autoLogin = autoLogin;
            r.sessionIp = autoLogin && "OFFLINE".equals(r.authSource) && cfg.session.ipSession.enabled && s.ipConfirmed
                    ? s.ip : null;
            r.sessionExpireTime = r.sessionIp != null ? now + cfg.session.ipSession.ttlSeconds * 1000L : 0L;
            r.now = now;
            try {
                Records.Account created = st.register(r);
                out.accountId = created.id;
                out.newAccount = true;
                out.registerTrigger = RegistrationTrigger.SELF_REGISTER;
                out.registerSource = AuthSession.toSource(created.authSource);
                out.source = out.registerSource;
                if (autoLogin) {
                    out.code = ResultCode.OK;
                    out.method = AuthMethod.PASSWORD;
                } else {
                    out.code = ResultCode.OK;
                    out.method = null; // registered only, not authenticated
                }
                return out;
            } catch (StorageException e) {
                if (e.kind == StorageException.Kind.DUPLICATE) {
                    out.code = ResultCode.ERR_ALREADY_REGISTERED;
                } else if (e.kind == StorageException.Kind.IP_LIMIT) {
                    out.code = ResultCode.ERR_REGISTER_IP_LIMIT;
                } else {
                    throw e;
                }
                return out;
            }
        } catch (StorageException e) {
            logStorageError("register", e);
            out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
            return out;
        } catch (RuntimeException e) {
            LOG.error("UniLogin register task failed ({})", e.getClass().getSimpleName());
            out.code = ResultCode.ERR_INTERNAL;
            return out;
        } finally {
            if (pw != null) {
                Arrays.fill(pw, '\0');
            }
            Arrays.fill(passwordBytes, (byte) 0);
        }
    }

    private boolean acctExists(Records.Account a) {
        return a != null;
    }

    // ==================================================================
    // Applying AuthSubmit outcomes (main thread)
    // ==================================================================

    private void applySubmitOutcome(final AuthSession s, final int token, final int action, final long rid,
                                    final AuthOutcome out) {
        if (s.closed || sessions.get(s.uuid) != s || s.attemptToken != token || s.state != AuthState.AUTHENTICATING) {
            return;
        }
        s.bindAccount(out.accountId);
        s.inFlight = false;
        s.pendingRequestId = 0;
        long now = System.currentTimeMillis();
        if (out.code == ResultCode.OK) {
            if (out.newAccount) {
                auditRegister(s.name, s.uuid.toString(), out.registerSource == null ? "OFFLINE" : out.registerSource.name(),
                        s.ip, "self");
                fireRegister(s, out.registerSource == null ? AuthSource.OFFLINE : out.registerSource,
                        out.registerTrigger == null ? RegistrationTrigger.SELF_REGISTER : out.registerTrigger);
            }
            if (out.method != null) {
                finalizeSuccess(s, out.method, out.source == null ? s.authSource : out.source, action, rid,
                        out.method.wireValue());
                if (out.renamed) {
                    auditPremiumRename(s, out.oldName, s.name);
                }
                if (out.migrated) {
                    auditMigration(s, out.oldSource == null ? AuthSource.OFFLINE : out.oldSource, out.source);
                }
                // UX_STANDARD 2/3 follow-up (1.7.10 ruling c19aaa1/fab25615): GUI (AuthSubmit)
                // success gives the same single green chat confirmation as the chat-command
                // path. Only real success (out.code==OK && out.method!=null) reaches here, after
                // finalizeSuccess/audits; errors, kicks, bans, non-auto-login prompts, silent
                // GUI /logout, REAUTH action 0 and chat-command paths never pass through this call.
                String successKey = submitSuccessChatKey(action, out.newAccount);
                if (successKey != null) {
                    sendChat(s, successKey, prefixPh(s));
                }
            } else {
                // registered but not auto-logged-in
                s.state = AuthState.UNAUTHENTICATED;
                s.accountExists = true;
                s.form = Frames.FORM_LOGIN;
                s.remainingAttempts = config().auth.maxFailuresPerConnection;
                sendAuthResult(s, action, rid, ResultCode.OK, 0, 0, 0);
                rotateAndSendChallenge(s);
                sendChat(s, "unilogin.chat.register.successLoginRequired", null);
                if (s.uiMode == AuthSession.MODE_GUI && s.hello) {
                    clearTitle(s);
                    sendWire(s.uuid, Frames.toWire(new Frames.OpenGui(Frames.FORM_LOGIN,
                            (int) s.remainingSeconds(now), Frames.REASON_INITIAL)));
                }
            }
            return;
        }
        // failure paths
        AuthFailureReason reason = reasonFor(out.code, out.accountBanTriggered || out.ipBanTriggered);
        // update remaining attempts / failure events
        int remaining = s.remainingAttempts;
        if (out.code == ResultCode.ERR_INVALID_PASSWORD && !out.noCount) {
            remaining = Math.max(0, remaining - 1);
            s.remainingAttempts = remaining;
        }
        if (action == Frames.ACTION_REGISTER && registerFailureCounts(out.code)) {
            remaining = registerFailureRemaining(s.remainingAttempts, action, out.code);
            s.remainingAttempts = remaining;
        }
        if (out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || out.code == ResultCode.ERR_IP_TEMP_BANNED) {
            s.remainingAttempts = 0;
        }
        if (s.remainingAttempts == 0 && (out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED
                || out.code == ResultCode.ERR_IP_TEMP_BANNED)) {
            remaining = 0;
        }
        fireFailure(s, AuthMethod.PASSWORD, reason, out.failedAttempts,
                out.banRemaining > 0 ? out.banRemaining : 0);
        boolean registerExhausted = action == Frames.ACTION_REGISTER
                && registerFailureCounts(out.code) && s.remainingAttempts <= 0;
        switch (out.code) {
            case ERR_INVALID_PASSWORD: {
                if (s.remainingAttempts <= 0) {
                    s.state = AuthState.UNAUTHENTICATED;
                    sendAuthResult(s, action, rid, ResultCode.ERR_INVALID_PASSWORD, remaining, 0, 0, 0);
                    sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
                    kick(s.uuid, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
                } else {
                    finishRetryable(s, action, rid, ResultCode.ERR_INVALID_PASSWORD,
                            retryAfter(s, now), null, 0);
                }
                return;
            }
            case ERR_ACCOUNT_TEMP_BANNED: {
                finishTerminalFailure(s, action, rid, ResultCode.ERR_ACCOUNT_TEMP_BANNED,
                        AuthFailureReason.ACCOUNT_TEMP_BANNED, out.banRemaining, 0,
                        "unilogin.kick.accountTempBanned");
                return;
            }
            case ERR_IP_TEMP_BANNED: {
                finishTerminalFailure(s, action, rid, ResultCode.ERR_IP_TEMP_BANNED,
                        AuthFailureReason.IP_TEMP_BANNED, out.banRemaining, 0,
                        "unilogin.kick.ipTempBanned");
                return;
            }
            case ERR_IDENTITY_CONFLICT: {
                finishTerminalFailure(s, action, rid, ResultCode.ERR_IDENTITY_CONFLICT,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, 0, "unilogin.kick.identityConflict");
                return;
            }
            case ERR_REGISTER_DISABLED: {
                if (registerExhausted) {
                    finishRegisterExhausted(s, action, rid, out.code);
                    return;
                }
                finishRetryable(s, action, rid, ResultCode.ERR_REGISTER_DISABLED, 0, null, 0);
                return;
            }
            case ERR_ALREADY_REGISTERED: {
                s.form = Frames.FORM_LOGIN;
                if (registerExhausted) {
                    finishRegisterExhausted(s, action, rid, out.code);
                    return;
                }
                finishRetryable(s, action, rid, ResultCode.ERR_ALREADY_REGISTERED, 0, null, 0);
                return;
            }
            case ERR_NOT_REGISTERED: {
                s.form = Frames.FORM_REGISTER;
                finishRetryable(s, action, rid, ResultCode.ERR_NOT_REGISTERED, 0, null, 0);
                return;
            }
            case ERR_STORAGE_UNAVAILABLE:
            case ERR_INTERNAL: {
                fireFailure(s, AuthMethod.PASSWORD, reason, 0, 0);
                finishRetryable(s, action, rid, out.code, 1000, null, 0);
                return;
            }
            default: {
                // policy failures (4..8), register IP limit, username mismatch ...
                if (registerExhausted) {
                    finishRegisterExhausted(s, action, rid, out.code);
                    return;
                }
                finishRetryable(s, action, rid, out.code, 0, null, 0);
            }
        }
    }

    /**
     * Confirmation message key for a successful GUI (AuthSubmit) registration/login,
     * mirroring the chat-command feedback: login -> login.success; new account ->
     * register.success; first-time password bind on an existing premium account ->
     * bindpassword.success. All values are single green lines with {prefix}.
     *
     * <p>Returns {@code null} for any other action (e.g. REAUTH action 0 or non-submit
     * paths), so those can never emit a success confirmation by accident.</p>
     */
    static String submitSuccessChatKey(final int action, final boolean newAccount) {
        if (action == Frames.ACTION_REGISTER) {
            return newAccount ? "unilogin.chat.register.success" : "unilogin.chat.bindpassword.success";
        }
        if (action == Frames.ACTION_LOGIN) {
            return "unilogin.chat.login.success";
        }
        return null;
    }

    private int retryAfter(AuthSession s, long now) {
        long min = config().protocol.minSubmitIntervalMs;
        if (min <= 0 || s.lastAcceptedAt <= 0) {
            return 0;
        }
        long rem = s.lastAcceptedAt + min - now;
        return rem <= 0 ? 0 : clampRetry(rem);
    }

    private void finalizeSuccess(final AuthSession s, final AuthMethod method, final AuthSource source,
                                 final int action, final long rid, final int wireMethod) {
        if (s.closed || sessions.get(s.uuid) != s) {
            return;
        }
        s.state = AuthState.AUTHENTICATED;
        s.inFlight = false;
        s.authSource = source == null ? AuthSource.UNKNOWN : source;
        s.pendingRequestId = 0;
        s.remainingAttempts = 0xFF;
        s.nonces.clear();
        s.nonceLedgerCurrent = null;
        s.keyPair = null;
        s.guiOpen = false;
        clearTitle(s);
        restoreVitals(onlinePlayer(s.uuid), s);
        long now = System.currentTimeMillis();
        if (action != 0) {
            sendAuthResult(s, action, rid, ResultCode.OK, 0, 0, wireMethod);
        } else if (s.hello) {
            sendAuthResult(s.uuid, 0, 0L, ResultCode.OK, 0xFF, 0, 0, wireMethod);
        }
        fireSuccess(s, method, s.authSource);
        // Retrofit 2026-12-25: authentication lifts the locked metadata privacy filter.
        // Re-send PlayerList (all online), Teams, Scoreboard objectives/scores/display slots
        // that the locked-phase filter hid; Tab header/footer stays empty (no server state).
        restoreHiddenMetadata(s);
        if (action == 0) {
            // non-AuthSubmit paths (chat command / auto / force): chat feedback handled by caller
        } else {
            // AuthSubmit success confirmation is sent by applySubmitOutcome after audits.
        }
    }

    private void timeoutKick(AuthSession s) {
        long now = System.currentTimeMillis();
        long banMs = 0;
        fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.TIMEOUT, 0, banMs);
        if (s.hello) {
            sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_IDLE_TIMEOUT, 0)));
        }
        kick(s.uuid, "ERR_IDLE_TIMEOUT", "unilogin.kick.timeout", 0);
    }

    // ==================================================================
    // Tick: protection + timers
    // ==================================================================

    private void tickLocked(EntityPlayerMP p, AuthSession s, long now) {
        if (!s.lockedTickEligible()) {
            return; // precheck pending: authDeadline/grace fields are not initialised yet
        }
        UniLoginConfig cfg = config();
        // 1. timeout (hard)
        if (now >= s.authDeadline) {
            timeoutKick(s);
            return;
        }
        // 2. challenge TTL rotation (only when no in-flight task)
        if (!s.inFlight && s.keyPair != null && s.nonceLedgerCurrent != null && now >= s.challengeExpiresAt
                && now < s.authDeadline) {
            sendChallenge(s);
        }
        // 3. grace period -> no-client chat fallback
        if (!s.hello && !s.clientCompatible && s.uiMode == AuthSession.MODE_UNKNOWN
                && now >= s.graceDeadline && s.keyPair != null) {
            s.uiMode = AuthSession.MODE_CHAT;
            if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                sendForcedChatGuide(s, cfg);
                scheduleReminders(s, now);
            } else {
                sendGuide(s, null, "unilogin.chat.guide.chatMode");
                scheduleReminders(s, now);
            }
        }
        // 4. chat reminder / persistent native title + per-second countdown (UX_STANDARD 3)
        if (s.uiMode == AuthSession.MODE_CHAT && s.state == AuthState.UNAUTHENTICATED) {
            if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                boolean titleOn = LoginModePolicy.chatTitleOn(cfg.ui.loginMode, cfg.ui.chatLogin.showTitle);
                boolean chatOn = LoginModePolicy.chatChatOn(cfg.ui.loginMode, cfg.ui.chatLogin.showChat);
                int interval = cfg.protocol.chatReminderIntervalSeconds;
                s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode,
                        cfg.ui.chatLogin.showTitle, cfg.ui.chatLogin.showChat, interval);
                if (titleOn) {
                    if (!s.titleShown) {
                        sendTitleHint(s);
                    } else if (now >= s.reminderNextAt) {
                        refreshReminderActionbar(s);
                    }
                } else if (s.titleShown) {
                    clearTitle(s);
                }
                if (chatOn && interval > 0 && !s.inFlight
                        && s.chatLoginNextAt > 0 && now >= s.chatLoginNextAt) {
                    sendReminder(s, now);
                    s.chatLoginNextAt = now + interval * 1000L;
                }
            } else if (persistentTitleEnabled(cfg)) {
                if (!s.titleShown) {
                    sendTitleHint(s);
                } else if (now >= s.reminderNextAt) {
                    refreshReminderActionbar(s);
                }
            } else if (!s.inFlight && now >= s.reminderNextAt
                    && cfg.protocol.chatReminderIntervalSeconds > 0) {
                sendReminder(s, now);
                s.reminderNextAt = now + cfg.protocol.chatReminderIntervalSeconds * 1000L;
            }
        }
        // 5. protection enforcement (defence in depth on top of packet/event blocking)
        enforceProtection(p, s, cfg);
    }

    /**
     * Safe feet Y for an anchor: scan downward from the player's current feet position for a
     * solid full block with two free blocks above it, and return that ground top (blockY + 1).
     * If no ground is found within 64 blocks (or the chunk is not loaded) fall back to the
     * current Y — never drop a player into the void or teleport them absurdly far.
     *
     * <p>P1 regression (real 1.7.10 client, same pattern in 1.9.4 lockdown): an authenticated
     * player knocked into the air who runs {@code /logout} used to anchor at the mid-air
     * {@code posY}. The server then kept the player suspended there with {@code onGround=true}
     * and zero motion while the client saw only air and kept reporting air / falling, so
     * vanilla's "floating too long" check kicked the freshly locked player after ~8 seconds.
     * Anchoring on the ground below removes the mismatch while preserving the normal
     * on-ground logout semantics (when already standing on ground, the scan returns the
     * unchanged feet Y).</p>
     */
    private static double safeAnchorY(EntityPlayerMP p, double currentY) {
        try {
            if (p == null || p.worldObj == null) {
                return currentY;
            }
            int fx = (int) Math.floor(p.posX);
            int fz = (int) Math.floor(p.posZ);
            int startY = (int) Math.floor(currentY);
            int minY = Math.max(1, startY - 64);
            for (int y = startY; y >= minY; y--) {
                net.minecraft.util.math.BlockPos feetPos = new net.minecraft.util.math.BlockPos(fx, y, fz);
                if (!p.worldObj.isBlockLoaded(feetPos)) {
                    return currentY;
                }
                net.minecraft.util.math.BlockPos belowPos = new net.minecraft.util.math.BlockPos(fx, y - 1, fz);
                net.minecraft.util.math.BlockPos headPos = new net.minecraft.util.math.BlockPos(fx, y + 1, fz);
                net.minecraft.block.state.IBlockState below = p.worldObj.getBlockState(belowPos);
                net.minecraft.block.Block under = below.getBlock();
                if (under == null || !under.getMaterial(below).isSolid() || !under.isFullBlock(below)) {
                    continue;
                }
                net.minecraft.block.state.IBlockState feet = p.worldObj.getBlockState(feetPos);
                net.minecraft.block.state.IBlockState head = p.worldObj.getBlockState(headPos);
                boolean feetFree = feet.getBlock() != null
                        && !feet.getBlock().getMaterial(feet).isSolid();
                boolean headFree = head.getBlock() != null
                        && !head.getBlock().getMaterial(head).isSolid();
                if (feetFree && headFree) {
                    LOG.info("UniLogin: anchor ground scan posY={} -> feet Y={} at ({},{})", currentY, y, fx, fz);
                    return (double) y;
                }
            }
        } catch (Throwable tt) {
            LOG.warn("UniLogin: anchor ground scan failed ({}), keeping posY={}", tt.getClass().getSimpleName(), currentY);
        }
        LOG.info("UniLogin: anchor ground scan fallback keeps mid/current posY={}", currentY);
        return currentY;
    }

    // Cached reflection handles for floatingTickCount / vehicleFloatingTickCount (M-08) and vitals (M-01).
    private static volatile boolean reflectionInit;
    private static java.lang.reflect.Field fieldFloatTicks;
    private static java.lang.reflect.Field fieldVehicleFloatTicks;
    private static java.lang.reflect.Field fieldEntityFire;
    private static java.lang.reflect.Field fieldFoodLevel;
    private static java.lang.reflect.Field fieldFoodSaturation;
    private static java.lang.reflect.Field fieldFoodExhaustion;
    private static java.lang.reflect.Field fieldFoodTimer;

    private static java.lang.reflect.Field findField(Class<?> cls, Class<?> expectedType, String... names) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (String n : names) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField(n);
                    if (f.getType() == expectedType) {
                        f.setAccessible(true);
                        return f;
                    }
                } catch (Throwable ignored) {
                    // try next candidate
                }
            }
        }
        return null;
    }

    private static void ensureReflectionFields() {
        if (reflectionInit) {
            return;
        }
        synchronized (UniLoginRuntime.class) {
            if (reflectionInit) {
                return;
            }
            fieldFloatTicks = findField(net.minecraft.network.NetHandlerPlayServer.class, int.class,
                    "field_147365_f", "floatingTickCount");
            fieldVehicleFloatTicks = findField(net.minecraft.network.NetHandlerPlayServer.class, int.class,
                    "field_184346_E", "field_184345_D", "vehicleFloatingTickCount");
            fieldEntityFire = findField(net.minecraft.entity.Entity.class, int.class,
                    "field_70151_c", "fire");
            fieldFoodLevel = findField(net.minecraft.util.FoodStats.class, int.class,
                    "field_75127_a", "foodLevel");
            fieldFoodSaturation = findField(net.minecraft.util.FoodStats.class, float.class,
                    "field_75125_b", "foodSaturationLevel");
            fieldFoodExhaustion = findField(net.minecraft.util.FoodStats.class, float.class,
                    "field_75126_c", "foodExhaustionLevel");
            fieldFoodTimer = findField(net.minecraft.util.FoodStats.class, int.class,
                    "field_75123_d", "foodTimer");
            reflectionInit = true;
        }
    }

    private static int readFireTicks(EntityPlayerMP p) {
        ensureReflectionFields();
        if (fieldEntityFire != null) {
            try {
                return fieldEntityFire.getInt(p);
            } catch (Throwable ignored) {
                // fallback
            }
        }
        return p.isBurning() ? 20 : 0;
    }

    private static void writeFireTicks(EntityPlayerMP p, int ticks) {
        ensureReflectionFields();
        if (fieldEntityFire != null) {
            try {
                fieldEntityFire.setInt(p, Math.max(0, ticks));
                return;
            } catch (Throwable ignored) {
                // fallback
            }
        }
        try {
            if (ticks <= 0) {
                p.extinguish();
            } else {
                p.setFire(Math.max(1, (ticks + 19) / 20));
            }
        } catch (Throwable ignored) {
            // ignored
        }
    }

    private static void writeFoodStats(EntityPlayerMP p, int foodLevel, float saturation) {
        ensureReflectionFields();
        net.minecraft.util.FoodStats fs = p.getFoodStats();
        if (fs == null) {
            return;
        }
        try {
            if (fieldFoodLevel != null) {
                fieldFoodLevel.setInt(fs, foodLevel);
            }
            if (fieldFoodSaturation != null) {
                fieldFoodSaturation.setFloat(fs, saturation);
            }
            if (fieldFoodExhaustion != null) {
                fieldFoodExhaustion.setFloat(fs, 0.0f);
            }
            if (fieldFoodTimer != null) {
                fieldFoodTimer.setInt(fs, 0);
            }
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static void resetFloatingTicks(EntityPlayerMP p) {
        ensureReflectionFields();
        if (p == null || p.connection == null) {
            return;
        }
        if (fieldFloatTicks != null) {
            try {
                fieldFloatTicks.setInt(p.connection, 0);
            } catch (Throwable ignored) {
                // best effort
            }
        }
        if (fieldVehicleFloatTicks != null) {
            try {
                fieldVehicleFloatTicks.setInt(p.connection, 0);
            } catch (Throwable ignored) {
                // best effort
            }
        }
    }

    private static void snapshotVitalsIfNeeded(EntityPlayerMP p, AuthSession s) {
        if (p == null || s == null || s.vitalsSnapshotted) {
            return;
        }
        s.vitalsSnapshotted = true;
        s.snapHealth = p.getHealth();
        net.minecraft.util.FoodStats fs = p.getFoodStats();
        s.snapFoodLevel = fs != null ? fs.getFoodLevel() : 20;
        s.snapSaturation = fs != null ? fs.getSaturationLevel() : 5.0f;
        s.snapAir = p.getAir();
        s.snapFireTicks = Math.max(0, readFireTicks(p));
    }

    private void restoreVitals(EntityPlayerMP p, AuthSession s) {
        if (p == null || s == null || !s.vitalsSnapshotted) {
            return;
        }
        s.vitalsSnapshotted = false;
        try {
            applyLockedVitals(p, s, config().protection, true);
        } catch (RuntimeException ignored) {
            // Disconnect must still complete if another mod has already torn down the player.
        }
    }

    private static void applyLockedVitals(EntityPlayerMP p, AuthSession s,
                                          UniLoginConfig.Protection protection, boolean restoring) {
        if (protection.damageImmunity) {
            writeFireTicks(p, restoring ? s.snapFireTicks : 0);
            if (!restoring) {
                p.hurtTime = 0;
                p.deathTime = 0;
            }
            float hp = Math.min(s.snapHealth, p.getMaxHealth());
            if (hp > 0f && p.getHealth() != hp) {
                p.setHealth(hp);
            }
        }
        if (protection.hungerLock) {
            writeFoodStats(p, s.snapFoodLevel, s.snapSaturation);
        }
        if (protection.oxygenLock && p.getAir() != s.snapAir) {
            p.setAir(s.snapAir);
        }
    }

    private void enforceProtection(EntityPlayerMP p, AuthSession s, UniLoginConfig cfg) {
        if (p.getRidingEntity() != null) {
            try {
                p.dismountRidingEntity();
            } catch (RuntimeException ignored) {
                // best-effort; anchor pull-back below still applies
            }
        }
        snapshotVitalsIfNeeded(p, s);
        if (!s.anchored) {
            s.anchored = true;
            s.anchorX = p.posX;
            double groundedY = safeAnchorY(p, p.posY);
            if (groundedY >= p.posY - 0.05 && s.anchorY > 1.0 && s.anchorY < p.posY - 0.05
                    && Math.abs(p.posX - s.anchorX) < 0.05 && Math.abs(p.posZ - s.anchorZ) < 0.05) {
                groundedY = s.anchorY;
            }
            s.anchorY = groundedY;
            s.anchorZ = p.posZ;
            s.anchorDim = p.dimension;
            s.anchorYaw = p.rotationYaw;
            s.anchorPitch = p.rotationPitch;
        }
        double dx = p.posX - s.anchorX;
        double dy = p.posY - s.anchorY;
        double dz = p.posZ - s.anchorZ;
        if (p.dimension != s.anchorDim || Math.abs(dx) > 0.05 || Math.abs(dy) > 0.05 || Math.abs(dz) > 0.05) {
            if (p.dimension != s.anchorDim) {
                p.changeDimension(s.anchorDim);
            }
            p.connection.setPlayerLocation(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
        }
        p.motionX = 0;
        p.motionY = 0;
        p.motionZ = 0;
        p.fallDistance = 0f;
        p.onGround = true;
        resetFloatingTicks(p);
        applyLockedVitals(p, s, cfg.protection, false);
        if (p.isHandActive()) {
            p.resetActiveHand();
        }
        if (p.openContainer != null && p.openContainer != p.inventoryContainer) {
            try {
                p.closeScreen();
            } catch (RuntimeException ignored) {
                // ignored
            }
        }
    }

    private void sendReminder(AuthSession s, long now) {
        UniLoginConfig cfg = config();
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            sendForcedChatReminder(s, cfg, now);
            return;
        }
        long secs = Math.max(0, (s.authDeadline - now + 999) / 1000);
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("seconds", Long.toString(secs));
        ph.put("prefix", i18n.raw(s.locale, "unilogin.chat.prefix"));
        ph.put("guiButton", s.hello ? i18n.rawButton(s.locale) : "");
        String key = s.form == Frames.FORM_REGISTER ? "unilogin.chat.guide.reminderRegister"
                : "unilogin.chat.guide.reminder";
        sendChat(s, key, ph);
    }

    private void sendForcedChatReminder(AuthSession s, UniLoginConfig cfg, long now) {
        if (!cfg.ui.chatLogin.showChat) {
            return;
        }
        String custom = cfg.ui.chatLogin.chatText;
        if (custom != null && !custom.isEmpty()) {
            int attempts = ReminderStyle.actionbarAttempts(s.remainingAttempts);
            String rendered = LoginModePolicy.renderChatText(custom, s.name,
                    ReminderStyle.remainingSeconds(s.authDeadline, now), attempts,
                    cfg.security.password.minLength, cfg.security.password.maxLength);
            sendLiteralChat(s, rendered);
            return;
        }
        long secs = Math.max(0, (s.authDeadline - now + 999) / 1000);
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("seconds", Long.toString(secs));
        ph.put("prefix", i18n.raw(effectiveLocale(s), "unilogin.chat.prefix"));
        ph.put("guiButton", "");
        String key = s.form == Frames.FORM_REGISTER ? "unilogin.chat.guide.reminderRegister"
                : "unilogin.chat.guide.reminder";
        sendChat(s, key, ph);
    }

    /** Sends a trusted literal chat line (custom chatText/serverAnnouncement): prefix + & codes. */
    private void sendLiteralChat(AuthSession s, String text) {
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null) {
            return;
        }
        final ITextComponent component = toComponent(i18n.renderLiteralChat(effectiveLocale(s), text));
        try {
            runOwnChatOnEventLoop(p, new Runnable() {
                @Override
                public void run() {
                    p.addChatMessage(component);
                }
            });
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send chat message ({})", e.getClass().getSimpleName());
        }
    }

    /** Forced-CHAT chat channel: showChat/serverAnnouncement/chatText, no automatic GUI button. */
    private void sendForcedChatGuide(AuthSession s, UniLoginConfig cfg) {
        if (!cfg.ui.chatLogin.showChat) {
            return;
        }
        if (!s.chatAnnouncementSent) {
            s.chatAnnouncementSent = true;
            String ann = cfg.language.serverAnnouncement;
            if (ann != null && !ann.isEmpty()) {
                sendLiteralChat(s, LoginModePolicy.renderTitleText(ann, s.name));
            }
        }
        String custom = cfg.ui.chatLogin.chatText;
        if (custom != null && !custom.isEmpty()) {
            int attempts = ReminderStyle.actionbarAttempts(s.remainingAttempts);
            String rendered = LoginModePolicy.renderChatText(custom, s.name,
                    ReminderStyle.remainingSeconds(s.authDeadline, System.currentTimeMillis()), attempts,
                    cfg.security.password.minLength, cfg.security.password.maxLength);
            sendLiteralChat(s, rendered);
            return;
        }
        Map<String, String> ph = prefixPh(s);
        // Forced CHAT disables the GUI: never offer the clickable [Window login] button.
        ph.put("guiButton", "");
        String key = s.form == Frames.FORM_REGISTER ? "unilogin.chat.guide.register"
                : "unilogin.chat.guide.login";
        sendChat(s, key, ph);
    }
    private void sendGuide(AuthSession s, String mismatchKey, String guideKey) {
        if (mismatchKey != null) {
            Map<String, String> m = new HashMap<String, String>();
            m.put("clientVersion", Integer.toString(Frames.PROTOCOL_VERSION));
            m.put("serverVersion", Integer.toString(Frames.PROTOCOL_VERSION));
            sendChat(s, mismatchKey, m);
        }
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("prefix", i18n.raw(s.locale, "unilogin.chat.prefix"));
        ph.put("guiButton", s.hello ? i18n.rawButton(s.locale) : "");
        if (s.form == Frames.FORM_REGISTER) {
            // UX_STANDARD 3: unregistered chat players only get the /register hint (never /login).
            sendChat(s, "unilogin.chat.guide.register", ph);
        } else {
            sendChat(s, "unilogin.chat.guide.login", ph);
        }
    }

    /**
     * UX_STANDARD 3 native title mode for 1.8.9: {@code SPacketTitle} packets are sent by
     * the server to every CHAT-mode unauthenticated player (modded or pure vanilla) - no
     * custom client overlay and no extra protocol frame is needed. The big title
     * {@code [ Register ]} / {@code [ Login ]} uses coloured brackets plus a per-character
     * teal-cyan-blue-violet palette gradient (bold); the subtitle is the multi-coloured
     * command hint with the remaining seconds. Refreshes re-send only SUBTITLE (no fade
     * reset), so the title stays visible until cleared.
     */
    private boolean persistentTitleEnabled(UniLoginConfig cfg) {
        return ReminderStyle.persistentTitleEnabled(cfg.protocol.chatReminderDisplay,
                cfg.protocol.chatReminderIntervalSeconds);
    }

    /** Schedule periodic reminders for a CHAT-mode session: persistent title (1s refresh) or chat interval. */
    /** Effective title channel: forced CHAT ignores chatReminderDisplay/interval. */
    private boolean titleChannelsEnabled(AuthSession s, UniLoginConfig cfg) {
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            return cfg.ui.chatLogin.showTitle;
        }
        return persistentTitleEnabled(cfg);
    }

    /** Schedule periodic reminders for a CHAT-mode session: persistent title (1s refresh) or chat interval. */
    private void scheduleReminders(AuthSession s, long now) {
        UniLoginConfig cfg = config();
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            boolean titleOn = LoginModePolicy.chatTitleOn(cfg.ui.loginMode, cfg.ui.chatLogin.showTitle);
            boolean chatOn = LoginModePolicy.chatChatOn(cfg.ui.loginMode, cfg.ui.chatLogin.showChat);
            int interval = cfg.protocol.chatReminderIntervalSeconds;
            s.chatLoginNextAt = (chatOn && interval > 0) ? now + interval * 1000L : 0L;
            s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode,
                    cfg.ui.chatLogin.showTitle, cfg.ui.chatLogin.showChat, interval);
            if (titleOn) {
                sendTitleHint(s);
            } else {
                clearTitle(s);
                s.reminderNextAt = 0L;
            }
            return;
        }
        s.reminderNextAt = now + Math.max(1, cfg.protocol.chatReminderIntervalSeconds) * 1000L;
        if (persistentTitleEnabled(cfg)) {
            sendTitleHint(s);
        }
    }
    private TextComponentString styledReminderText(String text, String colorName, boolean bold) {
        TextComponentString t = new TextComponentString(text);
        Style st = new Style();
        if (colorName != null) {
            TextFormatting f = colorOf(colorName);
            if (f != null) {
                st.setColor(f);
            }
        }
        if (bold) {
            st.setBold(Boolean.TRUE);
        }
        t.setStyle(st);
        return t;
    }

    /** Big persistent title: one gold (#FFAA00) bold "[ Register ]" / "[ Login ]" line, no gradient. */
    private ITextComponent reminderTitleComponent(AuthSession s) {
        UniLoginConfig cfg = config();
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)
                && cfg.ui.chatLogin.titleText != null && !cfg.ui.chatLogin.titleText.isEmpty()) {
            String custom = LoginModePolicy.renderTitleText(cfg.ui.chatLogin.titleText, s.name);
            if (custom.indexOf('&') < 0 && custom.indexOf((char) 0xA7) < 0) {
                custom = "&6&l" + custom;
            }
            return toComponent(i18n.renderLiteral(effectiveLocale(s), custom));
        }
        boolean register = s.form == Frames.FORM_REGISTER;
        String locale = effectiveLocale(s);
        String key = register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login";
        String word = I18n.stripFormatting(i18n.plain(locale, key, Collections.<String, String>emptyMap())).trim();
        if (word.isEmpty()) {
            word = register ? "Register" : "Login";
        }
        return styledReminderText("[ " + word + " ]", ReminderStyle.TITLE_COLOR_NAME, true);
    }

    /**
     * Command-only subtitle (UX_STANDARD 2026-12-25): {@code /register <password> <confirm>}
     * or {@code /login <password>}; remaining seconds and attempts moved to the action bar.
     */
    private ITextComponent reminderSubtitleComponent(AuthSession s) {
        boolean register = s.form == Frames.FORM_REGISTER;
        String key = register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login";
        return toComponent(i18n.render(effectiveLocale(s), key, Collections.<String, String>emptyMap()));
    }

    /**
     * Action bar (vanilla 1.8.9: {@code SPacketChat(component, (byte) 2)} rendered above the
     * hotbar - SPacketTitle has no ACTIONBAR type in 1.8.9): grey labels, gold bold numbers,
     * dark-grey separator, real remaining seconds and real remainingAttempts. Shown for both
     * Register and Login while the session is locked in CHAT title mode.
     */
    private ITextComponent reminderActionbarComponent(AuthSession s, long now) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("seconds", Integer.toString(ReminderStyle.remainingSeconds(s.authDeadline, now)));
        ph.put("attempts", Integer.toString(ReminderStyle.actionbarAttempts(s.remainingAttempts)));
        return toComponent(i18n.render(effectiveLocale(s), "unilogin.reminder.actionbar", ph));
    }

    /** Send one action bar update (main thread); safe no-op outside CHAT title mode. */
    private void sendActionbar(AuthSession s, long now) {
        if (s == null || s.closed || !s.titleShown || s.state != AuthState.UNAUTHENTICATED
                || s.uiMode != AuthSession.MODE_CHAT || !titleChannelsEnabled(s, config())) {
            return;
        }
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null || p.connection == null) {
            return;
        }
        try {
            p.connection.sendPacket(new SPacketChat(reminderActionbarComponent(s, now), (byte) 2));
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send actionbar reminder ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Re-send the full reminder trio (TITLE + SUBTITLE + action bar) in the current locale
     * without touching authDeadline/attempts, without re-sending TIMES and without sending any
     * chat guide. Used by the late ClientSettings/locale refresh.
     */
    private void resendReminderTrio(AuthSession s, long now) {
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null || p.connection == null) {
            return;
        }
        try {
            p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.TITLE,
                    reminderTitleComponent(s)));
            p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.SUBTITLE,
                    reminderSubtitleComponent(s)));
            p.connection.sendPacket(new SPacketChat(reminderActionbarComponent(s, now), (byte) 2));
            s.titleForm = s.form;
            s.reminderNextAt = now + ReminderStyle.SUBTITLE_REFRESH_MS;
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to resend reminder trio ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Start/resume the persistent native title: TIMES(0, huge stay, 0) + TITLE + SUBTITLE.
     * Called on joining CHAT mode, switching GUI-&gt;CHAT, /logout in CHAT mode, protocol
     * fallback, config reload and as a tick self-heal. Never applies to GUI, authenticated
     * or exempt sessions, display=chat, or interval=0.
     */
    private void sendTitleHint(AuthSession s) {
        UniLoginConfig cfg = config();
        if (s == null || s.closed || s.state != AuthState.UNAUTHENTICATED
                || s.uiMode != AuthSession.MODE_CHAT || !titleChannelsEnabled(s, cfg)) {
            return;
        }
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null || p.connection == null) {
            return;
        }
        long now = System.currentTimeMillis();
        try {
            p.connection.sendPacket(new SPacketTitle(ReminderStyle.TITLE_FADE_IN_TICKS,
                    ReminderStyle.TITLE_STAY_TICKS, ReminderStyle.TITLE_FADE_OUT_TICKS));
            p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.TITLE,
                    reminderTitleComponent(s)));
            p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.SUBTITLE,
                    reminderSubtitleComponent(s)));
            p.connection.sendPacket(new SPacketChat(reminderActionbarComponent(s, now), (byte) 2));
            s.titleShown = true;
            s.titleForm = s.form;
            s.reminderNextAt = now + ReminderStyle.SUBTITLE_REFRESH_MS;
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send title reminder ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Per-second refresh: only the action bar is re-sent (title stays persistent; subtitle is
     * command-only and does not change every second). If the form changed (Register -&gt; Login)
     * the big title + command subtitle are rebuilt once.
     */
    private void refreshReminderActionbar(AuthSession s) {
        if (s == null || s.closed || !s.titleShown || s.state != AuthState.UNAUTHENTICATED
                || s.uiMode != AuthSession.MODE_CHAT) {
            return;
        }
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null || p.connection == null) {
            return;
        }
        long now = System.currentTimeMillis();
        try {
            if (s.titleForm != s.form) {
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.TITLE,
                        reminderTitleComponent(s)));
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.SUBTITLE,
                        reminderSubtitleComponent(s)));
                s.titleForm = s.form;
            }
            p.connection.sendPacket(new SPacketChat(reminderActionbarComponent(s, now), (byte) 2));
            s.reminderNextAt = now + ReminderStyle.SUBTITLE_REFRESH_MS;
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to refresh actionbar reminder ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Clear title+subtitle AND the action bar on auth success, GUI open, switch to GUI,
     * interval=0/display=chat reload, kick, logout-to-GUI. 1.8.9 has no ClearTitles packet for
     * the S02 action bar, so an empty action bar is sent explicitly right after CLEAR.
     */
    private void clearTitle(AuthSession s) {
        if (s == null || !s.titleShown) {
            return;
        }
        s.titleShown = false;
        s.titleForm = -1;
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p != null && p.connection != null) {
            try {
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.CLEAR, null));
                p.connection.sendPacket(new SPacketChat(new TextComponentString(""), (byte) 2));
            } catch (RuntimeException e) {
                LOG.warn("UniLogin: failed to clear title/actionbar ({})", e.getClass().getSimpleName());
            }
        }
    }

    // ==================================================================
    // Locked-player metadata privacy (retrofit 2026-12-25)
    // ==================================================================

    /** Snapshot of online players (main thread / safe for iteration). */
    private static List<EntityPlayerMP> onlinePlayersSnapshot() {
        List<EntityPlayerMP> out = new ArrayList<EntityPlayerMP>();
        try {
            MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
            if (server == null) {
                return out;
            }
            List list = playerList(server);
            for (int i = 0; i < list.size(); i++) {
                Object o = list.get(i);
                if (o instanceof EntityPlayerMP) {
                    out.add((EntityPlayerMP) o);
                }
            }
        } catch (RuntimeException ignored) {
            // best-effort snapshot
        }
        return out;
    }

    private static Scoreboard scoreboardOf(EntityPlayerMP p) {
        try {
            return p != null && p.worldObj != null ? p.worldObj.getScoreboard() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 1.8.9 SPacketPlayerListHeaderFooter only initialises the header in its one-arg
     * constructor (the footer field stays null and would NPE in writePacketData); set both
     * ITextComponent fields to an empty literal. Fields are resolved by type (name-agnostic,
     * works after reobf).
     */
    private static SPacketPlayerListHeaderFooter emptyTabListPacket() {
        SPacketPlayerListHeaderFooter pkt = new SPacketPlayerListHeaderFooter(new TextComponentString(""));
        try {
            for (java.lang.reflect.Field f : SPacketPlayerListHeaderFooter.class.getDeclaredFields()) {
                if (ITextComponent.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    f.set(pkt, new TextComponentString(""));
                }
            }
        } catch (Throwable ignored) {
            // header is already empty; footer never set -> sending may fail and is caught by caller
        }
        return pkt;
    }

    /**
     * Locked-phase metadata privacy, initial lock (join) and /logout relock: actively remove
     * every other player from Tab (keep self), clear Tab header/footer, remove all teams,
     * remove every score + objective and clear all 3 display slots. Server-side scoreboard
     * state (and the players' own state) is never modified; the packets go through inside
     * {@link OutboundGuard#runWithMetaBypass} so the locked outbound filter lets the clear
     * packets pass. 1.8.9 has no BossBar API (N/A). While locked the outbound guard keeps
     * dropping any new PlayerList(other)/Team/Scoreboard/header-footer packet.
     */
    // ------------------------------------------------------------------ 1.9.4 BossBar tracking

    @Override
    public void onBossBar(UUID uuid, SPacketUpdateBossInfo packet, boolean dropped) {
        if (uuid == null || packet == null || OutboundGuard.isMetaBypass()) {
            return;
        }
        try {
            AuthSession s = sessions.get(uuid);
            // 1.9.4 dedicated-server runtime jar omits the client-only getters
            // getOperation()/getUniqueId() (NoSuchMethodError: func_186902_b); read the
            // well-known packet fields by type instead (name-agnostic after reobf).
            Object opObj = fieldOfType(packet, SPacketUpdateBossInfo.Operation.class);
            Object barObj = fieldOfType(packet, UUID.class);
            SPacketUpdateBossInfo.Operation op = opObj instanceof SPacketUpdateBossInfo.Operation
                    ? (SPacketUpdateBossInfo.Operation) opObj : null;
            UUID barId = barObj instanceof UUID ? (UUID) barObj : null;
            if (s == null || s.closed) {
                bossBars.remove(uuid);
                return;
            }
            if (barId == null || op == null) {
                return;
            }
            if (op == SPacketUpdateBossInfo.Operation.ADD) {
                Map<UUID, SPacketUpdateBossInfo> map = bossBars.get(uuid);
                if (map == null) {
                    Map<UUID, SPacketUpdateBossInfo> fresh = Collections.synchronizedMap(
                            new java.util.LinkedHashMap<UUID, SPacketUpdateBossInfo>());
                    Map<UUID, SPacketUpdateBossInfo> prev = bossBars.putIfAbsent(uuid, fresh);
                    map = prev != null ? prev : fresh;
                }
                map.put(barId, packet);
            } else if (op == SPacketUpdateBossInfo.Operation.REMOVE) {
                Map<UUID, SPacketUpdateBossInfo> map = bossBars.get(uuid);
                if (map != null) {
                    map.remove(barId);
                }
            }
        } catch (Throwable tt) {
            LOG.warn("UniLogin: bossbar observation error ({})", tt.getClass().getSimpleName());
        }
    }

    private static Object fieldOfType(Object owner, Class<?> wanted) {
        if (owner == null || wanted == null) {
            return null;
        }
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (wanted.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        return f.get(owner);
                    } catch (Throwable ignored) {
                        // try next field
                    }
                }
            }
        }
        return null;
    }
    private List<SPacketUpdateBossInfo> bossBarAddPackets(UUID uuid) {
        Map<UUID, SPacketUpdateBossInfo> map = bossBars.get(uuid);
        if (map == null) {
            return Collections.emptyList();
        }
        synchronized (map) {
            return new ArrayList<SPacketUpdateBossInfo>(map.values());
        }
    }

    private List<SPacketUpdateBossInfo> bossBarRemovePackets(UUID uuid) {
        Map<UUID, SPacketUpdateBossInfo> map = bossBars.get(uuid);
        if (map == null) {
            return Collections.emptyList();
        }
        List<SPacketUpdateBossInfo> out = new ArrayList<SPacketUpdateBossInfo>();
        synchronized (map) {
            for (UUID barId : map.keySet()) {
                SPacketUpdateBossInfo pkt = bossBarRemovePacket(barId);
                if (pkt != null) {
                    out.add(pkt);
                }
            }
        }
        return out;
    }

    /**
     * Builds SPacketUpdateBossInfo(REMOVE) for a bar UUID known from an earlier ADD snapshot.
     * The constructor only needs a BossInfo for its UUID (a dummy BossInfoServer is used) and
     * the private uniqueId field is then overwritten reflectively - field names are
     * mapping-dependent, so it is located by type (UUID), which works after reobf.
     */
    private static SPacketUpdateBossInfo bossBarRemovePacket(UUID barId) {
        try {
            net.minecraft.world.BossInfo dummy = new net.minecraft.world.BossInfoServer(
                    new TextComponentString(""), net.minecraft.world.BossInfo.Color.PURPLE,
                    net.minecraft.world.BossInfo.Overlay.PROGRESS);
            SPacketUpdateBossInfo pkt = new SPacketUpdateBossInfo(
                    SPacketUpdateBossInfo.Operation.REMOVE, dummy);
            for (java.lang.reflect.Field f : SPacketUpdateBossInfo.class.getDeclaredFields()) {
                if (f.getType() == UUID.class) {
                    f.setAccessible(true);
                    f.set(pkt, barId);
                    return pkt;
                }
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin: bossbar remove packet unavailable ({})", t.getClass().getSimpleName());
        }
        return null;
    }
    private void lockHideMetadata(final AuthSession s) {
        if (s == null || s.closed || s.exempt || s.metaHidden) {
            return;
        }
        final EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null || p.connection == null) {
            return;
        }
        // M-09: construct ALL packets on the MAIN server thread before Netty event-loop dispatch.
        final List<EntityPlayerMP> all = onlinePlayersSnapshot();
        final Scoreboard board = scoreboardOf(p);
        final UUID self = s.uuid;
        final List<net.minecraft.network.Packet<?>> packets = new ArrayList<net.minecraft.network.Packet<?>>();
        try {
            List<EntityPlayerMP> others = new ArrayList<EntityPlayerMP>();
            for (EntityPlayerMP o : all) {
                if (o != null && !self.equals(o.getUniqueID())) {
                    others.add(o);
                }
            }
            if (!others.isEmpty()) {
                packets.add(new SPacketPlayerListItem(
                        SPacketPlayerListItem.Action.REMOVE_PLAYER, others));
            }
            packets.add(new SPacketPlayerListItem(
                    SPacketPlayerListItem.Action.ADD_PLAYER, p));
            try {
                packets.add(emptyTabListPacket());
            } catch (Throwable ignored) {
                // best-effort header/footer clear
            }
            if (board != null) {
                for (ScorePlayerTeam team : new ArrayList<ScorePlayerTeam>(board.getTeams())) {
                    try {
                        packets.add(new SPacketTeams(team, 1));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (ScoreObjective obj : new ArrayList<ScoreObjective>(board.getScoreObjectives())) {
                    for (Score score : new ArrayList<Score>(board.getSortedScores(obj))) {
                        try {
                            String playerName = scorePlayerName(score);
                            if (playerName == null) {
                                continue;
                            }
                            packets.add(new SPacketUpdateScore(playerName, obj));
                        } catch (Throwable ignored) {
                            // best-effort per score
                        }
                    }
                    try {
                        packets.add(new SPacketScoreboardObjective(obj, 1));
                    } catch (Throwable ignored) {
                        // best-effort objective remove
                    }
                }
                for (int slot = 0; slot < 19; slot++) {
                    try {
                        packets.add(new SPacketDisplayObjective(slot, null));
                    } catch (Throwable ignored) {
                        // best-effort display clear
                    }
                }
            }
            for (SPacketUpdateBossInfo removePkt : bossBarRemovePackets(self)) {
                if (removePkt != null) {
                    packets.add(removePkt);
                }
            }
            runMetaBypassOnEventLoop(p, new Runnable() {
                @Override
                public void run() {
                    try {
                        for (net.minecraft.network.Packet<?> pkt : packets) {
                            try {
                                p.connection.sendPacket(pkt);
                            } catch (Throwable ignored) {
                                // best-effort per packet
                            }
                        }
                    } catch (Throwable t) {
                        LOG.warn("UniLogin: locked metadata hide failed ({})", t.getClass().getSimpleName());
                    }
                }
            });
            s.metaHidden = true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: locked metadata hide unavailable ({})", t.getClass().getSimpleName());
        }
    }

    /**
     * Authentication lift of the privacy filter: re-sync PlayerList, Teams, Scoreboard,
     * and BossBars. All packets are built on the main server thread before Netty dispatch (M-09).
     */
    private void restoreHiddenMetadata(final AuthSession s) {
        if (s == null || s.closed || !s.metaHidden) {
            return;
        }
        final EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null || p.connection == null) {
            s.metaHidden = false;
            return;
        }
        final List<EntityPlayerMP> all = onlinePlayersSnapshot();
        final Scoreboard board = scoreboardOf(p);
        final UUID self = s.uuid;
        final List<net.minecraft.network.Packet<?>> packets = new ArrayList<net.minecraft.network.Packet<?>>();
        try {
            if (!all.isEmpty()) {
                packets.add(new SPacketPlayerListItem(
                        SPacketPlayerListItem.Action.ADD_PLAYER, all));
            }
            if (board != null) {
                for (ScorePlayerTeam team : new ArrayList<ScorePlayerTeam>(board.getTeams())) {
                    try {
                        packets.add(new SPacketTeams(team, 0));
                        java.util.Collection<String> members = teamMembers(team);
                        if (members != null && !members.isEmpty()) {
                            packets.add(new SPacketTeams(team, members, 3));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (ScoreObjective obj : new ArrayList<ScoreObjective>(board.getScoreObjectives())) {
                    try {
                        packets.add(new SPacketScoreboardObjective(obj, 0));
                        for (Score score : new ArrayList<Score>(board.getSortedScores(obj))) {
                            packets.add(new SPacketUpdateScore(score));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per objective/scores
                    }
                }
                for (int slot = 0; slot < 19; slot++) {
                    try {
                        packets.add(new SPacketDisplayObjective(slot,
                                board.getObjectiveInDisplaySlot(slot)));
                    } catch (Throwable ignored) {
                        // best-effort display slot
                    }
                }
            }
            for (SPacketUpdateBossInfo addPkt : bossBarAddPackets(self)) {
                if (addPkt != null) {
                    packets.add(addPkt);
                }
            }
            try {
                packets.add(emptyTabListPacket());
            } catch (Throwable ignored) {
                // best-effort empty header/footer
            }
            runMetaBypassOnEventLoop(p, new Runnable() {
                @Override
                public void run() {
                    try {
                        for (net.minecraft.network.Packet<?> pkt : packets) {
                            try {
                                p.connection.sendPacket(pkt);
                            } catch (Throwable ignored) {
                                // best-effort per packet
                            }
                        }
                    } catch (Throwable t) {
                        LOG.warn("UniLogin: metadata resync failed ({})", t.getClass().getSimpleName());
                    }
                }
            });
        } catch (Throwable t) {
            LOG.warn("UniLogin: metadata resync unavailable ({})", t.getClass().getSimpleName());
        }
        s.metaHidden = false;
    }

    /** Name field of a 1.8.9 Score (reflection: accessor SRG mapping is unreliable on this runtime). */
    private static String scorePlayerName(Score score) {
        if (score == null) {
            return null;
        }
        for (Class<?> c = score.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (f.getType() == String.class) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(score);
                        if (v instanceof String) {
                            return (String) v;
                        }
                    } catch (Throwable ignored) {
                        // try next
                    }
                }
            }
        }
        return null;
    }

    /** Members of a 1.8.9 ScorePlayerTeam, read from its Set&lt;String&gt; field reflectively. */
    private static java.util.Collection<String> teamMembers(ScorePlayerTeam team) {
        if (team == null) {
            return null;
        }
        for (Class<?> c = team.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (java.util.Set.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(team);
                        if (v instanceof java.util.Set) {
                            java.util.List<String> out = new ArrayList<String>();
                            for (Object o : (java.util.Set<?>) v) {
                                if (o instanceof String) {
                                    out.add((String) o);
                                }
                            }
                            return out;
                        }
                    } catch (Throwable ignored) {
                        // try next
                    }
                }
            }
        }
        return null;
    }

    // ==================================================================
    // Block resync for locked players (ghost-block prevention, UX_STANDARD 4)
    // ==================================================================

    /**
     * Send the authoritative block state at (x,y,z) to the player (main thread only).
     * Invoked when a locked player's C07/C08 packet is dropped (client predicted a
     * change the server rejected) so the client rolls back any ghost block/hole.
     */
    public void resyncBlock(UUID uuid, int x, int y, int z) {
        EntityPlayerMP p = onlinePlayer(uuid);
        if (p == null || p.worldObj == null) {
            return;
        }
        try {
            if (!p.worldObj.isBlockLoaded(new net.minecraft.util.math.BlockPos(x, y, z))) {
                return;
            }
            p.connection.sendPacket(
                    new net.minecraft.network.play.server.SPacketBlockChange(p.worldObj,
                            new net.minecraft.util.math.BlockPos(x, y, z)));
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: block resync failed ({})", e.getClass().getSimpleName());
        }
    }

    // ==================================================================
    // Inbound chat / command packets (Netty thread) -> main thread
    // ==================================================================

    /**
     * Called from the netty inbound guard for CPacketChatMessage. Returns true when the
     * packet was consumed (must NOT be forwarded to vanilla, so no chat/command logging),
     * false when vanilla should process it normally.
     */
    public boolean onInboundChat(EntityPlayerMP player, String rawMessage) {
        return player == null || onInboundChat(player.getUniqueID(), rawMessage);
    }

    @Override
    public boolean onInboundChat(UUID uuid, String rawMessage) {
        final AuthSession s = uuid == null ? null : sessions.get(uuid);
        String normalized = org.apache.commons.lang3.StringUtils.normalizeSpace(rawMessage == null ? "" : rawMessage);
        if (s == null || s.closed) {
            return true; // untracked connection: never let chat leak before authentication state exists
        }
        if (!s.precheckDone && !s.exempt && s.state != AuthState.AUTHENTICATED) {
            return true; // precheck pending (few ms): drop input, never log or act early
        }
        if (s.exempt || s.state == AuthState.AUTHENTICATED) {
            if (isUniLoginCommand(normalized)) {
                runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        processQueuedCommand(s, normalized);
                    }
                });
                return true;
            }
            return false;
        }
        // locked state
        if (!normalized.startsWith("/")) {
            runOnMain(new Runnable() {
                @Override
                public void run() {
                    if (!s.closed && sessions.get(s.uuid) == s) {
                        sendChat(s, "unilogin.chat.missingSlash", null);
                    }
                }
            });
            return true; // drop: never broadcast, never log
        }
        String root = rootOf(normalized);
        boolean allowed = isPreAuthRootAllowed(root);
        if (allowed) {
            if (!isRootKnown(root)) {
                return false;
            }
            runOnMain(new Runnable() {
                @Override
                public void run() {
                    processQueuedCommand(s, normalized);
                }
            });
        } else {
            runOnMain(new Runnable() {
                @Override
                public void run() {
                    if (!s.closed && sessions.get(s.uuid) == s) {
                        sendChat(s, "unilogin.error.command_not_allowed", null);
                    }
                }
            });
        }
        return true;
    }

    /** Resolve the player only on the server thread, against the session that sent the command. */
    private void processQueuedCommand(AuthSession s, String command) {
        if (!s.closed && sessions.get(s.uuid) == s) {
            EntityPlayerMP player = onlinePlayer(s.uuid);
            if (player != null) {
                processPlayerCommand(player, command);
            }
        }
    }

    /**
     * Called from CPacketClientSettings on the netty thread: refresh the player locale.
     *
     * <p>Retrofit 2026-12-25 (late ClientSettings / locale refresh): when the effective locale
     * changes while the session is a locked CHAT title-mode reminder (title already shown,
     * display=title, interval&gt;0), immediately re-send the trio TITLE + SUBTITLE + action bar
     * in the new language on the main thread. authDeadline and remainingAttempts are untouched,
     * no chat guide/reminder is sent again and the title is never cleared. {@code hello=true}
     * clients get the right language on the first trio via ClientHello; raw no-ClientHello
     * clients get it through their late C15. GUI / authenticated / display=chat / interval=0
     * sessions only record the locale and receive nothing.</p>
     */
    public void onClientLocale(UUID uuid, String language) {
        final AuthSession s = sessions.get(uuid);
        if (s == null || s.closed || language == null) {
            return;
        }
        String loc = I18n.normalizeLocale(language);
        if (loc == null || loc.equals(s.locale)) {
            return;
        }
        s.locale = loc;
        final AuthSession target = s;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                if (target.closed || sessions.get(target.uuid) != target) {
                    return;
                }
                UniLoginConfig cfg = config();
                if (!localeRefreshApplies(target.precheckDone, target.state == AuthState.UNAUTHENTICATED,
                        target.uiMode == AuthSession.MODE_CHAT, target.titleShown, titleChannelsEnabled(target, cfg))) {
                    return;
                }
                long now = System.currentTimeMillis();
                resendReminderTrio(target, now);
            }
        });
    }

    /**
     * Pure policy for the late ClientSettings/locale trio refresh: only a locked session,
     * after its precheck completed, in CHAT mode, whose persistent title reminder is actually
     * shown and whose config still has title mode enabled. Never GUI, authenticated,
     * display=chat or interval=0.
     */
    static boolean localeRefreshApplies(boolean precheckDone, boolean unauthenticated, boolean chatMode,
                                        boolean titleShown, boolean titleMode) {
        return precheckDone && unauthenticated && chatMode && titleShown && titleMode;
    }

    /** True when the command root is one of UniLogin's roots or configured aliases. */
    public boolean isOwnRoot(String root) {
        return isRootKnown(root == null ? "" : root.toLowerCase(Locale.ROOT));
    }

    /**
     * Configured command alias roots (e.g. l, reg, cp, ul) for startup registration with the
     * vanilla command dispatcher. Runs after config load; empty when the runtime is inactive.
     */
    public static List<String> configuredAliasRoots() {
        UniLoginRuntime rt = INSTANCE;
        if (rt == null) {
            return Collections.emptyList();
        }
        return new ArrayList<String>(rt.aliasToRoot.keySet());
    }

    /**
     * Pre-login duplicate-session guard hook (called by the coremod at the head of
     * {@code ServerConfigurationManager.allowUserToConnect}, before vanilla's
     * {@code createPlayerForUser} would kick the old same-name player).
     *
     * <p>Returns a refusal message for the NEW connection when an old session with the same
     * lower-case name or the same UUID is still online on an open channel; the old player
     * stays connected. Returns null for normal logins/reconnects (old player gone or channel
     * closed), different names, and when the runtime is not active (fail-open to vanilla).</p>
     */
    public static String duplicateLoginReason(String rawName, UUID incomingUuid) {
        UniLoginRuntime rt = INSTANCE;
        if (rt == null || !rt.ready || rawName == null) {
            return null;
        }
        try {
            String lower = rawName.toLowerCase(Locale.ROOT);
            for (AuthSession s : rt.sessions.values()) {
                if (s == null || s.closed) {
                    continue;
                }
                boolean sameName = lower.equals(s.nameLower);
                boolean sameUuid = s.uuid != null && s.uuid.equals(incomingUuid);
                if (!sameName && !sameUuid) {
                    continue;
                }
                EntityPlayerMP old = rt.onlinePlayer(s.uuid);
                if (old == null || old.connection == null
                        || old.connection.netManager == null
                        || !old.connection.netManager.isChannelOpen()) {
                    continue; // stale session / old connection already gone: normal reconnect
                }
                String locale = s.locale != null ? s.locale : rt.config().language.defaultLocale;
                String msg = null;
                try {
                    msg = rt.i18n.plain(locale, "unilogin.kick.alreadyOnline",
                            Collections.<String, String>emptyMap());
                } catch (Throwable ignored) {
                    // fallback below
                }
                if (msg == null || msg.isEmpty()) {
                    msg = "This account is already online on another connection. This connection was refused.";
                }
                return msg;
            }
        } catch (Throwable ignored) {
            // never throw into vanilla login handling
        }
        return null;
    }

    /** Forge CommandEvent fallback: route or deny a player's command when the guard is absent. */
    public void onFallbackCommand(EntityPlayerMP player, String full) {
        AuthSession s = sessions.get(player.getUniqueID());
        if (s == null || s.closed) {
            return;
        }
        if (!s.precheckDone && !s.exempt && s.state != AuthState.AUTHENTICATED) {
            return; // precheck pending: do not execute or answer commands early
        }
        if (s.exempt || s.state == AuthState.AUTHENTICATED) {
            if (isUniLoginCommand(full)) {
                processPlayerCommand(player, full);
            }
            return;
        }
        if (isUniLoginCommand(full)) {
            processPlayerCommand(player, full);
        } else {
            sendChat(s, "unilogin.error.command_not_allowed", null);
        }
    }

    /** Respawn re-anchors a still-locked player at the respawn point on the next tick. */
    public void onRespawn(UUID uuid) {
        AuthSession s = sessions.get(uuid);
        if (s != null && s.isLocked()) {
            s.anchored = false;
        }
    }

    private boolean isUniLoginCommand(String msg) {
        return msg.startsWith("/") && (isRootKnown(rootOf(msg)));
    }

    private boolean isRootKnown(String root) {
        return canonicalRoots.contains(root) || aliasToRoot.containsKey(root);
    }

    private boolean isPreAuthRootAllowed(String root) {
        String canonical = canonicalRoot(root);
        if ("login".equals(canonical) || "register".equals(canonical) || "unilogin".equals(canonical)) {
            return true;
        }
        return preAuthWhitelist.contains(root);
    }

    private static String rootOf(String msg) {
        String t = msg;
        if (t.startsWith("/")) {
            t = t.substring(1);
        }
        int sp = t.indexOf(' ');
        String root = sp < 0 ? t : t.substring(0, sp);
        return root.toLowerCase(Locale.ROOT);
    }

    private String canonicalRoot(String root) {
        if (canonicalRoots.contains(root)) {
            return root;
        }
        String a = aliasToRoot.get(root);
        return a != null ? a : root;
    }

    // ==================================================================
    // Command processing (main thread)
    // ==================================================================

    static final class CmdSender {
        final EntityPlayerMP player; // null for console
        final net.minecraft.command.ICommandSender sender;
        final String name;
        final String actorKey;
        final String uuid;
        final String ip;

        CmdSender(EntityPlayerMP player, net.minecraft.command.ICommandSender sender, String name, String actorKey,
                  String uuid, String ip) {
            this.player = player;
            this.sender = sender;
            this.name = name;
            this.actorKey = actorKey;
            this.uuid = uuid;
            this.ip = ip;
        }
    }

    private void processPlayerCommand(EntityPlayerMP player, String msg) {
        AuthSession s = sessions.get(player.getUniqueID());
        if (s == null || s.closed) {
            return;
        }
        CmdSender cs = new CmdSender(player, player, s.name, "P:" + s.nameLower, s.uuid.toString(), s.ip);
        dispatchCommand(cs, msg, true);
    }

    /** Entry for the vanilla ICommand bridge (fallback when the Netty guard is not installed). */
    public void processPlayerCommandBridge(EntityPlayerMP player, String raw) {
        processPlayerCommand(player, raw);
    }

    /** Entry for console and RCON ICommand invocations. */
    public void processConsoleCommand(net.minecraft.command.ICommandSender sender, String raw) {
        CmdSender cs = new CmdSender(null, sender, "CONSOLE", "CONSOLE", null, null);
        dispatchCommand(cs, raw.startsWith("/") ? raw : "/" + raw, false);
    }

    private void dispatchCommand(CmdSender cs, String raw, boolean fromPlayer) {
        String line = raw.trim();
        if (line.startsWith("/")) {
            line = line.substring(1);
        }
        String[] parts = line.split(" ");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return;
        }
        String root = parts[0].toLowerCase(Locale.ROOT);
        String canonical = canonicalRoot(root);
        String[] rest = Arrays.copyOfRange(parts, 1, parts.length);
        AuthSession s = cs.player == null ? null : sessions.get(cs.player.getUniqueID());
        switch (canonical) {
            case "login":
                cmdLogin(cs, s, rest);
                break;
            case "register":
                cmdRegister(cs, s, rest);
                break;
            case "logout":
                cmdLogout(cs, s, rest);
                break;
            case "changepassword":
                cmdChangePasswordSelf(cs, s, rest);
                break;
            case "unregister":
                cmdUnregisterSelf(cs, s, rest);
                break;
            case "unilogin":
                cmdUnilogin(cs, s, rest);
                break;
            default:
                if (s != null && s.state != AuthState.AUTHENTICATED && !s.exempt) {
                    sendChat(s, "unilogin.error.command_not_allowed", null);
                }
        }
    }

    private boolean requirePlayer(CmdSender cs) {
        if (cs.player == null) {
            reply(cs, "unilogin.error.player_only", null);
            return false;
        }
        return true;
    }

    private void cmdLogin(CmdSender cs, AuthSession s, String[] args) {
        if (!requirePlayer(cs) || s == null) {
            return;
        }
        if (s.state == AuthState.AUTHENTICATED || s.exempt) {
            reply(cs, "unilogin.error.already_authenticated", null);
            return;
        }
        if (s.inFlight) {
            reply(cs, "unilogin.error.in_flight", null);
            return;
        }
        if (args.length == 0) {
            replyUsage(cs, "unilogin.cmd.usage.login");
            return;
        }
        if (args.length == 1 && "gui".equalsIgnoreCase(args[0])) {
            cmdGui(cs, s, true);
            return;
        }
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.login");
            return;
        }
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        if (cfg.protocol.minSubmitIntervalMs > 0 && s.lastAcceptedAt > 0
                && now < s.lastAcceptedAt + cfg.protocol.minSubmitIntervalMs) {
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("millis", Integer.toString(clampRetry(s.lastAcceptedAt + cfg.protocol.minSubmitIntervalMs - now)));
            reply(cs, "unilogin.error.rate_limited", ph);
            return;
        }
        char[] pw = args[0].toCharArray();
        if (pw.length > 128) {
            reply(cs, "unilogin.error.password_too_long", maxPh(cfg));
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.attemptToken++;
        final int token = s.attemptToken;
        s.lastAcceptedAt = now;
        final byte[] pwBytes = new String(pw).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(pw, '\0');
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, s.uuid, s.name, s.authSource,
                AuthMethod.PASSWORD, false))) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            Arrays.fill(pwBytes, (byte) 0);
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.PREAUTH_DENIED, 0, 0);
            if (s.hello) {
                sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_PREAUTH_DENIED, 0)));
            }
            kick(s.uuid, "ERR_PREAUTH_DENIED", "unilogin.kick.preauthDenied", 0);
            return;
        }
        final AuthSession ss = s;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                final AuthOutcome out = runLoginTask(ss, pwBytes, ss.authSource);
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        applyCommandLoginOutcome(cs, ss, token, out);
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (!ss.closed && sessions.get(ss.uuid) == ss && ss.attemptToken == token) {
                    ss.attemptToken++;
                    ss.inFlight = false;
                    ss.state = AuthState.UNAUTHENTICATED;
                    replyErrorForCode(cs, ResultCode.ERR_SERVER_BUSY, config());
                }
            }
        });
    }

    private void applyCommandLoginOutcome(CmdSender cs, final AuthSession s, int token, AuthOutcome out) {
        if (s.closed || sessions.get(s.uuid) != s || s.attemptToken != token) {
            return;
        }
        s.bindAccount(out.accountId);
        s.inFlight = false;
        long now = System.currentTimeMillis();
        if (out.code == ResultCode.OK) {
            finalizeSuccess(s, out.method == null ? AuthMethod.PASSWORD : out.method,
                    out.source == null ? s.authSource : out.source, 0, 0L,
                    (out.method == null ? AuthMethod.PASSWORD : out.method).wireValue());
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("prefix", i18n.raw(s.locale, "unilogin.chat.prefix"));
            sendChat(s, "unilogin.chat.login.success", ph);
            if (out.renamed) {
                auditPremiumRename(s, out.oldName, s.name);
            }
            if (out.migrated) {
                auditMigration(s, out.oldSource == null ? AuthSource.OFFLINE : out.oldSource, out.source);
            }
            return;
        }
        if (out.code == ResultCode.ERR_INVALID_PASSWORD) {
            int remaining = Math.max(0, s.remainingAttempts - 1);
            s.remainingAttempts = remaining;
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.INVALID_PASSWORD, out.failedAttempts, 0);
            if (remaining <= 0) {
                sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
                kick(s.uuid, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
                return;
            }
            s.state = AuthState.UNAUTHENTICATED;
            Map<String, String> ph = maxPh(config());
            ph.put("attempts", Integer.toString(remaining));
            reply(cs, "unilogin.error.invalid_password", ph);
            // 2026-12-25 actionbar retrofit: the chat /login path decremented the real
            // remainingAttempts above; push the updated action bar (3 -> 2 -> 1) immediately
            // instead of waiting for the next 1s refresh. The authDeadline is not touched.
            refreshReminderActionbar(s);
            return;
        }
        if (out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || out.code == ResultCode.ERR_IP_TEMP_BANNED) {
            s.remainingAttempts = 0;
            fireFailure(s, AuthMethod.PASSWORD, reasonFor(out.code, true), out.failedAttempts, out.banRemaining);
            if (s.hello) {
                sendWire(s.uuid, Frames.toWire(new Frames.Kick(out.code, out.banRemaining)));
            }
            kick(s.uuid, out.code.name(), out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED
                    ? "unilogin.kick.accountTempBanned" : "unilogin.kick.ipTempBanned", out.banRemaining);
            return;
        }
        if (out.code == ResultCode.ERR_IDENTITY_CONFLICT) {
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.IDENTITY_CONFLICT, 0, 0);
            if (s.hello) {
                sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_IDENTITY_CONFLICT, 0)));
            }
            kick(s.uuid, "ERR_IDENTITY_CONFLICT", "unilogin.kick.identityConflict", 0);
            return;
        }
        s.state = AuthState.UNAUTHENTICATED;
        fireFailure(s, AuthMethod.PASSWORD, reasonFor(out.code, false), out.failedAttempts, 0);
        replyErrorForCode(cs, out.code, config());
    }

    private void cmdRegister(CmdSender cs, AuthSession s, String[] args) {
        if (!requirePlayer(cs) || s == null) {
            return;
        }
        if (s.state == AuthState.AUTHENTICATED || s.exempt) {
            reply(cs, "unilogin.error.already_authenticated", null);
            return;
        }
        if (s.inFlight) {
            reply(cs, "unilogin.error.in_flight", null);
            return;
        }
        UniLoginConfig cfg = config();
        if (args.length != 2) {
            replyUsage(cs, "unilogin.cmd.usage.register");
            return;
        }
        if (!args[0].equals(args[1])) {
            replyErrorForCode(cs, ResultCode.ERR_CONFIRM_MISMATCH, cfg);
            return;
        }
        long now = System.currentTimeMillis();
        if (cfg.protocol.minSubmitIntervalMs > 0 && s.lastAcceptedAt > 0
                && now < s.lastAcceptedAt + cfg.protocol.minSubmitIntervalMs) {
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("millis", Integer.toString(clampRetry(s.lastAcceptedAt + cfg.protocol.minSubmitIntervalMs - now)));
            reply(cs, "unilogin.error.rate_limited", ph);
            return;
        }
        // Password policy and length are deliberately validated by runRegisterTask (the same
        // server-side outcome path as GUI AuthSubmit) so chat and protocol registration
        // failures share the per-connection attempt budget. Usage/confirm mismatch above stay
        // chat-command pre-validation and are not counted.
        char[] pw = args[0].toCharArray();
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.attemptToken++;
        final int token = s.attemptToken;
        s.lastAcceptedAt = now;
        final byte[] pwBytes = new String(pw).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(pw, '\0');
        // PreAuth
        AuthSource expected = s.offlineArrival ? AuthSource.OFFLINE
                : (s.strongPremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN);
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, s.uuid, s.name, expected, AuthMethod.PASSWORD, true))) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.PREAUTH_DENIED, 0, 0);
            if (s.hello) {
                sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_PREAUTH_DENIED, 0)));
            }
            kick(s.uuid, "ERR_PREAUTH_DENIED", "unilogin.kick.preauthDenied", 0);
            return;
        }
        final AuthSession ss = s;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                final AuthOutcome out = runRegisterTask(ss, pwBytes, null);
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        applyCommandRegisterOutcome(cs, ss, token, out);
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (!ss.closed && sessions.get(ss.uuid) == ss && ss.attemptToken == token) {
                    ss.attemptToken++;
                    ss.inFlight = false;
                    ss.state = AuthState.UNAUTHENTICATED;
                    replyErrorForCode(cs, ResultCode.ERR_SERVER_BUSY, config());
                }
            }
        });
    }

    private void applyCommandRegisterOutcome(CmdSender cs, AuthSession s, int token, AuthOutcome out) {
        if (s.closed || sessions.get(s.uuid) != s || s.attemptToken != token) {
            return;
        }
        s.bindAccount(out.accountId);
        s.inFlight = false;
        if (out.code == ResultCode.OK) {
            if (out.newAccount) {
                auditRegister(s.name, s.uuid.toString(), out.registerSource == null ? "OFFLINE" : out.registerSource.name(),
                        s.ip, "self");
                fireRegister(s, out.registerSource == null ? AuthSource.OFFLINE : out.registerSource,
                        RegistrationTrigger.SELF_REGISTER);
            }
            if (out.method != null && out.newAccount) {
                finalizeSuccess(s, out.method, out.source == null ? s.authSource : out.source, 0, 0L,
                        out.method.wireValue());
                sendChat(s, "unilogin.chat.register.success", prefixPh(s));
            } else if (out.method != null) {
                finalizeSuccess(s, out.method, out.source == null ? s.authSource : out.source, 0, 0L,
                        out.method.wireValue());
                sendChat(s, "unilogin.chat.bindpassword.success", prefixPh(s));
            } else {
                s.state = AuthState.UNAUTHENTICATED;
                s.accountExists = true;
                s.form = Frames.FORM_LOGIN;
                // HARDENING §1: a successful register without auto-login grants a fresh budget
                // (same reset as the protocol path), so prior counted register failures do not
                // reduce the subsequent login attempts.
                s.remainingAttempts = config().auth.maxFailuresPerConnection;
                sendChat(s, "unilogin.chat.register.successLoginRequired", prefixPh(s));
                sendChallenge(s);
            }
            return;
        }
        s.state = AuthState.UNAUTHENTICATED;
        fireFailure(s, AuthMethod.PASSWORD, reasonFor(out.code, false), 0, 0);
        if (out.code == ResultCode.ERR_ALREADY_REGISTERED) {
            s.form = Frames.FORM_LOGIN;
        }
        if (registerFailureCounts(out.code)) {
            s.remainingAttempts = registerFailureRemaining(s.remainingAttempts,
                    Frames.ACTION_REGISTER, out.code);
            if (s.remainingAttempts <= 0) {
                // Normal error feedback first, then the Kick(25) frame + localized disconnect.
                replyErrorForCode(cs, out.code, config());
                sendWire(s.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
                kick(s.uuid, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
                return;
            }
        }
        replyErrorForCode(cs, out.code, config());
    }

    private void cmdLogout(CmdSender cs, AuthSession s, String[] args) {
        if (!requirePlayer(cs) || s == null) {
            return;
        }
        if (!config().commands.logout.enabled) {
            reply(cs, "unilogin.error.command_not_allowed", null);
            return;
        }
        if (s.state != AuthState.AUTHENTICATED) {
            reply(cs, "unilogin.error.not_authenticated", null);
            return;
        }
        doLogout(cs, s, LogoutReason.COMMAND_LOGOUT, true);
    }

    private void doLogout(final CmdSender cs, final AuthSession s, final LogoutReason reason, final boolean sendGuide) {
        final long accountId = s.accountId;
        final UniLoginConfig cfg = config();
        final int priorUiMode = s.uiMode;
        final boolean priorHello = s.hello;
        final boolean reauthGui = LoginModePolicy.isForcedGui(cfg.ui.loginMode)
                || (!LoginModePolicy.isForcedChat(cfg.ui.loginMode) && priorHello
                && priorUiMode == AuthSession.MODE_GUI);
        s.attemptToken++;
        clearTitle(s);
        // Fail-safe: memory state becomes unauthenticated immediately, even if DB fails.
        s.state = AuthState.UNAUTHENTICATED;
        s.inFlight = false;
        s.keyPair = null;
        s.nonces.clear();
        s.nonceLedgerCurrent = null;
        s.uiMode = AuthSession.MODE_UNKNOWN;
        s.guiOpen = false;
        s.reminderActive = false;
        s.chatLoginNextAt = 0L;
        s.form = Frames.FORM_LOGIN;
        s.anchored = false;
        // /logout relock: actively clear PlayerList(others)/Team/Scoreboard/Tab header that
        // the authenticated session could see, then keep them hidden until the next login.
        lockHideMetadata(s);
        long now = System.currentTimeMillis();
        s.authDeadline = now + cfg.protocol.authTimeoutSeconds * 1000L;
        s.remainingAttempts = cfg.auth.maxFailuresPerConnection;
        ApiRegistry.dispatch(new UniLoginLogoutEvent(now, s.uuid, s.name, reason));
        auditLogout(s, reason);
        // UX_STANDARD 3: GUI mode /logout silently reopens the Login GUI (no chat line);
        // CHAT mode sends exactly one "Logged out. [Window login]" line.
        if (cs != null && reason == LogoutReason.COMMAND_LOGOUT
                && !(priorHello && reauthGui)) {
            sendChat(s, "unilogin.chat.logout.success", prefixPh(s));
        }
        final AuthSession ss = s;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                if (st != null && accountId > 0) {
                    try {
                        st.logout(accountId, System.currentTimeMillis());
                    } catch (StorageException e) {
                        logStorageError("logout", e);
                    }
                }
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (ss.closed || sessions.get(ss.uuid) != ss) {
                            return;
                        }
                        ss.keyPairPending = true;
                        final int epoch = ++ss.attemptToken;
                        try {
                            cryptoPool.execute(new Runnable() {
                                @Override
                                public void run() {
                                    final KeyPair kp = Crypto.generateRsaKeyPair();
                                    completeOnMain(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (ss.closed || sessions.get(ss.uuid) != ss || ss.attemptToken != epoch) {
                                                return;
                                            }
                                            ss.keyPairPending = false;
                                            ss.keyPair = kp;
                                            sendChallenge(ss);
                                            long n = System.currentTimeMillis();
                                            UniLoginConfig live = config();
                                            boolean liveForcedGui = LoginModePolicy.isForcedGui(live.ui.loginMode);
                                            boolean liveForcedChat = LoginModePolicy.isForcedChat(live.ui.loginMode);
                                            if (priorHello) {
                                                if (liveForcedGui || (!liveForcedChat && priorUiMode == AuthSession.MODE_GUI)) {
                                                    // GUI mode: silently reopen Login GUI (no chat message)
                                                    ss.uiMode = AuthSession.MODE_GUI;
                                                    ss.guiOpen = true;
                                                    sendWire(ss.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, true,
                                                            Frames.REASON_REAUTH, (int) ss.remainingSeconds(n))));
                                                    sendWire(ss.uuid, Frames.toWire(new Frames.OpenGui(ss.form,
                                                            (int) ss.remainingSeconds(n), Frames.REASON_REAUTH)));
                                                } else {
                                                    // CHAT mode: stay in chat; reattach title/chat channels
                                                    ss.uiMode = AuthSession.MODE_CHAT;
                                                    ss.guiOpen = false;
                                                    sendWire(ss.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                                                            Frames.REASON_REAUTH, (int) ss.remainingSeconds(n))));
                                                    if (liveForcedChat && reason != LogoutReason.COMMAND_LOGOUT) {
                                                        // /unregister and other relocks get a fresh guide;
                                                        // /logout keeps only its single logout line.
                                                        sendForcedChatGuide(ss, live);
                                                    }
                                                    scheduleReminders(ss, n);
                                                }
                                            } else {
                                                // Pure-vanilla (no ClientHello) CHAT logout: the
                                                // single logout line was already sent above. Go
                                                // straight to CHAT Login title/actionbar; never let
                                                // the join grace fallback fire a second guide line.
                                                ss.uiMode = AuthSession.MODE_CHAT;
                                                ss.guiOpen = false;
                                                if (liveForcedChat && reason != LogoutReason.COMMAND_LOGOUT) {
                                                    sendForcedChatGuide(ss, live);
                                                }
                                                scheduleReminders(ss, n);
                                            }
                                        }
                                    });
                                }
                            });
                        } catch (RejectedExecutionException e) {
                            // player will time out and be kicked securely
                        }
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (!ss.closed && sessions.get(ss.uuid) == ss) {
                    sendChallengeAfterKey(ss);
                }
            }
        });
    }

    private void cmdChangePasswordSelf(CmdSender cs, AuthSession s, String[] args) {
        if (!requirePlayer(cs) || s == null) {
            return;
        }
        UniLoginConfig cfg = config();
        if (s.state != AuthState.AUTHENTICATED) {
            reply(cs, "unilogin.error.not_authenticated", null);
            return;
        }
        if (!cfg.commands.changepassword.enabled) {
            reply(cs, "unilogin.error.command_not_allowed", null);
            return;
        }
        if (args.length != 2) {
            replyUsage(cs, "unilogin.cmd.usage.changepassword");
            return;
        }
        char[] oldPw = args[0].toCharArray();
        char[] newPw = args[1].toCharArray();
        ResultCode policy = cfg.passwordPolicy().checkNewPassword(newPw, s.name);
        if (policy != ResultCode.OK) {
            Arrays.fill(oldPw, '\0');
            Arrays.fill(newPw, '\0');
            replyErrorForCode(cs, policy, cfg);
            return;
        }
        final byte[] oldBytes = new String(oldPw).getBytes(StandardCharsets.UTF_8);
        final byte[] newBytes = new String(newPw).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(oldPw, '\0');
        Arrays.fill(newPw, '\0');
        final AuthSession ss = s;
        final long accountId = s.accountId;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                final ResultCode result = performSelfPasswordChange(ss, accountId, oldBytes, newBytes);
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (result == ResultCode.OK) {
                            auditPasswordChange(ss, "self");
                            sendChat(ss, "unilogin.chat.changepassword.success", prefixPh(ss));
                        } else {
                            replyErrorForCode(cs, result, config());
                        }
                    }
                });
            }
        }, cs);
    }

    private ResultCode performSelfPasswordChange(AuthSession s, long accountId, byte[] oldBytes, byte[] newBytes) {
        Storage st = storage;
        if (st == null) {
            return ResultCode.ERR_STORAGE_UNAVAILABLE;
        }
        char[] oldPw = decodePassword(oldBytes);
        char[] newPw = decodePassword(newBytes);
        if (oldPw == null || newPw == null) {
            return ResultCode.ERR_INTERNAL;
        }
        try {
            Records.Account a = st.findAccountById(accountId);
            if (a == null || a.passwordHash == null) {
                return ResultCode.ERR_NOT_REGISTERED;
            }
            BCryptSha256.Verification v = BCryptSha256.verify(oldPw, a.passwordHash);
            if (v.isCorrupt()) {
                LOG.error("UniLogin: corrupt password hash during self password change (fail-closed)");
                return ResultCode.ERR_STORAGE_UNAVAILABLE;
            }
            if (!v.isMatch()) {
                return ResultCode.ERR_INVALID_PASSWORD;
            }
            String newHash = BCryptSha256.hash(newPw, config().security.hash.bcryptCost);
            try {
                st.changePassword(accountId, a.passwordHash, newHash, System.currentTimeMillis(), false);
            } catch (StorageException e) {
                if (e.kind == StorageException.Kind.CREDENTIALS_CHANGED) {
                    return ResultCode.ERR_INVALID_PASSWORD;
                }
                throw e;
            }
            return ResultCode.OK;
        } catch (StorageException e) {
            logStorageError("self password change", e);
            return ResultCode.ERR_STORAGE_UNAVAILABLE;
        } catch (RuntimeException e) {
            LOG.error("UniLogin self password change failed ({})", e.getClass().getSimpleName());
            return ResultCode.ERR_INTERNAL;
        } finally {
            Arrays.fill(oldPw, '\0');
            Arrays.fill(newPw, '\0');
            Arrays.fill(oldBytes, (byte) 0);
            Arrays.fill(newBytes, (byte) 0);
        }
    }

    private void cmdUnregisterSelf(CmdSender cs, AuthSession s, String[] args) {
        if (!requirePlayer(cs) || s == null) {
            return;
        }
        UniLoginConfig cfg = config();
        if (s.state != AuthState.AUTHENTICATED) {
            reply(cs, "unilogin.error.not_authenticated", null);
            return;
        }
        if (!cfg.commands.unregister.enabled) {
            reply(cs, "unilogin.error.command_not_allowed", null);
            return;
        }
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.unregister");
            return;
        }
        final byte[] pwBytes = args[0].getBytes(StandardCharsets.UTF_8);
        final long accountId = s.accountId;
        final AuthSession ss = s;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                try {
                    if (st != null) {
                        Records.Account a = st.findAccountById(accountId);
                        char[] pw = decodePassword(pwBytes);
                        if (a == null || a.passwordHash == null || pw == null) {
                            result = ResultCode.ERR_NOT_REGISTERED;
                        } else {
                            BCryptSha256.Verification v = BCryptSha256.verify(pw, a.passwordHash);
                            Arrays.fill(pw, '\0');
                            if (v.isMatch()) {
                                st.deleteAccount(accountId);
                                result = ResultCode.OK;
                            } else if (v.isCorrupt()) {
                                result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                            } else {
                                result = ResultCode.ERR_INVALID_PASSWORD;
                            }
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("self unregister", e);
                } finally {
                    Arrays.fill(pwBytes, (byte) 0);
                }
                final ResultCode res = result;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res == ResultCode.OK) {
                            auditUnregister(ss, "self");
                            doLogout(cs, ss, LogoutReason.SELF_UNREGISTER, false);
                            sendChat(ss, "unilogin.chat.unregister.success", prefixPh(ss));
                        } else {
                            replyErrorForCode(cs, res, config());
                        }
                    }
                });
            }
        }, cs);
    }

    // ==================================================================
    // /unilogin admin subcommands
    // ==================================================================

    private void cmdUnilogin(CmdSender cs, AuthSession s, String[] args) {
        if (args.length == 0) {
            if (s != null && s.state != AuthState.AUTHENTICATED && !s.exempt) {
                reply(cs, "unilogin.error.not_authenticated", null);
                return;
            }
            reply(cs, "unilogin.cmd.help", null);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("gui".equals(sub)) {
            if (s == null) {
                reply(cs, "unilogin.error.player_only", null);
                return;
            }
            if (s.state == AuthState.AUTHENTICATED || s.exempt) {
                reply(cs, "unilogin.cmd.gui.alreadyAuthenticated", prefixPh(s));
                return;
            }
            cmdGui(cs, s, false);
            return;
        }
        // admin subcommands: console always allowed; players must be authenticated (or EXEMPT) and OP
        boolean admin = isAdmin(cs, s, sub);
        if (!admin) {
            if (s != null && s.state != AuthState.AUTHENTICATED && !s.exempt) {
                reply(cs, "unilogin.error.not_authenticated", null);
            } else {
                reply(cs, "unilogin.error.no_permission", null);
            }
            if (s != null && s.state == AuthState.AUTHENTICATED) {
                auditAdmin(cs, sub, null, "DENIED", "ERR_NO_PERMISSION", null);
            }
            return;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (sub) {
            case "help":
                reply(cs, "unilogin.cmd.help", null);
                return;
            case "register":
                adminRegister(cs, rest);
                return;
            case "unregister":
                adminUnregister(cs, rest);
                return;
            case "changepassword":
                adminChangePassword(cs, rest);
                return;
            case "forcelogin":
                adminForceLogin(cs, rest);
                return;
            case "unban":
                adminUnban(cs, rest);
                return;
            case "info":
                adminInfo(cs, rest);
                return;
            case "binduuid":
                adminBindUuid(cs, rest);
                return;
            case "migrate":
                adminMigrate(cs, rest);
                return;
            case "reload":
                adminReload(cs);
                return;
            case "purge":
                adminPurge(cs, rest);
                return;
            default:
                replyUsage(cs, "unilogin.cmd.usage.admin");
        }
    }

    static boolean isTrustedConsoleSender(net.minecraft.command.ICommandSender sender) {
        return sender instanceof MinecraftServer
                || sender instanceof net.minecraft.network.rcon.RConConsoleSource;
    }

    private boolean isAdmin(CmdSender cs, AuthSession s, String sub) {
        if (cs.player == null) {
            return isTrustedConsoleSender(cs.sender);
        }
        if (s == null || (s.state != AuthState.AUTHENTICATED && !s.exempt)) {
            return false;
        }
        UniLoginConfig cfg = config();
        if (cfg.commands.adminOpLevel <= 0) {
            return true;
        }
        try {
            return cs.player.canCommandSenderUseCommand(cfg.commands.adminOpLevel, "unilogin");
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void cmdGui(CmdSender cs, AuthSession s, boolean fromLoginCommand) {
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            // /login gui, /unilogin gui and aliases are all rejected while CHAT is enforced.
            reply(cs, "unilogin.cmd.gui.disabled", prefixPh(s));
            return;
        }
        if (s.incompatibleProtocol || !s.hello || !s.clientCompatible) {
            reply(cs, "unilogin.cmd.gui.unavailable", prefixPh(s));
            return;
        }
        if (now < s.lastGuiOpenAt + cfg.protocol.guiReopenCooldownMs) {
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("millis", Integer.toString(clampRetry(s.lastGuiOpenAt + cfg.protocol.guiReopenCooldownMs - now)));
            reply(cs, "unilogin.error.rate_limited", ph);
            return;
        }
        if (s.keyPair == null) {
            reply(cs, "unilogin.cmd.gui.unavailable", prefixPh(s));
            return;
        }
        s.uiMode = AuthSession.MODE_GUI;
        clearTitle(s);
        s.guiOpen = true;
        s.lastGuiOpenAt = now;
        sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_GUI, true, Frames.REASON_COMMAND,
                (int) s.remainingSeconds(now))));
        sendWire(s.uuid, Frames.toWire(new Frames.OpenGui(s.form, (int) s.remainingSeconds(now),
                fromLoginCommand ? Frames.REASON_COMMAND : Frames.REASON_COMMAND)));
    }

    private void adminRegister(CmdSender cs, String[] args) {
        UniLoginConfig cfg = config();
        if (args.length < 2) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "register", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        String targetName = args[0];
        String password = args[1];
        if (targetName.isEmpty() || targetName.length() > 16 || targetName.toLowerCase(Locale.ROOT).length() > 32) {
            reply(cs, "unilogin.error.invalid_argument", null);
            return;
        }
        char[] pw = password.toCharArray();
        ResultCode policy = cfg.passwordPolicy().checkNewPassword(pw, targetName);
        if (policy != ResultCode.OK) {
            replyErrorForCode(cs, policy, cfg);
            auditAdmin(cs, "register", targetName, "DENIED", policy.name(), null);
            return;
        }
        final String lower = targetName.toLowerCase(Locale.ROOT);
        final String canonical = targetName;
        final char[] pwChars = pw;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result;
                try {
                    if (st == null) {
                        result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    } else if (st.findAccountByUsernameLower(lower) != null) {
                        result = ResultCode.ERR_ALREADY_REGISTERED;
                    } else {
                        Records.Registration r = new Records.Registration();
                        r.usernameLower = lower;
                        r.usernameCanonical = canonical;
                        r.uuid = null;
                        r.offlineUuid = offlineUuid(canonical);
                        r.authSource = "OFFLINE";
                        r.passwordHash = BCryptSha256.hash(pwChars, config().security.hash.bcryptCost);
                        r.registerIp = "ADMIN";
                        r.selfRegistration = false;
                        r.autoLogin = false;
                        r.now = System.currentTimeMillis();
                        st.register(r);
                        result = ResultCode.OK;
                    }
                } catch (StorageException e) {
                    if (e.kind == StorageException.Kind.DUPLICATE) {
                        result = ResultCode.ERR_ALREADY_REGISTERED;
                    } else {
                        logStorageError("admin register", e);
                        result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    }
                } catch (RuntimeException e) {
                    LOG.error("UniLogin admin register failed ({})", e.getClass().getSimpleName());
                    result = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(pwChars, '\0');
                }
                final ResultCode res = result;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res == ResultCode.OK) {
                            auditRegister(canonical, null, "OFFLINE", "ADMIN", "admin");
                            auditAdmin(cs, "register", canonical, "SUCCESS", null, null);
                            Map<String, String> ph = new HashMap<String, String>();
                            ph.put("player", canonical);
                            reply(cs, "unilogin.cmd.register.success", ph);
                            fireRegisterByName(canonical, null, AuthSource.OFFLINE, RegistrationTrigger.ADMIN_REGISTER);
                        } else {
                            auditAdmin(cs, "register", canonical, "ERROR", res.name(), null);
                            replyErrorForCode(cs, res, config());
                        }
                    }
                });
            }
        }, cs);
    }

    private void adminUnregister(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "unregister", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                Records.Account targetAcc = null;
                ResultCode result = ResultCode.ERR_NOT_REGISTERED;
                try {
                    if (st == null) {
                        result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    } else {
                        targetAcc = st.findAccountByUsernameLower(lower);
                        if (targetAcc == null) {
                            result = ResultCode.ERR_NOT_REGISTERED; // mapped to target_not_found
                        } else {
                            st.deleteAccount(targetAcc.id);
                            result = ResultCode.OK;
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("admin unregister", e);
                    result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                }
                final Records.Account acc = targetAcc;
                final ResultCode res = result;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK) {
                            auditAdmin(cs, "unregister", target, acc == null ? "NOT_FOUND" : "ERROR",
                                    res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                            return;
                        }
                        String canonical = acc.usernameCanonical;
                        AuthSession online = onlineSessionByLower(lower);
                        if (online != null) {
                            if (online.state == AuthState.AUTHENTICATED) {
                                fireLogout(online, LogoutReason.ADMIN_RESET);
                                auditLogout(online, LogoutReason.ADMIN_RESET);
                            }
                            online.attemptToken++;
                            online.state = AuthState.UNAUTHENTICATED;
                            kick(online.uuid, "ERR_ADMIN_DISCONNECT", "unilogin.kick.unregistered", 0);
                        }
                        auditAdmin(cs, "unregister", canonical, "SUCCESS", null, null);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("player", canonical);
                        reply(cs, "unilogin.cmd.unregister.success", ph);
                    }
                });
            }
        }, cs);
    }

    private AuthSession onlineSessionByLower(String lower) {
        return sessionByLower(lower);
    }

    private void adminChangePassword(CmdSender cs, String[] args) {
        UniLoginConfig cfg = config();
        if (args.length < 2) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "changepassword", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        final char[] pw = args[1].toCharArray();
        final String canonicalForPolicy = target;
        ResultCode policy = cfg.passwordPolicy().checkNewPassword(pw, canonicalForPolicy);
        if (policy != ResultCode.OK) {
            Arrays.fill(pw, '\0');
            replyErrorForCode(cs, policy, cfg);
            auditAdmin(cs, "changepassword", target, "DENIED", policy.name(), null);
            return;
        }
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result;
                Records.Account acc = null;
                try {
                    if (st == null) {
                        result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    } else {
                        acc = st.findAccountByUsernameLower(lower);
                        if (acc == null) {
                            result = ResultCode.ERR_NOT_REGISTERED;
                        } else {
                            String newHash = BCryptSha256.hash(pw, config().security.hash.bcryptCost);
                            st.changePassword(acc.id, null, newHash, System.currentTimeMillis(), true);
                            result = ResultCode.OK;
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("admin changepassword", e);
                    result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } catch (RuntimeException e) {
                    LOG.error("UniLogin admin changepassword failed ({})", e.getClass().getSimpleName());
                    result = ResultCode.ERR_INTERNAL;
                } finally {
                    Arrays.fill(pw, '\0');
                }
                final Records.Account account = acc;
                final ResultCode res = result;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK) {
                            auditAdmin(cs, "changepassword", target, account == null ? "NOT_FOUND" : "ERROR",
                                    res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                            return;
                        }
                        String canonical = account.usernameCanonical;
                        AuthSession online = onlineSessionByLower(lower);
                        if (online != null && online != (cs.player == null ? null : sessions.get(cs.player.getUniqueID()))) {
                            if (online.state == AuthState.AUTHENTICATED) {
                                fireLogout(online, LogoutReason.ADMIN_PASSWORD_CHANGE);
                                auditLogout(online, LogoutReason.ADMIN_PASSWORD_CHANGE);
                            }
                            online.attemptToken++;
                            if (online.state == AuthState.AUTHENTICATED) {
                                sendWire(online.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_ADMIN_DISCONNECT, 0)));
                            }
                            kick(online.uuid, "ERR_ADMIN_DISCONNECT", "unilogin.kick.passwordChanged", 0);
                        }
                        auditPasswordChangeFor(cs, canonical);
                        auditAdmin(cs, "changepassword", canonical, "SUCCESS", null, null);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("player", canonical);
                        reply(cs, "unilogin.cmd.changepassword.success", ph);
                    }
                });
            }
        }, cs);
    }

    private void adminForceLogin(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "forcelogin", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        AuthSession online = onlineSessionByLower(lower);
        if (online == null || online.state == AuthState.AUTHENTICATED || online.exempt) {
            auditAdmin(cs, "forcelogin", target, "DENIED", "ERR_TARGET_NOT_ONLINE", null);
            reply(cs, "unilogin.error.target_not_online", null);
            return;
        }
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, online.uuid, online.name, online.authSource,
                AuthMethod.FORCE_LOGIN, false))) {
            fireFailure(online, AuthMethod.FORCE_LOGIN, AuthFailureReason.PREAUTH_DENIED, 0, 0);
            sendWire(online.uuid, Frames.toWire(new Frames.Kick(ResultCode.ERR_PREAUTH_DENIED, 0)));
            kick(online.uuid, "ERR_PREAUTH_DENIED", "unilogin.kick.preauthDenied", 0);
            auditAdmin(cs, "forcelogin", online.name, "DENIED", "ERR_PREAUTH_DENIED", null);
            return;
        }
        final AuthSession ss = online;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                AuthOutcome out = new AuthOutcome();
                out.action = 0;
                out.method = AuthMethod.FORCE_LOGIN;
                try {
                    Storage st = storage;
                    if (st == null) {
                        out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    } else {
                        Records.Account a = st.findAccountByUsernameLower(lower);
                        if (a == null) {
                            out.code = ResultCode.ERR_NOT_REGISTERED;
                        } else if (a.banUntil > System.currentTimeMillis()) {
                            out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                            out.banRemaining = a.banUntil - System.currentTimeMillis();
                        } else {
                            Records.LoginUpdate u = new Records.LoginUpdate();
                            u.accountId = a.id;
                            u.loginIp = ss.ip;
                            u.now = System.currentTimeMillis();
                            Records.Account after = st.recordLoginSuccess(u);
                            out.code = ResultCode.OK;
                            out.source = AuthSession.toSource(after.authSource);
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("forcelogin", e);
                    out.code = ResultCode.ERR_STORAGE_UNAVAILABLE;
                }
                final AuthOutcome res = out;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res.code == ResultCode.OK) {
                            ss.attemptToken++;
                            ss.keyPair = null;
                            ss.nonces.clear();
                            ss.nonceLedgerCurrent = null;
                            ss.inFlight = false;
                            ss.pendingRequestId = 0;
                            ss.anchored = false;
                            ss.guiOpen = false;
                            finalizeSuccess(ss, AuthMethod.FORCE_LOGIN, res.source == null ? ss.authSource : res.source,
                                    0, 0L, AuthMethod.FORCE_LOGIN.wireValue());
                            auditAdmin(cs, "forcelogin", ss.name, "SUCCESS", null, null);
                            Map<String, String> ph = new HashMap<String, String>();
                            ph.put("player", ss.name);
                            reply(cs, "unilogin.cmd.forcelogin.success", ph);
                        } else if (res.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED) {
                            auditAdmin(cs, "forcelogin", ss.name, "DENIED", res.code.name(), null);
                            reply(cs, "unilogin.error.account_temp_banned", minutesPh(res.banRemaining));
                        } else if (res.code == ResultCode.ERR_NOT_REGISTERED) {
                            auditAdmin(cs, "forcelogin", ss.name, "DENIED", res.code.name(), null);
                            reply(cs, "unilogin.error.target_not_found", null);
                        } else {
                            auditAdmin(cs, "forcelogin", ss.name, "ERROR", res.code.name(), null);
                            replyErrorForCode(cs, res.code, config());
                        }
                    }
                });
            }
        }, cs);
    }

    private static final class PendingMigration {
        final String uuid;
        final long seenAt;

        PendingMigration(String uuid, long seenAt) {
            this.uuid = uuid;
            this.seenAt = seenAt;
        }
    }

    private void rememberMigration(String lower, String uuid, UniLoginConfig cfg) {
        if (pendingMigrations.size() >= 1024) {
            String oldest = null;
            long ts = Long.MAX_VALUE;
            for (Map.Entry<String, PendingMigration> e : pendingMigrations.entrySet()) {
                if (e.getValue().seenAt < ts) {
                    ts = e.getValue().seenAt;
                    oldest = e.getKey();
                }
            }
            if (oldest != null) {
                pendingMigrations.remove(oldest);
            }
        }
        pendingMigrations.put(lower, new PendingMigration(uuid, System.currentTimeMillis()));
    }

    private PendingMigration validPendingMigration(String lower, UniLoginConfig cfg) {
        PendingMigration pm = pendingMigrations.get(lower);
        if (pm == null) {
            return null;
        }
        long ttl = cfg.premium.migration.pendingTtlMinutes * 60_000L;
        if (System.currentTimeMillis() - pm.seenAt > ttl) {
            pendingMigrations.remove(lower);
            return null;
        }
        return pm;
    }

    private void adminUnban(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "unban", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String ip = parseIpLiteral(target);
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                boolean ipTarget = ip != null;
                boolean changed = false;
                String canonical = null;
                try {
                    if (st != null) {
                        if (ipTarget) {
                            changed = st.unbanIp(ip, System.currentTimeMillis());
                            result = ResultCode.OK;
                        } else {
                            Records.Account a = st.findAccountByUsernameLower(target.toLowerCase(Locale.ROOT));
                            if (a == null) {
                                result = ResultCode.ERR_NOT_REGISTERED;
                            } else {
                                canonical = a.usernameCanonical;
                                changed = st.unbanAccount(a.id, System.currentTimeMillis());
                                result = ResultCode.OK;
                            }
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("unban", e);
                    result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                }
                final ResultCode res = result;
                final boolean ipT = ipTarget;
                final boolean ch = changed;
                final String canon = canonical;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK) {
                            auditAdmin(cs, "unban", ipT ? ip : target, res == ResultCode.ERR_NOT_REGISTERED ? "NOT_FOUND" : "ERROR",
                                    res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                            return;
                        }
                        Map<String, Object> detail = new HashMap<String, Object>();
                        detail.put("targetType", ipT ? "IP" : "ACCOUNT");
                        auditAdmin(cs, "unban", ipT ? ip : canon, "SUCCESS", null, detail);
                        auditEvent("UNBAN", "INFO", "SYSTEM", null, null, ipT ? "ip" : "account",
                                ipT ? ip : canon, null, "SUCCESS", null, detail);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("player", canon == null ? target : canon);
                        ph.put("ip", ip == null ? target : ip);
                        if (!ch) {
                            reply(cs, "unilogin.cmd.unban.noop", ph);
                        } else if (ipT) {
                            reply(cs, "unilogin.cmd.unban.ip.success", ph);
                        } else {
                            reply(cs, "unilogin.cmd.unban.account.success", ph);
                        }
                    }
                });
            }
        }, cs);
    }

    private void adminInfo(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "info", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                final Records.Account a;
                final ResultCode res;
                try {
                    if (st == null) {
                        a = null;
                        res = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    } else {
                        a = st.findAccountByUsernameLower(lower);
                        res = a == null ? ResultCode.ERR_NOT_REGISTERED : ResultCode.OK;
                    }
                } catch (StorageException e) {
                    logStorageError("info", e);
                    completeOnMain(new Runnable() {
                        @Override
                        public void run() {
                            replyErrorForCode(cs, ResultCode.ERR_STORAGE_UNAVAILABLE, config());
                        }
                    });
                    return;
                }
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK || a == null) {
                            reply(cs, "unilogin.error.target_not_found", null);
                            auditAdmin(cs, "info", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                            return;
                        }
                        sendInfo(cs, a);
                        Map<String, Object> detail = new HashMap<String, Object>();
                        detail.put("registered", true);
                        detail.put("source", a.authSource);
                        detail.put("banned", a.banUntil > System.currentTimeMillis());
                        auditAdmin(cs, "info", a.usernameCanonical, "SUCCESS", null, detail);
                    }
                });
            }
        }, cs);
    }

    private void sendInfo(CmdSender cs, Records.Account a) {
        UniLoginConfig cfg = config();
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("player", a.usernameCanonical);
        reply(cs, "unilogin.cmd.info.header", ph);
        ph = new HashMap<String, String>();
        ph.put("value", i18n.raw(csLocale(cs), "unilogin.cmd.value.yes"));
        reply(cs, "unilogin.cmd.info.registered", ph);
        ph = new HashMap<String, String>();
        ph.put("value", a.authSource);
        reply(cs, "unilogin.cmd.info.source", ph);
        ph = new HashMap<String, String>();
        String uuidValue = a.uuid != null ? a.uuid : (a.offlineUuid != null ? a.offlineUuid
                : i18n.raw(csLocale(cs), "unilogin.cmd.value.none"));
        ph.put("value", uuidValue);
        reply(cs, "unilogin.cmd.info.uuid", ph);
        long now = System.currentTimeMillis();
        ph = new HashMap<String, String>();
        ph.put("time", formatTime(a.registerTime));
        ph.put("ip", "ADMIN".equals(a.registerIp) ? "-" : (a.registerIp == null ? "?" : a.registerIp));
        reply(cs, "unilogin.cmd.info.register", ph);
        ph = new HashMap<String, String>();
        ph.put("time", a.lastLoginTime <= 0 ? i18n.raw(csLocale(cs), "unilogin.cmd.value.never") : formatTime(a.lastLoginTime));
        ph.put("ip", a.lastLoginIp == null ? i18n.raw(csLocale(cs), "unilogin.cmd.value.none") : a.lastLoginIp);
        reply(cs, "unilogin.cmd.info.lastLogin", ph);
        ph = new HashMap<String, String>();
        ph.put("count", Integer.toString(a.failedAttempts));
        reply(cs, "unilogin.cmd.info.failures", ph);
        ph = new HashMap<String, String>();
        if (a.banUntil > now) {
            ph.put("value", i18n.fill(i18n.raw(csLocale(cs), "unilogin.cmd.value.banRemaining"),
                    Collections.singletonMap("minutes", Long.toString((a.banUntil - now + 59999) / 60000))));
        } else {
            ph.put("value", i18n.raw(csLocale(cs), "unilogin.cmd.value.none"));
        }
        reply(cs, "unilogin.cmd.info.ban", ph);
        ph = new HashMap<String, String>();
        if (a.sessionIp != null && a.sessionExpireTime > now) {
            ph.put("value", i18n.fill(i18n.raw(csLocale(cs), "unilogin.cmd.value.sessionActive"),
                    Collections.singletonMap("time", formatTime(a.sessionExpireTime))));
        } else {
            ph.put("value", i18n.raw(csLocale(cs), "unilogin.cmd.value.sessionNone"));
        }
        reply(cs, "unilogin.cmd.info.session", ph);
    }

    private void adminBindUuid(CmdSender cs, String[] args) {
        if (args.length != 2) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "binduuid", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        final String uuidRaw = args[1];
        final String uuid = canonicalUuid(uuidRaw);
        if (uuid == null) {
            reply(cs, "unilogin.error.invalid_argument", null);
            auditAdmin(cs, "binduuid", target, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                Records.Account acc = null;
                try {
                    if (st != null) {
                        acc = st.findAccountByUsernameLower(lower);
                        if (acc == null) {
                            result = ResultCode.ERR_NOT_REGISTERED;
                        } else if (uuid.equals(acc.offlineUuid)) {
                            result = ResultCode.ERR_BAD_REQUEST;
                        } else {
                            st.adminBindUuid(acc.id, uuid, System.currentTimeMillis());
                            result = ResultCode.OK;
                        }
                    }
                } catch (StorageException e) {
                    if (e.kind == StorageException.Kind.UUID_IN_USE) {
                        result = ResultCode.ERR_IDENTITY_CONFLICT;
                    } else if (e.kind == StorageException.Kind.UUID_ALREADY_BOUND) {
                        result = ResultCode.ERR_IDENTITY_CONFLICT;
                    } else {
                        logStorageError("binduuid", e);
                        result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    }
                }
                final Records.Account account = acc;
                final ResultCode res = result;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res == ResultCode.OK) {
                            String canonical = account.usernameCanonical;
                            AuthSession online = onlineSessionByLower(lower);
                            if (online != null) {
                                online.attemptToken++;
                                online.sessionInvalidated();
                            }
                            Map<String, Object> detail = new HashMap<String, Object>();
                            detail.put("oldSource", "OFFLINE");
                            detail.put("newSource", "PREMIUM_VERIFIED");
                            detail.put("boundUuid", uuid);
                            auditEvent("MIGRATION", "INFO", cs.name, cs.uuid, cs.ip, "admin_binduuid",
                                    canonical, uuid, "SUCCESS", null, detail);
                            auditAdmin(cs, "binduuid", canonical, "SUCCESS", null, detail);
                            Map<String, String> ph = new HashMap<String, String>();
                            ph.put("player", canonical);
                            ph.put("uuid", uuid);
                            reply(cs, "unilogin.cmd.binduuid.success", ph);
                        } else {
                            auditAdmin(cs, "binduuid", target, "ERROR", res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else if (res == ResultCode.ERR_IDENTITY_CONFLICT) {
                                reply(cs, "unilogin.error.uuid_in_use", null);
                            } else if (res == ResultCode.ERR_BAD_REQUEST) {
                                reply(cs, "unilogin.error.invalid_argument", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                        }
                    }
                });
            }
        }, cs);
    }

    private void adminMigrate(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "migrate", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        final PendingMigration pm = validPendingMigration(lower, config());
        if (pm == null) {
            reply(cs, "unilogin.error.no_pending_migration", null);
            auditAdmin(cs, "migrate", target, "DENIED", "ERR_NO_PENDING_MIGRATION", null);
            return;
        }
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                Records.Account acc = null;
                try {
                    if (st != null) {
                        acc = st.findAccountByUsernameLower(lower);
                        if (acc == null) {
                            result = ResultCode.ERR_NOT_REGISTERED;
                        } else if (acc.uuid != null && !acc.uuid.equals(pm.uuid)) {
                            result = ResultCode.ERR_IDENTITY_CONFLICT;
                        } else if (acc.uuid == null && !"OFFLINE".equals(acc.authSource)) {
                            result = ResultCode.ERR_IDENTITY_CONFLICT;
                        } else {
                            st.adminBindUuid(acc.id, pm.uuid, System.currentTimeMillis());
                            result = ResultCode.OK;
                        }
                    }
                } catch (StorageException e) {
                    if (e.kind == StorageException.Kind.UUID_IN_USE || e.kind == StorageException.Kind.UUID_ALREADY_BOUND) {
                        result = ResultCode.ERR_IDENTITY_CONFLICT;
                    } else {
                        logStorageError("migrate", e);
                        result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                    }
                }
                final Records.Account account = acc;
                final ResultCode res = result;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res == ResultCode.OK) {
                            pendingMigrations.remove(lower);
                            String canonical = account.usernameCanonical;
                            AuthSession online = onlineSessionByLower(lower);
                            if (online != null) {
                                online.attemptToken++;
                                online.sessionInvalidated();
                            }
                            Map<String, Object> detail = new HashMap<String, Object>();
                            detail.put("oldSource", "OFFLINE");
                            detail.put("newSource", "PREMIUM_VERIFIED");
                            detail.put("boundUuid", pm.uuid);
                            auditEvent("MIGRATION", "INFO", cs.name, cs.uuid, cs.ip, "admin_migrate", canonical,
                                    pm.uuid, "SUCCESS", null, detail);
                            auditAdmin(cs, "migrate", canonical, "SUCCESS", null, detail);
                            Map<String, String> ph = new HashMap<String, String>();
                            ph.put("player", canonical);
                            ph.put("uuid", pm.uuid);
                            reply(cs, "unilogin.cmd.migrate.success", ph);
                        } else {
                            auditAdmin(cs, "migrate", target, "ERROR", res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                        }
                    }
                });
            }
        }, cs);
    }

    private void adminReload(CmdSender cs) {
        ConfigManager.ReloadResult rr = configs.reload();
        if (rr.ok) {
            rebuildLanguage();
            rebuildAliases(config());
            refreshProxyMode(config());
            refreshIsolationMode(config());
            if (audit != null) {
                audit.reload(auditSettings(config()));
            }
            reply(cs, "unilogin.cmd.reload.success", null);
            if (!rr.invalidKeys.isEmpty()) {
                Map<String, String> ph = new HashMap<String, String>();
                ph.put("count", Integer.toString(rr.invalidKeys.size()));
                ph.put("keys", joinKeys(rr.invalidKeys));
                reply(cs, "unilogin.cmd.reload.ignored", ph);
            }
            if (!rr.restartRequired.isEmpty()) {
                Map<String, String> ph = new HashMap<String, String>();
                ph.put("keys", joinKeys(rr.restartRequired));
                reply(cs, "unilogin.cmd.reload.restartRequired", ph);
            }
            Map<String, Object> detail = new HashMap<String, Object>();
            detail.put("changedKeys", rr.invalidKeys);
            detail.put("restartRequired", rr.restartRequired);
            auditAdmin(cs, "reload", null, "SUCCESS", null, detail);
            refreshReminderHudOnReload();
        } else {
            reply(cs, "unilogin.error.internal_error", null);
            auditAdmin(cs, "reload", null, "ERROR", "CONFIG_RELOAD_FAILED", null);
        }
    }

    /**
     * UX_STANDARD 3 reload semantics: apply reminder display/interval immediately for locked
     * CHAT sessions. A fresh ModeState clears any existing title HUD; sendTitleHint re-arms
     * it only when the reloaded config still has display=title with interval&gt;0. Also
     * resets the period-reminder countdown. GUI-mode / authenticated / exempt sessions are
     * left untouched.
     */
    private void refreshReminderHudOnReload() {
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        for (AuthSession s : sessions.values()) {
            if (s == null || s.closed) {
                continue;
            }
            boolean eligible = s.state == AuthState.UNAUTHENTICATED && s.uiMode == AuthSession.MODE_CHAT;
            if (!eligible) {
                clearTitle(s);
                s.reminderActive = false;
                s.chatLoginNextAt = 0L;
                continue;
            }
            try {
                if (s.hello && s.clientCompatible) {
                    sendWire(s.uuid, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                            Frames.REASON_SERVER_DEFAULT, (int) s.remainingSeconds(now))));
                }
                if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                    boolean titleOn = cfg.ui.chatLogin.showTitle;
                    boolean chatOn = cfg.ui.chatLogin.showChat;
                    int interval = cfg.protocol.chatReminderIntervalSeconds;
                    clearTitle(s);
                    s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode,
                            cfg.ui.chatLogin.showTitle, cfg.ui.chatLogin.showChat, interval);
                    s.chatLoginNextAt = (chatOn && interval > 0) ? now + interval * 1000L : 0L;
                    if (titleOn) {
                        sendTitleHint(s);
                    } else {
                        s.reminderNextAt = 0L;
                    }
                    continue;
                }
                if (persistentTitleEnabled(cfg)) {
                    if (s.titleShown && s.titleForm == s.form) {
                        resendReminderTrio(s, now);
                    } else {
                        clearTitle(s);
                        sendTitleHint(s);
                    }
                } else {
                    clearTitle(s);
                    s.reminderNextAt = now + Math.max(1, cfg.protocol.chatReminderIntervalSeconds) * 1000L;
                }
            } catch (RuntimeException ignored) {
                // a single session failure must not abort reload
            }
        }
    }
    private static final class PendingPurge {
        final int days;
        final long expiresAt;

        PendingPurge(int days, long expiresAt) {
            this.days = days;
            this.expiresAt = expiresAt;
        }
    }

    private void adminPurge(CmdSender cs, String[] args) {
        UniLoginConfig cfg = config();
        if (args.length < 1 || args.length > 2) {
            replyUsage(cs, "unilogin.cmd.usage.purge");
            auditAdmin(cs, "purge", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        int days;
        try {
            days = Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            replyUsage(cs, "unilogin.cmd.usage.purge");
            return;
        }
        if (days < cfg.commands.purge.minDays || days > 36500) {
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("minDays", Integer.toString(cfg.commands.purge.minDays));
            reply(cs, "unilogin.error.purge_min_days", ph);
            auditAdmin(cs, "purge", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        boolean confirm = args.length == 2 && "confirm".equalsIgnoreCase(args[1]);
        long now = System.currentTimeMillis();
        if (!confirm) {
            pendingPurges.put(cs.actorKey, new PendingPurge(days, now + cfg.commands.confirmTimeoutSeconds * 1000L));
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("days", Integer.toString(days));
            ph.put("seconds", Integer.toString(cfg.commands.confirmTimeoutSeconds));
            reply(cs, "unilogin.cmd.purge.prompt", ph);
            auditAdmin(cs, "purge", null, "PROMPT", null, null);
            return;
        }
        PendingPurge pp = pendingPurges.get(cs.actorKey);
        if (pp == null || pp.expiresAt < now || pp.days != days) {
            pendingPurges.remove(cs.actorKey);
            reply(cs, "unilogin.error.confirm_required", null);
            auditAdmin(cs, "purge", null, "DENIED", "ERR_CONFIRM_REQUIRED", null);
            return;
        }
        pendingPurges.remove(cs.actorKey);
        final int fdays = days;
        final long fnow = now;
        submitAuth(new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                Records.PurgeResult result = null;
                boolean error = false;
                if (st != null) {
                    try {
                        Set<String> online = new HashSet<String>();
                        for (AuthSession s2 : sessions.values()) {
                            if (!s2.closed) {
                                online.add(s2.nameLower);
                            }
                        }
                        result = st.purge(fdays, online, fnow);
                    } catch (Storage.PurgePartialException e) {
                        result = e.partial;
                        error = true;
                    } catch (StorageException e) {
                        logStorageError("purge", e);
                        error = true;
                    }
                } else {
                    error = true;
                }
                final Records.PurgeResult r = result;
                final boolean err = error;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (r == null) {
                            replyErrorForCode(cs, ResultCode.ERR_STORAGE_UNAVAILABLE, config());
                            auditAdmin(cs, "purge", null, "ERROR", "ERR_STORAGE_UNAVAILABLE", null);
                            return;
                        }
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("days", Integer.toString(fdays));
                        ph.put("accounts", Integer.toString(r.accountsDeleted));
                        ph.put("restores", Integer.toString(r.restoresDeleted));
                        if (err) {
                            reply(cs, "unilogin.cmd.purge.partial", ph);
                        } else if (r.accountsDeleted == 0 && r.restoresDeleted == 0) {
                            reply(cs, "unilogin.cmd.purge.none", ph);
                        } else {
                            reply(cs, "unilogin.cmd.purge.success", ph);
                        }
                        Map<String, Object> detail = new HashMap<String, Object>();
                        detail.put("days", fdays);
                        detail.put("cutoff", fnow - fdays * 86_400_000L);
                        detail.put("accountsDeleted", r.accountsDeleted);
                        detail.put("restoreRowsDeleted", r.restoresDeleted);
                        auditAdmin(cs, "purge", null, err ? "ERROR" : "SUCCESS", null, detail);
                    }
                });
            }
        }, cs);
    }

    // ==================================================================
    // Messaging helpers
    // ==================================================================

    private Map<String, String> prefixPh(AuthSession s) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("prefix", i18n.raw(s.locale, "unilogin.chat.prefix"));
        return ph;
    }

    private Map<String, String> maxPh(UniLoginConfig cfg) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("min", Integer.toString(cfg.security.password.minLength));
        ph.put("max", Integer.toString(cfg.security.password.maxLength));
        ph.put("limit", Integer.toString(cfg.registration.maxAccountsPerIp));
        ph.put("attempts", "0");
        return ph;
    }

    private Map<String, String> minutesPh(long remainingMs) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("minutes", Long.toString(Math.max(1, (remainingMs + 59999) / 60000)));
        return ph;
    }

    private String csLocale(CmdSender cs) {
        if (cs.player != null) {
            AuthSession s = sessions.get(cs.player.getUniqueID());
            if (s != null && s.locale != null) {
                return s.locale;
            }
        }
        return config().language.defaultLocale;
    }

    private String effectiveLocale(AuthSession s) {
        return s.locale != null ? s.locale : config().language.defaultLocale;
    }

    private void reply(CmdSender cs, String key, Map<String, String> placeholders) {
        String locale = csLocale(cs);
        Map<String, String> ph = placeholders == null ? new HashMap<String, String>()
                : new HashMap<String, String>(placeholders);
        I18n.Message m = cs.player != null ? i18n.renderChat(locale, key, ph)
                : i18n.render(locale, key, ph);
        ITextComponent comp = toComponent(m);
        try {
            if (cs.player != null) {
                // Locked-phase privacy filter: command feedback/error replies to a player are
                // UniLogin's own chat lines and must be delivered even before authentication
                // (e.g. wrong-password errors, usage, permission denials). Route through the
                // own-chat bypass on the connection's event loop for the same reason as sendChat.
                runOwnChatOnEventLoop(cs.player, new Runnable() {
                    @Override
                    public void run() {
                        cs.sender.addChatMessage(comp);
                    }
                });
            } else {
                cs.sender.addChatMessage(comp);
            }
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send command feedback ({})", e.getClass().getSimpleName());
        }
    }

    private void replyUsage(CmdSender cs, String usageKey) {
        String locale = csLocale(cs);
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("usage", i18n.raw(locale, usageKey));
        reply(cs, "unilogin.error.usage", ph);
    }

    private void replyErrorForCode(CmdSender cs, ResultCode code, UniLoginConfig cfg) {
        if (code == null) {
            reply(cs, "unilogin.error.generic", null);
            return;
        }
        if (code == ResultCode.ERR_NOT_REGISTERED && !(cs.player == null)) {
            // login against an unregistered account: error.not_registered already explains /register
        }
        String key = errorKeyFor(code);
        Map<String, String> ph = maxPh(cfg);
        if (code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || code == ResultCode.ERR_IP_TEMP_BANNED) {
            ph.put("minutes", "1");
        }
        reply(cs, key, ph);
    }

    private static String errorKeyFor(ResultCode code) {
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
            case ERR_REGISTER_DISABLED: return "unilogin.error.register_disabled";
            case ERR_REGISTER_IP_LIMIT: return "unilogin.error.register_ip_limit";
            case ERR_ACCOUNT_TEMP_BANNED: return "unilogin.error.account_temp_banned";
            case ERR_IP_TEMP_BANNED: return "unilogin.error.ip_temp_banned";
            case ERR_TOO_MANY_ATTEMPTS: return "unilogin.error.too_many_attempts";
            case ERR_IDLE_TIMEOUT: return "unilogin.error.idle_timeout";
            case ERR_IDENTITY_CONFLICT: return "unilogin.error.identity_conflict";
            case ERR_STORAGE_UNAVAILABLE: return "unilogin.error.storage_unavailable";
            case ERR_SHUTTING_DOWN: return "unilogin.error.shutting_down";
            case ERR_PREAUTH_DENIED: return "unilogin.error.preauth_denied";
            case ERR_RESTORE_FAILED: return "unilogin.error.restore_failed";
            default: return "unilogin.error.generic";
        }
    }

    private void sendChat(AuthSession s, String key, Map<String, String> placeholders) {
        EntityPlayerMP p = onlinePlayer(s.uuid);
        if (p == null) {
            return;
        }
        String locale = effectiveLocale(s);
        Map<String, String> ph = placeholders == null ? new HashMap<String, String>()
                : new HashMap<String, String>(placeholders);
        if (!ph.containsKey("prefix") && key.startsWith("unilogin.chat.")) {
            ph.put("prefix", i18n.raw(locale, "unilogin.chat.prefix"));
        }
        if (!ph.containsKey("guiButton")) {
            ph.put("guiButton", s.hello && s.clientCompatible ? i18n.rawButton(locale) : "");
        }
        I18n.Message m = i18n.renderChat(locale, key, ph);
        final ITextComponent component = toComponent(m);
        try {
            // Mark as UniLogin's own chat line: the locked-phase outbound privacy filter
            // drops all other S02 chat (other players / join-leave / death) but must always
            // deliver our guide, errors, success confirmations and the single logout line.
            runOwnChatOnEventLoop(p, new Runnable() {
                @Override
                public void run() {
                    p.addChatMessage(component);
                }
            });
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send chat message ({})", e.getClass().getSimpleName());
        }
    }

    private ITextComponent toComponent(I18n.Message m) {
        TextComponentString root = new TextComponentString("");
        for (I18n.Span s : m.spans) {
            TextComponentString t = new TextComponentString(s.text);
            Style st = new Style();
            if (s.color != null) {
                TextFormatting f = colorOf(s.color);
                if (f != null) {
                    st.setColor(f);
                }
            }
            if (s.bold) {
                st.setBold(Boolean.TRUE);
            }
            if (s.italic) {
                st.setItalic(Boolean.TRUE);
            }
            if (s.underline) {
                st.setUnderlined(Boolean.TRUE);
            }
            if (s.strikethrough) {
                st.setStrikethrough(Boolean.TRUE);
            }
            if (s.obfuscated) {
                st.setObfuscated(Boolean.TRUE);
            }
            if (s.clickCommand != null) {
                st.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, s.clickCommand));
                if (s.hoverText != null) {
                    st.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new TextComponentString(s.hoverText)));
                }
            }
            t.setStyle(st);
            root.appendSibling(t);
        }
        return root;
    }

    private static TextFormatting colorOf(String name) {
        if ("black".equals(name)) return TextFormatting.BLACK;
        if ("dark_blue".equals(name)) return TextFormatting.DARK_BLUE;
        if ("dark_green".equals(name)) return TextFormatting.DARK_GREEN;
        if ("dark_aqua".equals(name)) return TextFormatting.DARK_AQUA;
        if ("dark_red".equals(name)) return TextFormatting.DARK_RED;
        if ("dark_purple".equals(name)) return TextFormatting.DARK_PURPLE;
        if ("gold".equals(name)) return TextFormatting.GOLD;
        if ("gray".equals(name)) return TextFormatting.GRAY;
        if ("dark_gray".equals(name)) return TextFormatting.DARK_GRAY;
        if ("blue".equals(name)) return TextFormatting.BLUE;
        if ("green".equals(name)) return TextFormatting.GREEN;
        if ("aqua".equals(name)) return TextFormatting.AQUA;
        if ("red".equals(name)) return TextFormatting.RED;
        if ("light_purple".equals(name)) return TextFormatting.LIGHT_PURPLE;
        if ("yellow".equals(name)) return TextFormatting.YELLOW;
        if ("white".equals(name)) return TextFormatting.WHITE;
        return null;
    }

    private void sendWire(UUID uuid, byte[] wire) {
        EntityPlayerMP p = onlinePlayer(uuid);
        if (p != null) {
            NetworkChannel.sendToPlayer(p, wire);
        }
    }

    private void kick(UUID uuid, String codeName, String i18nKey, long banMs) {
        AuthSession s = sessions.get(uuid);
        if (s != null) {
            clearTitle(s);
            s.closed = true;
            s.state = AuthState.UNAUTHENTICATED;
            s.inFlight = false;
            s.keyPair = null;
            s.nonces.clear();
            s.nonceLedgerCurrent = null;
        }
        EntityPlayerMP p = onlinePlayer(uuid);
        if (p != null) {
            restoreVitals(p, s);
            String locale = s != null ? effectiveLocale(s) : config().language.defaultLocale;
            Map<String, String> ph = new HashMap<String, String>();
            if (banMs > 0) {
                ph.put("minutes", Long.toString(Math.max(1, (banMs + 59999) / 60000)));
            }
            if ("unilogin.kick.timeout".equals(i18nKey)) {
                ph.put("seconds", Integer.toString(config().protocol.authTimeoutSeconds));
            }
            String text = i18n.plain(locale, i18nKey, ph);
            try {
                p.connection.kickPlayerFromServer(text);
            } catch (RuntimeException e) {
                LOG.warn("UniLogin: kick failed ({})", e.getClass().getSimpleName());
            }
        }
        removeSession(uuid);
    }

    private void kickVanilla(EntityPlayerMP p, String i18nKey) {
        String locale = config().language.defaultLocale;
        try {
            p.connection.kickPlayerFromServer(i18n.plain(locale, i18nKey,
                    Collections.<String, String>emptyMap()));
        } catch (RuntimeException ignored) {
            // ignored
        }
    }

    // ==================================================================
    // Event helpers / audit
    // ==================================================================

    private void fireSuccess(AuthSession s, AuthMethod method, AuthSource source) {
        ApiRegistry.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), s.uuid, s.name,
                source, method));
    }

    private void fireFailure(AuthSession s, AuthMethod method, AuthFailureReason reason, int failedAttempts,
                             long banMs) {
        ApiRegistry.dispatch(new UniLoginAuthFailureEvent(System.currentTimeMillis(), s.uuid, s.name, method,
                reason, failedAttempts, banMs));
    }

    private void fireRegister(AuthSession s, AuthSource source, RegistrationTrigger trigger) {
        ApiRegistry.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), s.uuid, s.name, source, trigger));
    }

    private void fireRegisterByName(String name, UUID uuid, AuthSource source, RegistrationTrigger trigger) {
        ApiRegistry.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), uuid, name, source, trigger));
    }

    private void fireLogout(AuthSession s, LogoutReason reason) {
        ApiRegistry.dispatch(new UniLoginLogoutEvent(System.currentTimeMillis(), s.uuid, s.name, reason));
    }

    private static AuthFailureReason reasonFor(ResultCode code, boolean banned) {
        if (code == null) {
            return AuthFailureReason.OTHER;
        }
        switch (code) {
            case ERR_INVALID_PASSWORD: return AuthFailureReason.INVALID_PASSWORD;
            case ERR_NOT_REGISTERED: return AuthFailureReason.NOT_REGISTERED;
            case ERR_ALREADY_REGISTERED: return AuthFailureReason.ALREADY_REGISTERED;
            case ERR_PASSWORD_TOO_SHORT:
            case ERR_PASSWORD_TOO_LONG:
            case ERR_PASSWORD_CHARSET:
            case ERR_PASSWORD_EQUALS_USERNAME:
            case ERR_PASSWORD_WEAK: return AuthFailureReason.PASSWORD_POLICY;
            case ERR_CONFIRM_MISMATCH: return AuthFailureReason.PASSWORD_MISMATCH;
            case ERR_USERNAME_MISMATCH: return AuthFailureReason.USERNAME_MISMATCH;
            case ERR_RATE_LIMITED: return AuthFailureReason.RATE_LIMITED;
            case ERR_REQUEST_IN_FLIGHT: return AuthFailureReason.IN_FLIGHT;
            case ERR_SERVER_BUSY: return AuthFailureReason.SERVER_BUSY;
            case ERR_ALREADY_AUTHENTICATED: return AuthFailureReason.ALREADY_AUTHENTICATED;
            case ERR_REGISTER_DISABLED: return AuthFailureReason.REGISTER_DISABLED;
            case ERR_REGISTER_IP_LIMIT: return AuthFailureReason.REGISTER_IP_LIMIT;
            case ERR_ACCOUNT_TEMP_BANNED: return AuthFailureReason.ACCOUNT_TEMP_BANNED;
            case ERR_IP_TEMP_BANNED: return AuthFailureReason.IP_TEMP_BANNED;
            case ERR_TOO_MANY_ATTEMPTS: return AuthFailureReason.TOO_MANY_ATTEMPTS;
            case ERR_IDLE_TIMEOUT: return AuthFailureReason.TIMEOUT;
            case ERR_IDENTITY_CONFLICT: return AuthFailureReason.IDENTITY_CONFLICT;
            case ERR_STORAGE_UNAVAILABLE: return AuthFailureReason.STORAGE_UNAVAILABLE;
            case ERR_SHUTTING_DOWN: return AuthFailureReason.SHUTTING_DOWN;
            case ERR_PREAUTH_DENIED: return AuthFailureReason.PREAUTH_DENIED;
            case ERR_RESTORE_FAILED: return AuthFailureReason.RESTORE_FAILED;
            case ERR_INTERNAL: return AuthFailureReason.INTERNAL_ERROR;
            default: return AuthFailureReason.OTHER;
        }
    }

    private AuditLog.Event actor(String actor) {
        return null;
    }

    private void audit(AuditLog.Event ignored, Object ignored2, String action, String target, String targetUuid,
                       String result, String reason, Map<String, Object> detail) {
        // helper kept for call-site symmetry: default to SYSTEM actor
        auditEvent("ADMIN_CMD", "INFO", "SYSTEM", null, null, action, target, targetUuid, result, reason, detail);
    }

    private void auditEvent(String event, String level, String actorName, String actorUuid, String actorIp,
                            String action, String target, String targetUuid, String result, String reason,
                            Map<String, Object> detail) {
        if (audit == null) {
            return;
        }
        audit.log(new AuditLog.Event(event, level, actorName, actorUuid, actorIp, action, target, targetUuid,
                result, reason, detail));
    }

    private void auditAdmin(CmdSender cs, String action, String target, String result, String reason,
                            Map<String, Object> detail) {
        auditEvent("ADMIN_CMD", "INFO", cs.player == null ? "CONSOLE" : cs.name, cs.uuid, cs.ip, action,
                target, null, result, reason, detail);
    }

    private void auditIdentityConflict(AuthSession s, String action) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("policy", config().premium.conflictPolicy);
        d.put("incomingUuid", s.uuid.toString());
        auditEvent("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, s.ip, action, s.name, s.uuid.toString(),
                "DENIED", "ERR_IDENTITY_CONFLICT", d);
    }

    private void auditTempBan(String dimension, String name, String ip, Records.FailureOutcome fo,
                              UniLoginConfig cfg) {
        Map<String, Object> d = new HashMap<String, Object>();
        if ("account".equals(dimension)) {
            d.put("failedAttempts", fo.accountFailedAttempts);
            d.put("threshold", cfg.bans.account.threshold);
            d.put("windowSeconds", cfg.bans.account.windowSeconds);
            d.put("banSeconds", cfg.bans.account.banSeconds);
            d.put("banUntil", fo.accountBanUntil);
        } else {
            d.put("failedAttempts", fo.ipFailedAttempts);
            d.put("threshold", cfg.bans.ip.threshold);
            d.put("windowSeconds", cfg.bans.ip.windowSeconds);
            d.put("banSeconds", cfg.bans.ip.banSeconds);
            d.put("banUntil", fo.ipBanUntil);
        }
        auditEvent("TEMP_BAN", "INFO", "SYSTEM", null, null, dimension, "account".equals(dimension) ? name : ip,
                null, "SUCCESS", "account".equals(dimension) ? "ERR_ACCOUNT_TEMP_BANNED" : "ERR_IP_TEMP_BANNED", d);
    }

    private void auditRegister(String name, String uuid, String source, String ip, String action) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("authSource", source);
        d.put("registerIp", ip);
        auditEvent("REGISTER", "INFO", "SYSTEM", null, null, action, name, uuid, "SUCCESS", null, d);
    }

    private void auditPremiumRename(AuthSession s, String oldName, String newName) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("oldUsername", oldName);
        d.put("newUsername", newName);
        auditEvent("PREMIUM_RENAME", "INFO", "SYSTEM", null, s.ip, "premium_rename", newName,
                s.uuid.toString(), "SUCCESS", null, d);
    }

    private void auditMigration(AuthSession s, AuthSource oldSource, AuthSource newSource) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("oldSource", oldSource == null ? "OFFLINE" : oldSource.name());
        d.put("newSource", newSource == null ? "UNKNOWN" : newSource.name());
        d.put("boundUuid", s.uuid.toString());
        auditEvent("MIGRATION", "INFO", "SYSTEM", null, s.ip, "auto_password", s.name, s.uuid.toString(),
                "SUCCESS", null, d);
    }

    private void auditLogout(AuthSession s, LogoutReason reason) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("reason", reason.name());
        auditEvent("LOGOUT", "INFO", s.name, s.uuid.toString(), s.ip, reason.name(), s.name,
                s.uuid.toString(), "SUCCESS", null, d);
    }

    private void auditPasswordChange(AuthSession s, String action) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("actorSelf", true);
        auditEvent("PASSWORD_CHANGE", "INFO", s.name, s.uuid.toString(), s.ip, action, s.name,
                s.uuid.toString(), "SUCCESS", null, d);
    }

    private void auditPasswordChangeFor(CmdSender cs, String target) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("actorSelf", false);
        auditEvent("PASSWORD_CHANGE", "INFO", cs.name, cs.uuid, cs.ip, "admin", target, null, "SUCCESS", null, d);
    }

    private void auditUnregister(AuthSession s, String action) {
        auditEvent("LOGOUT", "INFO", s.name, s.uuid.toString(), s.ip, "SELF_UNREGISTER", s.name,
                s.uuid.toString(), "SUCCESS", null, null);
    }

    private void logStorageError(String action, StorageException e) {
        LOG.error("UniLogin storage error during {} ({})", action, e.kind);
    }

    // ==================================================================
    // Reload / misc helpers
    // ==================================================================

    private static String joinKeys(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(k);
        }
        return sb.toString();
    }

    private static boolean containsControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private static String offlineUuid(String canonicalName) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + canonicalName).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String canonicalUuid(String raw) {
        try {
            UUID u = UUID.fromString(raw);
            if (!u.toString().equalsIgnoreCase(raw)) {
                return null;
            }
            return u.toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static char[] decodePassword(byte[] bytes) {
        try {
            String s = new String(bytes, StandardCharsets.UTF_8);
            if (!Arrays.equals(s.getBytes(StandardCharsets.UTF_8), bytes)) {
                return null;
            }
            return s.toCharArray();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean asciiEqualsIgnoreCase(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        for (int i = 0; i < a.length(); i++) {
            char x = a.charAt(i);
            char y = b.charAt(i);
            if (x == y) {
                continue;
            }
            if (x >= 'A' && x <= 'Z') {
                x = (char) (x + 32);
            }
            if (y >= 'A' && y <= 'Z') {
                y = (char) (y + 32);
            }
            if (x != y) {
                return false;
            }
        }
        return true;
    }

    private static boolean strongPremiumSignal(UUID uuid, String name) {
        for (PremiumVerifier v : ApiRegistry.verifierSnapshot()) {
            try {
                PremiumStatus st = v.getStatus(uuid, name);
                if (st != null && st.isPremium()) {
                    return true;
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin PremiumVerifier {} failed ({})", v.getClass().getName(), t.getClass().getSimpleName());
            }
        }
        // TrueUUID reflection soft integration (no compile dependency; 1.8.9 upstream has no build)
        try {
            Class<?> api = Class.forName("cn.alini.trueuuid.api.TrueuuidApi");
            java.lang.reflect.Method getStatus = null;
            try {
                getStatus = api.getMethod("getStatus", UUID.class);
            } catch (NoSuchMethodException ignored) {
                // no UUID overload
            }
            if (getStatus != null) {
                Object status = getStatus.invoke(null, uuid);
                if (status != null) {
                    java.lang.reflect.Method isPremium = status.getClass().getMethod("isPremium");
                    Object r = isPremium.invoke(status);
                    return Boolean.TRUE.equals(r);
                }
            }
        } catch (Throwable ignored) {
            // class absent / reflection failure: no signal
        }
        return false;
    }

    private static boolean heuristicTrust(UUID uuid, UniLoginConfig cfg) {
        if (!cfg.premium.trustNonOfflineUuidAsPremium || uuid == null || uuid.version() != 4) {
            return false;
        }
        // No Mojang Yggdrasil public-key signature verifier is bundled in this branch; when
        // signed textures are required we fail closed (never treat as strong premium).
        return !cfg.premium.requireSignedTextures;
    }

    /**
     * Very small IP/CIDR helper: literal IPv4/IPv6 only, no DNS. Loopback and trusted proxies
     * never count as confirmed player IPs. Proxy forwarding (BUNGEE/VELOCITY) is not
     * implemented in this build (fails closed to NONE).
     */
    private boolean isIpConfirmed(String ip) {
        if (ip == null || proxyModeUnsupported) {
            return false;
        }
        if (parseIpLiteral(ip) == null) {
            return false;
        }
        try {
            java.net.InetAddress addr = java.net.InetAddress.getByName(ip);
            if (addr.isLoopbackAddress() || addr.isAnyLocalAddress()) {
                return false;
            }
            for (String cidr : config().proxy.trustedProxies) {
                if (ipMatchesCidr(ip, cidr)) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        } catch (java.net.UnknownHostException e) {
            return false;
        }
    }

    private static String normalizeIp(String raw) {
        if (raw == null) {
            return "0.0.0.0";
        }
        int pct = raw.indexOf('%');
        if (pct >= 0) {
            raw = raw.substring(0, pct);
        }
        try {
            return java.net.InetAddress.getByName(raw).getHostAddress().toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return raw.toLowerCase(Locale.ROOT);
        }
    }

    private static String parseIpLiteral(String s) {
        if (s == null || s.isEmpty() || s.length() > 45) {
            return null;
        }
        if (!s.matches("^[0-9a-fA-F:.]+$")) {
            return null;
        }
        if (s.indexOf(':') < 0) {
            // IPv4 dotted quad only
            String[] parts = s.split("\\.");
            if (parts.length != 4) {
                return null;
            }
            for (String p : parts) {
                if (p.isEmpty() || p.length() > 3) {
                    return null;
                }
                int v;
                try {
                    v = Integer.parseInt(p);
                } catch (NumberFormatException e) {
                    return null;
                }
                if (v < 0 || v > 255 || (p.length() > 1 && p.charAt(0) == '0')) {
                    return null;
                }
            }
            return s;
        }
        try {
            return normalizeIp(s);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean ipWhitelisted(String ip, List<String> whitelist) {
        if (whitelist == null) {
            return false;
        }
        for (String cidr : whitelist) {
            if (ipMatchesCidr(ip, cidr)) {
                return true;
            }
        }
        return false;
    }

    static boolean ipMatchesCidr(String ip, String cidr) {
        try {
            if (cidr == null || cidr.isEmpty()) {
                return false;
            }
            String network = cidr;
            int prefix = -1;
            int slash = cidr.indexOf('/');
            if (slash >= 0) {
                network = cidr.substring(0, slash);
                prefix = Integer.parseInt(cidr.substring(slash + 1));
            }
            java.net.InetAddress a = java.net.InetAddress.getByName(ip);
            java.net.InetAddress b = java.net.InetAddress.getByName(network);
            byte[] ab = a.getAddress();
            byte[] bb = b.getAddress();
            if (ab.length != bb.length) {
                // IPv4-mapped IPv6 handling
                return false;
            }
            int max = ab.length * 8;
            if (prefix < 0) {
                prefix = max;
            }
            if (prefix > max) {
                return false;
            }
            int full = prefix / 8;
            for (int i = 0; i < full; i++) {
                if (ab[i] != bb[i]) {
                    return false;
                }
            }
            int rem = prefix % 8;
            if (rem == 0) {
                return true;
            }
            int mask = (0xFF << (8 - rem)) & 0xFF;
            return (ab[full] & mask) == (bb[full] & mask);
        } catch (Exception e) {
            return false;
        }
    }

    private static String formatTime(long epochMs) {
        if (epochMs <= 0) {
            return "never";
        }
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(epochMs));
    }

    // ==================================================================
    // ApiRegistry.Backend
    // ==================================================================

    @Override
    public boolean isAuthenticated(UUID playerId) {
        AuthSession s = sessions.get(playerId);
        return s != null && !s.closed && s.isUsable();
    }

    @Override
    public boolean isAuthenticatedByName(String usernameLower) {
        AuthSession s = sessionByLower(usernameLower);
        return s != null && s.isUsable();
    }

    @Override
    public boolean isRegistered(String usernameLower) {
        if (isServerThread()) {
            throw new IllegalStateException("UniLoginAPI.isRegistered must not be called on the server thread");
        }
        Storage st = storage;
        if (st == null) {
            throw new UniLoginApiException("authentication storage is unavailable");
        }
        try {
            return st.isRegistered(usernameLower);
        } catch (StorageException e) {
            throw new UniLoginApiException("storage query failed", e);
        }
    }

    @Override
    public CompletableFuture<Boolean> isRegisteredAsync(final String usernameLower) {
        final CompletableFuture<Boolean> future = new CompletableFuture<Boolean>();
        final Storage st = storage;
        if (st == null) {
            future.completeExceptionally(new UniLoginApiException("authentication storage is unavailable"));
            return future;
        }
        try {
            authPool.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        future.complete(st.isRegistered(usernameLower));
                    } catch (Throwable t) {
                        future.completeExceptionally(new UniLoginApiException("storage query failed", t));
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(new UniLoginApiException("authentication executor is saturated", e));
        }
        return future;
    }

    @Override
    public AuthSource getAuthSource(UUID playerId) {
        AuthSession s = sessions.get(playerId);
        if (s == null || s.closed) {
            return AuthSource.UNKNOWN;
        }
        if (!s.accountExists) {
            return AuthSource.UNKNOWN;
        }
        return s.authSource;
    }

    @Override
    public AuthState getAuthState(UUID playerId) {
        AuthSession s = sessions.get(playerId);
        if (s == null || s.closed) {
            return AuthState.UNAUTHENTICATED;
        }
        return s.state;
    }

    @Override
    public UUID getPlayerUuid(String username) {
        AuthSession s = sessionByLower(username.toLowerCase(Locale.ROOT));
        return s == null ? null : s.uuid;
    }

    // command hooks used by UniLoginCommand (console ICommand)

    public int getOnlineCount() {
        return sessions.size();
    }
}
