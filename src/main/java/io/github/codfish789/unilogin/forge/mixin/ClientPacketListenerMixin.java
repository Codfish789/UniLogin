package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.client.ClientState;

import net.minecraft.client.multiplayer.ClientPacketListener;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Modern Forge routes slash commands separately from ClientChatEvent. Never modify the command. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = {"sendCommand(Ljava/lang/String;)V", "m_246623_(Ljava/lang/String;)V"},
            at = @At("HEAD"), remap = false)
    private void unilogin$onCommand(String command, CallbackInfo ci) {
        ClientState.onCommandSent(command);
    }

    @Inject(method = {"sendUnsignedCommand(Ljava/lang/String;)Z", "m_246979_(Ljava/lang/String;)Z"},
            at = @At("HEAD"), remap = false)
    private void unilogin$onUnsignedCommand(String command, CallbackInfoReturnable<Boolean> cir) {
        ClientState.onCommandSent(command);
    }
}
