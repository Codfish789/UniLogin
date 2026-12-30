package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.platform.InputConstants;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import org.lwjgl.glfw.GLFW;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static KeyMapping guiKey;

    private ClientEvents() {
    }

    public static void registerKey(RegisterKeyMappingsEvent event) {
        int code = InputConstants.UNKNOWN.getValue();
        String configured = ClientConfig.keybind();
        if (configured != null && !configured.isEmpty() && !"NONE".equalsIgnoreCase(configured)) {
            try {
                code = InputConstants.getKey(configured).getValue();
            } catch (Throwable ignored) {
                code = InputConstants.UNKNOWN.getValue();
            }
        }
        guiKey = new KeyMapping("key.unilogin.toggle", code, "key.categories.misc");
        event.register(guiKey);
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        // task-139/143: a play-packet Challenge may already have been processed when this join
        // callback fires (same ordering defect as Fabric JOIN, where an unconditional reset wiped
        // the accepted Challenge + sent ClientHello). Only defensively reset when no Challenge or
        // hello state exists yet; disconnect/idle ticks below reset stale state between connections.
        if (ClientResetPolicy.shouldResetOnJoin(ClientState.isAuthenticated(), ClientState.helloSent,
                ClientState.challenge != null)) {
            ClientState.reset();
        }
        ClientConfig.load();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientState.reset();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        try {
            // task-139/143: same-JVM kick/disconnect -> reconnect must reset helloSent / challenge
            // / auth state BEFORE the next connection's first Challenge, so the first Challenge
            // triggers ClientHello again. Reset while no play connection/player exists (idempotent;
            // never while a live connection exists, so an accepted Challenge is never wiped).
            Minecraft mcNow = Minecraft.getInstance();
            if (mcNow != null && (mcNow.getConnection() == null || mcNow.player == null)) {
                if (ClientState.phase != ClientState.Phase.DISCONNECTED || ClientState.helloSent
                        || ClientState.challenge != null) {
                    ClientState.reset();
                }
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        ClientState.tick();
        try {
            // 2026-12-25 client movement freeze while locked: no residual velocity/flight, no
            // sprint/sneak movement. Mouse look stays untouched (only PlayerInput is cleared).
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null && ClientState.isInteractionLocked()) {
                mc.player.setDeltaMovement(Vec3.ZERO);
                mc.player.fallDistance = 0.0F;
                mc.player.setSprinting(false);
            }
            if (guiKey != null) {
                while (guiKey.consumeClick()) {
                    ClientState.requestGuiByKey();
                }
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
    }

    /**
     * 2026-12-25 hard-freeze for Mod clients: clear every local movement input each tick
     * (W/A/S/D, space/jump, sneak/shift, sprint, spectator/creative flight) while a UniLogin
     * Challenge is pending. Forge fires {@link MovementInputUpdateEvent} from LocalPlayer.aiStep
     * AFTER the keyboard Input.tick, so clearing the Input here means the movement step this tick
     * sees zero impulses (the 1.20.1 "clear at HEAD gets refilled by KeyboardInput.tick" pitfall is
     * avoided). Screen/chat/command input is unaffected and mouse look is allowed. Combined with
     * zero velocity above and the server-side immediate snap-back, Mod clients are immobile;
     * vanilla/no-Mod clients are frozen by the server alone.
     */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        try {
            if (!ClientState.isInteractionLocked()) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || event.getEntity() != mc.player) {
                return;
            }
            Input in = event.getInput();
            if (in == null) {
                return;
            }
            in.leftImpulse = 0.0F;
            in.forwardImpulse = 0.0F;
            in.up = false;
            in.down = false;
            in.left = false;
            in.right = false;
            in.jumping = false;
            in.shiftKeyDown = false;
        } catch (Throwable ignored) {
            // best-effort; the server still snaps position back immediately
        }
    }

    @SubscribeEvent
    public static void onClientChat(ClientChatEvent event) {
        try {
            if (event != null) {
                ClientState.onLocalCommandSent(event.getMessage());
            }
        } catch (Throwable ignored) {
            // never disrupt client chat
        }
    }

    @SubscribeEvent
    public static void onClientChatReceived(ClientChatReceivedEvent event) {
        try {
            if (event != null && event.getMessage() != null) {
                ClientState.onServerChatReceived(event.getMessage().getString());
            }
        } catch (Throwable ignored) {
            // never disrupt client chat
        }
    }
}
