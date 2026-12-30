package io.github.codfish789.unilogin.server;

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
import io.github.codfish789.unilogin.audit.AuditLog;
import io.github.codfish789.unilogin.config.ConfigManager;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.ApiRegistry;
import io.github.codfish789.unilogin.core.BCryptSha256;
import io.github.codfish789.unilogin.core.LoginModePolicy;
import io.github.codfish789.unilogin.db.Records;
import io.github.codfish789.unilogin.db.Storage;
import io.github.codfish789.unilogin.db.StorageException;
import io.github.codfish789.unilogin.i18n.I18n;
import io.github.codfish789.unilogin.protocol.Crypto;
import io.github.codfish789.unilogin.protocol.Frames;
import io.github.codfish789.unilogin.protocol.ResultCode;
import io.github.codfish789.unilogin.util.Log;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatMessageComponent;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.Packet201PlayerInfo;
import net.minecraft.network.packet.Packet206SetObjective;
import net.minecraft.network.packet.Packet207SetScore;
import net.minecraft.network.packet.Packet208SetDisplayObjective;
import net.minecraft.network.packet.Packet209SetPlayerTeam;
import net.minecraft.network.packet.Packet250CustomPayload;
import net.minecraft.network.packet.Packet3Chat;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.WorldServer;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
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
 * Server-side runtime for Minecraft 1.6.4 / Forge 9.11.1.1345.
 *
 * <p>1.6.4 has no player UUID and no Netty pipeline. State is keyed by the normalised
 * lower-case username (the DB's primary identity). Protocol frames travel over the
 * {@code unilogin} {@code Packet250CustomPayload} channel; plain vanilla players use chat
 * commands. All state transitions happen on the server main thread; slow work (RSA/AES,
 * BCrypt, JDBC) runs on bounded daemon pools and results are validated against the
 * session's attempt token before being applied. No Thread.sleep is used.</p>
 *
 * <p>Differences from 1.7.10 (documented in docs/VERIFICATION.md): no client GUI (chat
 * only), no premium/TrueUUID, no Netty inbound guard (command manager wrapper + Forge
 * events + per-tick anchor enforcement instead), warnings/reminders are chat-only.</p>
 */
public final class UniLoginRuntime implements ApiRegistry.Backend {

    private static final Log LOG = Log.getLogger("UniLogin");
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
    private volatile boolean ready;
    private volatile Thread serverThread;
    private volatile String serverThreadName = "Server thread";
    private long tickCount;

    private final ConcurrentHashMap<String, AuthSession> sessions = new ConcurrentHashMap<String, AuthSession>();
    private final MainThreadQueue mainQueue = new MainThreadQueue();
    private final ConcurrentHashMap<String, PendingPurge> pendingPurges = new ConcurrentHashMap<String, PendingPurge>();
    private final Map<String, String> aliasToRoot = new ConcurrentHashMap<String, String>();
    private final Map<String, String> rootAlias = new ConcurrentHashMap<String, String>();
    private final Set<String> canonicalRoots = new HashSet<String>(Arrays.asList(
            "login", "register", "logout", "changepassword", "unregister", "unilogin"));
    private volatile Set<String> preAuthWhitelist = new HashSet<String>();
    private final Set<String> knownOnline = new HashSet<String>(); // main thread only

    private ThreadPoolExecutor authPool;
    private ThreadPoolExecutor cryptoPool;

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

    public static synchronized void stop() {
        UniLoginRuntime rt = INSTANCE;
        INSTANCE = null;
        if (rt != null) {
            rt.shutdown();
        }
    }

    private void init() {
        serverThread = Thread.currentThread();
        serverThreadName = serverThread.getName();
        ConfigManager.ReloadResult rr = configs.loadInitial();
        rebuildLanguage();
        UniLoginConfig c = configs.get();
        audit = new AuditLog(gameDir, auditSettings(c));
        initPools(c);
        rebuildAliases(c);
        refreshProxyMode(c);
        tryOpenStorage();
        ApiRegistry.install(this);
        ready = true;
        LOG.info("UniLogin 1.6.4 runtime initialized (config keys invalid: {}; authTimeout={}s, storage={}, ui=CHAT-only, reminderDisplay={} -> chat fallback)",
                rr.invalidKeys.size(), c.protocol.authTimeoutSeconds, c.storage.type, c.protocol.chatReminderDisplay);
        if ("title".equalsIgnoreCase(c.protocol.chatReminderDisplay)) {
            LOG.info("UniLogin: protocol.chatReminderDisplay=title is not available on Minecraft 1.6.4 (no Title packet); using chat reminders every {}s",
                    c.protocol.chatReminderIntervalSeconds);
        }
        if ("void".equalsIgnoreCase(c.protocol.isolationMode)) {
            LOG.warn("UniLogin: protocol.isolationMode=void is NOT implemented on 1.6.4; falling back to lockdown");
        }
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
        i18n = I18n.load(gameDir, c.language.defaultLocale, c.language.customLangDirectory,
                Collections.<String>emptySet());
    }

    private static boolean isValidAlias(String s) {
        return s != null && s.matches("^[a-z0-9_]{1,16}$");
    }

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

    private void refreshProxyMode(UniLoginConfig c) {
        boolean unsupported = c.proxy.mode != null && !"NONE".equals(c.proxy.mode);
        proxyModeUnsupported = unsupported;
        if (unsupported) {
            LOG.error("UniLogin: proxy.mode={} is not implemented in this 1.6.4 build; running with NONE semantics "
                    + "and disabling all IP-dimension features (fail-closed)", c.proxy.mode);
        }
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
                    restoreVitals(onlinePlayer(s.nameLower), s);
                }
                s.closed = true;
                s.state = AuthState.UNAUTHENTICATED;
                s.keyPair = null;
                s.nonces.clear();
            }
            sessions.clear();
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
            serverThread = null;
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
                LOG.error("UniLogin main-thread task failed ({})", t.getClass().getSimpleName(), t);
            }
        }
    }

    private boolean isServerThread() {
        Thread t = serverThread;
        if (t != null) {
            return Thread.currentThread() == t;
        }
        return serverThreadName.equals(Thread.currentThread().getName());
    }

    // ==================================================================
    // Tick loop: joins/leaves, deadlines, reminders, protection
    // ==================================================================

    public void onServerTick() {
        tickCount++;
        drainMainQueue(512);
        long now = System.currentTimeMillis();
        if (storage == null && now >= nextStorageRetryAt && !shuttingDown) {
            tryOpenStorage();
        }
        pollOnlinePlayers();
        for (AuthSession s : sessions.values()) {
            if (shuttingDown) {
                break;
            }
            try {
                tickSession(s, now);
            } catch (Throwable t) {
                LOG.error("UniLogin tick error for locked player '{}' ({})", s.name, t.getClass().getSimpleName(), t);
            }
        }
    }

    /** Detect joins/leaves by polling the vanilla player list (1.6.4 has no FML player login event). */
    private void pollOnlinePlayers() {
        MinecraftServer srv = MinecraftServer.getServer();
        if (srv == null) {
            return;
        }
        Set<String> now = new HashSet<String>();
        try {
            List<?> list = srv.getConfigurationManager().playerEntityList;
            for (int i = 0; i < list.size(); i++) {
                Object o = list.get(i);
                if (!(o instanceof EntityPlayerMP)) {
                    continue;
                }
                EntityPlayerMP p = (EntityPlayerMP) o;
                if (p instanceof net.minecraftforge.common.FakePlayer) {
                    continue;
                }
                String name = p.getCommandSenderName();
                if (name == null || name.isEmpty()) {
                    continue;
                }
                String lower = name.toLowerCase(Locale.ROOT);
                now.add(lower);
                if (!knownOnline.contains(lower)) {
                    knownOnline.add(lower);
                    try {
                        onPlayerJoin(p, false);
                    } catch (Throwable t) {
                        LOG.error("UniLogin join handling failed for '{}' ({})", name, t.getClass().getSimpleName(), t);
                    }
                }
            }
        } catch (RuntimeException e) {
            LOG.error("UniLogin online-player poll failed ({})", e.getClass().getSimpleName());
        }
        List<String> gone = new ArrayList<String>();
        for (String prev : knownOnline) {
            if (!now.contains(prev)) {
                gone.add(prev);
            }
        }
        for (String g : gone) {
            knownOnline.remove(g);
            try {
                onPlayerLeave(g);
            } catch (Throwable t) {
                LOG.error("UniLogin leave handling failed for '{}' ({})", g, t.getClass().getSimpleName());
            }
        }
    }

    /** Immediate entry from ConnectionGuard.playerLoggedIn before the first server tick. */
    void onPlayerLoggedInImmediate(final EntityPlayerMP p, boolean initialViewFiltered) {
        if (p == null || p instanceof net.minecraftforge.common.FakePlayer) {
            return;
        }
        String name = p.getCommandSenderName();
        if (name == null || name.isEmpty()) {
            return;
        }
        final String lower = name.toLowerCase(Locale.ROOT);
        knownOnline.add(lower);
        onPlayerJoin(p, initialViewFiltered);
    }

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

    boolean needsLoginFilter(String name) {
        MinecraftServer srv = MinecraftServer.getServer();
        return !isLoginExempt(srv, srv != null && srv.isDedicatedServer(),
                srv != null && srv.isServerInOnlineMode(), config(), name);
    }

    private void onPlayerJoin(EntityPlayerMP p, boolean initialViewFiltered) {
        if (p == null || p instanceof net.minecraftforge.common.FakePlayer) {
            return;
        }
        UniLoginConfig cfg = config();
        String name = p.getCommandSenderName();
        String lower = name.toLowerCase(Locale.ROOT);
        if (sessions.containsKey(lower)) {
            return;
        }
        MinecraftServer srv = MinecraftServer.getServer();
        boolean dedicated = srv != null && srv.isDedicatedServer();
        boolean onlineMode = srv != null && srv.isServerInOnlineMode();
        boolean exempt = isLoginExempt(srv, dedicated, onlineMode, cfg, name);
        AuthSession s = new AuthSession(name);
        long now = System.currentTimeMillis();
        s.authDeadline = now + cfg.protocol.authTimeoutSeconds * 1000L;
        s.graceDeadline = now + cfg.protocol.noClientGraceTicks * 50L;
        s.remainingAttempts = cfg.auth.maxFailuresPerConnection;
        s.ip = resolveIp(p);
        s.ipConfirmed = isIpConfirmed(s.ip);
        if (exempt) {
            s.exempt = true;
            s.precheckDone = true;
            s.state = AuthState.EXEMPT;
            s.authSource = dedicated && onlineMode ? AuthSource.PREMIUM_VERIFIED : AuthSource.OFFLINE;
            sessions.put(lower, s);
            LOG.info("UniLogin session opened in EXEMPT mode for '{}'", name);
            return;
        }
        sessions.put(lower, s);
        LOG.info("UniLogin session opened for '{}' (ip={}, ipConfirmed={})", name, s.ip, s.ipConfirmed);
        // Install the inbound/outbound guards before anything else and reset any Tab/scoreboard/team
        // state vanilla may already have sent during the join handshake.
        if (!GuardedNetServerHandler.install(this, p) || !OutboundFilter.install(this, p)) {
            kick(lower, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
            return;
        }
        enforceProtection(p, s, cfg);
        if (initialViewFiltered) {
            // Nothing except self was sent. A reset here would reveal the hidden names again.
            OutboundFilter.sendBypassed(p, new Packet201PlayerInfo(s.name, true, 0));
        } else {
            sendMetaClear(s, true);
        }
        final AuthSession ss = s;
        submitAuth(ss, new Runnable() {
            @Override
            public void run() {
                precheckTask(ss);
            }
        });
    }

    /** Called by the inbound guard once per denied C2S packet type per locked session. */
    void noteLockedPacketDenied(String nameLower, String label) {
        AuthSession s = sessions.get(nameLower);
        if (s == null) {
            return;
        }
        if (s.deniedLogged == null) {
            s.deniedLogged = new HashSet<String>();
        }
        if (s.deniedLogged.add(label)) {
            LOG.info("UniLogin locked guard denied C2S {} for '{}'", label, s.name);
        }
    }

    /**
     * FML login-phase duplicate protection (IConnectionHandler.connectionReceived). Returns a
     * localised kick string when a player with the same name (case-insensitive) already has
     * a live session, so the existing session is kept and the new login is refused before
     * vanilla {\@code createPlayerForUser} can kick the old player. Null lets the login proceed.
     */
    public String duplicateLoginKick(String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        AuthSession existing = sessions.get(lower);
        boolean online = existing != null && !existing.closed;
        if (!online) {
            MinecraftServer srv = MinecraftServer.getServer();
            if (srv != null) {
                try {
                    List<?> list = srv.getConfigurationManager().playerEntityList;
                    for (int i = 0; i < list.size(); i++) {
                        Object o = list.get(i);
                        if (o instanceof EntityPlayerMP
                                && name.equalsIgnoreCase(((EntityPlayerMP) o).getCommandSenderName())) {
                            online = true;
                            break;
                        }
                    }
                } catch (RuntimeException ignored) {
                    // concurrent player list modification: treat as not found
                }
            }
        }
        if (!online) {
            return null;
        }
        String locale = existing != null ? effectiveLocale(existing) : config().language.defaultLocale;
        String text = i18n.plain(locale, "unilogin.kick.alreadyOnline", Collections.<String, String>emptyMap());
        LOG.info("UniLogin duplicate login refused for '{}' (existing session kept)", name);
        return text;
    }

    /**
     * Outbound whitelist for locked sessions (called by the netManager wrapper installed in
     * {@link OutboundFilter}). World/chunk/keep-alive movement traffic is allowed in
     * lockdown (the map stays visible); other players' chat, join/leave/death chat,
     * player_info (except self), objectives/scores/display and teams are dropped.
     */
    boolean allowOutboundLocked(String nameLower, Packet p) {
        AuthSession s = sessions.get(nameLower);
        if (s == null || s.closed || !s.isLocked()) {
            return true;
        }
        return allowWhileLocked(s.name, p);
    }

    static boolean allowWhileLocked(String viewer, Packet p) {
        if (p instanceof Packet250CustomPayload) {
            return true; // unilogin auth frames + FML/Forge channel traffic
        }
        if (p instanceof Packet3Chat) {
            return false; // other players' chat, join/leave/death broadcasts, system chat
        }
        if (p instanceof Packet201PlayerInfo) {
            String n = ((Packet201PlayerInfo) p).playerName;
            return n != null && n.equalsIgnoreCase(viewer);
        }
        if (p instanceof Packet206SetObjective || p instanceof Packet207SetScore
                || p instanceof Packet208SetDisplayObjective || p instanceof Packet209SetPlayerTeam) {
            return false;
        }
        return true;
    }

    private List<EntityPlayerMP> onlinePlayers() {
        List<EntityPlayerMP> out = new ArrayList<EntityPlayerMP>();
        MinecraftServer srv = MinecraftServer.getServer();
        if (srv == null) {
            return out;
        }
        List<?> list = srv.getConfigurationManager().playerEntityList;
        for (int i = 0; i < list.size(); i++) {
            Object o = list.get(i);
            if (o instanceof EntityPlayerMP) {
                out.add((EntityPlayerMP) o);
            }
        }
        return out;
    }

    /**
     * Actively clear meta the client has already received (1.6.4 has no packet-level
     * "hide" flag): empty all three display slots, remove every score/objective and team
     * currently in the server scoreboard, and send player_info offline entries for every
     * other online player. Server-side state is not modified. Used at session start
     * (locked 0 meta + self entry) and on /logout (re-lock). All packets are sent inside
     * the outbound-filter bypass.
     */
    private void sendMetaClear(AuthSession s, boolean selfEntry) {
        EntityPlayerMP p = onlinePlayer(s.nameLower);
        if (p == null || p.playerNetServerHandler == null) {
            return;
        }
        try {
            MinecraftServer srv = MinecraftServer.getServer();
            WorldServer w = srv == null ? null : srv.worldServerForDimension(0);
            Scoreboard sb = w == null ? null : w.getScoreboard();
            if (sb != null) {
                for (int slot = 0; slot < 3; slot++) {
                    OutboundFilter.sendBypassed(p, new Packet208SetDisplayObjective(slot, null));
                }
                for (ScoreObjective obj : VisibleObjectives.from(sb)) {
                    for (Object so : sb.func_96534_i(obj)) {
                        OutboundFilter.sendBypassed(p, new Packet207SetScore((Score) so, 1));
                    }
                    OutboundFilter.sendBypassed(p, new Packet206SetObjective(obj, 1));
                }
                for (Object tt : sb.func_96525_g()) {
                    OutboundFilter.sendBypassed(p, new Packet209SetPlayerTeam((ScorePlayerTeam) tt, 1));
                }
            }
            for (EntityPlayerMP op : onlinePlayers()) {
                String n = op.getCommandSenderName();
                if (op != p && n != null && !n.isEmpty()) {
                    OutboundFilter.sendBypassed(p, new Packet201PlayerInfo(n, false, 0));
                }
            }
            if (selfEntry) {
                OutboundFilter.sendBypassed(p, new Packet201PlayerInfo(s.name, true, 0));
            }
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: meta clear failed ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Re-send the full visible meta after a successful authentication: player_info for all
     * online players, every team, displayed objectives + scores and the three display slots. Mirrors
     * the vanilla join snapshot (ServerConfigurationManager.func_96456_a) for 1.6.4.
     */
    private void sendMetaRestore(AuthSession s) {
        EntityPlayerMP p = onlinePlayer(s.nameLower);
        if (p == null || p.playerNetServerHandler == null) {
            return;
        }
        try {
            MinecraftServer srv = MinecraftServer.getServer();
            for (EntityPlayerMP op : onlinePlayers()) {
                String n = op.getCommandSenderName();
                if (n != null && !n.isEmpty()) {
                    OutboundFilter.sendBypassed(p, new Packet201PlayerInfo(n, true, 0));
                }
            }
            if (srv == null) {
                return;
            }
            WorldServer w = srv.worldServerForDimension(0);
            Scoreboard sb = w == null ? null : w.getScoreboard();
            if (sb == null) {
                return;
            }
            for (Object tt : sb.func_96525_g()) {
                ScorePlayerTeam team = (ScorePlayerTeam) tt;
                OutboundFilter.sendBypassed(p, new Packet209SetPlayerTeam(team, 0));
                // mode 0/2 only carries the team properties; members need mode 3
                if (team.getMembershipCollection() != null && !team.getMembershipCollection().isEmpty()) {
                    OutboundFilter.sendBypassed(p, new Packet209SetPlayerTeam(team,
                            team.getMembershipCollection(), 3));
                }
            }
            for (ScoreObjective obj : VisibleObjectives.from(sb)) {
                OutboundFilter.sendBypassed(p, new Packet206SetObjective(obj, 0));
                for (Object so : sb.func_96534_i(obj)) {
                    OutboundFilter.sendBypassed(p, new Packet207SetScore((Score) so, 0));
                }
            }
            for (int slot = 0; slot < 3; slot++) {
                ScoreObjective obj = sb.func_96539_a(slot);
                if (obj != null) {
                    OutboundFilter.sendBypassed(p, new Packet208SetDisplayObjective(slot, obj));
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: meta restore failed ({})", e.getClass().getSimpleName());
        }
    }

    void restoreBeforeDisconnect(EntityPlayerMP player, String lower) {
        AuthSession s = sessions.get(lower);
        if (player != null && s != null && s.vitalsSnapshotted && onlinePlayer(lower) == player) {
            restoreVitals(player, s);
        }
    }

    private void onPlayerLeave(String lower) {
        AuthSession s = sessions.remove(lower);
        if (s != null) {
            if (s.vitalsSnapshotted && s.isLocked()) {
                EntityPlayerMP leaving = onlinePlayer(lower);
                if (leaving != null) {
                    restoreVitals(leaving, s);
                }
            }
            s.closed = true;
            s.inFlight = false;
            s.keyPair = null;
            s.nonces.clear();
            s.nonceLedgerCurrent = null;
            LOG.info("UniLogin session closed for '{}'", s.name);
        }
    }

    private static boolean sessionEligible(AuthSession s, Records.Account a, UniLoginConfig cfg, long now) {
        return cfg.session.ipSession.enabled
                && cfg.proxy.allowIpSession
                && s.ipConfirmed
                && a != null
                && "OFFLINE".equals(a.authSource)
                && a.sessionIp != null
                && !a.sessionIp.isEmpty()
                && a.sessionIp.equals(s.ip)
                && a.sessionExpireTime > now;
    }

    private void precheckTask(AuthSession s) {
        boolean exists = false;
        long accountId = 0L;
        long banUntil = 0L;
        boolean ipBanned = false;
        long ipBanUntil = 0L;
        boolean storageDown = false;
        boolean ipSessionAuto = false;
        long now = System.currentTimeMillis();
        String ip = s.ip;
        UniLoginConfig cfg = config();
        try {
            Storage st = storage;
            if (st == null) {
                storageDown = true;
            } else {
                Records.Account a = st.findAccountByUsernameLower(s.nameLower);
                if (a != null) {
                    exists = true;
                    accountId = a.id;
                    if (a.banUntil > now) {
                        banUntil = a.banUntil;
                    }
                }
                if (ipBanApplies(s, cfg)) {
                    Records.IpBan b = st.findIpBan(ip);
                    if (b != null && b.banUntil > now) {
                        ipBanned = true;
                        ipBanUntil = b.banUntil;
                    }
                }
                if (!ipBanned && a != null && banUntil <= now && sessionEligible(s, a, cfg, now)) {
                    Records.LoginUpdate u = new Records.LoginUpdate();
                    u.accountId = a.id;
                    u.loginIp = ip;
                    u.now = now;
                    u.sessionIp = ip;
                    u.sessionExpireTime = now + cfg.session.ipSession.ttlSeconds * 1000L;
                    Records.Account updated = st.recordLoginSuccess(u);
                    if (updated != null) {
                        accountId = updated.id;
                        ipSessionAuto = true;
                    }
                }
            }
        } catch (StorageException e) {
            logStorageError("precheck", e);
            storageDown = true;
        } catch (RuntimeException e) {
            LOG.error("UniLogin precheck failed ({})", e.getClass().getSimpleName());
            storageDown = true;
        }
        final boolean fExists = exists;
        final long fAccountId = accountId;
        final long fBanUntil = banUntil;
        final boolean fIpBanned = ipBanned;
        final long fIpBanUntil = ipBanUntil;
        final boolean fDown = storageDown;
        final boolean fAuto = ipSessionAuto;
        completeOnMain(new Runnable() {
            @Override
            public void run() {
                applyPrecheck(s, fExists, fAccountId, fBanUntil, fIpBanned, fIpBanUntil, fDown, fAuto);
            }
        });
    }

    private void applyPrecheck(final AuthSession s, boolean exists, long accountId, long banUntil,
                               boolean ipBanned, long ipBanUntil, boolean storageDown, boolean ipSessionAuto) {
        if (s.closed || sessions.get(s.nameLower) != s) {
            return;
        }
        s.precheckDone = true;
        s.accountExists = exists;
        s.bindAccount(accountId);
        s.authSource = exists ? AuthSource.OFFLINE : AuthSource.UNKNOWN;
        s.remainingAttempts = config().auth.maxFailuresPerConnection;
        s.form = (exists || storageDown) ? Frames.FORM_LOGIN : Frames.FORM_REGISTER;
        long now = System.currentTimeMillis();
        if (banUntil > now) {
            sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_ACCOUNT_TEMP_BANNED,
                    banUntil - now)));
            kick(s.nameLower, "ERR_ACCOUNT_TEMP_BANNED", "unilogin.kick.accountTempBanned", banUntil - now);
            return;
        }
        if (ipBanned && ipBanUntil > now) {
            sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_IP_TEMP_BANNED,
                    ipBanUntil - now)));
            kick(s.nameLower, "ERR_IP_TEMP_BANNED", "unilogin.kick.ipTempBanned", ipBanUntil - now);
            return;
        }
        if (ipSessionAuto) {
            if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, null, s.name, AuthSource.OFFLINE,
                    AuthMethod.IP_SESSION, false))) {
                fireFailure(s, AuthMethod.IP_SESSION, AuthFailureReason.PREAUTH_DENIED, 0, 0);
                kick(s.nameLower, "ERR_PREAUTH_DENIED", "unilogin.kick.preauthDenied", 0);
                return;
            }
            finalizeSuccess(s, AuthMethod.IP_SESSION, AuthSource.OFFLINE, 0, 0L, Frames.AUTH_METHOD_IP_SESSION);
            return;
        }
        sendChallengeAfterKey(s);
    }

    private void tickSession(final AuthSession s, final long now) {
        if (s.closed || s.exempt || s.state == AuthState.AUTHENTICATED) {
            return;
        }
        if (now >= s.authDeadline) {
            timeoutKick(s);
            return;
        }
        EntityPlayerMP p = onlinePlayer(s.nameLower);
        if (p == null) {
            return;
        }
        UniLoginConfig cfg = config();
        // Enforce anchor/protection immediately on join even while async precheck is still running.
        if (!s.precheckDone) {
            enforceProtection(p, s, cfg);
            return;
        }
        // Late ClientSettings/locale refresh (1.6.4: Packet204ClientInfo -> EntityPlayerMP.translator).
        pollClientLocale(p, s);
        // challenge TTL rotation (only while no in-flight request)
        if (!s.inFlight && s.keyPair != null && s.nonceLedgerCurrent != null && now >= s.challengeExpiresAt
                && now < s.authDeadline) {
            sendChallenge(s);
        }
        // grace period -> vanilla client chat path
        if (!s.hello && s.uiMode == AuthSession.MODE_UNKNOWN && now >= s.graceDeadline) {
            s.uiMode = AuthSession.MODE_CHAT;
            if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                enterForcedChat(s, cfg, now, true);
            } else {
                sendInitialGuide(s);
                scheduleNextReminder(s, now);
            }
        }
        // periodic short reminder (default every 10s). In forced CHAT title (compact block)
        // and single-line chat are independent showTitle/showChat channels; AUTO/GUI keeps
        // the legacy display=title/chat logic unchanged.
        if (s.uiMode == AuthSession.MODE_CHAT && !s.inFlight) {
            if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                int interval = cfg.protocol.chatReminderIntervalSeconds;
                s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode,
                        cfg.ui.chatLogin.showTitle, cfg.ui.chatLogin.showChat, interval);
                if (interval > 0 && s.reminderNextAt > 0 && now >= s.reminderNextAt) {
                    sendReminder(s, now);
                    scheduleNextReminder(s, now);
                }
            } else if (cfg.protocol.chatReminderIntervalSeconds > 0
                    && s.reminderNextAt > 0 && now >= s.reminderNextAt) {
                sendReminder(s, now);
                scheduleNextReminder(s, now);
            }
        }
        enforceProtection(p, s, cfg);
    }

    private void scheduleNextReminder(AuthSession s, long now) {
        int interval = config().protocol.chatReminderIntervalSeconds;
        s.reminderNextAt = interval > 0 ? now + interval * 1000L : 0L;
    }

    // ==================================================================
    // Challenge / nonce
    // ==================================================================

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
                            if (s.closed || sessions.get(s.nameLower) != s || s.attemptToken != epoch) {
                                return;
                            }
                            s.keyPairPending = false;
                            s.keyPair = kp;
                            sendChallenge(s);
                            if (s.forcedChatReauthPending) {
                                s.forcedChatReauthPending = false;
                                boolean guide = s.forcedChatReauthGuide;
                                s.forcedChatReauthGuide = false;
                                UniLoginConfig live = config();
                                if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(live.ui.loginMode)) {
                                    enterForcedChat(s, live, System.currentTimeMillis(), guide);
                                } else {
                                    scheduleNextReminder(s, System.currentTimeMillis());
                                }
                            }
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            kick(s.nameLower, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
        }
    }

    private void sendChallenge(AuthSession s) {
        if (s.keyPair == null || s.closed || sessions.get(s.nameLower) != s
                || s.state == AuthState.AUTHENTICATED) {
            return;
        }
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        byte[] nonce;
        do {
            nonce = Crypto.randomBytes(16);
        } while (s.nonces.containsKey(new AuthSession.ByteKey(nonce)));
        long expiresAt = Math.min(now + cfg.protocol.challengeTtlMs, s.authDeadline);
        for (AuthSession.NonceEntry e : s.nonces.values()) {
            if (e.expiresAt > now) {
                e.expiresAt = now; // superseded nonces expire immediately
            }
        }
        while (s.nonces.size() >= 32) {
            java.util.Iterator<AuthSession.ByteKey> it = s.nonces.keySet().iterator();
            if (!it.hasNext()) {
                break;
            }
            it.next();
            it.remove();
        }
        s.nonces.put(new AuthSession.ByteKey(nonce), new AuthSession.NonceEntry(now, expiresAt));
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
            // 1.6.4 has no client GUI: default UI is always CHAT.
            Frames.Challenge ch = new Frames.Challenge(nonce, der, Frames.UI_CHAT,
                    (int) Math.max(1, Math.min(3600, (expiresAt - now + 999) / 1000)),
                    (int) s.remainingSeconds(now), s.remainingAttempts,
                    cfg.security.password.minLength, cfg.security.password.maxLength,
                    cfg.security.password.whitelistRegex, title, welcome);
            sendWire(s.nameLower, Frames.toWire(ch));
        } catch (RuntimeException e) {
            LOG.error("UniLogin: could not build Challenge ({})", e.getClass().getSimpleName());
            kick(s.nameLower, "ERR_INTERNAL", "unilogin.kick.internalError", 0);
        }
    }

    /** Chat is the only interactive mode on 1.6.4; rotate the nonce/challenge only. */
    private void rotateAndSendChallenge(AuthSession s) {
        if (s.closed || s.keyPair == null || s.state == AuthState.AUTHENTICATED) {
            return;
        }
        sendChallenge(s);
    }

    private int clampRetry(long millis) {
        if (millis < 1) {
            return 1;
        }
        return millis > 5000 ? 5000 : (int) millis;
    }

    private void sendAuthResult(AuthSession s, int action, long requestId, ResultCode code, int remaining,
                                int retryAfterMs, long banRemainingMs, int authMethod) {
        sendWire(s.nameLower, Frames.toWire(new Frames.AuthResult(action, requestId, code, remaining,
                Math.max(0, Math.min(5000, retryAfterMs)), banRemainingMs, authMethod)));
    }

    private void sendAuthResult(AuthSession s, int action, long requestId, ResultCode code, int retryAfterMs,
                                long banRemainingMs, int authMethod) {
        sendAuthResult(s, action, requestId, code, s.remainingAttempts & 0xFF, retryAfterMs,
                banRemainingMs, authMethod);
    }

    /** Submit an auth-pool task; on saturation fail ONLY the failing session (M-09). */
    private void submitAuth(final AuthSession owner, final Runnable r) {
        try {
            authPool.execute(r);
        } catch (RejectedExecutionException e) {
            LOG.warn("UniLogin auth queue saturated; rejecting task for '{}'",
                    owner == null ? "unknown" : owner.name);
            if (owner != null) {
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (owner.closed || sessions.get(owner.nameLower) != owner) {
                            return;
                        }
                        if (!owner.precheckDone) {
                            owner.precheckDone = true;
                            kick(owner.nameLower, "ERR_SERVER_BUSY", "unilogin.kick.internalError", 0);
                            return;
                        }
                        if (owner.inFlight) {
                            owner.attemptToken++;
                            owner.inFlight = false;
                            owner.state = AuthState.UNAUTHENTICATED;
                            long rid = owner.pendingRequestId;
                            int act = owner.pendingAction;
                            owner.pendingRequestId = 0;
                            owner.pendingAction = 0;
                            if (rid != 0L) {
                                sendAuthResult(owner, act, rid, ResultCode.ERR_SERVER_BUSY, 1000, 0, 0);
                            } else {
                                sendChat(owner, "unilogin.error.server_busy", null);
                            }
                            rotateAndSendChallenge(owner);
                        }
                    }
                });
            }
        }
    }

    /** Submit a command auth-pool task; on saturation reply ERR_SERVER_BUSY to ONLY this sender. */
    private void submitAuth(final CmdSender cs, final Runnable r) {
        try {
            authPool.execute(r);
        } catch (RejectedExecutionException e) {
            LOG.warn("UniLogin auth queue saturated; rejecting command from '{}'",
                    cs == null ? "unknown" : cs.name);
            if (cs != null) {
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        reply(cs, "unilogin.error.server_busy", null);
                    }
                });
            }
        }
    }

    /** Submit a background auth-pool task without touching any other player's in-flight session. */
    private void submitAuth(final Runnable r, final Runnable onRejected) {
        try {
            authPool.execute(r);
        } catch (RejectedExecutionException e) {
            LOG.warn("UniLogin auth queue saturated; background task rejected");
            completeOnMain(onRejected);
        }
    }

    // ==================================================================
    // Inbound protocol frames (main thread)
    // ==================================================================

    void onWire(String nameLower, byte[] wire, EntityPlayerMP source) {
        // A packet queued before disconnect must never reach a replacement session.
        if (source == null || onlinePlayer(nameLower) != source) {
            return;
        }
        AuthSession s = sessions.get(nameLower);
        if (s == null || s.closed || s.exempt) {
            return;
        }
        if (!s.precheckDone) {
            return;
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
                sendAuthResult(s, 0, ((Frames.AuthSubmit) msg).requestId,
                        ResultCode.ERR_ALREADY_AUTHENTICATED, 0, 0, 0);
            } else if (!(msg instanceof Frames.ClientHello)) {
                sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(
                        ResultCode.ERR_ALREADY_AUTHENTICATED, 1, 0)));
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
            s.hello = false;
            s.uiMode = AuthSession.MODE_CHAT;
            sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_PROTOCOL_VERSION, 1, 0)));
            sendGuide(s, "unilogin.chat.protocolMismatch", null);
            scheduleNextReminder(s, System.currentTimeMillis());
            return;
        }
        if (e.code == ResultCode.ERR_BAD_REQUEST && e.messageType == Frames.C2S_AUTH_SUBMIT) {
            if (e.hasRequestId) {
                sendAuthResult(s, 0, e.requestId, ResultCode.ERR_BAD_REQUEST, s.remainingAttempts, 0, 0, 0);
                rotateAndSendChallenge(s);
            } else {
                sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_BAD_REQUEST, 1, 0)));
            }
            violation(s);
            return;
        }
        sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_BAD_REQUEST, 1, 0)));
        violation(s);
    }

    private void violation(AuthSession s) {
        s.violations++;
        if (s.violations >= Frames.MAX_VIOLATIONS) {
            sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_PROTOCOL_VIOLATION, 0)));
            kick(s.nameLower, "ERR_PROTOCOL_VIOLATION", "unilogin.kick.generic", 0);
        }
    }

    private void handleClientHello(AuthSession s, Frames.ClientHello hello) {
        boolean first = !s.hello;
        s.hello = true;
        s.clientCompatible = true;
        s.clientModVersion = hello.clientModVersion == null ? "" : hello.clientModVersion;
        String loc = I18n.normalizeLocale(hello.locale);
        if (loc != null) {
            s.locale = loc;
        }
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        s.uiMode = AuthSession.MODE_CHAT;
        int reason = LoginModePolicy.helloModeReason(cfg.ui.loginMode, hello.preferredUiMode);
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            sendWire(s.nameLower, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                    reason, (int) s.remainingSeconds(now))));
            if (first || !s.guideSent) {
                enterForcedChat(s, cfg, now, true);
            }
            return;
        }
        if (first || !s.guideSent) {
            sendInitialGuide(s);
            scheduleNextReminder(s, now);
        }
        sendWire(s.nameLower, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                reason, (int) s.remainingSeconds(now))));
    }
    private void handleModeSwitch(AuthSession s, Frames.ModeSwitch sw) {
        long now = System.currentTimeMillis();
        if (!s.hello) {
            sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_INVALID_STATE, 1, 0)));
            return;
        }
        UniLoginConfig cfg = config();
        if (sw.requestedMode == Frames.UI_CHAT) {
            s.uiMode = AuthSession.MODE_CHAT;
            sendWire(s.nameLower, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                    LoginModePolicy.isForcedChat(cfg.ui.loginMode) ? Frames.REASON_SERVER_DEFAULT
                            : Frames.REASON_CLIENT_MODE_SWITCH,
                    (int) s.remainingSeconds(now))));
            if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                enterForcedChat(s, cfg, now, true);
            } else {
                if (!s.guideSent) {
                    sendInitialGuide(s);
                }
                scheduleNextReminder(s, now);
            }
            return;
        }
        // GUI mode does not exist on 1.6.4: stay in chat mode.
        s.uiMode = AuthSession.MODE_CHAT;
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            // Forced CHAT rejects ModeSwitch(GUI) without a logout/error line and never opens a GUI.
            sendWire(s.nameLower, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                    Frames.REASON_SERVER_DEFAULT, (int) s.remainingSeconds(now))));
            if (cfg.ui.chatLogin.showChat) {
                sendForcedChatGuide(s, cfg);
            }
            return;
        }
        sendWire(s.nameLower, Frames.toWire(new Frames.ModeState(Frames.UI_CHAT, false,
                Frames.REASON_SERVER_DEFAULT, (int) s.remainingSeconds(now))));
        sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_UNSUPPORTED_ACTION, 1, 0)));
    }
    private void handleAuthSubmit(final AuthSession s, final Frames.AuthSubmit sub) {
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        if (s.state == AuthState.AUTHENTICATED) {
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_ALREADY_AUTHENTICATED, 0, 0, 0);
            return;
        }
        if (s.inFlight) {
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_REQUEST_IN_FLIGHT, 250, 0, 0);
            return;
        }
        if (!s.hello) {
            sendWire(s.nameLower, Frames.toWire(new Frames.ErrorMessage(ResultCode.ERR_INVALID_STATE, 1, 0)));
            return;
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
        final KeyPair kp = s.keyPair;
        if (kp == null) {
            sendAuthResult(s, 0, sub.requestId, ResultCode.ERR_SERVER_BUSY, 1000, 0, 0);
            rotateAndSendChallenge(s);
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.attemptToken++;
        final int token = s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingRequestId = sub.requestId;
        s.pendingSince = now;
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
        try {
            aesKey = Crypto.rsaDecryptAesKey((RSAPrivateKey) kp.getPrivate(), rsaCt);
            byte[] aad = Crypto.buildAad(rid);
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
        if (s.closed || sessions.get(s.nameLower) != s || s.attemptToken != token
                || s.state != AuthState.AUTHENTICATING) {
            if (dec.plaintext != null) {
                Arrays.fill(dec.plaintext, (byte) 0);
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (dec.error != null) {
            finishRetryable(s, 0, rid, ResultCode.ERR_DECRYPT_FAILED, 0, null, 0);
            violation(s);
            return;
        }
        Frames.AuthPlaintext pt;
        try {
            pt = Frames.decodeAuthPlaintext(dec.plaintext);
        } catch (RuntimeException e) {
            pt = null;
        } finally {
            if (dec.plaintext != null) {
                Arrays.fill(dec.plaintext, (byte) 0);
            }
        }
        if (pt == null || pt.requestId != rid) {
            finishRetryable(s, 0, rid, ResultCode.ERR_BAD_REQUEST, 0, null, 0);
            violation(s);
            return;
        }
        // one-time nonce ledger (PROTOCOL 5.7)
        AuthSession.ByteKey nk = new AuthSession.ByteKey(pt.nonce);
        AuthSession.NonceEntry ne = s.nonces.get(nk);
        if (ne == null) {
            finishRetryable(s, pt.action, rid, ResultCode.ERR_NONCE_INVALID, 0, null, 0);
            return;
        }
        if (ne.consumed) {
            // replay: keep current challenge, do not rotate, do not count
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
        AuthSource expected = s.accountExists ? AuthSource.OFFLINE : AuthSource.UNKNOWN;
        boolean registrationAttempt = action == Frames.ACTION_REGISTER;
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, null, s.name, expected,
                AuthMethod.PASSWORD, registrationAttempt))) {
            finishTerminalFailure(s, action, rid, ResultCode.ERR_PREAUTH_DENIED,
                    AuthFailureReason.PREAUTH_DENIED, 0, 0, "unilogin.kick.preauthDenied");
            return;
        }
        try {
            authPool.execute(new Runnable() {
                @Override
                public void run() {
                    final AuthOutcome out = action == Frames.ACTION_LOGIN
                            ? runLoginTask(s, password) : runRegisterTask(s, password);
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
        sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
        kick(s.nameLower, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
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
            sendWire(s.nameLower, Frames.toWire(new Frames.Kick(code, banMs)));
        }
        kick(s.nameLower, code.name(), kickKey, banMs);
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
        boolean noCount;
        boolean newAccount;
        RegistrationTrigger registerTrigger;
        AuthSource registerSource;
        long accountId;
    }

    private AuthOutcome runLoginTask(AuthSession s, byte[] passwordBytes) {
        AuthOutcome out = new AuthOutcome();
        out.action = Frames.ACTION_LOGIN;
        out.method = AuthMethod.PASSWORD;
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
            Records.Account acct = st.findAccountByUsernameLower(s.nameLower);
            if (acct == null) {
                out.code = ResultCode.ERR_NOT_REGISTERED;
                Records.FailureOutcome fo = st.recordLoginFailure(0, false, ipBanApplies(s, cfg), s.ip, now,
                        cfg.bans.account.threshold, cfg.bans.account.windowSeconds * 1000L,
                        cfg.bans.account.banSeconds * 1000L, cfg.bans.ip.threshold,
                        cfg.bans.ip.windowSeconds * 1000L, cfg.bans.ip.banSeconds * 1000L);
                if (fo.ipBanned || (ipBanApplies(s, cfg) && fo.ipFailedAttempts >= cfg.bans.ip.threshold)) {
                    out.code = ResultCode.ERR_IP_TEMP_BANNED;
                    out.banRemaining = Math.max(1L, fo.ipBanUntil - now);
                    out.ipBanTriggered = true;
                    auditTempBan("ip", s.name, s.ip, fo, cfg);
                }
                return out;
            }
            out.accountId = acct.id;
            if (!"OFFLINE".equals(acct.authSource) || acct.passwordHash == null) {
                out.code = ResultCode.ERR_IDENTITY_CONFLICT;
                return out;
            }
            if (acct.banUntil > now) {
                out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                out.banRemaining = acct.banUntil - now;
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
                if (fo.accountBanned) {
                    out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                    out.banRemaining = Math.max(1L, fo.accountBanUntil - now);
                    out.accountBanTriggered = fo.accountBanUntil > acct.banUntil || acct.banUntil <= now;
                    if (out.accountBanTriggered) {
                        auditTempBan("account", s.name, s.ip, fo, cfg);
                    }
                } else if (fo.ipBanned) {
                    out.code = ResultCode.ERR_IP_TEMP_BANNED;
                    out.banRemaining = Math.max(1L, fo.ipBanUntil - now);
                    out.ipBanTriggered = true;
                    auditTempBan("ip", s.name, s.ip, fo, cfg);
                } else {
                    out.code = ResultCode.ERR_INVALID_PASSWORD;
                }
                return out;
            }
            // password matched: optional hash auto-upgrade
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
            boolean issueSession = cfg.session.ipSession.enabled && cfg.proxy.allowIpSession && s.ipConfirmed;
            if (issueSession) {
                u.sessionIp = s.ip;
                u.sessionExpireTime = now + cfg.session.ipSession.ttlSeconds * 1000L;
            }
            try {
                Records.Account after = st.recordLoginSuccess(u);
                out.code = ResultCode.OK;
                out.method = AuthMethod.PASSWORD;
                out.source = AuthSource.OFFLINE;
                return out;
            } catch (StorageException e) {
                if (e.kind == StorageException.Kind.CREDENTIALS_CHANGED) {
                    out.code = ResultCode.ERR_INVALID_PASSWORD;
                    out.noCount = true;
                    return out;
                }
                if (e.kind == StorageException.Kind.BANNED) {
                    out.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED;
                    out.banRemaining = Math.max(1L, e.banUntil - now);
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

    private AuthOutcome runRegisterTask(AuthSession s, byte[] passwordBytes) {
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
            Records.Account acct = st.findAccountByUsernameLower(s.nameLower);
            if (acct != null) {
                out.code = ResultCode.ERR_ALREADY_REGISTERED;
                out.accountId = acct.id;
                return out;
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
            boolean autoLogin = cfg.registration.autoLoginOnRegister;
            boolean whitelisted = ipWhitelisted(s.ip, cfg.registration.ipWhitelist);
            Records.Registration r = new Records.Registration();
            r.usernameLower = s.nameLower;
            r.usernameCanonical = s.name;
            // 1.6.4: no player UUID; both uuid and offline_uuid stay NULL (SCHEMA.md).
            r.uuid = null;
            r.offlineUuid = null;
            r.authSource = "OFFLINE";
            r.passwordHash = hash;
            r.registerIp = s.ip;
            r.selfRegistration = true;
            r.enforceIpLimit = s.ipConfirmed && !whitelisted;
            r.maxPerIp = cfg.registration.maxAccountsPerIp;
            r.ipWhitelisted = whitelisted;
            r.autoLogin = autoLogin;
            boolean sessionAllowed = autoLogin && cfg.session.ipSession.enabled && cfg.proxy.allowIpSession
                    && s.ipConfirmed;
            r.sessionIp = sessionAllowed ? s.ip : null;
            r.sessionExpireTime = sessionAllowed ? now + cfg.session.ipSession.ttlSeconds * 1000L : 0L;
            r.now = now;
            try {
                Records.Account created = st.register(r);
                out.accountId = created.id;
                out.newAccount = true;
                out.registerTrigger = RegistrationTrigger.SELF_REGISTER;
                out.registerSource = AuthSource.OFFLINE;
                out.source = AuthSource.OFFLINE;
                out.code = ResultCode.OK;
                out.method = autoLogin ? AuthMethod.PASSWORD : null;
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

    private void applySubmitOutcome(final AuthSession s, final int token, final int action, final long rid,
                                    final AuthOutcome out) {
        if (s.closed || sessions.get(s.nameLower) != s || s.attemptToken != token
                || s.state != AuthState.AUTHENTICATING) {
            return;
        }
        s.bindAccount(out.accountId);
        s.inFlight = false;
        s.pendingRequestId = 0;
        long now = System.currentTimeMillis();
        if (out.code == ResultCode.OK) {
            if (out.newAccount) {
                auditRegister(s.name, "OFFLINE", s.ip, "self");
                fireRegister(s, AuthSource.OFFLINE, out.registerTrigger == null
                        ? RegistrationTrigger.SELF_REGISTER : out.registerTrigger);
            }
            if (out.method != null) {
                finalizeSuccess(s, out.method, out.source == null ? AuthSource.OFFLINE : out.source,
                        action, rid, out.method.wireValue());
            } else {
                s.state = AuthState.UNAUTHENTICATED;
                s.accountExists = true;
                s.form = Frames.FORM_LOGIN;
                s.remainingAttempts = config().auth.maxFailuresPerConnection;
                sendAuthResult(s, action, rid, ResultCode.OK, 0, 0, 0);
                rotateAndSendChallenge(s);
                sendChat(s, "unilogin.chat.register.successLoginRequired", null);
            }
            return;
        }
        AuthFailureReason reason = reasonFor(out.code, out.accountBanTriggered || out.ipBanTriggered);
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
                    sendAuthResult(s, action, rid, ResultCode.ERR_INVALID_PASSWORD, 0, 0, 0, 0);
                    sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
                    kick(s.nameLower, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
                } else {
                    finishRetryable(s, action, rid, ResultCode.ERR_INVALID_PASSWORD,
                            retryAfter(s, now), null, 0);
                    refreshCompactReminder(s);
                }
                return;
            }
            case ERR_ACCOUNT_TEMP_BANNED:
                finishTerminalFailure(s, action, rid, ResultCode.ERR_ACCOUNT_TEMP_BANNED,
                        AuthFailureReason.ACCOUNT_TEMP_BANNED, out.banRemaining, 0,
                        "unilogin.kick.accountTempBanned");
                return;
            case ERR_IP_TEMP_BANNED:
                finishTerminalFailure(s, action, rid, ResultCode.ERR_IP_TEMP_BANNED,
                        AuthFailureReason.IP_TEMP_BANNED, out.banRemaining, 0,
                        "unilogin.kick.ipTempBanned");
                return;
            case ERR_IDENTITY_CONFLICT:
                finishTerminalFailure(s, action, rid, ResultCode.ERR_IDENTITY_CONFLICT,
                        AuthFailureReason.IDENTITY_CONFLICT, 0, 0, "unilogin.kick.identityConflict");
                return;
            case ERR_ALREADY_REGISTERED:
                s.form = Frames.FORM_LOGIN;
                if (registerExhausted) {
                    finishRegisterExhausted(s, action, rid, out.code);
                    return;
                }
                finishRetryable(s, action, rid, ResultCode.ERR_ALREADY_REGISTERED, 0, null, 0);
                return;
            case ERR_NOT_REGISTERED:
                s.form = Frames.FORM_REGISTER;
                finishRetryable(s, action, rid, ResultCode.ERR_NOT_REGISTERED, 0, null, 0);
                return;
            case ERR_STORAGE_UNAVAILABLE:
            case ERR_INTERNAL:
                finishRetryable(s, action, rid, out.code, 1000, null, 0);
                return;
            default:
                if (registerExhausted) {
                    finishRegisterExhausted(s, action, rid, out.code);
                    return;
                }
                finishRetryable(s, action, rid, out.code, 0, null, 0);
        }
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
        if (s.closed || sessions.get(s.nameLower) != s) {
            return;
        }
        s.state = AuthState.AUTHENTICATED;
        s.inFlight = false;
        s.authSource = source == null ? AuthSource.OFFLINE : source;
        s.pendingRequestId = 0;
        s.remainingAttempts = 0xFF;
        s.nonces.clear();
        s.nonceLedgerCurrent = null;
        s.keyPair = null;
        s.uiMode = AuthSession.MODE_CHAT;
        s.reminderNextAt = 0L;
        s.anchored = false;
        EntityPlayerMP unlockedPlayer = onlinePlayer(s.nameLower);
        if (unlockedPlayer != null && s.vitalsSnapshotted) {
            restoreVitals(unlockedPlayer, s);
        }
        s.vitalsSnapshotted = false;
        if (action != 0) {
            sendAuthResult(s, action, rid, ResultCode.OK, 0, 0, wireMethod);
        }
        // Authentication restores the meta hidden while locked: Tab (player_info),
        // teams, objectives/scores and display slots.
        sendMetaRestore(s);
        fireSuccess(s, method, s.authSource);
    }

    private void timeoutKick(AuthSession s) {
        fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.TIMEOUT, 0, 0);
        if (s.hello) {
            sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_IDLE_TIMEOUT, 0)));
        }
        kick(s.nameLower, "ERR_IDLE_TIMEOUT", "unilogin.kick.timeout", 0);
    }

    // ==================================================================
    // Protection (1.6.4: Forge events + per-tick anchor enforcement)
    // ==================================================================

    /**
     * P1 fix (2026-12-26): anchor Y must be the top of real ground (solid block Y + 1),
     * never whatever mid-air Y the player had when re-locked. An authenticated player
     * knocked into the air by a zombie and immediately /logout used to capture a floating
     * anchor: the server then held them at onGround=true/motion=0 in mid-air while the
     * vanilla client saw air and fired "floating too long" after ~8s. Scan downward (max
     * 24 blocks) for the first solid, non-liquid block; if none is found fall back to the
     * current Y (no-ground fallback).
     */
    private static double safeAnchorY(EntityPlayerMP p) {
        try {
            int bx = net.minecraft.util.MathHelper.floor_double(p.posX);
            int bz = net.minecraft.util.MathHelper.floor_double(p.posZ);
            int start = Math.min(254, net.minecraft.util.MathHelper.floor_double(p.posY) - 1);
            int min = Math.max(1, net.minecraft.util.MathHelper.floor_double(p.posY) - 24);
            for (int by = start; by >= min; by--) {
                if (!p.worldObj.blockExists(bx, by, bz)) {
                    continue;
                }
                int id = p.worldObj.getBlockId(bx, by, bz);
                if (id <= 0 || id >= net.minecraft.block.Block.blocksList.length) {
                    continue;
                }
                net.minecraft.block.Block block = net.minecraft.block.Block.blocksList[id];
                if (block == null || block.blockMaterial == null) {
                    continue;
                }
                if (block.blockMaterial.isLiquid()) {
                    continue;
                }
                if (block.blockMaterial.isSolid()) {
                    return by + 1;
                }
            }
        } catch (RuntimeException ignored) {
            // best-effort: fall back to current Y
        }
        return p.posY;
    }

    // Cached reflective field handles (resolved once on first use; MCP + SRG + notch names).
    private static volatile boolean reflectionInit;
    private static java.lang.reflect.Field fieldFloatTicks;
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

    static java.lang.reflect.Field resolveFloatingTickField(Class<?> handler) {
        // MCP 1.6.4 joined.srg maps ka/f to NetServerHandler.field_72572_g.
        return findField(handler, int.class, "ticksForFloatKick", "field_72572_g", "f");
    }

    private static void ensureReflectionFields() {
        if (reflectionInit) {
            return;
        }
        synchronized (UniLoginRuntime.class) {
            if (reflectionInit) {
                return;
            }
            fieldFloatTicks = resolveFloatingTickField(net.minecraft.network.NetServerHandler.class);
            fieldEntityFire = findField(net.minecraft.entity.Entity.class, int.class,
                    "fire", "field_70151_c", "d");
            fieldFoodLevel = findField(net.minecraft.util.FoodStats.class, int.class,
                    "foodLevel", "field_75127_a", "a");
            fieldFoodSaturation = findField(net.minecraft.util.FoodStats.class, float.class,
                    "foodSaturationLevel", "field_75125_b", "b");
            fieldFoodExhaustion = findField(net.minecraft.util.FoodStats.class, float.class,
                    "foodExhaustionLevel", "field_75126_c", "c");
            fieldFoodTimer = findField(net.minecraft.util.FoodStats.class, int.class,
                    "foodTimer", "field_75123_d", "d");
            reflectionInit = true;
        }
    }

    private static int readFireTicks(EntityPlayerMP p) {
        ensureReflectionFields();
        if (fieldEntityFire != null) {
            try {
                return fieldEntityFire.getInt(p);
            } catch (Throwable ignored) {
                // fall through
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
                // fall through
            }
        }
        try {
            p.setFire(Math.max(0, (ticks + 19) / 20));
        } catch (RuntimeException ignored) {
            // ignored
        }
    }

    private static void resetFloatingTicks(EntityPlayerMP p) {
        ensureReflectionFields();
        if (p == null || p.playerNetServerHandler == null || fieldFloatTicks == null) {
            return;
        }
        try {
            fieldFloatTicks.setInt(p.playerNetServerHandler, 0);
        } catch (Throwable ignored) {
            // ignored
        }
    }

    private static void applyFoodSnapshot(EntityPlayerMP p, int level, float saturation) {
        ensureReflectionFields();
        try {
            net.minecraft.util.FoodStats fs = p.getFoodStats();
            if (fs == null) {
                return;
            }
            if (fieldFoodLevel != null) {
                fieldFoodLevel.setInt(fs, level);
            }
            if (fieldFoodSaturation != null) {
                fieldFoodSaturation.setFloat(fs, saturation);
            }
            if (fieldFoodExhaustion != null) {
                fieldFoodExhaustion.setFloat(fs, 0.0F);
            }
            if (fieldFoodTimer != null) {
                fieldFoodTimer.setInt(fs, 0);
            }
        } catch (Throwable ignored) {
            // ignored
        }
    }

    private static void snapshotVitals(EntityPlayerMP p, AuthSession s) {
        s.snapHealth = p.getHealth();
        try {
            net.minecraft.util.FoodStats fs = p.getFoodStats();
            s.snapFoodLevel = fs != null ? fs.getFoodLevel() : 20;
            s.snapSaturation = fs != null ? fs.getSaturationLevel() : 5.0F;
        } catch (RuntimeException ignored) {
            s.snapFoodLevel = 20;
            s.snapSaturation = 5.0F;
        }
        try {
            s.snapAir = p.getAir();
        } catch (RuntimeException ignored) {
            s.snapAir = 300;
        }
        s.snapFireTicks = Math.max(0, readFireTicks(p));
        s.vitalsSnapshotted = true;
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
            applyFoodSnapshot(p, s.snapFoodLevel, s.snapSaturation);
        }
        if (protection.oxygenLock && p.getAir() != s.snapAir) {
            p.setAir(s.snapAir);
        }
    }

    private void enforceProtection(EntityPlayerMP p, AuthSession s, UniLoginConfig cfg) {
        if (p.ridingEntity != null) {
            try {
                p.mountEntity(null);
            } catch (RuntimeException ignored) {
                // best-effort dismount
            }
        }
        if (!s.vitalsSnapshotted) {
            snapshotVitals(p, s);
        }
        if (!s.anchored) {
            s.anchored = true;
            s.anchorX = p.posX;
            s.anchorY = safeAnchorY(p);
            s.anchorZ = p.posZ;
            s.anchorDim = p.dimension;
            s.anchorYaw = p.rotationYaw;
            s.anchorPitch = p.rotationPitch;
        }
        double dx = p.posX - s.anchorX;
        double dy = p.posY - s.anchorY;
        double dz = p.posZ - s.anchorZ;
        if (p.dimension != s.anchorDim || Math.abs(dx) > 0.05 || Math.abs(dy) > 0.05 || Math.abs(dz) > 0.05) {
            LOG.info("UniLogin anchor clamp '{}' state={} from=({},{},{}) to=({},{},{})",
                    s.name, s.state, Double.toString(p.posX), Double.toString(p.posY), Double.toString(p.posZ),
                    Double.toString(s.anchorX), Double.toString(s.anchorY), Double.toString(s.anchorZ));
            if (p.dimension != s.anchorDim) {
                p.travelToDimension(s.anchorDim);
            }
            try {
                p.playerNetServerHandler.setPlayerLocation(s.anchorX, s.anchorY, s.anchorZ,
                        s.anchorYaw, s.anchorPitch);
            } catch (RuntimeException e) {
                p.setPositionAndUpdate(s.anchorX, s.anchorY, s.anchorZ);
            }
        }
        p.motionX = 0;
        p.motionY = 0;
        p.motionZ = 0;
        p.fallDistance = 0f;
        p.onGround = true;
        resetFloatingTicks(p);
        applyLockedVitals(p, s, cfg.protection, false);
        if (p.isUsingItem()) {
            p.clearItemInUse();
        }
        if (p.openContainer != null && p.openContainer != p.inventoryContainer) {
            try {
                p.closeScreen();
            } catch (RuntimeException ignored) {
                // ignored
            }
        }
    }

    /**
     * display=title fallback is active on 1.6.4: no native title/actionbar exists and this
     * branch has no client HUD overlay, so the standard's three pieces are sent as the
     * compact chat block (see {@link LegacyReminder}).
     */
    private boolean compactReminderMode(UniLoginConfig cfg) {
        return "title".equalsIgnoreCase(cfg.protocol.chatReminderDisplay)
                && cfg.protocol.chatReminderIntervalSeconds > 0;
    }

    /** Sends the 1.6.4 compact reminder block (title+command line, then time/attempts line). */
    private void sendCompactReminder(AuthSession s, long now) {
        EntityPlayerMP p = onlinePlayer(s.nameLower);
        if (p == null) {
            return;
        }
        int attempts = s.remainingAttempts;
        if (attempts < 0 || attempts > 254) {
            attempts = 0;
        }
        UniLoginConfig cfg = config();
        String customTitleLegacy = null;
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)
                && cfg.ui.chatLogin.titleText != null && !cfg.ui.chatLogin.titleText.isEmpty()) {
            String raw = LoginModePolicy.renderTitleText(cfg.ui.chatLogin.titleText, s.name);
            if (raw.indexOf('&') < 0 && raw.indexOf((char) 0xA7) < 0) {
                raw = "&6&l" + raw;
            }
            customTitleLegacy = toLegacy(i18n.renderLiteral(effectiveLocale(s), raw));
        }
        String[] lines = LegacyReminder.compactLines(i18n, effectiveLocale(s), s.form,
                (int) s.remainingSeconds(now), attempts, customTitleLegacy);
        for (String line : lines) {
            sendComponent(p, ChatMessageComponent.createFromText(line));
        }
    }

    /**
     * "错密即时": after a failed password the remaining attempts changed (3 to 2 to 1), so
     * re-send the compact block immediately at the next reminder slot rather than waiting
     * for the interval. Also used by /logout (title re-shown) and late locale refresh.
     */
    private void refreshCompactReminder(AuthSession s) {
        if (s == null || s.closed || !s.isLocked() || s.uiMode != AuthSession.MODE_CHAT
                || !s.guideSent || s.inFlight) {
            return;
        }
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            if (!cfg.ui.chatLogin.showTitle) {
                return;
            }
            sendCompactReminder(s, now);
            if (cfg.protocol.chatReminderIntervalSeconds > 0) {
                scheduleNextReminder(s, now);
            } else {
                s.reminderNextAt = 0L;
            }
            s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode,
                    cfg.ui.chatLogin.showTitle, cfg.ui.chatLogin.showChat,
                    cfg.protocol.chatReminderIntervalSeconds);
            return;
        }
        if (!compactReminderMode(cfg)) {
            return;
        }
        sendCompactReminder(s, now);
        scheduleNextReminder(s, now);
    }

    private void sendReminder(AuthSession s, long now) {
        UniLoginConfig cfg = config();
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            if (cfg.ui.chatLogin.showTitle) {
                sendCompactReminder(s, now);
            }
            if (cfg.ui.chatLogin.showChat) {
                sendForcedChatReminder(s, cfg, now);
            }
            return;
        }
        if (compactReminderMode(cfg)) {
            sendCompactReminder(s, now);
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

    private static int forcedDisplayAttempts(int remainingAttempts, int maxFailures) {
        if (remainingAttempts >= 0 && remainingAttempts <= 0xFE) {
            return remainingAttempts;
        }
        return Math.max(0, Math.min(0xFE, maxFailures));
    }

    /** Forced-CHAT compact title block (line 1 title replaced, built-in subtitle + actionbar kept). */
    private void enterForcedChat(AuthSession s, UniLoginConfig cfg, long now, boolean sendGuide) {
        s.guideSent = true;
        boolean titleOn = cfg.ui.chatLogin.showTitle;
        boolean chatOn = cfg.ui.chatLogin.showChat;
        int interval = cfg.protocol.chatReminderIntervalSeconds;
        s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode, titleOn, chatOn, interval);
        s.reminderNextAt = (interval > 0 && (titleOn || chatOn)) ? now + interval * 1000L : 0L;
        if (sendGuide && chatOn) {
            sendForcedChatGuide(s, cfg);
        }
        if (titleOn) {
            sendCompactReminder(s, now);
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
            int attempts = forcedDisplayAttempts(s.remainingAttempts, cfg.auth.maxFailuresPerConnection);
            String rendered = LoginModePolicy.renderChatText(custom, s.name,
                    (int) s.remainingSeconds(System.currentTimeMillis()), attempts,
                    cfg.security.password.minLength, cfg.security.password.maxLength);
            sendLiteralChat(s, rendered);
            return;
        }
        Map<String, String> ph = prefixPh(s);
        // Forced CHAT disables the GUI (1.6.4 has none anyway): keep {guiButton} empty.
        ph.put("guiButton", "");
        String key = s.form == Frames.FORM_REGISTER ? "unilogin.chat.guide.register"
                : "unilogin.chat.guide.login";
        sendChat(s, key, ph);
    }

    /** Sends a trusted literal chat line (custom chatText/serverAnnouncement): prefix + & codes. */
    private void sendLiteralChat(AuthSession s, String text) {
        EntityPlayerMP p = onlinePlayer(s.nameLower);
        if (p == null) {
            return;
        }
        try {
            sendComponent(p, toComponent(i18n.renderLiteralChat(effectiveLocale(s), text)));
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send chat message ({})", e.getClass().getSimpleName());
        }
    }

    private void sendForcedChatReminder(AuthSession s, UniLoginConfig cfg, long now) {
        if (!cfg.ui.chatLogin.showChat) {
            return;
        }
        String custom = cfg.ui.chatLogin.chatText;
        if (custom != null && !custom.isEmpty()) {
            int attempts = forcedDisplayAttempts(s.remainingAttempts, cfg.auth.maxFailuresPerConnection);
            String rendered = LoginModePolicy.renderChatText(custom, s.name,
                    (int) s.remainingSeconds(now), attempts,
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
    private void sendInitialGuide(AuthSession s) {
        if (s.guideSent) {
            return;
        }
        s.guideSent = true;
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("prefix", i18n.raw(effectiveLocale(s), "unilogin.chat.prefix"));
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
        ph.put("prefix", i18n.raw(effectiveLocale(s), "unilogin.chat.prefix"));
        ph.put("guiButton", "");
        String key = s.form == Frames.FORM_REGISTER ? "unilogin.chat.guide.register"
                : "unilogin.chat.guide.login";
        sendChat(s, key, ph);
        s.guideSent = true;
    }

    // ==================================================================
    // Chat path (Forge ServerChatEvent, server thread)
    // ==================================================================

    /**
     * Called from the Forge ServerChatEvent handler when the player is locked. The event is
     * cancelled by the caller before this is invoked (never broadcast, never logged).
     */
    public void onLockedChat(EntityPlayerMP player, String rawMessage) {
        AuthSession s = sessions.get(player.getCommandSenderName().toLowerCase(Locale.ROOT));
        if (s == null || s.closed || !s.isLocked()) {
            return;
        }
        if (!s.precheckDone) {
            return; // precheck pending: drop silently
        }
        String msg = rawMessage == null ? "" : rawMessage.trim();
        if (msg.startsWith("/")) {
            processPlayerCommand(player, msg);
            return;
        }
        sendChat(s, "unilogin.chat.missingSlash", null);
    }

    /** Forge event helper: is this player currently locked? */
    public boolean isLocked(String username) {
        String lower = normalizeName(username);
        if (lower == null) {
            return false;
        }
        AuthSession s = sessions.get(lower);
        return s != null && s.isLocked();
    }

    /** Forge event helper: is this player tracked and authenticated/exempt? */
    public boolean isAuthenticated(String username) {
        String lower = normalizeName(username);
        if (lower == null) {
            return false;
        }
        AuthSession s = sessions.get(lower);
        return s != null && !s.closed && (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT);
    }

    /**
     * Forge event helper: resynchronise a block for a locked player after a cancelled
     * break/place/interact (ghost-block prevention). Coordinates are packets-only, no refs.
     */
    public void resyncBlock(EntityPlayerMP p, int x, int y, int z) {
        if (p == null || p.playerNetServerHandler == null) {
            return;
        }
        try {
            net.minecraft.world.World w = MinecraftServer.getServer().worldServerForDimension(p.dimension);
            if (w != null && w.blockExists(x, y, z)) {
                p.playerNetServerHandler.sendPacketToPlayer(
                        new net.minecraft.network.packet.Packet53BlockChange(x, y, z, w));
            }
        } catch (RuntimeException e) {
            // non-fatal: the next block update also corrects the client
        }
    }

    // ==================================================================
    // Commands (main thread)
    // ==================================================================

    static final class CmdSender {
        final EntityPlayerMP player; // null for console
        final ICommandSender sender;
        final String name;
        final String actorKey;
        final String ip;

        CmdSender(EntityPlayerMP player, ICommandSender sender, String name, String actorKey, String ip) {
            this.player = player;
            this.sender = sender;
            this.name = name;
            this.actorKey = actorKey;
            this.ip = ip;
        }
    }

    private void processPlayerCommand(EntityPlayerMP player, String msg) {
        AuthSession s = sessions.get(player.getCommandSenderName().toLowerCase(Locale.ROOT));
        if (s == null || s.closed) {
            return;
        }
        CmdSender cs = new CmdSender(player, player, s.name, "P:" + s.nameLower, s.ip);
        dispatchCommand(cs, msg, true);
    }

    /** Console / RCON entry (via the UniLogin ICommand bridge and the command-manager wrapper). */
    public void processConsoleCommand(ICommandSender sender, String raw) {
        CmdSender cs = new CmdSender(null, sender, "CONSOLE", "CONSOLE", null);
        dispatchCommand(cs, raw.startsWith("/") ? raw : "/" + raw, false);
    }

    /** Entry for the command-manager wrapper (player commands including locked pre-auth ones). */
    public void processPlayerCommandFromManager(EntityPlayerMP player, String raw) {
        processPlayerCommand(player, raw);
    }

    private String canonicalRoot(String root) {
        if (canonicalRoots.contains(root)) {
            return root;
        }
        String a = aliasToRoot.get(root);
        return a != null ? a : root;
    }

    private boolean isPreAuthRootAllowed(String root) {
        String canonical = canonicalRoot(root);
        if ("login".equals(canonical) || "register".equals(canonical) || "unilogin".equals(canonical)) {
            return true;
        }
        return preAuthWhitelist.contains(root);
    }

    /** True when root is one of UniLogin's canonical roots or configured aliases. */
    public boolean isOwnRoot(String root) {
        String r = root == null ? "" : root.toLowerCase(Locale.ROOT);
        return canonicalRoots.contains(r) || aliasToRoot.containsKey(r);
    }

    /** True when a locked player is allowed to run this root before authentication. */
    public boolean isPreAuthAllowed(String root) {
        return isPreAuthRootAllowed(root == null ? "" : root.toLowerCase(Locale.ROOT));
    }

    /** Deny feedback for a locked player's command that is not on the pre-auth whitelist. */
    public void denyLockedCommand(EntityPlayerMP player) {
        AuthSession s = sessions.get(player.getCommandSenderName().toLowerCase(Locale.ROOT));
        if (s != null) {
            sendChat(s, "unilogin.error.command_not_allowed", null);
        }
    }

    /** All command roots to register with FML (canonical roots + valid aliases). */
    public List<String> registeredCommandRoots() {
        Set<String> out = new java.util.LinkedHashSet<String>();
        out.addAll(canonicalRoots);
        out.addAll(aliasToRoot.keySet());
        List<String> list = new ArrayList<String>(out);
        Collections.sort(list);
        return list;
    }

    /** Command names offered to tab completion for a locked player (own roots + pre-auth whitelist). */
    public List<String> allowedCommandRootsForLocked() {
        Set<String> out = new java.util.LinkedHashSet<String>();
        out.addAll(canonicalRoots);
        out.addAll(aliasToRoot.keySet());
        out.addAll(preAuthWhitelist);
        List<String> list = new ArrayList<String>(out);
        Collections.sort(list);
        return list;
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
        AuthSession s = cs.player == null ? null
                : sessions.get(cs.player.getCommandSenderName().toLowerCase(Locale.ROOT));
        if (s != null && s.isLocked() && !isPreAuthRootAllowed(root)) {
            sendChat(s, "unilogin.error.command_not_allowed", null);
            return;
        }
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
                if (s != null && s.isLocked()) {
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
        if (s.state == AuthState.AUTHENTICATED) {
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
            if (LoginModePolicy.isForcedChat(config().ui.loginMode)) {
                reply(cs, "unilogin.cmd.gui.disabled", prefixPh(s));
            } else {
                reply(cs, "unilogin.cmd.gui.unavailable", prefixPh(s));
            }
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
        AuthSource expected = s.accountExists ? AuthSource.OFFLINE : AuthSource.UNKNOWN;
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, null, s.name, expected,
                AuthMethod.PASSWORD, false))) {
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.PREAUTH_DENIED, 0, 0);
            reply(cs, "unilogin.error.preauth_denied", null);
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.attemptToken++;
        final int token = s.attemptToken;
        s.lastAcceptedAt = now;
        final byte[] pwBytes = new String(pw).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(pw, '\0');
        final AuthSession ss = s;
        submitAuth(ss, new Runnable() {
            @Override
            public void run() {
                final AuthOutcome out = runLoginTask(ss, pwBytes);
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        applyCommandLoginOutcome(cs, ss, token, out);
                    }
                });
            }
        });
    }

    private void applyCommandLoginOutcome(CmdSender cs, final AuthSession s, int token, AuthOutcome out) {
        if (s.closed || sessions.get(s.nameLower) != s || s.attemptToken != token) {
            return;
        }
        s.inFlight = false;
        s.bindAccount(out.accountId);
        long now = System.currentTimeMillis();
        if (out.code == ResultCode.OK) {
            finalizeSuccess(s, out.method == null ? AuthMethod.PASSWORD : out.method,
                    out.source == null ? AuthSource.OFFLINE : out.source, 0, 0L,
                    (out.method == null ? AuthMethod.PASSWORD : out.method).wireValue());
            sendChat(s, "unilogin.chat.login.success", prefixPh(s));
            return;
        }
        if (out.code == ResultCode.ERR_INVALID_PASSWORD) {
            int remaining = Math.max(0, s.remainingAttempts - 1);
            s.remainingAttempts = remaining;
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.INVALID_PASSWORD, out.failedAttempts, 0);
            if (remaining <= 0) {
                sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
                kick(s.nameLower, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
                return;
            }
            s.state = AuthState.UNAUTHENTICATED;
            // Vanilla UI v2: invalid_password now carries {attempts}; fill the REAL remaining
            // attempts of this connection (3 -> 2 -> 1) so the error line shows e.g. "2 attempts left".
            Map<String, String> iph = maxPh(config());
            iph.put("attempts", Integer.toString(remaining));
            reply(cs, "unilogin.error.invalid_password", iph);
            refreshCompactReminder(s);
            return;
        }
        if (out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || out.code == ResultCode.ERR_IP_TEMP_BANNED) {
            s.remainingAttempts = 0;
            fireFailure(s, AuthMethod.PASSWORD, reasonFor(out.code, true), out.failedAttempts, out.banRemaining);
            if (s.hello) {
                sendWire(s.nameLower, Frames.toWire(new Frames.Kick(out.code, out.banRemaining)));
            }
            kick(s.nameLower, out.code.name(), out.code == ResultCode.ERR_ACCOUNT_TEMP_BANNED
                    ? "unilogin.kick.accountTempBanned" : "unilogin.kick.ipTempBanned", out.banRemaining);
            return;
        }
        if (out.code == ResultCode.ERR_IDENTITY_CONFLICT) {
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.IDENTITY_CONFLICT, 0, 0);
            if (s.hello) {
                sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_IDENTITY_CONFLICT, 0)));
            }
            kick(s.nameLower, "ERR_IDENTITY_CONFLICT", "unilogin.kick.identityConflict", 0);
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
        if (s.state == AuthState.AUTHENTICATED) {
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
        if (ApiRegistry.dispatchPreAuth(new UniLoginPreAuthEvent(now, null, s.name, AuthSource.UNKNOWN,
                AuthMethod.PASSWORD, true))) {
            fireFailure(s, AuthMethod.PASSWORD, AuthFailureReason.PREAUTH_DENIED, 0, 0);
            reply(cs, "unilogin.error.preauth_denied", null);
            return;
        }
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.attemptToken++;
        final int token = s.attemptToken;
        s.lastAcceptedAt = now;
        final byte[] pwBytes = new String(pw).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(pw, '\0');
        final AuthSession ss = s;
        submitAuth(ss, new Runnable() {
            @Override
            public void run() {
                final AuthOutcome out = runRegisterTask(ss, pwBytes);
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        applyCommandRegisterOutcome(cs, ss, token, out);
                    }
                });
            }
        });
    }

    private void applyCommandRegisterOutcome(CmdSender cs, AuthSession s, int token, AuthOutcome out) {
        if (s.closed || sessions.get(s.nameLower) != s || s.attemptToken != token) {
            return;
        }
        s.inFlight = false;
        s.bindAccount(out.accountId);
        if (out.code == ResultCode.OK) {
            if (out.newAccount) {
                auditRegister(s.name, "OFFLINE", s.ip, "self");
                fireRegister(s, AuthSource.OFFLINE, RegistrationTrigger.SELF_REGISTER);
            }
            if (out.method != null) {
                finalizeSuccess(s, out.method, out.source == null ? AuthSource.OFFLINE : out.source,
                        0, 0L, out.method.wireValue());
                sendChat(s, "unilogin.chat.register.success", prefixPh(s));
            } else {
                s.state = AuthState.UNAUTHENTICATED;
                s.accountExists = true;
                s.form = Frames.FORM_LOGIN;
                // Same as the protocol register-success path: the shared per-connection failure
                // budget is restored after a successful registration, so a new login is not
                // granted fewer attempts than configured.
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
                sendWire(s.nameLower, Frames.toWire(new Frames.Kick(ResultCode.ERR_TOO_MANY_ATTEMPTS, 0)));
                kick(s.nameLower, "ERR_TOO_MANY_ATTEMPTS", "unilogin.kick.tooManyAttempts", 0);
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

    private void doLogout(final CmdSender cs, final AuthSession s, final LogoutReason reason,
                          final boolean sendLogoutLine) {
        final long accountId = s.accountId;
        final UniLoginConfig cfg = config();
        s.attemptToken++;
        s.state = AuthState.UNAUTHENTICATED;
        s.inFlight = false;
        s.keyPair = null;
        s.nonces.clear();
        s.nonceLedgerCurrent = null;
        s.uiMode = AuthSession.MODE_CHAT;
        s.reminderActive = false;
        s.reminderNextAt = 0L;
        s.form = Frames.FORM_LOGIN;
        s.anchored = false;
        s.vitalsSnapshotted = false;
        s.guideSent = true; // logout line already tells the player to log in again
        long now = System.currentTimeMillis();
        s.authDeadline = now + cfg.protocol.authTimeoutSeconds * 1000L;
        s.remainingAttempts = cfg.auth.maxFailuresPerConnection;
        // /logout re-locks: actively clear team/score/objective/display + other players'
        // player_info so the client shows an empty sidebar/Tab again (the filter also
        // hides any subsequent updates while locked).
        sendMetaClear(s, false);
        ApiRegistry.dispatch(new UniLoginLogoutEvent(now, null, s.name, reason));
        auditLogout(s, reason);
        if (sendLogoutLine && reason == LogoutReason.COMMAND_LOGOUT) {
            sendChat(s, "unilogin.chat.logout.success", prefixPh(s));
            if (!LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                // Legacy CHAT /logout re-shows the Login hint: one logout line, then the
                // compact title/command + time/attempts block (attempts reset, new deadline).
                refreshCompactReminder(s);
            }
        }
        if (LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
            // Forced CHAT relock: attach guide (non-/logout only) + title/chat channels after
            // the fresh Challenge is sent. /logout keeps only its normal logout line.
            s.forcedChatReauthPending = true;
            s.forcedChatReauthGuide = reason != LogoutReason.COMMAND_LOGOUT;
            s.reminderActive = false;
            s.reminderNextAt = 0L;
        } else {
            scheduleNextReminder(s, now);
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
                        if (ss.closed || sessions.get(ss.nameLower) != ss) {
                            return;
                        }
                        sendChallengeAfterKey(ss);
                    }
                });
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (!ss.closed && sessions.get(ss.nameLower) == ss) {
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
        submitAuth(cs, new Runnable() {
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
        });
    }

    private ResultCode performSelfPasswordChange(AuthSession s, long accountId, byte[] oldBytes,
                                                 byte[] newBytes) {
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
        submitAuth(cs, new Runnable() {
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
        });
    }

    // ==================================================================
    // /unilogin admin subcommands
    // ==================================================================

    private void cmdUnilogin(CmdSender cs, AuthSession s, String[] args) {
        if (args.length == 0) {
            if (s != null && s.isLocked()) {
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
            if (s.state == AuthState.AUTHENTICATED) {
                reply(cs, "unilogin.cmd.gui.alreadyAuthenticated", prefixPh(s));
                return;
            }
            if (LoginModePolicy.isForcedChat(config().ui.loginMode)) {
                reply(cs, "unilogin.cmd.gui.disabled", prefixPh(s));
            } else {
                reply(cs, "unilogin.cmd.gui.unavailable", prefixPh(s));
            }
            return;
        }
        boolean admin = isAdmin(cs, s);
        if (!admin) {
            if (s != null && s.isLocked()) {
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
            case "reload":
                adminReload(cs);
                return;
            case "purge":
                adminPurge(cs, rest);
                return;
            case "binduuid":
            case "migrate":
                reply(cs, "unilogin.error.unsupported_1_6_4", null);
                auditAdmin(cs, sub, null, "DENIED", "ERR_UNSUPPORTED_MESSAGE", null);
                return;
            default:
                replyUsage(cs, "unilogin.cmd.usage.admin");
        }
    }

    /** Non-player admin sender allowlist: ONLY dedicated server console or RCON (C-01). */
    static boolean isTrustedConsoleSender(ICommandSender sender) {
        return sender instanceof MinecraftServer
                || sender instanceof net.minecraft.network.rcon.RConConsoleSource;
    }

    private boolean isAdmin(CmdSender cs, AuthSession s) {
        if (cs.player == null) {
            return isTrustedConsoleSender(cs.sender);
        }
        if (s == null || s.isLocked()) {
            return false;
        }
        UniLoginConfig cfg = config();
        if (cfg.commands.adminOpLevel <= 0) {
            return true;
        }
        try {
            MinecraftServer srv = MinecraftServer.getServer();
            if (srv == null) {
                return false;
            }
            Set<?> ops = srv.getConfigurationManager().getOps();
            return ops != null && ops.contains(cs.name.toLowerCase(Locale.ROOT))
                    && cfg.commands.adminOpLevel <= 4;
        } catch (RuntimeException e) {
            return false;
        }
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
        if (targetName.isEmpty() || targetName.length() > 16) {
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
        submitAuth(cs, new Runnable() {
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
                        r.offlineUuid = null;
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
                            auditRegister(canonical, "OFFLINE", "ADMIN", "admin");
                            auditAdmin(cs, "register", canonical, "SUCCESS", null, null);
                            Map<String, String> ph = new HashMap<String, String>();
                            ph.put("player", canonical);
                            reply(cs, "unilogin.cmd.register.success", ph);
                            fireRegisterByName(canonical, AuthSource.OFFLINE, RegistrationTrigger.ADMIN_REGISTER);
                        } else {
                            auditAdmin(cs, "register", canonical, "ERROR", res.name(), null);
                            replyErrorForCode(cs, res, config());
                        }
                    }
                });
            }
        });
    }

    private void adminUnregister(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "unregister", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        submitAuth(cs, new Runnable() {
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
                        if (targetAcc != null) {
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
                        AuthSession online = sessions.get(lower);
                        if (online != null && !online.closed) {
                            online.closed = true;
                            online.state = AuthState.UNAUTHENTICATED;
                            online.keyPair = null;
                            online.nonces.clear();
                            sendWire(lower, Frames.toWire(new Frames.Kick(ResultCode.ERR_ADMIN_DISCONNECT, 0)));
                            kick(lower, "ERR_ADMIN_DISCONNECT", "unilogin.kick.unregistered", 0);
                        }
                        auditAdmin(cs, "unregister", canonical, "SUCCESS", null, null);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("player", canonical);
                        reply(cs, "unilogin.cmd.unregister.success", ph);
                    }
                });
            }
        });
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
        final String password = args[1];
        final char[] pw = password.toCharArray();
        ResultCode policy = cfg.passwordPolicy().checkNewPassword(pw, target);
        if (policy != ResultCode.OK) {
            Arrays.fill(pw, '\0');
            replyErrorForCode(cs, policy, cfg);
            auditAdmin(cs, "changepassword", target, "DENIED", policy.name(), null);
            return;
        }
        submitAuth(cs, new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                String canonical = target;
                try {
                    if (st != null) {
                        Records.Account a = st.findAccountByUsernameLower(lower);
                        if (a == null) {
                            result = ResultCode.ERR_NOT_REGISTERED;
                        } else {
                            canonical = a.usernameCanonical;
                            String newHash = BCryptSha256.hash(pw, config().security.hash.bcryptCost);
                            st.changePassword(a.id, null, newHash, System.currentTimeMillis(), true);
                            result = ResultCode.OK;
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("admin changepassword", e);
                    result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } finally {
                    Arrays.fill(pw, '\0');
                }
                final ResultCode res = result;
                final String canon = canonical;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK) {
                            auditAdmin(cs, "changepassword", target, res == ResultCode.ERR_NOT_REGISTERED
                                    ? "NOT_FOUND" : "ERROR", res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                            return;
                        }
                        AuthSession online = sessions.get(lower);
                        if (online != null && !online.closed) {
                            final AuthSession os = online;
                            os.attemptToken++;
                            os.state = AuthState.UNAUTHENTICATED;
                            os.inFlight = false;
                            os.keyPair = null;
                            os.nonces.clear();
                            os.nonceLedgerCurrent = null;
                            os.form = Frames.FORM_LOGIN;
                            os.anchored = false;
                            os.guideSent = false;
                            long now = System.currentTimeMillis();
                            os.authDeadline = now + config().protocol.authTimeoutSeconds * 1000L;
                            os.remainingAttempts = config().auth.maxFailuresPerConnection;
                            sendWire(lower, Frames.toWire(new Frames.Kick(ResultCode.ERR_ADMIN_DISCONNECT, 0)));
                            kick(lower, "ERR_ADMIN_DISCONNECT", "unilogin.kick.passwordChanged", 0);
                        }
                        auditPasswordChangeFor(cs, canon);
                        auditAdmin(cs, "changepassword", canon, "SUCCESS", null, null);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("player", canon);
                        reply(cs, "unilogin.cmd.changepassword.success", ph);
                    }
                });
            }
        });
    }

    private void adminForceLogin(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "forcelogin", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        final AuthSession expected = sessions.get(lower);
        submitAuth(cs, new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                ResultCode result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                String canonical = target;
                try {
                    if (st != null) {
                        Records.Account a = st.findAccountByUsernameLower(lower);
                        if (a == null) {
                            result = ResultCode.ERR_NOT_REGISTERED;
                        } else {
                            canonical = a.usernameCanonical;
                            result = ResultCode.OK;
                        }
                    }
                } catch (StorageException e) {
                    logStorageError("admin forcelogin", e);
                    result = ResultCode.ERR_STORAGE_UNAVAILABLE;
                }
                final ResultCode res = result;
                final String canon = canonical;
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK) {
                            auditAdmin(cs, "forcelogin", target, res == ResultCode.ERR_NOT_REGISTERED
                                    ? "NOT_FOUND" : "ERROR", res.name(), null);
                            if (res == ResultCode.ERR_NOT_REGISTERED) {
                                reply(cs, "unilogin.error.target_not_found", null);
                            } else {
                                replyErrorForCode(cs, res, config());
                            }
                            return;
                        }
                        AuthSession online = sessions.get(lower);
                        if (online == null || online != expected || online.closed || online.exempt) {
                            reply(cs, "unilogin.error.target_not_online", null);
                            auditAdmin(cs, "forcelogin", canon, "DENIED", "ERR_TARGET_NOT_ONLINE", null);
                            return;
                        }
                        if (online.state == AuthState.AUTHENTICATED) {
                            reply(cs, "unilogin.error.already_authenticated", null);
                            auditAdmin(cs, "forcelogin", canon, "DENIED", "ERR_ALREADY_AUTHENTICATED", null);
                            return;
                        }
                        online.attemptToken++;
                        finalizeSuccess(online, AuthMethod.FORCE_LOGIN, AuthSource.OFFLINE, 0, 0L,
                                AuthMethod.FORCE_LOGIN.wireValue());
                        if (online.hello) {
                            sendWire(lower, Frames.toWire(new Frames.AuthResult(0, 0L, ResultCode.OK,
                                    0xFF, 0, 0, AuthMethod.FORCE_LOGIN.wireValue())));
                        }
                        auditAdmin(cs, "forcelogin", canon, "SUCCESS", null, null);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("player", canon);
                        reply(cs, "unilogin.cmd.forcelogin.success", ph);
                    }
                });
            }
        });
    }

    private void adminUnban(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "unban", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String ip = parseIpLiteral(target);
        submitAuth(cs, new Runnable() {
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
                            auditAdmin(cs, "unban", ipT ? ip : target, res == ResultCode.ERR_NOT_REGISTERED
                                    ? "NOT_FOUND" : "ERROR", res.name(), null);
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
                        auditEvent("UNBAN", "INFO", "SYSTEM", null, ipT ? "ip" : "account",
                                ipT ? ip : canon, "SUCCESS", null, detail);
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
        });
    }

    private void adminInfo(CmdSender cs, String[] args) {
        if (args.length != 1) {
            replyUsage(cs, "unilogin.cmd.usage.admin");
            auditAdmin(cs, "info", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return;
        }
        final String target = args[0];
        final String lower = target.toLowerCase(Locale.ROOT);
        submitAuth(cs, new Runnable() {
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
        });
    }

    private void sendInfo(CmdSender cs, Records.Account a) {
        long now = System.currentTimeMillis();
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("player", a.usernameCanonical);
        reply(cs, "unilogin.cmd.info.header", ph);
        ph = new HashMap<String, String>();
        ph.put("value", i18n.raw(csLocale(cs), "unilogin.cmd.value.yes"));
        reply(cs, "unilogin.cmd.info.registered", ph);
        ph = new HashMap<String, String>();
        ph.put("value", a.authSource == null ? "OFFLINE" : a.authSource);
        reply(cs, "unilogin.cmd.info.source", ph);
        ph = new HashMap<String, String>();
        ph.put("value", i18n.raw(csLocale(cs), "unilogin.cmd.value.none"));
        reply(cs, "unilogin.cmd.info.uuid", ph);
        ph = new HashMap<String, String>();
        ph.put("time", formatTime(a.registerTime));
        ph.put("ip", "ADMIN".equals(a.registerIp) ? "-" : (a.registerIp == null ? "?" : a.registerIp));
        reply(cs, "unilogin.cmd.info.register", ph);
        ph = new HashMap<String, String>();
        ph.put("time", a.lastLoginTime <= 0 ? i18n.raw(csLocale(cs), "unilogin.cmd.value.never")
                : formatTime(a.lastLoginTime));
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

    private void adminReload(CmdSender cs) {
        ConfigManager.ReloadResult rr = configs.reload();
        UniLoginConfig cfg = configs.get();
        rebuildLanguage();
        rebuildAliases(cfg);
        refreshProxyMode(cfg);
        // 1.6.4 has no datapack dimensions: explicit void is never implemented; warn once per
        // reload and keep running with the fail-safe lockdown (no teleports, no retry loop).
        if ("void".equalsIgnoreCase(cfg.protocol.isolationMode)) {
            LOG.warn("UniLogin: protocol.isolationMode=void is NOT implemented on 1.6.4; falling back to lockdown");
        }
        if (audit != null) {
            audit.reload(auditSettings(cfg));
        }
        auditAdmin(cs, "reload", null, rr.ok ? "SUCCESS" : "ERROR", rr.ok ? null : "ERR_RELOAD", null);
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
        refreshRemindersAfterReload();
        LOG.info("UniLogin reload complete (ok={}, invalidKeys={})", rr.ok, rr.invalidKeys.size());
    }

    /**
     * UX reload semantics: apply reminder display/interval/locale immediately for locked
     * CHAT sessions (1.6.4 equivalent of the 1.7.10 HUD refresh). Sessions currently
     * authenticated are untouched.
     */
    private void refreshRemindersAfterReload() {
        UniLoginConfig cfg = config();
        long now = System.currentTimeMillis();
        for (AuthSession s : sessions.values()) {
            if (s.closed || !s.isLocked() || s.uiMode != AuthSession.MODE_CHAT || s.inFlight) {
                s.reminderActive = false;
                continue;
            }
            if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)) {
                boolean titleOn = cfg.ui.chatLogin.showTitle;
                boolean chatOn = cfg.ui.chatLogin.showChat;
                int interval = cfg.protocol.chatReminderIntervalSeconds;
                s.reminderActive = LoginModePolicy.chatReminderActive(cfg.ui.loginMode,
                        titleOn, chatOn, interval);
                s.reminderNextAt = (interval > 0 && (titleOn || chatOn)) ? now + interval * 1000L : 0L;
                if (titleOn) {
                    sendCompactReminder(s, now);
                }
                continue;
            }
            s.reminderActive = false;
            if (compactReminderMode(cfg) && s.guideSent) {
                sendCompactReminder(s, now);
                scheduleNextReminder(s, now);
            } else if (cfg.protocol.chatReminderIntervalSeconds > 0) {
                scheduleNextReminder(s, now);
            } else {
                s.reminderNextAt = 0L;
            }
        }
    }
    // ==================================================================
    // Late client locale (Packet204ClientInfo -> EntityPlayerMP.translator)
    // ==================================================================

    private static java.lang.reflect.Field translatorField;
    private static boolean translatorFieldResolved;

    /**
     * 1.6.4's NetServerHandler.handleClientInfo stores the vanilla client language in
     * {@code EntityPlayerMP.translator} (obfuscated runtime field {@code bN}, mapped from
     * {@code EntityPlayerMP/translator -> jv/bN}). We poll it on the server thread so a late
     * Packet204ClientInfo (ClientSettings) refreshes reminders without any packet hook.
     */
    private static String readClientTranslator(EntityPlayerMP p) {
        try {
            if (!translatorFieldResolved) {
                translatorFieldResolved = true;
                java.lang.reflect.Field f = null;
                try {
                    f = p.getClass().getDeclaredField("bN");
                } catch (NoSuchFieldException missing) {
                    // defensive fallback: find the private String language field by shape
                    for (java.lang.reflect.Field cand : p.getClass().getDeclaredFields()) {
                        if (cand.getType() == String.class
                                && !java.lang.reflect.Modifier.isStatic(cand.getModifiers())
                                && !java.lang.reflect.Modifier.isFinal(cand.getModifiers())) {
                            Object v = null;
                            try {
                                cand.setAccessible(true);
                                v = cand.get(p);
                            } catch (Throwable ignored) {
                            }
                            if (v instanceof String && ((String) v).matches("[a-zA-Z]{2,3}([_-][a-zA-Z0-9]{2,5})?")) {
                                f = cand;
                                break;
                            }
                        }
                    }
                }
                if (f != null) {
                    f.setAccessible(true);
                    translatorField = f;
                }
            }
            if (translatorField == null) {
                return null;
            }
            Object v = translatorField.get(p);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private void pollClientLocale(EntityPlayerMP p, AuthSession s) {
        String raw = readClientTranslator(p);
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String loc = I18n.normalizeLocale(raw);
        if (loc == null || loc.equals(s.locale) || !i18n.hasLocale(loc)) {
            return;
        }
        s.locale = loc;
        if (!s.guideSent) {
            return; // initial locale is picked up before guide/reminders are built
        }
        long now = System.currentTimeMillis();
        UniLoginConfig cfg = config();
        if (!s.incompatibleProtocol && LoginModePolicy.isForcedChat(cfg.ui.loginMode)
                && s.uiMode == AuthSession.MODE_CHAT && s.isLocked() && !s.inFlight) {
            if (cfg.ui.chatLogin.showTitle) {
                sendCompactReminder(s, now);
            }
            if (cfg.protocol.chatReminderIntervalSeconds > 0
                    && (cfg.ui.chatLogin.showTitle || cfg.ui.chatLogin.showChat)) {
                scheduleNextReminder(s, now);
            }
            return;
        }
        if (compactReminderMode(cfg) && s.uiMode == AuthSession.MODE_CHAT && s.isLocked()
                && !s.inFlight) {
            // Re-send the compact triad in the new language immediately: title+command line
            // and the Time left / Attempts line (all three pieces refreshed, no deadline or
            // attempts reset, no duplicate guide).
            sendCompactReminder(s, now);
            scheduleNextReminder(s, now);
        } else if (cfg.protocol.chatReminderIntervalSeconds > 0) {
            scheduleNextReminder(s, now);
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
        if (args.length < 1) {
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
        if (days < cfg.commands.purge.minDays) {
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("minDays", Integer.toString(cfg.commands.purge.minDays));
            reply(cs, "unilogin.error.purge_min_days", ph);
            return;
        }
        final String key = cs.actorKey;
        final long now = System.currentTimeMillis();
        if (args.length < 2 || !"confirm".equalsIgnoreCase(args[1])) {
            pendingPurges.put(key, new PendingPurge(days, now + cfg.commands.confirmTimeoutSeconds * 1000L));
            Map<String, String> ph = new HashMap<String, String>();
            ph.put("days", Integer.toString(days));
            ph.put("seconds", Integer.toString(cfg.commands.confirmTimeoutSeconds));
            reply(cs, "unilogin.cmd.purge.prompt", ph);
            auditAdmin(cs, "purge", null, "PROMPT", null, Collections.<String, Object>singletonMap("days", days));
            return;
        }
        PendingPurge pp = pendingPurges.get(key);
        if (pp == null || pp.expiresAt < now || pp.days != days) {
            replyUsage(cs, "unilogin.cmd.usage.purge");
            auditAdmin(cs, "purge", null, "DENIED", "ERR_PURGE_NOT_CONFIRMED", null);
            return;
        }
        pendingPurges.remove(key);
        final Set<String> onlineLower = new HashSet<String>(sessions.keySet());
        final int fDays = days;
        submitAuth(cs, new Runnable() {
            @Override
            public void run() {
                Storage st = storage;
                final Records.PurgeResult pr;
                final ResultCode res;
                if (st == null) {
                    pr = null;
                    res = ResultCode.ERR_STORAGE_UNAVAILABLE;
                } else {
                    try {
                        pr = st.purge(fDays, onlineLower, System.currentTimeMillis());
                        res = ResultCode.OK;
                    } catch (StorageException e) {
                        logStorageError("purge", e);
                        completeOnMain(new Runnable() {
                            @Override
                            public void run() {
                                replyErrorForCode(cs, ResultCode.ERR_STORAGE_UNAVAILABLE, config());
                            }
                        });
                        return;
                    }
                }
                completeOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (res != ResultCode.OK || pr == null) {
                            replyErrorForCode(cs, res, config());
                            auditAdmin(cs, "purge", null, "ERROR", res.name(), null);
                            return;
                        }
                        Map<String, Object> detail = new HashMap<String, Object>();
                        detail.put("days", fDays);
                        detail.put("accountsDeleted", pr.accountsDeleted);
                        detail.put("restoreRowsDeleted", pr.restoresDeleted);
                        auditAdmin(cs, "purge", null, pr.partial ? "ERROR" : "SUCCESS",
                                pr.partial ? "ERR_PURGE_PARTIAL" : null, detail);
                        Map<String, String> ph = new HashMap<String, String>();
                        ph.put("accounts", Integer.toString(pr.accountsDeleted));
                        ph.put("restores", Integer.toString(pr.restoresDeleted));
                        if (pr.partial) {
                            reply(cs, "unilogin.cmd.purge.partial", ph);
                        } else if (pr.accountsDeleted == 0) {
                            reply(cs, "unilogin.cmd.purge.none", ph);
                        } else {
                            reply(cs, "unilogin.cmd.purge.success", ph);
                        }
                    }
                });
            }
        });
    }

    // ==================================================================
    // Reply / chat formatting
    // ==================================================================

    private Map<String, String> prefixPh(AuthSession s) {
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("prefix", i18n.raw(effectiveLocale(s), "unilogin.chat.prefix"));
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

    private String csLocale(CmdSender cs) {
        if (cs.player != null) {
            AuthSession s = sessions.get(cs.player.getCommandSenderName().toLowerCase(Locale.ROOT));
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
        if (cs.player != null) {
            // Vanilla UI v2 player-facing chat: renderChat auto-adds the legacy [UniLogin]
            // prefix when the template lacks {prefix} (e.g. invalid_password) and never
            // duplicates an existing one; clickable spans are preserved untouched.
            fillAttemptsFallback(locale, key, ph, attemptsForReply(cs));
            sendComponent(cs.player, toComponent(i18n.renderChat(locale, key, ph)));
        } else {
            // Console / log path: no in-game [UniLogin] chat prefix is added here.
            ChatMessageComponent component = toComponent(i18n.render(locale, key, ph, true));
            try {
                cs.sender.sendChatToPlayer(component);
            } catch (RuntimeException e) {
                LOG.warn("UniLogin: failed to send command feedback ({})", e.getClass().getSimpleName());
            }
        }
    }

    /** Display value for remaining attempts: 0..254 as-is, sentinel (255) / negative -> 0. */
    private static String displayAttempts(int remaining) {
        return Integer.toString(remaining < 0 || remaining > 254 ? 0 : remaining);
    }

    /** Real remaining attempts for a player's locked session (used for {attempts} fallback). */
    private String attemptsForReply(CmdSender cs) {
        if (cs.player != null) {
            AuthSession s = sessions.get(cs.player.getCommandSenderName().toLowerCase(Locale.ROOT));
            if (s != null && s.isLocked()) {
                return displayAttempts(s.remainingAttempts);
            }
        }
        return "0";
    }

    /**
     * Vanilla UI v2: secondary flows (changepassword/bindpassword/unregister wrong password,
     * etc.) share templates that now contain {attempts}; if a caller did not supply it, fill
     * the real session value so a literal {attempts} can never leak to the player.
     */
    private void fillAttemptsFallback(String locale, String key, Map<String, String> ph, String attempts) {
        if (ph.containsKey("attempts")) {
            return;
        }
        String template = i18n.raw(locale, key);
        if (template != null && template.contains("{attempts}")) {
            ph.put("attempts", attempts == null ? "0" : attempts);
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
        String key = errorKeyFor(code);
        Map<String, String> ph = maxPh(cfg);
        if (code == ResultCode.ERR_INVALID_PASSWORD) {
            // v2 template carries {attempts}: use the real locked-session count (0 for
            // secondary flows such as change-password where attempts do not apply).
            ph.put("attempts", attemptsForReply(cs));
        }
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
        EntityPlayerMP p = onlinePlayer(s.nameLower);
        if (p == null) {
            return;
        }
        String locale = effectiveLocale(s);
        Map<String, String> ph = placeholders == null ? new HashMap<String, String>()
                : new HashMap<String, String>(placeholders);
        if (!ph.containsKey("prefix") && key.startsWith("unilogin.chat.")) {
            ph.put("prefix", i18n.raw(locale, "unilogin.chat.prefix"));
        }
        fillAttemptsFallback(locale, key, ph, displayAttempts(s.remainingAttempts));
        // Vanilla UI v2 player chat: renderChat guarantees exactly one legacy [UniLogin] prefix.
        sendComponent(p, toComponent(i18n.renderChat(locale, key, ph)));
    }

    private void sendComponent(EntityPlayerMP p, ChatMessageComponent c) {
        if (p == null || c == null) {
            return;
        }
        try {
            // Own (auth/reminder) chat bypasses the locked outbound chat filter.
            OutboundFilter.runBypassed(new Runnable() {
                @Override
                public void run() {
                    p.sendChatToPlayer(c);
                }
            });
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: failed to send chat message ({})", e.getClass().getSimpleName());
        }
    }

    /**
     * Render the I18n span model into a 1.6.4 {@link ChatMessageComponent}. 1.6.4's
     * {@code ChatMessageComponent.toJson()} (used by Packet3Chat) does not serialise the
     * structured style fields, so the contract's 1.6.4 rule applies: styles are folded into
     * legacy {@code §} codes in the text (the vanilla client's font renderer applies them).
     * Clickable spans (not supported by 1.6.4) degrade to {@code label (/command)} per
     * I18N_KEYS.md.
     */
    private ChatMessageComponent toComponent(I18n.Message m) {
        return ChatMessageComponent.createFromText(toLegacy(m));
    }

    private static String toLegacy(I18n.Message m) {
        return LegacyReminder.toLegacy(m);
    }

    private static char colorCode(String name) {
        if ("black".equals(name)) return '0';
        if ("dark_blue".equals(name)) return '1';
        if ("dark_green".equals(name)) return '2';
        if ("dark_aqua".equals(name)) return '3';
        if ("dark_red".equals(name)) return '4';
        if ("dark_purple".equals(name)) return '5';
        if ("gold".equals(name)) return '6';
        if ("gray".equals(name)) return '7';
        if ("dark_gray".equals(name)) return '8';
        if ("blue".equals(name)) return '9';
        if ("green".equals(name)) return 'a';
        if ("aqua".equals(name)) return 'b';
        if ("red".equals(name)) return 'c';
        if ("light_purple".equals(name)) return 'd';
        if ("yellow".equals(name)) return 'e';
        if ("white".equals(name)) return 'f';
        return 0;
    }

    private static EnumChatFormatting colorOf(String name) {
        if ("black".equals(name)) return EnumChatFormatting.BLACK;
        if ("dark_blue".equals(name)) return EnumChatFormatting.DARK_BLUE;
        if ("dark_green".equals(name)) return EnumChatFormatting.DARK_GREEN;
        if ("dark_aqua".equals(name)) return EnumChatFormatting.DARK_AQUA;
        if ("dark_red".equals(name)) return EnumChatFormatting.DARK_RED;
        if ("dark_purple".equals(name)) return EnumChatFormatting.DARK_PURPLE;
        if ("gold".equals(name)) return EnumChatFormatting.GOLD;
        if ("gray".equals(name)) return EnumChatFormatting.GRAY;
        if ("dark_gray".equals(name)) return EnumChatFormatting.DARK_GRAY;
        if ("blue".equals(name)) return EnumChatFormatting.BLUE;
        if ("green".equals(name)) return EnumChatFormatting.GREEN;
        if ("aqua".equals(name)) return EnumChatFormatting.AQUA;
        if ("red".equals(name)) return EnumChatFormatting.RED;
        if ("light_purple".equals(name)) return EnumChatFormatting.LIGHT_PURPLE;
        if ("yellow".equals(name)) return EnumChatFormatting.YELLOW;
        if ("white".equals(name)) return EnumChatFormatting.WHITE;
        return null;
    }

    private void sendWire(String nameLower, byte[] wire) {
        if (wire == null || wire.length > 32767) {
            return;
        }
        EntityPlayerMP p = onlinePlayer(nameLower);
        if (p != null) {
            NetworkChannel.sendToPlayer(p, wire);
        }
    }

    private void kick(String nameLower, String codeName, String i18nKey, long banMs) {
        AuthSession s = sessions.get(nameLower);
        if (s != null) {
            s.closed = true;
            s.state = AuthState.UNAUTHENTICATED;
            s.inFlight = false;
            s.keyPair = null;
            s.nonces.clear();
            s.nonceLedgerCurrent = null;
        }
        EntityPlayerMP p = onlinePlayer(nameLower);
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
                p.playerNetServerHandler.kickPlayerFromServer(text);
            } catch (RuntimeException e) {
                LOG.warn("UniLogin: kick failed ({})", e.getClass().getSimpleName());
            }
        }
        if (s != null) {
            sessions.remove(nameLower, s);
        } else {
            sessions.remove(nameLower);
        }
        LOG.info("UniLogin disconnected '{}' ({})", nameLower, codeName);
    }

    // ==================================================================
    // Event helpers / audit
    // ==================================================================

    private void fireSuccess(AuthSession s, AuthMethod method, AuthSource source) {
        ApiRegistry.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), null, s.name,
                source, method));
    }

    private void fireFailure(AuthSession s, AuthMethod method, AuthFailureReason reason, int failedAttempts,
                             long banMs) {
        ApiRegistry.dispatch(new UniLoginAuthFailureEvent(System.currentTimeMillis(), null, s.name, method,
                reason, failedAttempts, banMs));
    }

    private void fireRegister(AuthSession s, AuthSource source, RegistrationTrigger trigger) {
        ApiRegistry.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), null, s.name, source,
                trigger));
    }

    private void fireRegisterByName(String name, AuthSource source, RegistrationTrigger trigger) {
        ApiRegistry.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), null, name, source,
                trigger));
    }

    private void auditEvent(String event, String level, String actorName, String actorIp, String action,
                            String target, String result, String reason, Map<String, Object> detail) {
        if (audit == null) {
            return;
        }
        // 1.6.4 has no player UUID: actorUuid/targetUuid are always null.
        audit.log(new AuditLog.Event(event, level, actorName, null, actorIp, action, target, null,
                result, reason, detail));
    }

    private void auditAdmin(CmdSender cs, String action, String target, String result, String reason,
                            Map<String, Object> detail) {
        auditEvent("ADMIN_CMD", "INFO", cs.player == null ? "CONSOLE" : cs.name, cs.ip, action,
                target, result, reason, detail);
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
        auditEvent("TEMP_BAN", "INFO", "SYSTEM", null, dimension, "account".equals(dimension) ? name : ip,
                "SUCCESS", "account".equals(dimension) ? "ERR_ACCOUNT_TEMP_BANNED" : "ERR_IP_TEMP_BANNED", d);
    }

    private void auditRegister(String name, String source, String ip, String action) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("authSource", source);
        d.put("registerIp", ip);
        auditEvent("REGISTER", "INFO", "SYSTEM", null, action, name, "SUCCESS", null, d);
    }

    private void auditLogout(AuthSession s, LogoutReason reason) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("reason", reason.name());
        auditEvent("LOGOUT", "INFO", s.name, s.ip, reason.name(), s.name, "SUCCESS", null, d);
    }

    private void auditPasswordChange(AuthSession s, String action) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("actorSelf", true);
        auditEvent("PASSWORD_CHANGE", "INFO", s.name, s.ip, action, s.name, "SUCCESS", null, d);
    }

    private void auditPasswordChangeFor(CmdSender cs, String target) {
        Map<String, Object> d = new HashMap<String, Object>();
        d.put("actorSelf", false);
        auditEvent("PASSWORD_CHANGE", "INFO", cs.name, cs.ip, "admin", target, "SUCCESS", null, d);
    }

    private void auditUnregister(AuthSession s, String action) {
        auditEvent("LOGOUT", "INFO", s.name, s.ip, "SELF_UNREGISTER", s.name, "SUCCESS", null, null);
    }

    private void logStorageError(String action, StorageException e) {
        LOG.error("UniLogin storage error during {} ({})", action, e.kind);
    }

    private static String joinKeys(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(keys.get(i));
        }
        return sb.toString();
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
            case ERR_PREAUTH_DENIED: return AuthFailureReason.PREAUTH_DENIED;
            case ERR_STORAGE_UNAVAILABLE: return AuthFailureReason.STORAGE_UNAVAILABLE;
            case ERR_SHUTTING_DOWN: return AuthFailureReason.SHUTTING_DOWN;
            case ERR_RESTORE_FAILED: return AuthFailureReason.RESTORE_FAILED;
            case ERR_INTERNAL: return AuthFailureReason.INTERNAL_ERROR;
            default: return banned ? AuthFailureReason.ACCOUNT_TEMP_BANNED : AuthFailureReason.OTHER;
        }
    }

    // ==================================================================
    // Utility / identity helpers
    // ==================================================================

    private EntityPlayerMP onlinePlayer(String nameLower) {
        MinecraftServer srv = MinecraftServer.getServer();
        if (srv == null || nameLower == null) {
            return null;
        }
        try {
            List<?> list = srv.getConfigurationManager().playerEntityList;
            for (int i = 0; i < list.size(); i++) {
                Object o = list.get(i);
                if (o instanceof EntityPlayerMP) {
                    EntityPlayerMP p = (EntityPlayerMP) o;
                    String n = p.getCommandSenderName();
                    if (n != null && n.toLowerCase(Locale.ROOT).equals(nameLower)) {
                        return p;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // server not ready
        }
        return null;
    }

    private String resolveIp(EntityPlayerMP player) {
        try {
            SocketAddress sa = player.playerNetServerHandler.netManager.getSocketAddress();
            if (sa instanceof InetSocketAddress) {
                return normalizeIp(((InetSocketAddress) sa).getAddress().getHostAddress());
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return "0.0.0.0";
    }

    private boolean isIpConfirmed(String ip) {
        if (ip == null || proxyModeUnsupported) {
            return false;
        }
        String literal = parseIpLiteral(ip);
        if (literal == null) {
            return false;
        }
        try {
            java.net.InetAddress addr = java.net.InetAddress.getByName(literal);
            if (addr.isLoopbackAddress() || addr.isAnyLocalAddress()) {
                return false;
            }
            for (String cidr : config().proxy.trustedProxies) {
                if (ipMatchesCidr(literal, cidr)) {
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

    private boolean ipBanApplies(AuthSession s, UniLoginConfig cfg) {
        return cfg.bans.ip.enabled && s.ipConfirmed;
    }

    private static String normalizeIp(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "0.0.0.0";
        }
        String s = raw.trim();
        int pct = s.indexOf('%');
        if (pct >= 0) {
            s = s.substring(0, pct);
        }
        if ("0:0:0:0:0:0:0:1".equals(s)) {
            return "127.0.0.1";
        }
        return s.toLowerCase(Locale.ROOT);
    }

    private static String parseIpLiteral(String s) {
        if (s == null) {
            return null;
        }
        try {
            String t = s;
            if (t.startsWith("[") && t.endsWith("]")) {
                t = t.substring(1, t.length() - 1);
            }
            if (t.indexOf(':') < 0 && !t.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) {
                return null;
            }
            if (t.indexOf(':') >= 0 && !t.matches("^[0-9a-fA-F:]+$")) {
                return null;
            }
            return normalizeIp(java.net.InetAddress.getByName(t).getHostAddress());
        } catch (Exception e) {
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
            if (x >= 'A' && x <= 'Z') x = (char) (x + 32);
            if (y >= 'A' && y <= 'Z') y = (char) (y + 32);
            if (x != y) {
                return false;
            }
        }
        return true;
    }

    private static char[] decodePassword(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        return new String(bytes, StandardCharsets.UTF_8).toCharArray();
    }

    /** Validate a Minecraft 1.6.4 username and normalise it to lower case; null if invalid. */
    private static String normalizeName(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        if (t.isEmpty() || t.length() > 16 || !t.matches("^[A-Za-z0-9_]+$")) {
            return null;
        }
        return t.toLowerCase(Locale.ROOT);
    }

    /** Stable virtual UUID for 1.6.4 API callers (API.md section 3.3); never stored. */
    static UUID virtualUuid(String username) {
        if (username == null) {
            return null;
        }
        String lower = username.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || lower.length() > 16 || !lower.matches("^[a-z0-9_]+$")) {
            return null;
        }
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + lower).getBytes(StandardCharsets.UTF_8));
    }

    private AuthSession sessionByVirtualUuid(UUID playerId) {
        if (playerId == null) {
            return null;
        }
        for (AuthSession s : sessions.values()) {
            UUID v = virtualUuid(s.nameLower);
            if (v != null && v.equals(playerId)) {
                return s;
            }
        }
        return null;
    }

    // ==================================================================
    // ApiRegistry.Backend (1.6.4: virtual UUIDs, null playerId events)
    // ==================================================================

    @Override
    public boolean isAuthenticated(UUID playerId) {
        AuthSession s = sessionByVirtualUuid(playerId);
        return s != null && !s.closed && (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT);
    }

    @Override
    public boolean isAuthenticatedByName(String usernameLower) {
        String lower = normalizeName(usernameLower);
        if (lower == null) {
            return false;
        }
        AuthSession s = sessions.get(lower);
        return s != null && !s.closed && (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT);
    }

    @Override
    public boolean isRegistered(String usernameLower) {
        if (isServerThread()) {
            throw new IllegalStateException("isRegistered() must not be called on the server thread; use isRegisteredAsync()");
        }
        String lower = normalizeName(usernameLower);
        if (lower == null) {
            return false;
        }
        Storage st = storage;
        if (st == null) {
            throw new UniLoginApiException("authentication storage is unavailable");
        }
        try {
            return st.isRegistered(lower);
        } catch (StorageException e) {
            throw new UniLoginApiException("authentication storage is unavailable", e);
        }
    }

    @Override
    public CompletableFuture<Boolean> isRegisteredAsync(final String usernameLower) {
        final CompletableFuture<Boolean> future = new CompletableFuture<Boolean>();
        final String lower = normalizeName(usernameLower);
        if (lower == null) {
            future.complete(Boolean.FALSE);
            return future;
        }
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
                        future.complete(Boolean.valueOf(st.isRegistered(lower)));
                    } catch (Throwable t) {
                        future.completeExceptionally(new UniLoginApiException(
                                "authentication storage is unavailable", t));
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
        AuthSession s = sessionByVirtualUuid(playerId);
        if (s == null || s.closed) {
            return AuthSource.UNKNOWN;
        }
        return s.authSource == null ? AuthSource.UNKNOWN : s.authSource;
    }

    @Override
    public AuthState getAuthState(UUID playerId) {
        AuthSession s = sessionByVirtualUuid(playerId);
        if (s == null || s.closed) {
            return AuthState.UNAUTHENTICATED;
        }
        return s.state;
    }

    @Override
    public UUID getPlayerUuid(String username) {
        return virtualUuid(username);
    }
}
