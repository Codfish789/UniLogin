package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import io.github.codfish789.unilogin.UniLoginMod;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;

/** FML-bus lifecycle events: login/logout and the server tick that drives all timers. */
public final class FmlEvents {

    /**
     * Fired inside PlayerList.initializeConnectionToPlayer BEFORE JoinGame and the initial
     * world/player-list/metadata packets. Installs the outbound locked-info filter and the
     * C2S guard for this brand-new connection so the locked join window is covered from its
     * first packet (RETROFIT_CHECKLIST §3.2/§3.3).
     */
    @SubscribeEvent
    public void onServerConnection(FMLNetworkEvent.ServerConnectionFromClientEvent e) {
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt != null) {
            try {
                rt.onServerConnection(e.getManager());
            } catch (Throwable t) {
                UniLoginMod.LOGGER.warn("UniLogin: connection guard install error ({})",
                        t.getClass().getSimpleName());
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
