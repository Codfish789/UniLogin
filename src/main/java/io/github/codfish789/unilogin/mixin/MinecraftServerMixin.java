package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.fabric.UniLoginCommands;
import io.github.codfish789.unilogin.fabric.UniLoginTicker;

import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Tickable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server lifecycle → AuthManager runtime. Fabric Loader (Mixin) is the only event mechanism on
 * 1.13.2 because Legacy Fabric API has no 1.13.2 build.
 *
 * <p>At {@code run()} HEAD the world/CommandManager are ready: start the UniLogin runtime, register
 * the command tree and append our {@link Tickable} to vanilla's tickables (drained each server
 * tick for AuthManager.tick + lockdown anchor enforcement + queued main-thread tasks).</p>
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
    @Unique
    private boolean unilogin$tickableAdded;

    @Inject(method = "run", at = @At("HEAD"))
    private void unilogin$onRunHead(CallbackInfo ci) {
        MinecraftServer self = (MinecraftServer) (Object) this;
        try {
            UniLoginFabric.startServer(self);
            UniLoginCommands.register(self.method_2971());
        } catch (Throwable t) {
            UniLoginFabric.LOG.error("UniLogin server start failed: {}", t.getClass().getSimpleName());
        }
        if (!unilogin$tickableAdded) {
            unilogin$tickableAdded = true;
            self.addTickable(new Tickable() {
                @Override
                public void tick() {
                    UniLoginTicker.tick(self);
                }
            });
        }
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void unilogin$onStopServer(CallbackInfo ci) {
        try {
            UniLoginFabric.stopServer();
        } catch (Throwable t) {
            UniLoginFabric.LOG.warn("UniLogin stopServer hook failed: {}", t.getClass().getSimpleName());
        }
    }

    @Inject(method = "run", at = @At("TAIL"))
    private void unilogin$onRunTail(CallbackInfo ci) {
        try {
            UniLoginFabric.stopServer();
        } catch (Throwable t) {
            UniLoginFabric.LOG.warn("UniLogin run tail hook failed: {}", t.getClass().getSimpleName());
        }
    }
}
