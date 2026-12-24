package io.github.codfish789.unilogin.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/**
 * Mixin connector entry (manifest {@code MixinConnector}). {@link io.github.codfish789.unilogin.UniLoginMod}
 * also registers the configs from its constructor; duplicate calls are idempotent.
 *
 * <p><b>Dist-gated:</b> the server-only config is registered only on a dedicated server, the
 * client-only config only on a physical client (UX standard / Forge 7501443: server-only mixins
 * must not be prepared on a real client where their target classes are already loaded).</p>
 */
public final class UniLoginMixinConnector implements IMixinConnector {
    @Override
    public void connect() {
        boolean dedicated;
        boolean client;
        try {
            Dist dist = FMLLoader.getDist();
            dedicated = dist == Dist.DEDICATED_SERVER;
            client = dist == Dist.CLIENT;
        } catch (Throwable t) {
            dedicated = false;
            client = false;
        }
        if (dedicated) {
            Mixins.addConfiguration("unilogin.mixins.json");
        }
        if (client) {
            Mixins.addConfiguration("unilogin.client.mixins.json");
        }
    }
}
