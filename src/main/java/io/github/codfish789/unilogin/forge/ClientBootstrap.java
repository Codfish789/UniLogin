package io.github.codfish789.unilogin.forge;

import io.github.codfish789.unilogin.client.ClientConfig;
import io.github.codfish789.unilogin.client.ClientEvents;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Client-only entry points. Loaded only on the physical client via DistExecutor. */
@OnlyIn(Dist.CLIENT)
public final class ClientBootstrap {
    private ClientBootstrap() {
    }

    public static void register() {
        ClientConfig.load();
        MinecraftForge.EVENT_BUS.register(new ClientEvents());
        FMLJavaModLoadingContext.get().getModEventBus().addListener(ClientEvents::registerKey);
    }
}
