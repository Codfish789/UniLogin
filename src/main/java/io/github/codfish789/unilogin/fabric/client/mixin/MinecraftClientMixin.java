package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.LoginScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Popup suppression: while the modal LoginScreen is active, other mods cannot replace it with
 * their own screens. Only the login screen itself, the vanilla disconnect screen and the title
 * screen may replace it; closing to null is handled internally by {@link LoginScreen}.
 */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Shadow
    public Screen currentScreen;

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardScreen(Screen screen, CallbackInfo ci) {
        if (this.currentScreen instanceof LoginScreen && screen != null
                && !(screen instanceof LoginScreen)
                && !(screen instanceof DisconnectedScreen)
                && !(screen instanceof TitleScreen)) {
            ci.cancel();
        }
    }
}
