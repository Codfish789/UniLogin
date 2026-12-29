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
import net.minecraftforge.fml.ExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.network.FMLNetworkConstants;

import org.apache.commons.lang3.tuple.Pair;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * UniLogin 1.14.4 Forge entry point. One Universal Jar serves dedicated servers and optional
 * clients; all client-only classes are loaded behind DistExecutor.
 *
 * <p>Forge 1.14.4 / 28.2.x does not ship SpongePowered Mixin, so this branch has no Mixin
 * dependency: duplicate-login refusal and other guards are implemented through Forge events and
 * vanilla packets (see docs/VERIFICATION.md deviations).</p>
 */
@Mod(UniLoginMod.MOD_ID)
public final class UniLoginMod {
    public static final String MOD_ID = "unilogin";
    public static final String MOD_VERSION = "1.0.0";
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static volatile AuthManager RUNTIME;

    public UniLoginMod() {
        ModLoadingContext.get().registerExtensionPoint(ExtensionPoint.DISPLAYTEST,
                () -> Pair.of(() -> FMLNetworkConstants.IGNORESERVERONLY, (remote, isServer) -> true));
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::onCommonSetup);
        MinecraftForge.EVENT_BUS.register(new ForgeEvents());
    }

    public static AuthManager runtime() {
        return RUNTIME;
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        // 1.14.4 has no FMLCommonSetupEvent#enqueueWork: mod loading runs synchronously.
        Network.register();
        LogRedaction.install();
        DistExecutor.runWhenOn(Dist.CLIENT, () -> ClientBootstrap::register);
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
        if (cfg.protocol.isolationVoid()) {
            // 1.14.4 has no data-pack custom dimensions; the user directive requires void to be
            // defined purely by data-pack JSON, so Java dimension registration is not used and
            // void is not implemented on this branch. Fail-closed to lockdown, one WARN only.
            LOG.warn("UniLogin protocol.isolationMode=void is not supported on Minecraft 1.14.4 "
                    + "(no data-pack dimensions; Java dimension registration is intentionally not used); "
                    + "falling back to lockdown (Fail-Safe)");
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
