package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.api.UniLoginAPI;
import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginCommands;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import io.github.codfish789.unilogin.protocol.NetworkHandler;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * UniLogin 1.0.0 for Minecraft 1.20.1 / NeoForge 47.1.x (Mod ID {@code unilogin}).
 * Server-side authentication core with an optional client GUI; one Universal Jar.
 */
@Mod(UniLoginMod.MODID)
public class UniLoginMod {
    public static final String MODID = "unilogin";
    public static final String VERSION = "1.0.0";
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    public UniLoginMod() {
        // MixinConfigs and the connector run before target classes can be loaded.
        NetworkHandler.register();
        MinecraftForge.EVENT_BUS.register(this);
        DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                () -> io.github.codfish789.unilogin.client.ClientBootstrap::init);
        LOG.info("UniLogin {} ({}) constructed", VERSION, UniLoginAPI.getApiVersion());
    }

    /** Creates the server core once, before command registration and player joins. */
    public static synchronized AuthManager ensureAuth(MinecraftServer server) {
        AuthManager existing = UniLoginRuntime.auth();
        if (existing != null) {
            return existing;
        }
        AuthManager auth = new AuthManager(Path.of("").toAbsolutePath());
        auth.attachServer(server);
        auth.onServerStarting();
        MinecraftForge.EVENT_BUS.register(auth.protection());
        UniLoginRuntime.set(auth);
        return auth;
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        try {
            MinecraftServer current = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (current != null) {
                ensureAuth(current);
            }
            UniLoginCommands.register(event.getDispatcher());
            LOG.info("UniLogin: commands registered");
        } catch (Throwable t) {
            LOG.error("UniLogin: command registration failed ({})", t.getClass().getSimpleName());
        }
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        try {
            ensureAuth(event.getServer());
        } catch (Throwable t) {
            LOG.error("UniLogin: failed to start server core ({}); authentication stays fail-closed", t.getClass().getSimpleName());
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        AuthManager auth = UniLoginRuntime.auth();
        if (auth != null) {
            try {
                auth.onServerStopping();
            } catch (Throwable t) {
                LOG.error("UniLogin: error during shutdown ({})", t.getClass().getSimpleName());
            }
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        AuthManager auth = UniLoginRuntime.auth();
        if (auth != null) {
            try {
                MinecraftForge.EVENT_BUS.unregister(auth.protection());
            } catch (Throwable ignored) {
                // ignore
            }
            UniLoginRuntime.clear(auth);
        }
    }
}
