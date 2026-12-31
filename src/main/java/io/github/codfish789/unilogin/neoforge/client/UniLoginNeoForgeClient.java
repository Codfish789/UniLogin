package io.github.codfish789.unilogin.neoforge.client;

import io.github.codfish789.unilogin.neoforge.UniLoginNeoForge;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * NeoForge 26.4.1 client entrypoint (loaded only on the physical client; the common entry checks
 * FMLEnvironment dist before reflection). NeoForge Bus 8 uses @SubscribeEvent methods registered
 * on NeoForge.EVENT_BUS. LoggingOut clears all per-connection state so a same-JVM reconnect
 * resends ClientHello on the first Challenge; LoggingIn resets and re-arms the join.
 */
public final class UniLoginNeoForgeClient {
    private static final UniLoginNeoForgeClient EVENTS = new UniLoginNeoForgeClient();

    private UniLoginNeoForgeClient() {
    }

    public static void init() {
        ClientConfig.load();
        NeoForge.EVENT_BUS.register(EVENTS);
        UniLoginNeoForge.LOGGER.info("[UniLogin] client GUI initialized");
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post e) {
        ClientAuthState.onClientTick(Minecraft.getInstance());
    }

    @SubscribeEvent
    public void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
        ClientAuthState.clearForDisconnect();
    }

    @SubscribeEvent
    public void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn e) {
        ClientAuthState.reset();
        ClientAuthState.onConnectionJoin();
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
