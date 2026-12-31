package io.github.codfish789.unilogin.client;

import net.fabricmc.api.ClientModInitializer;

/**
 * Fabric client entrypoint ({@code fabric.mod.json → entrypoints.client}). Loaded only on the
 * physical client; the server never touches the client classes. All client hooks come from the
 * client Mixin set (MinecraftClientMixin / KeyboardInputMixin / ClientPlayerEntityMixin /
 * ClientPlayNetworkHandlerMixin) because there is no Fabric API build for 1.13.2.
 */
public final class UniLoginFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientRuntime.init();
    }
}
