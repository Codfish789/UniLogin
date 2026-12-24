package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import io.github.codfish789.unilogin.UniLoginMod;
import net.minecraftforge.common.MinecraftForge;

import java.io.File;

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
        UniLoginRuntime.start(new File("."));
        String[] roots = {"unilogin", "login", "register", "logout", "changepassword", "unregister"};
        for (String root : roots) {
            try {
                event.registerServerCommand(new UniLoginCommand(root));
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: could not register /{} ({})", root, t.getClass().getSimpleName());
            }
        }
        // Retrofit 2026-12-25: register configured command aliases (/l /reg /cp /ul by
        // default) with the vanilla dispatcher after config load; the runtime's Netty chat
        // gate already resolves aliases to their canonical roots.
        for (String alias : UniLoginRuntime.configuredAliasRoots()) {
            try {
                event.registerServerCommand(new UniLoginCommand(alias));
                UniLoginMod.LOGGER.info("UniLogin: registered command alias /{}", alias);
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: could not register alias /{} ({})", alias, t.getClass().getSimpleName());
            }
        }
        UniLoginMod.LOGGER.info("UniLogin {} server runtime ready", UniLoginMod.MOD_VERSION);
    }

    @Override
    public void serverStopping(FMLServerStoppingEvent event) {
        UniLoginRuntime.stop();
    }
}
