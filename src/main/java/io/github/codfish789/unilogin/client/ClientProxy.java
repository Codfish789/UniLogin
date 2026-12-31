package io.github.codfish789.unilogin.client;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.server.CommonProxy;
import io.github.codfish789.unilogin.server.NetworkChannel;
import net.minecraftforge.common.MinecraftForge;

/**
 * Client-only entry point (loaded exclusively through FML's SidedProxy on the physical
 * client). Delegates to {@link CommonProxy} so integrated servers / Open-to-LAN worlds
 * register server lifecycle events and commands too.
 */
public final class ClientProxy extends CommonProxy {

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        super.preInit(event);
        NetworkChannel.initClientReceiver();
        ClientRuntime.init();
        ClientEvents events = new ClientEvents();
        MinecraftForge.EVENT_BUS.register(events);
        FMLCommonHandler.instance().bus().register(events);
        UniLoginMod.LOGGER.info("UniLogin client UI available (optional; pure-vanilla players use chat commands)");
    }

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
    }
}
