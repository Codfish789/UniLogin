package io.github.codfish789.unilogin.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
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
    public void onOverlay(RenderGameOverlayEvent.Post e) {
        hud.onOverlay(e);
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
