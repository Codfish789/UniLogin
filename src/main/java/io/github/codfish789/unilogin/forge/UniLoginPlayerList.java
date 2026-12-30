package io.github.codfish789.unilogin.forge;

import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.text.ITextComponent;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Forge 1.13.2 {@code DedicatedPlayerList} replacement installed from {@code FMLServerStartingEvent} via
 * the public {@code MinecraftServer#setPlayerList(PlayerList)} hook (1.13.2 Forge API).
 *
 * <p><b>Login-phase duplicate-login gate without Mixin or bytecode transformation.</b> In vanilla
 * 1.13.2 {@code NetHandlerLoginServer.tryAcceptPlayer()} first calls
 * {@code PlayerList#canPlayerLogin(SocketAddress, GameProfile)}; a non-null {@link ITextComponent}
 * makes vanilla disconnect the NEW connection before {@code getPlayerByUUID} /
 * {@code createPlayerForUser} run. Vanilla's duplicate-kick of the already-online player happens
 * later in those methods. By overriding {@code canPlayerLogin} to call
 * {@link AuthManager#preJoinReject} for existing UniLogin sessions (same UUID, same name
 * case-insensitively), the old session is preserved and only the newcomer is refused.</p>
 *
 * <p>Vanilla whitelist/ban/op checks from {@code super.canPlayerLogin} still run first, so all
 * vanilla access rules keep their normal messages. LAN/singleplayer exemptions follow
 * {@link ForgeEvents#isExemptJoin}. Forge 1.13.2 ships no Mixin, so this is the earliest
 * API-level login hook available (earlier than PlayerLoggedInEvent and before vanilla's duplicate
 * kick).</p>
 */
public final class UniLoginPlayerList extends DedicatedPlayerList {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private final MinecraftServer mcServer;
    private static volatile boolean snooperSafeLogged;

    public UniLoginPlayerList(DedicatedServer server) {
        super(server);
        this.mcServer = server;
    }

    /**
     * 1.13.2 Forge Snooper calls {@code MinecraftServer.fillSnooper} every 6000 ticks, which calls
     * {@code this.playerList.getAvailablePlayerDat()}; that method calls
     * {@code server.getWorld(DimensionType.OVERWORLD)} and can throw
     * {@code IllegalArgumentException: Can not hotload overworld} (Snooper crash observed with
     * this replacement list, crash-2026-12-26_05.00.36-server.txt). Snooper only needs the
     * {@code players_seen} count, so never let that auxiliary statistic take the server down:
     * return the real data when available, otherwise log the failure and return an empty array.
     * This does not affect login, persistence, or any gameplay path (they do not use this
     * Snooper-only helper).
     */
    @Override
    public String[] getAvailablePlayerDat() {
        try {
            String[] result = super.getAvailablePlayerDat();
            if (!snooperSafeLogged) {
                snooperSafeLogged = true;
                LOG.info("UniLogin Snooper-safe getAvailablePlayerDat ok (n={})", result.length);
            }
            return result;
        } catch (Throwable t) {
            LOG.error("UniLogin getAvailablePlayerDat failed (Snooper players_seen); safe empty fallback: {}: {}",
                    t.getClass().getName(), t.getMessage());
            return new String[0];
        }
    }

    @Override
    public void initializeConnectionToPlayer(NetworkManager manager, EntityPlayerMP player) {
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
