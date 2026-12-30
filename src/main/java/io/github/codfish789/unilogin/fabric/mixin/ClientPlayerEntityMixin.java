package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** These Fabric API versions predate ClientSendMessageEvents. */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Inject(method = "sendChatMessage", at = @At("HEAD"))
    private void unilogin$onOutgoingChat(String message, CallbackInfo ci) {
        ClientAuthState.onOutgoingChatCommand(message);
    }
}
