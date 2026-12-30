package io.github.codfish789.unilogin.forge;

import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.text.ITextComponent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * P1 task-137: Forge 1.14.4 login-phase duplicate-login gate without Mixin/ASM.
 *
 * <p>1.14.4's vanilla {@code ServerLoginNetHandler.tryAcceptPlayer()} first calls
 * {@code PlayerList.canPlayerLogin(SocketAddress, GameProfile)}; a non-null result disconnects the
 * NEW connection before {@code getPlayerByUUID}/{@code createPlayerForUser} (where vanilla kicks
 * the already-online same-UUID player). Replacing the list with this {@link DedicatedPlayerList}
 * subclass via the public {@code MinecraftServer#setPlayerList} hook at
 * {@code FMLServerStartingEvent} (same mechanism as 1.13.2-Forge) lets {@link #canPlayerLogin}
 * reject same-UUID / same-name (case-insensitive) newcomers at login while the old session stays
 * connected. Vanilla whitelist/ban checks still run first. No Mixin runtime is needed.</p>
 */
public final class UniLoginPlayerList extends DedicatedPlayerList {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private final MinecraftServer mcServer;

    public UniLoginPlayerList(DedicatedServer server) {
        super(server);
        this.mcServer = server;
    }

    @Override
    public void initializeConnectionToPlayer(NetworkManager manager, ServerPlayerEntity player) {
        // Vanilla queues the initial roster, scoreboard and teams before PlayerLoggedInEvent.
        AuthManager auth = UniLoginMod.runtime();
        if (auth != null && !ForgeEvents.isExemptJoin(mcServer, player.getScoreboardName(), auth.config())
                && !UniLoginChannelGuard.install(player, manager)) {
            manager.closeChannel(Components.fromLegacy("UniLogin: please reconnect."));
            return;
        }
        super.initializeConnectionToPlayer(manager, player);
    }

    @Override
    public ITextComponent canPlayerLogin(SocketAddress address, GameProfile profile) {
        ITextComponent vanilla = super.canPlayerLogin(address, profile);
        if (vanilla != null) {
            return vanilla; // whitelist / ban / other vanilla rule keeps its normal message
        }
        try {
            AuthManager rm = UniLoginMod.runtime();
            if (rm == null || profile == null || profile.getName() == null || profile.getName().isEmpty()) {
                return null;
            }
            String name = profile.getName();
            if (ForgeEvents.isExemptJoin(mcServer, name, rm.config())) {
                return null; // online-mode dormancy / singleplayer / LAN exemption: no lock, no dup gate
            }
            UUID uuid = profile.getId();
            if (uuid == null) {
                uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
            }
            String reject = rm.preJoinReject(uuid, name, uuid);
            if (reject != null) {
                LOG.info("UniLogin login-phase duplicate refused (old session preserved): {} ({})", name, uuid);
                return Components.fromLegacy(reject);
            }
            return null;
        } catch (Throwable t) {
            // Never crash login handling. If the duplicate gate errors the vanilla duplicate path
            // still runs (old session may be kicked) but the server stays alive; logged for audit.
            LOG.error("UniLogin login-phase duplicate gate error: {}", t.getClass().getName());
            return null;
        }
    }

}
