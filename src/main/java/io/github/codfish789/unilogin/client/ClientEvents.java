package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.platform.InputConstants;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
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
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (ClientState.interactionLocked() && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            if (event.isCancelable()) {
                event.setCanceled(true);
            }
            event.setSwingHand(false);
        }
    }

    /** Local interaction prediction (block break/place/use/entity interact) is suppressed too. */
    @SubscribeEvent
    public static void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getEntity())) {
            // task-122 follow-up: PlayerInteractEvent.RightClickEmpty / LeftClickEmpty are NOT
            // @Cancelable in Forge 47 (unlike block/entity click subclasses). Calling setCanceled on
            // them throws UnsupportedOperationException and crashes the client; only cancel when
            // the runtime subclass supports it, and still mark the result where possible.
            if (event.isCancelable()) {
                try {
                    event.setCanceled(true);
                } catch (UnsupportedOperationException ignored) {
                    // non-cancelable client-only empty-click event: no server action to block
                }
                try {
                    event.setCancellationResult(InteractionResult.FAIL);
                } catch (Throwable ignored) {
                    // not all subclasses accept a result
                }
            }
        }
    }

    /** Client-side attack prediction is suppressed while locked. */
    @SubscribeEvent
    public static void onLocalAttack(AttackEntityEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getEntity())) {
            if (event.isCancelable()) {
                try {
                    event.setCanceled(true);
                } catch (UnsupportedOperationException ignored) {
                    // non-cancelable in some loader version; server-side lock still applies
                }
            }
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
        if (!ClientState.interactionLocked() || !isLocalPlayer(event.getEntity())) {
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
