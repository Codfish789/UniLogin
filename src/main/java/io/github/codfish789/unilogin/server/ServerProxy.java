package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.UniLoginMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Set;

/** Dedicated-server (and integrated-server) entry point; selected by FML's SidedProxy. */
public final class ServerProxy extends CommonProxy {

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        NetworkChannel.initCommon();
        FMLCommonHandler.instance().bus().register(new FmlEvents());
        MinecraftForge.EVENT_BUS.register(new ForgeEvents());
    }

    @Override
    public void init(FMLInitializationEvent event) {
        // runtime starts in FMLServerStartingEvent (after world/server objects exist)
    }

    @Override
    public void serverStarting(FMLServerStartingEvent event) {
        // Config, language, audit and storage initialize before any player can join.
        UniLoginRuntime rt = UniLoginRuntime.start(new File("."));
        String[] roots = {"unilogin", "login", "register", "logout", "changepassword", "unregister"};
        Set<String> register = new LinkedHashSet<String>();
        for (String root : roots) {
            register.add(root);
        }
        // RETROFIT_CHECKLIST §3.4: aliases must be registered on the live server command
        // dispatcher too (after config/runtime are up), not only resolved in the chat path.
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

    @Override
    public void serverStopping(FMLServerStoppingEvent event) {
        UniLoginRuntime.stop();
    }
}
