package io.github.codfish789.unilogin;

import java.nio.file.Path;

import io.github.codfish789.unilogin.core.ApiGateway;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.storage.Storage;
import io.github.codfish789.unilogin.fabric.Components;
import io.github.codfish789.unilogin.fabric.FabricBridge;
import io.github.codfish789.unilogin.fabric.Network;

import net.fabricmc.api.ModInitializer;
import net.minecraft.server.MinecraftServer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * UniLogin entry point for Minecraft 1.13.2 / Legacy Fabric (fabric-loader 0.18.3 + Mixin).
 *
 * <p>Legacy Fabric API has no 1.13.2 build, so this branch has no Fabric API dependency: the
 * platform hooks (server lifecycle, tick, join/quit, chat/commands, custom payload and the
 * per-connection Netty guard) are built into this mod using Fabric Loader's bundled Mixin and
 * vanilla 1.13.2 packets/commands. The same Universal Jar is installed on dedicated servers
 * and (optionally) clients; client-only classes are only touched by the {@code client}
 * entrypoint.</p>
 */
public final class UniLoginFabric implements ModInitializer {
    public static final String MOD_ID = "unilogin";
    public static final String MOD_NAME = "UniLogin";
    public static final String MOD_VERSION = "1.0.0";
    public static final String SPEC_VERSION = "1.0";
    public static final String PROTOCOL_VERSION = "1";
    public static final String SCHEMA_VERSION = "1";
    public static final String API_VERSION = "1.0.0";
    public static final String MINECRAFT_VERSION = "1.13.2";
    public static final String LOADER = "Fabric";

    public static final Logger LOG = LogManager.getLogger("UniLogin");
    private static volatile AuthManager RUNTIME;
    private static volatile MinecraftServer SERVER;

    @Override
    public void onInitialize() {
        LOG.info("UniLogin {} pre-initialising (mc=1.13.2, Legacy Fabric; spec={} protocol={} schema={} api={})",
                MOD_VERSION, SPEC_VERSION, PROTOCOL_VERSION, SCHEMA_VERSION, API_VERSION);
        LOG.info("UniLogin {} initialised", MOD_VERSION);
    }

    public static AuthManager runtime() {
        return RUNTIME;
    }

    /** Current dedicated/integrated server instance (null before start / after stop). */
    public static MinecraftServer server() {
        return SERVER;
    }

    /**
     * RUNTIME §3.6 online-mode dormancy and singleplayer/LAN exemptions (Fabric port). Shared by
     * the join handler and the pre-Play duplicate-connection gate so both agree exactly.
     *
     * @param firstJoiner true when evaluated before the joining player is in the player list
     *                    (used only for the integrated-server LAN host bypass)
     */
    public static boolean isExemptJoin(MinecraftServer server, String playerName, Config cfg, boolean firstJoiner) {
        if (server == null || playerName == null || cfg == null) {
            return false;
        }
        boolean onlineMode = server.isOnlineMode();
        if (onlineMode && !cfg.auth.enableInOnlineMode) {
            return true; // online-mode dormancy
        }
        if (server.isDedicated()) {
            return false;
        }
        if (!isLanPublished(server)) {
            return true; // plain singleplayer world (not opened to LAN)
        }
        boolean exempt = !cfg.lan.authEnabled;
        if (!exempt && cfg.lan.hostBypass) {
            try {
                // Integrated LAN world: prefer the integrated server host username, falling back
                // to the first player in the player list.
                String hostName = server.getUserName();
                if (hostName != null && !hostName.isEmpty()) {
                    exempt = playerName.equalsIgnoreCase(hostName);
                } else {
                    java.util.List<net.minecraft.entity.player.ServerPlayerEntity> players =
                            server.getPlayerManager().getPlayers();
                    exempt = firstJoiner ? players.isEmpty()
                            : (!players.isEmpty() && playerName.equalsIgnoreCase(players.get(0).getGameProfile().getName()));
                }
            } catch (Throwable ignored) {
                // no host bypass if the host identity is unavailable
            }
        }
        return exempt;
    }

    /**
     * Returns true when a non-dedicated (integrated) server has actually been opened to LAN.
     * On Minecraft 1.13.2, {@link MinecraftServer#isSinglePlayer()} checks {@code userName != null},
     * which stays true even after Open to LAN; Legacy Yarn maps {@code IntegratedServer.isPublished()}
     * as {@link MinecraftServer#shouldBroadcastConsoleToIps()} ({@code lanPort > -1}) alongside
     * {@link MinecraftServer#getServerPort()}.
     */
    static boolean isLanPublished(MinecraftServer server) {
        if (server == null || server.isDedicated()) {
            return false;
        }
        try {
            if (server.shouldBroadcastConsoleToIps()) {
                return true;
            }
        } catch (Throwable ignored) {
            // fall through to port check
        }
        try {
            return server.getServerPort() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Called on the server thread from the MinecraftServer mixin before the server starts ticking. */
    public static synchronized void startServer(MinecraftServer server) {
        if (RUNTIME != null) {
            return;
        }
        Path gameDir = server.getRunDirectory().toPath();
        Path configPath = gameDir.resolve(ConfigLoader.defaultPath()).normalize();
        Config cfg;
        try {
            ConfigLoader.LoadResult lr = ConfigLoader.loadInitial(configPath);
            cfg = lr.config;
            for (String w : lr.warnings) {
                LOG.warn("UniLogin config: {}", w);
            }
            for (String e : lr.errors) {
                LOG.warn("UniLogin config error: {}", e);
            }
        } catch (Throwable t) {
            LOG.error("UniLogin failed to load config, using defaults: {}", t.getClass().getSimpleName());
            cfg = Config.defaults();
        }
        I18n i18n = new I18n(cfg.language.defaultLocale, gameDir, cfg.language.customLangDirectory);
        AuditLog audit = new AuditLog(gameDir, cfg.audit.enabled, cfg.audit.path, cfg.audit.rotation,
                cfg.audit.maxFileSizeMb, cfg.audit.maxBackupFiles);
        Storage storage = new Storage(cfg, gameDir);
        boolean storageOk = true;
        try {
            storage.open();
        } catch (Throwable t) {
            storageOk = false;
            Throwable root = t;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            LOG.error("UniLogin storage initialization failed (Fail-Closed): {}: {}; root cause: {}",
                    t.getClass().getName(), t.getMessage(), root.toString(), t);
        }
        if (cfg.proxy != null && cfg.proxy.mode != null && !"NONE".equalsIgnoreCase(cfg.proxy.mode.trim())) {
            LOG.error("UniLogin proxy.mode={} is not implemented; running with ALL IP features disabled (Fail-Closed)",
                    cfg.proxy.mode);
        }
        if (cfg.protocol.isolationVoid()) {
            // 1.13.2 has no data-pack custom dimensions; the user directive requires void to be
            // defined purely by data-pack JSON, so Java dimension registration is not used and
            // void is not implemented on this branch. Fail-safe to lockdown, one WARN only.
            LOG.warn("UniLogin protocol.isolationMode=void is not supported on Minecraft 1.13.2 "
                    + "(no data-pack dimensions; Java dimension registration is intentionally not used); "
                    + "falling back to lockdown (Fail-Safe)");
        }
        FabricBridge bridge = new FabricBridge(server, cfg);
        AuthManager mgr = new AuthManager(cfg, configPath, gameDir, i18n, audit, storage, bridge);
        SERVER = server;
        RUNTIME = mgr;
        ApiGateway.install(mgr);
        LOG.info("UniLogin {} started: storage={} status={}", MOD_VERSION, cfg.storage.type,
                storageOk ? "OK" : "FAIL_CLOSED");
    }

    /** Called on the server thread when the server stops. */
    public static synchronized void stopServer() {
        AuthManager mgr = RUNTIME;
        RUNTIME = null;
        SERVER = null;
        if (mgr == null) {
            return;
        }
        try {
            mgr.kickAllUnauthenticatedForShutdown();
        } catch (Throwable t) {
            LOG.warn("UniLogin shutdown kick failed: {}", t.getClass().getSimpleName());
        }
        try {
            ApiGateway.uninstall(mgr);
            ApiGateway.clear();
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            mgr.shutdown();
        } catch (Throwable t) {
            LOG.warn("UniLogin runtime shutdown failed: {}", t.getClass().getSimpleName());
        }
        try {
            mgr.closeAudit();
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            mgr.storage().close();
        } catch (Throwable t) {
            LOG.warn("UniLogin storage close failed: {}", t.getClass().getSimpleName());
        }
        LOG.info("UniLogin stopped");
    }

    /** Exposes the text helper for code that still needs legacy-&gt;component conversion. */
    public static net.minecraft.text.Text text(String legacy) {
        return Components.fromLegacy(legacy);
    }

    static {
        // Touch the network constants early so a broken wire/channel definition fails at load.
        Network.selfCheck();
    }
}
