package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import net.minecraft.entity.player.EntityPlayerMP;

/** FML-bus lifecycle events: login/logout and the server tick that drives all timers. */
public final class FmlEvents {

    @SubscribeEvent
    public void onServerConnection(FMLNetworkEvent.ServerConnectionFromClientEvent e) {
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt != null && e != null && e.manager != null) {
            try {
                rt.onServerConnection(e.manager);
            } catch (Throwable ignored) {
                // onPlayerJoin still enforces fail-closed guard installation
            }
        }
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.player instanceof EntityPlayerMP)) {
            return;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt != null) {
            rt.onPlayerJoin((EntityPlayerMP) e.player);
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (!(e.player instanceof EntityPlayerMP)) {
            return;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt != null) {
            rt.onPlayerLeave((EntityPlayerMP) e.player);
        }
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.player instanceof EntityPlayerMP) {
            UniLoginRuntime rt = UniLoginRuntime.get();
            if (rt != null) {
                rt.onRespawn(((EntityPlayerMP) e.player).getUniqueID());
            }
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt != null) {
            rt.onServerTick();
        }
    }
}
