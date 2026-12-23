package io.github.codfish789.unilogin.forge;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Client-only entry points. Loaded only on the physical client via DistExecutor. */
@OnlyIn(Dist.CLIENT)
public final class ClientBootstrap {
    private ClientBootstrap() {
    }

    public static void register() {
        // GUI/keybind bootstrap is registered here; safe no-op until client hooks are installed.
    }
}
