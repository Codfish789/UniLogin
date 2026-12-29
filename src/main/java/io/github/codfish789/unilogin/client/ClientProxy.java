package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.server.CommonProxy;
import io.github.codfish789.unilogin.server.NetworkChannel;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;

/**
 * Client-only entry point (loaded exclusively through FML's SidedProxy on the physical
 * client). Dedicated servers never load this class or any other class in this package.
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
        // no-op: GUI is created on demand from packets
    }
}
