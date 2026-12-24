package io.github.codfish789.unilogin.client;

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.client.event.GuiOpenEvent;

/** Client-bus glue: tick driver for the client runtime, modal GUI anti-popup, disconnect reset. */
public final class ClientEvents {

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase == TickEvent.Phase.END) {
            ClientRuntime.onClientTick();
        }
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
