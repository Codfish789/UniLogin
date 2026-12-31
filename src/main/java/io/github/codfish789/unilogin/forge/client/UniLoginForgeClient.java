package io.github.codfish789.unilogin.forge.client;

import io.github.codfish789.unilogin.forge.UniLoginForge;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;

/**
 * Forge 26.4.1 client entrypoint (loaded only on the physical client through DistExecutor).
 * Forge EventBus 7 client tick/connection events replace Fabric's ClientTickEvents and
 * ClientPlayConnectionEvents; frame handling is delegated by ForgeNetwork.
 */
public final class UniLoginForgeClient {
    private UniLoginForgeClient() {
    }

    public static void init() {
        ClientConfig.load();
        TickEvent.ClientTickEvent.Post.BUS.addListener(e -> ClientAuthState.onClientTick(Minecraft.getInstance()));
        // LoggingOut clears all per-connection state (incl. helloSent/kickPending) so a same-JVM
        // reconnect after kick/disconnect resends ClientHello on the first Challenge.
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(e -> ClientAuthState.clearForDisconnect());
        ClientPlayerNetworkEvent.LoggingIn.BUS.addListener(e -> {
            ClientAuthState.reset();
            ClientAuthState.onConnectionJoin();
        });
        UniLoginForge.LOGGER.info("[UniLogin] client GUI initialized");
    }

    public static void handleWire(byte[] wire) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            ClientAuthState.handleWire(wire);
        } else {
            mc.execute(() -> ClientAuthState.handleWire(wire));
        }
    }
}
