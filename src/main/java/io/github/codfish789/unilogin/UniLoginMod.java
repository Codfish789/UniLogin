package io.github.codfish789.unilogin;

import java.nio.file.Path;

import io.github.codfish789.unilogin.core.ApiGateway;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.storage.Storage;
import io.github.codfish789.unilogin.forge.ClientBootstrap;
import io.github.codfish789.unilogin.forge.ForgeBridge;
import io.github.codfish789.unilogin.forge.ForgeEvents;
import io.github.codfish789.unilogin.forge.LogRedaction;
import io.github.codfish789.unilogin.forge.Network;

import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixins;

/**
 * UniLogin 1.16.5 Forge entry point. One Universal Jar serves dedicated servers and optional
 * clients; all client-only classes are loaded behind DistExecutor.
 */
@Mod(UniLoginMod.MOD_ID)
public final class UniLoginMod {
    public static final String MOD_ID = "unilogin";
    public static final String MOD_VERSION = "1.0.0";
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static volatile AuthManager RUNTIME;

    public UniLoginMod() {
        registerMixins();
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::onCommonSetup);
        // EventBus 4.0.0 (Forge 1.16.5) only accepts listener instances, not class objects.
        MinecraftForge.EVENT_BUS.register(new ForgeEvents());
    }

    /**
     * Both mixins are <b>server-only</b> and live in the config's {@code "server"} list (never in
     * the common {@code "mixins"} list): Mixin 0.8.5's {@code MixinConfig.prepare} prepares the
     * {@code server} list only when {@code MixinEnvironment.getSide() == SERVER}. On the Forge
     * client (side CLIENT) no server mixin is prepared, so the already-loaded
     * {@code ServerGamePacketListenerImpl} no longer triggers
     * {@code MixinTargetAlreadyLoadedException}. In addition the config is only registered on a
     * dedicated server (FMLLoader dist), so physical clients never even see this config path.
     * A manifest {@code MixinConfigs}/{@code MixinConnector} entry is kept as an early path for
     * dedicated servers; duplicate addConfiguration calls are idempotent.
     */
    private static void registerMixins() {
        try {
            if (isDedicatedServer()) {
                // Dedicated server: the server-only mixins (login guard, packet filter / send
                // filter / movement freeze, C2S choke point).
                Mixins.addConfiguration("unilogin.mixins.json");
            } else {
                // Physical client: only the client-local movement-input lock. The server config's
                // mixins live in the "server" list, which Mixin never prepares on the CLIENT side;
                // this client config's "client" list is never prepared on a dedicated server.
                Mixins.addConfiguration("unilogin.client.mixins.json");
            }
        } catch (Throwable t) {
            LOG.error("UniLogin failed to register Mixin configuration: {}", t.getClass().getName());
        }
    }

    private static boolean isDedicatedServer() {
        try {
            return FMLLoader.getDist() == Dist.DEDICATED_SERVER;
        } catch (Throwable t) {
            return false;
        }
    }

    public static AuthManager runtime() {
        return RUNTIME;
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            Network.register();
            LogRedaction.install();
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> ClientBootstrap::register);
        });
    }

    /** Called on the server thread from ServerStartingEvent. */
    public static synchronized void startServer(MinecraftServer server) {
        if (RUNTIME != null) {
            return;
        }
        Path gameDir = FMLPaths.GAMEDIR.get();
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
        ForgeBridge bridge = new ForgeBridge(server, cfg);
        AuthManager mgr = new AuthManager(cfg, configPath, gameDir, i18n, audit, storage, bridge);
        RUNTIME = mgr;
        ApiGateway.install(mgr);
        LOG.info("UniLogin {} started: storage={} status={}", MOD_VERSION, cfg.storage.type,
                storageOk ? "OK" : "FAIL_CLOSED");
    }

    /** Called on the server thread from ServerStoppingEvent. */
    public static synchronized void stopServer() {
        AuthManager mgr = RUNTIME;
        RUNTIME = null;
        if (mgr == null) {
            return;
        }
        try {
            mgr.kickAllUnauthenticatedForShutdown();
            // Flush the deferred terminal disconnects before the server stops ticking.
            ForgeBridge.flushPendingDisconnects();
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
}
