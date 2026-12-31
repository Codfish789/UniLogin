package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

/** FML-bus lifecycle events: login/logout and the server tick that drives all timers. */
public final class FmlEvents {

    @SubscribeEvent
    public void onServerConnection(FMLNetworkEvent.ServerConnectionFromClientEvent event) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        if (runtime != null) {
            runtime.onServerConnection(event.getManager());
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
