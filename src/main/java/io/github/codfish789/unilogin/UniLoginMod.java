package io.github.codfish789.unilogin;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * UniLogin entry point (Minecraft 1.7.10, Forge).
 *
 * <p>The same Universal Jar runs on dedicated servers and on clients. Client-only
 * classes live in the {@code ...client} package and are never referenced from the
 * server path, so a dedicated server never loads LWJGL/OpenGL classes.</p>
 */
@Mod(
        modid = "unilogin",
        name = "UniLogin",
        version = "1.0.0",
        acceptableRemoteVersions = "*",
        acceptedMinecraftVersions = "[1.7.10]",
        acceptableSaveVersions = "*"
)
public class UniLoginMod {

    public static final String MOD_ID = "unilogin";
    public static final String MOD_NAME = "UniLogin";
    public static final String MOD_VERSION = "1.0.0";
    public static final String PROTOCOL_VERSION = "1";
    public static final String SCHEMA_VERSION = "1";
    public static final String API_VERSION = "1.0.0";

    public static final Logger LOGGER = LogManager.getLogger("UniLogin");

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        LOGGER.info("UniLogin {} pre-initialising (mc=1.7.10, forge)", MOD_VERSION);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        LOGGER.info("UniLogin {} initialised", MOD_VERSION);
    }
}
