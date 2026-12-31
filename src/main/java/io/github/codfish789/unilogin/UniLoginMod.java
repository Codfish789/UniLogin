package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.server.CommonProxy;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * UniLogin entry point for Minecraft 1.12.2 / Forge 14.23.5.2860.
 *
 * <p>The same Universal Jar runs on dedicated servers and on clients. Client-only classes
 * ({@code io.github.codfish789.unilogin.client.*}) are referenced exclusively through
 * FML's SidedProxy, so a dedicated server never loads LWJGL/OpenGL/GuiScreen classes.</p>
 */
@Mod(
        modid = "unilogin",
        name = "UniLogin",
        version = UniLoginMod.MOD_VERSION,
        acceptableRemoteVersions = "*",
        acceptedMinecraftVersions = "[1.12.2]",
        acceptableSaveVersions = "*"
)
public class UniLoginMod {

    public static final String MOD_ID = "unilogin";
    public static final String MOD_NAME = "UniLogin";
    public static final String MOD_VERSION = "1.0.0";
    public static final String SPEC_VERSION = "1.0";
    public static final String PROTOCOL_VERSION = "1";
    public static final String SCHEMA_VERSION = "1";
    public static final String API_VERSION = "1.0.0";

    public static final Logger LOGGER = LogManager.getLogger("UniLogin");

    @SidedProxy(
            clientSide = "io.github.codfish789.unilogin.client.ClientProxy",
            serverSide = "io.github.codfish789.unilogin.server.ServerProxy"
    )
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        LOGGER.info("UniLogin {} pre-initialising (mc=1.12.2, forge 14.23.5.2860; spec={} protocol={} schema={} api={})",
                MOD_VERSION, SPEC_VERSION, PROTOCOL_VERSION, SCHEMA_VERSION, API_VERSION);
        proxy.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
        LOGGER.info("UniLogin {} initialised", MOD_VERSION);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        proxy.serverStopping(event);
    }
}
