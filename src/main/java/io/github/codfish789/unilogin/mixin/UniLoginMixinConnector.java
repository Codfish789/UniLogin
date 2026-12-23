package io.github.codfish789.unilogin.mixin;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/**
 * Mixin connector entry (manifest {@code MixinConnector}). {@link io.github.codfish789.unilogin.UniLoginMod}
 * also registers the same config from its constructor; duplicate calls are idempotent.
 */
public final class UniLoginMixinConnector implements IMixinConnector {
    @Override
    public void connect() {
        Mixins.addConfiguration("unilogin.mixins.json");
    }
}
