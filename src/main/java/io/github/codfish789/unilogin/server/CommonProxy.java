package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.util.BundledLibs;
import net.minecraftforge.common.MinecraftForge;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Common proxy shared by dedicated servers and physical clients (integrated server / Open-to-LAN).
 *
 * <p>H-03 fix: all server lifecycle registration (FmlEvents, ForgeEvents, serverStarting,
 * serverStopping) lives here so integrated/LAN servers actually run UniLogin, while dedicated
 * servers remain 100% free of client classes.</p>
 */
public class CommonProxy {

    private static volatile File gameDir;

    public void preInit(FMLPreInitializationEvent event) {
        File cfgDir = event == null ? null : event.getModConfigurationDirectory();
        File gd = (cfgDir != null && cfgDir.getParentFile() != null)
                ? cfgDir.getParentFile().getAbsoluteFile()
                : new File(".").getAbsoluteFile();
        gameDir = gd;
        BundledLibs.setCacheBaseDir(gd);
        NetworkChannel.initCommon();
        FMLCommonHandler.instance().bus().register(new FmlEvents());
        MinecraftForge.EVENT_BUS.register(new ForgeEvents());
    }

    public void init(FMLInitializationEvent event) {
        // runtime starts in FMLServerStartingEvent (after world/server objects exist)
    }

    public void serverStarting(FMLServerStartingEvent event) {
        File gd = gameDir != null ? gameDir : new File(".").getAbsoluteFile();
        UniLoginRuntime.start(gd);
        Set<String> register = new LinkedHashSet<String>();
        for (String root : new String[]{"unilogin", "login", "register", "logout", "changepassword", "unregister"}) {
            register.add(root);
        }
        for (String alias : UniLoginRuntime.configuredAliasRoots()) {
            if (alias != null && !alias.isEmpty()) {
                register.add(alias);
            }
        }
        for (String root : register) {
            try {
                event.registerServerCommand(new UniLoginCommand(root));
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: could not register /{} ({})", root, t.getClass().getSimpleName());
            }
        }
        UniLoginMod.LOGGER.info("UniLogin {} server runtime ready (roots+aliases={})", UniLoginMod.MOD_VERSION, register);
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        UniLoginRuntime.stop();
    }
}
