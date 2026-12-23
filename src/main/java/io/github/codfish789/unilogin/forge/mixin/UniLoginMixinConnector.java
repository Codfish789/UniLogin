package io.github.codfish789.unilogin.forge.mixin;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/**
 * Optional Mixin connector entry (manifest {@code MixinConnector}). Forge 47.x's Mixin service
 * exposes connector discovery for mods; {@link io.github.codfish789.unilogin.UniLoginMod} also
 * registers the same config directly from its constructor. Duplicate calls are idempotent.
 */
public final class UniLoginMixinConnector implements IMixinConnector {
    @Override
    public void connect() {
        Mixins.addConfiguration("unilogin.mixins.json");
    }
}
