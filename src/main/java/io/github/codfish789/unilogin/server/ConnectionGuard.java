package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.network.IConnectionHandler;
import cpw.mods.fml.common.network.Player;
import io.github.codfish789.unilogin.util.Log;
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
    private static final Log LOG = Log.getLogger("UniLogin");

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
            String rejection = runtime.duplicateLoginKick(name);
            if (rejection == null && runtime.needsLoginFilter(name)) {
                LoginPacketQueue.begin(manager, name);
            }
            return rejection;
        } catch (Exception e) {
            LOG.error("UniLogin: cannot guard the initial roster ({})", e.getClass().getSimpleName());
            return "UniLogin: please reconnect.";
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
                boolean guarded = LoginPacketQueue.installed(manager);
                runtime.onPlayerLoggedInImmediate(mp, guarded);
                if (guarded) {
                    LoginPacketQueue.finish(manager);
                }
            }
        } catch (Exception e) {
            LOG.error("UniLogin: unable to hand off the initial connection ({})",
                    e.getClass().getSimpleName());
            manager.networkShutdown("disconnect.genericReason", "UniLogin: please reconnect.");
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
