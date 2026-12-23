package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.fabric.UniLoginFabric;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Fabric client entrypoint: optional GUI and encrypted transport. Loaded only on the physical
 * client; a dedicated server never touches this package.
 */
public final class UniLoginFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientConfig.load();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(ClientAuthState::reset));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(ClientAuthState::clearForDisconnect));
        ClientPlayNetworking.registerGlobalReceiver(ClientAuthState.CHANNEL, (client, handler, buf, responseSender) -> {
            int n = buf.readableBytes();
            byte[] data;
            if (n > 0 && n <= io.github.codfish789.unilogin.core.protocol.ProtocolConstants.MAX_WIRE_ABS) {
                data = new byte[n];
                buf.readBytes(data);
            } else {
                data = new byte[0];
            }
            client.execute(() -> ClientAuthState.handleWire(data));
        });
        ClientTickEvents.END_CLIENT_TICK.register(ClientAuthState::onClientTick);
        UniLoginFabric.LOGGER.info("[UniLogin] client GUI initialized");
    }
}
