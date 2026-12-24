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
import io.github.codfish789.unilogin.forge.UniLoginCommands;

import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;

import org.spongepowered.asm.mixin.Mixins;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * UniLogin 1.20.4 Forge entry point. One Universal Jar serves dedicated servers and optional
 * clients; all client-only classes are loaded behind DistExecutor.
 */
@Mod(UniLoginMod.MOD_ID)
public final class UniLoginMod {
    public static final String MOD_ID = "unilogin";
    public static final String MOD_VERSION = "1.0.0";
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static volatile AuthManager RUNTIME;
    private static IEventBus MOD_BUS;

    public UniLoginMod() {
        registerMixins();
        MOD_BUS = FMLJavaModLoadingContext.get().getModEventBus();
        MOD_BUS.addListener(this::onCommonSetup);
        MinecraftForge.EVENT_BUS.register(ForgeEvents.class);
    }

    /**
     * Registers the single mixin config. Server-only mixins live in the config's {@code "server"}
     * list and client-only mixins in its {@code "client"} list: Mixin 0.8.5 prepares each list only
     * on the matching environment side, so a physical client never attempts to transform the
     * already-loaded {@code ServerGamePacketListenerImpl}/{@code ServerLoginPacketListenerImpl}.
     * The manifest {@code MixinConfigs} entry is kept as an early path; duplicate registrations
     * are idempotent.
     */
    private static void registerMixins() {
        try {
            Mixins.addConfiguration("unilogin.mixins.json");
        } catch (Throwable t) {
            LOG.error("UniLogin failed to register Mixin configuration: {}", t.getClass().getName());
        }
    }

    public static AuthManager runtime() {
        return RUNTIME;
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            Network.register();
            LogRedaction.install();
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientBootstrap.register(MOD_BUS));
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
        try {
            // 2026-12-25 P2: configured command aliases that were not available when the command
            // tree was first built (runtime/config not loaded yet) are registered now.
            UniLoginCommands.registerConfiguredAliases(server);
        } catch (Throwable t) {
            LOG.warn("UniLogin alias registration failed: {}", t.getClass().getSimpleName());
        }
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
