package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.api.UniLoginAPI;
import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginCommands;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.server.MinecraftServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * UniLogin 1.0.0 for Minecraft 1.20.2 / NeoForge 20.2.x (Mod ID {@code unilogin}).
 * Server-side authentication core with an optional client GUI; one Universal Jar.
 */
@Mod(UniLoginMod.MODID)
public class UniLoginMod {
    public static final String MODID = "unilogin";
    public static final String VERSION = "1.0.0";
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    public UniLoginMod(IEventBus modEventBus) {
        // NeoForge 20.2 predates the 20.4 payload registrar API; the unilogin:auth transport is
        // plain vanilla custom payload packets plus the common/client listener mixins (see
        // NetworkHandler for the detailed 20.2 wire/framing note). No mod-bus payload listener.
        // Game-bus events (commands, server lifecycle).
        NeoForge.EVENT_BUS.register(this);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            // Loaded only on the physical client; dedicated servers never touch client classes.
            io.github.codfish789.unilogin.client.ClientBootstrap.init();
        }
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
        NeoForge.EVENT_BUS.register(auth.protection());
        UniLoginRuntime.set(auth);
        return auth;
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        try {
            MinecraftServer current = ServerLifecycleHooks.getCurrentServer();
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
            LOG.error("UniLogin: failed to start server core ({}: {}); authentication stays fail-closed", t.getClass().getSimpleName(), t.getMessage(), t);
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
                NeoForge.EVENT_BUS.unregister(auth.protection());
            } catch (Throwable ignored) {
                // ignore
            }
            UniLoginRuntime.clear(auth);
        }
    }
}
