package io.github.codfish789.unilogin.forge.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/**
 * Optional Mixin connector entry (manifest {@code MixinConnector}); Forge 1.16.5 (Mixin 0.8.4)
 * discovers it through {@code MixinConnectorManager}. {@link io.github.codfish789.unilogin.UniLoginMod}
 * also registers the same config directly from its constructor. Duplicate calls are idempotent.
 *
 * <p><b>Dedicated server only.</b> The config's mixins are server-only (declared in the
 * {@code "server"} list, not in {@code "mixins"}); on a physical client we do not register the
 * config at all so the client never attempts to prepare mixins targeting server packet handlers.</p>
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
        if (dedicated) {
            Mixins.addConfiguration("unilogin.mixins.json");
        } else {
            // Physical client: only the client-local movement input lock.
            Mixins.addConfiguration("unilogin.client.mixins.json");
        }
    }
}
