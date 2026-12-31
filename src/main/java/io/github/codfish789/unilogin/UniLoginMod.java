package io.github.codfish789.unilogin;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import io.github.codfish789.unilogin.server.ServerBootstrap;
import io.github.codfish789.unilogin.util.Log;

/**
 * UniLogin entry point for Minecraft 1.6.4 / Forge 9.11.1.1345.
 *
 * <p>This branch is server-side authentication with chat commands plus the Protocol 1
 * {@code unilogin} channel; there is no client-only class. The same jar can be placed on a
 * client (it is inert there) and always on the dedicated server. Dedicated servers never
 * load any client/GUI classes because none are shipped.</p>
 */
@Mod(
        modid = "unilogin",
        name = "UniLogin",
        version = UniLoginMod.MOD_VERSION,
        acceptedMinecraftVersions = "[1.6.4]"
)
public class UniLoginMod {

    public static final String MOD_ID = "unilogin";
    public static final String MOD_NAME = "UniLogin";
    public static final String MOD_VERSION = "1.0.0";
    public static final String SPEC_VERSION = "1.0";
    public static final String PROTOCOL_VERSION = "1";
    public static final String SCHEMA_VERSION = "1";
    public static final String API_VERSION = "1.0.0";

    private static final Log LOG = Log.getLogger("UniLogin");

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        LOG.info("UniLogin {} pre-initialising (mc=1.6.4, forge=9.11.1.1345; spec={} protocol={} schema={} api={})",
                MOD_VERSION, SPEC_VERSION, PROTOCOL_VERSION, SCHEMA_VERSION, API_VERSION);
        ServerBootstrap.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        ServerBootstrap.init(event);
        LOG.info("UniLogin {} initialised", MOD_VERSION);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        ServerBootstrap.serverStarting(event);
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        ServerBootstrap.serverStopping(event);
    }
}
