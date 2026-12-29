package io.github.codfish789.unilogin.forge.mixin;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/** Early manifest connector. The common guards also run on an integrated server. */
public final class UniLoginMixinConnector implements IMixinConnector {
    @Override
    public void connect() {
        Mixins.addConfiguration("unilogin.mixins.json");
    }
}
