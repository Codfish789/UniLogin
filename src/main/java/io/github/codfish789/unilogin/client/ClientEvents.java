package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.platform.InputConstants;

import io.github.codfish789.unilogin.UniLoginMod;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.ClientRegistry;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import org.lwjgl.glfw.GLFW;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static KeyMapping guiKey;

    private ClientEvents() {
    }

    public static void registerKey() {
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
        ClientRegistry.registerKeyBinding(guiKey);
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggedInEvent event) {
        ClientState.reset();
        ClientConfig.load();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggedOutEvent event) {
        ClientState.reset();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ClientState.tick();
        try {
            // task-78: client-side local movement freeze while locked: no residual velocity/flight,
            // no sprint/sneak movement. Mouse look stays untouched (only PlayerInput is cleared).
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null && ClientState.interactionLocked()) {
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

    // ------------------------------------------------------------------ UX_STANDARD §4 local lock

    private static boolean isLocalPlayer(Player p) {
        try {
            Minecraft mc = Minecraft.getInstance();
            return p != null && mc != null && mc.player != null && p == mc.player;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Blocks attack/use/pick key mapping locally while a UniLogin Challenge is pending. */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.ClickInputEvent event) {
        if (ClientState.interactionLocked() && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** Local interaction prediction (block break/place/use/entity interact) is suppressed too. */
    @SubscribeEvent
    public static void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            event.setCanceled(true);
            try {
                event.setCancellationResult(InteractionResult.FAIL);
            } catch (Throwable ignored) {
                // not all subclasses accept a result
            }
        }
    }

    /** Client-side attack prediction is suppressed while locked. */
    @SubscribeEvent
    public static void onLocalAttack(AttackEntityEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    /**
     * task-78: clear every local movement input each tick (W/A/S/D, space/jump, sneak/shift,
     * sprint, spectator/creative flight up/down) while a UniLogin Challenge is pending. Combined
     * with the zeroed velocity above and the server-side immediate snap-back + every-tick pull-back
     * this makes the void waiting room immobile for Mod clients; vanilla/no-Mod clients are frozen
     * by the server alone. Screen/chat/command input is unaffected, and mouse look is allowed.
     */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!ClientState.interactionLocked() || !isLocalPlayer(event.getPlayer())) {
            return;
        }
        try {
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
}
