package io.github.codfish789.unilogin.fabric.client;

import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import io.github.codfish789.unilogin.fabric.UniLoginFabric;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;

/**
 * Fabric client entrypoint: optional GUI and encrypted transport. Loaded only on the physical
 * client; a dedicated server never touches this package.
 */
public final class UniLoginFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientConfig.load();
        // Connection state is reset at INIT (queued by the network thread while the play handler
        // is constructed, i.e. before any play-packet task such as the Challenge can run).
        // JOIN fires later on the render thread; a reset queued from JOIN would be ordered AFTER
        // the already-queued Challenge handleWire task and would wipe an accepted Challenge /
        // sent ClientHello (real-client regression: OPEN_GUI then ignored because helloSent=false).
        ClientPlayConnectionEvents.INIT.register((handler, client) -> runOnMain(client, ClientAuthState::reset));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                runOnMain(client, ClientAuthState::onConnectionJoin));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
                runOnMain(client, ClientAuthState::clearForDisconnect));
        boolean registered = ClientPlayNetworking.registerGlobalReceiver(ClientAuthState.CHANNEL, (client, handler, buf, responseSender) -> {
            int n = buf.readableBytes();
            byte[] data;
            if (n > 0 && n <= ProtocolConstants.MAX_WIRE_ABS) {
                data = new byte[n];
                buf.readBytes(data);
            } else {
                data = new byte[0];
            }
            if (UniLoginFabric.LOGGER.isDebugEnabled()) {
                StringBuilder head = new StringBuilder();
                for (int i = 0; i < Math.min(8, data.length); i++) {
                    head.append(String.format("%02x", data[i] & 0xFF));
                }
                UniLoginFabric.LOGGER.debug("[UniLogin] client rx channel={} readable={} copied={} head={}",
                        ClientAuthState.CHANNEL, n, data.length, head);
            }
            client.execute(() -> ClientAuthState.handleWire(data));
        });
        UniLoginFabric.LOGGER.debug("[UniLogin] client receiver register result={} channel={}", registered,
                ClientAuthState.CHANNEL);
        ClientTickEvents.END_CLIENT_TICK.register(ClientAuthState::onClientTick);
        ClientSendMessageEvents.COMMAND.register(cmd -> ClientAuthState.onOutgoingChatCommand("/" + cmd));
        UniLoginFabric.LOGGER.info("[UniLogin] client GUI initialized");
    }

    /** Runs immediately when already on the client thread, otherwise queues on the main thread. */
    private static void runOnMain(MinecraftClient client, Runnable task) {
        if (client.isOnThread()) {
            task.run();
        } else {
            client.execute(task);
        }
    }
}
