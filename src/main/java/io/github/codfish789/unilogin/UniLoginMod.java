package io.github.codfish789.unilogin;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

/**
 * UniLogin entry point for Minecraft 1.6.4 / Forge 9.11.1.1345.
 *
 * <p>Build skeleton: the server runtime is wired in by {@code ServerBootstrap}; this class
 * only receives FML lifecycle callbacks. Dedicated servers never load client-only classes
 * (this branch does not ship a client GUI; see docs/VERIFICATION.md).</p>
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

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        System.out.println("[UniLogin] preInit skeleton");
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        System.out.println("[UniLogin] init skeleton");
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        System.out.println("[UniLogin] serverStarting skeleton");
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        System.out.println("[UniLogin] serverStopping skeleton");
    }
}
