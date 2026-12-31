package io.github.codfish789.unilogin.neoforge.client.mixin;

import io.github.codfish789.unilogin.neoforge.client.LoginScreen;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Popup suppression (26.4.1): current-screen management moved from {@code Minecraft} to
 * {@code net.minecraft.client.gui.Gui} ({@code screen()} / {@code setScreen(Screen)}). While the modal
 * LoginScreen is active, other mods cannot replace it with their own screens. Only the login screen
 * itself, the vanilla disconnect screen and the title screen may replace it; closing to null is
 * handled internally by {@link LoginScreen}.
 */
@Mixin(Gui.class)
public abstract class GuiMixin {
    @Shadow
    public abstract Screen screen();

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardScreen(Screen screen, CallbackInfo ci) {
        if (this.screen() instanceof LoginScreen && screen != null
                && !(screen instanceof LoginScreen)
                && !(screen instanceof DisconnectedScreen)
                && !(screen instanceof TitleScreen)) {
            ci.cancel();
        }
    }
}
