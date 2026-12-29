package io.github.codfish789.unilogin.client;

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.client.event.GuiOpenEvent;

/**
 * Client-bus glue: tick driver for the client runtime and modal GUI anti-popup.
 *
 * <p>1.8.9 has native title packets ({@code S45PacketTitle}); persistent reminder titles are
 * rendered by the vanilla client from server packets, so no custom HUD overlay is needed.</p>
 */
public final class ClientEvents {

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END) {
            ClientRuntime.onClientTick();
        }
    }

    @SubscribeEvent
    public void onNetworkConnected(FMLNetworkEvent.ClientConnectedToServerEvent e) {
        try {
            // task-128: clear helloSent/kickPending/mode/HUD/challenge state from a previous
            // connection before the new Challenge arrives (same-JVM kick -> reconnect).
            ClientRuntime.onNetworkConnected();
        } catch (Throwable ignored) {
            // never block connecting
        }
    }

    @SubscribeEvent
    public void onNetworkDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        try {
            ClientRuntime.onDisconnectedScreen();
        } catch (Throwable ignored) {
            // never block disconnecting
        }
    }

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent e) {
        try {
            if (ClientRuntime.shouldBlockGuiOpen(e.gui)) {
                e.setCanceled(true);
            }
        } catch (Throwable ignored) {
            // never let our anti-popup break screen transitions
        }
    }
}
