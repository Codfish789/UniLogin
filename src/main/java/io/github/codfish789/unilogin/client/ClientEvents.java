package io.github.codfish789.unilogin.client;

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

/**
 * Client-bus glue: tick driver for the client runtime and modal GUI anti-popup.
 *
 * <p>1.8.9 has native title packets ({@code SPacketTitle}); persistent reminder titles are
 * rendered by the vanilla client from server packets, so no custom HUD overlay is needed.</p>
 */
public final class ClientEvents {

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END) {
            ClientRuntime.onClientTick();
        }
    }

    /** Forge connection lifecycle: fresh ClientRuntime state for every new server connection. */
    @SubscribeEvent
    public void onClientConnected(FMLNetworkEvent.ClientConnectedToServerEvent e) {
        ClientRuntime.resetForNewSession();
    }

    @SubscribeEvent
    public void onClientDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        ClientRuntime.resetForNewSession();
    }

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent e) {
        try {
            if (ClientRuntime.shouldBlockGuiOpen(e.getGui())) {
                e.setCanceled(true);
            }
        } catch (Throwable ignored) {
            // never let our anti-popup break screen transitions
        }
    }
}
