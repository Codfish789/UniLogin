package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.network.IConnectionHandler;
import cpw.mods.fml.common.network.Player;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetworkManager;
import net.minecraft.network.NetLoginHandler;
import net.minecraft.network.packet.NetHandler;
import net.minecraft.network.packet.Packet1Login;
import net.minecraft.server.MinecraftServer;

/**
 * FML login-phase hook for 1.6.4 duplicate-name protection.
 *
 * <p>Vanilla {@code ServerConfigurationManager.createPlayerForUser} kicks an already-online
 * player with the same name before the new player is created. FML calls
 * {@code NetworkRegistry.connectionReceived(netLoginHandler, netManager)} on the login
 * thread after the FML handshake and <em>before</em> the player is created; returning a
 * non-null string refuses the new connection. A same-name (case-insensitive) new login is
 * therefore rejected with a localised kick message while the existing session (locked or
 * authenticated) is left untouched. Normal reconnects after the old session has left are
 * not affected.</p>
 */
public final class ConnectionGuard implements IConnectionHandler {

    @Override
    public String connectionReceived(NetLoginHandler netLoginHandler, INetworkManager manager) {
        try {
            UniLoginRuntime runtime = UniLoginRuntime.get();
            if (runtime == null || netLoginHandler == null) {
                return null;
            }
            String raw = netLoginHandler.getUsernameAndAddress(); // "name [address]"
            if (raw == null) {
                return null;
            }
            int cut = raw.indexOf(" [");
            String name = cut > 0 ? raw.substring(0, cut) : raw;
            if (name.isEmpty()) {
                return null;
            }
            return runtime.duplicateLoginKick(name);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void playerLoggedIn(Player player, NetHandler netHandler, INetworkManager manager) {
        try {
            if (!(player instanceof EntityPlayerMP)) {
                return;
            }
            final EntityPlayerMP mp = (EntityPlayerMP) player;
            final UniLoginRuntime runtime = UniLoginRuntime.get();
            if (runtime != null) {
                runtime.onPlayerLoggedInImmediate(mp);
            }
        } catch (Throwable ignored) {
            // Tick poller remains a safety net
        }
    }

    @Override
    public void connectionOpened(NetHandler netClientHandler, String server, int port, INetworkManager manager) {
    }

    @Override
    public void connectionOpened(NetHandler netClientHandler, MinecraftServer server, INetworkManager manager) {
    }

    @Override
    public void connectionClosed(INetworkManager manager) {
    }

    @Override
    public void clientLoggedIn(NetHandler clientHandler, INetworkManager manager, Packet1Login login) {
    }
}
