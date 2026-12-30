package io.github.codfish789.unilogin.mixin;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.connect.IMixinConnector;

/** Early registration fallback for environments reading the connector manifest entry. */
public final class UniLoginMixinConnector implements IMixinConnector {
    @Override
    public void connect() {
        // Logical server guards also run on LAN. The separate client config uses only "client".
        Mixins.addConfiguration("unilogin.mixins.json");
        Mixins.addConfiguration("unilogin.client.mixins.json");
    }
}
