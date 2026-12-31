package io.github.codfish789.unilogin.client;

import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

/** Client-bus glue: tick driver for the client runtime, modal GUI anti-popup, disconnect reset. */
public final class ClientEvents {

    @SubscribeEvent
    public void onClientChat(ClientChatEvent e) {
        if (e != null) {
            ClientRuntime.onSensitiveClientCommand(e.getMessage());
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END) {
            ClientRuntime.onClientTick();
        }
    }

    /**
     * Forge connection lifecycle: every new connection (including a same-JVM reconnect after a
     * CHAT 3-wrong-password kick, GUI Disconnect or MainMenu leave) starts with fresh
     * ClientRuntime state. Without this, kickPending/helloSent from the previous connection
     * survived and the next Challenge was ignored (no ClientHello -> s.hello=false -> no
     * /login gui, wrong locale, local lock/GUI dead).
     */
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
