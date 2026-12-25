package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeEvents;

import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 2026-12-25 P1-2 (join window): create the locked UniLogin session at the very start of
 * {@code PlayerList.placeNewPlayer}, BEFORE vanilla sends the Login packet's overworld chunks,
 * entities and position. That keeps the pre-void outbound filter active for the whole join window
 * (0 overworld chunk/entity/position packets) until the player is moved into {@code unilogin:void}.
 * The PlayerLoggedInEvent path remains a fallback and skips when the early session exists.
 *
 * <p>1.20.4 signature: {@code placeNewPlayer(Connection, ServerPlayer, CommonListenerCookie)}.
 * Server-only (listed in the mixin config's {@code server} list); both official/dev and SRG names
 * are listed with {@code remap = false} (SRG {@code m_11261_} verified against the 1.20.4 TSRG).</p>
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    @Inject(method = {"placeNewPlayer", "m_11261_"}, at = @At("HEAD"), remap = false)
    private void unilogin$prepareEarlyJoin(Connection connection, ServerPlayer player, CommonListenerCookie cookie,
                                           CallbackInfo ci) {
        try {
            ForgeEvents.prepareEarlyJoin(player);
        } catch (Throwable t) {
            LOG.error("UniLogin PlayerList early-join guard failed: {}", t.getClass().getSimpleName());
        }
    }
}
