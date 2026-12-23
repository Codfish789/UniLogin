package io.github.codfish789.unilogin.forge;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Client-side frame sink. Loaded only on the physical client. */
@OnlyIn(Dist.CLIENT)
public final class ClientHooks {
    private ClientHooks() {
    }

    public static void onServerFrame(int index, byte[] appFrame) {
        // Wired to the client state machine in the client milestone.
    }
}
