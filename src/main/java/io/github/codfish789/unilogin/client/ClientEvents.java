package io.github.codfish789.unilogin.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

/** Client-bus glue: tick driver for the client runtime, modal GUI anti-popup, disconnect reset. */
public final class ClientEvents {

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END) {
            ClientRuntime.onClientTick();
        }
    }

    private final ClientHudOverlay hud = new ClientHudOverlay();

    @SubscribeEvent
    public void onNetworkConnected(FMLNetworkEvent.ClientConnectedToServerEvent e) {
        try {
            // task-88: fresh connection -> drop any stale kick/disconnect flags before frames arrive.
            ClientRuntime.onNetworkConnected();
        } catch (Throwable ignored) {
            // never block connecting
        }
    }

    @SubscribeEvent
    public void onNetworkDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        try {
            // task-88: clear challenge/hudEnabled/lock flags as soon as the connection drops.
            ClientRuntime.onDisconnectedScreen();
        } catch (Throwable ignored) {
            // never block disconnect handling
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post e) {
        hud.onOverlay(e);
    }

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent e) {
        try {
            if (e.gui instanceof net.minecraft.client.gui.GuiDisconnected) {
                // task-88: clear internal HUD/lock state the moment a kick/disconnect screen
                // opens (Frames.Kick may have lost the race with the vanilla disconnect).
                ClientRuntime.onDisconnectedScreen();
            } else if (ClientRuntime.shouldBlockGuiOpen(e.gui)) {
                e.setCanceled(true);
            }
        } catch (Throwable ignored) {
            // never let our anti-popup break screen transitions
        }
    }
}
