package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.util.BundledLibs;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Common proxy (no client classes in its signature). Registers server lifecycle hooks on
 * both dedicated servers and integrated/LAN servers so LAN authentication works identically.
 */
public class CommonProxy {

    private volatile File gameDir;

    public void preInit(FMLPreInitializationEvent event) {
        if (event != null && event.getModConfigurationDirectory() != null) {
            File parent = event.getModConfigurationDirectory().getParentFile();
            if (parent != null) {
                gameDir = parent;
                BundledLibs.setCacheBaseDir(parent);
            }
        }
        NetworkChannel.initCommon();
        FMLCommonHandler.instance().bus().register(new FmlEvents());
        MinecraftForge.EVENT_BUS.register(new ForgeEvents());
    }

    public void init(FMLInitializationEvent event) {
        // runtime starts in FMLServerStartingEvent (after world/server objects exist)
    }

    public void serverStarting(FMLServerStartingEvent event) {
        File dir = gameDir != null ? gameDir : new File(".");
        UniLoginRuntime rt = UniLoginRuntime.start(dir);
        String[] roots = {"unilogin", "login", "register", "logout", "changepassword", "unregister"};
        Set<String> register = new LinkedHashSet<String>();
        for (String root : roots) {
            register.add(root);
        }
        if (rt != null) {
            for (String alias : rt.configuredAliasRoots()) {
                if (alias != null && !alias.isEmpty()) {
                    register.add(alias);
                }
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
