package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.ITickHandler;
import cpw.mods.fml.common.TickType;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import cpw.mods.fml.common.registry.TickRegistry;
import cpw.mods.fml.relauncher.Side;
import io.github.codfish789.unilogin.util.Log;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;

import java.io.File;
import java.util.EnumSet;
import java.util.List;

/**
 * Wiring between Forge 1.6.4 lifecycle events and the UniLogin runtime.
 *
 * <p>1.6.4 Forge uses the old event bus ({@code @ForgeSubscribe}), tick handlers registered
 * with {@link TickRegistry}, and {@code IPacketHandler} for custom payloads. There is no
 * PlayerLoggedInEvent: joins/leaves are detected by the server tick polling the vanilla
 * player list (see {@link UniLoginRuntime#onServerTick()}).</p>
 */
public final class ServerBootstrap {

    private static final Log LOG = Log.getLogger("UniLogin");
    private static volatile File gameDir;

    private ServerBootstrap() {
    }

    public static void preInit(FMLPreInitializationEvent event) {
        File cfg = event == null ? null : event.getModConfigurationDirectory();
        File gd = cfg != null ? cfg.getParentFile() : null;
        if (gd == null) {
            gd = new File(".").getAbsoluteFile();
        }
        gameDir = gd;
        // Must happen before any class that links against a bundled library (BCrypt, JDBC
        // drivers, SLF4J) is loaded. The libraries live in the nested unilogin-libs.jar and
        // are added to FML's ModClassLoader here.
        io.github.codfish789.unilogin.util.BundledLibs.install(gd);
        LOG.info("UniLogin pre-init for Minecraft 1.6.4 / Forge (gameDir={})", gd.getAbsolutePath());
    }

    public static void init(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(new ForgeEvents());
        TickRegistry.registerTickHandler(new ServerTickHandler(), Side.SERVER);
        NetworkChannel.register();
        try {
            cpw.mods.fml.common.network.NetworkRegistry.instance()
                    .registerConnectionHandler(new ConnectionGuard());
            LOG.info("UniLogin init: FML connection handler registered (duplicate-login protection)");
        } catch (Throwable t) {
            LOG.error("UniLogin: could not register FML connection handler ({})", t.toString());
        }
        LOG.info("UniLogin init: Forge event bus handlers, server tick handler and channel '{}' registered",
                NetworkChannel.CHANNEL);
    }

    public static void serverStarting(FMLServerStartingEvent event) {
        File gd = gameDir;
        if (gd == null) {
            gd = new File(".").getAbsoluteFile();
        }
        UniLoginRuntime rt;
        try {
            rt = UniLoginRuntime.start(gd);
        } catch (Throwable t) {
            LOG.error("UniLogin FATAL: runtime failed to start; server continues without authentication ({})",
                    t.toString());
            return;
        }
        MinecraftServer server = event == null ? null : event.getServer();
        // Register the ICommand bridge FIRST: FMLServerStartingEvent.registerServerCommand
        // casts MinecraftServer.getCommandManager() to CommandHandler, so it must still be
        // the vanilla server command manager at this point.
        try {
            List<String> roots = rt.registeredCommandRoots();
            for (String root : roots) {
                event.registerServerCommand(new UniLoginCommand(root));
            }
            LOG.info("UniLogin registered {} command root(s) with FML: {}", roots.size(), roots);
        } catch (Throwable t) {
            LOG.error("UniLogin: FML command registration failed ({})", t.toString());
        }
        // Then install the interception wrapper (pre-auth command denial + tab filtering).
        if (server != null) {
            UniLoginCommandManager.install(server, rt);
        } else {
            LOG.error("UniLogin: no MinecraftServer in FMLServerStartingEvent; command interception unavailable");
        }
    }

    public static void serverStopping(FMLServerStoppingEvent event) {
        try {
            UniLoginRuntime.stop();
        } catch (Throwable t) {
            LOG.error("UniLogin: server-stopping cleanup error ({})", t.toString());
        }
    }

    /** 1.6.4 server tick driver (TickType.SERVER, END phase only). Never blocks the tick. */
    public static final class ServerTickHandler implements ITickHandler {
        private long ticks;

        @Override
        public void tickStart(EnumSet<TickType> type, Object... tickData) {
            // only END is used
        }

        @Override
        public void tickEnd(EnumSet<TickType> type, Object... tickData) {
            UniLoginRuntime rt = UniLoginRuntime.get();
            if (rt == null) {
                return;
            }
            try {
                rt.onServerTick();
            } catch (Throwable t) {
                ticks++;
                if (ticks <= 5 || ticks % 200 == 0) {
                    LOG.error("UniLogin server tick failed ({})", t.getClass().getSimpleName(), t);
                }
            }
        }

        @Override
        public EnumSet<TickType> ticks() {
            return EnumSet.of(TickType.SERVER);
        }

        @Override
        public String getLabel() {
            return "UniLogin";
        }
    }
}
