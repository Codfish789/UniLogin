package io.github.codfish789.unilogin.forge.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/**
 * Optional Mixin connector entry (manifest {@code MixinConnector}). Forge 47.x's Mixin service
 * exposes connector discovery for mods; {@link io.github.codfish789.unilogin.UniLoginMod} also
 * registers the same config directly from its constructor. Duplicate calls are idempotent.
 *
 * <p><b>Dedicated server only.</b> The config's mixins are server-only (declared in the
 * {@code "server"} list, not in {@code "mixins"}); on a physical client we do not register the
 * config at all so the client never attempts to prepare mixins targeting
 * {@code ServerGamePacketListenerImpl}/{@code ServerLoginPacketListenerImpl} (which are already
 * loaded on the client and would fail with {@code MixinTargetAlreadyLoadedException}).</p>
 */
public final class UniLoginMixinConnector implements IMixinConnector {
    @Override
    public void connect() {
        boolean dedicated;
        try {
            dedicated = FMLLoader.getDist() == Dist.DEDICATED_SERVER;
        } catch (Throwable t) {
            dedicated = false;
        }
        if (!dedicated) {
            return;
        }
        Mixins.addConfiguration("unilogin.mixins.json");
    }
}
