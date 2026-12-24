package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;

/** Common proxy (no Minecraft classes in its signature; both sides share the lifecycle). */
public class CommonProxy {
    public void preInit(FMLPreInitializationEvent event) {
        // overridden
    }

    public void init(FMLInitializationEvent event) {
        // overridden
    }

    public void serverStarting(FMLServerStartingEvent event) {
        // server only
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        // server only
    }
}
