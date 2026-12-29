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
        // task-224/230 P1: Forge 45 posts LoggingIn at the JoinGame callback, AFTER Challenge ->
        // ClientHello -> ModeState/OpenGui may have been processed. Only defensively reset when no
        // Challenge/hello/auth state exists yet; LoggedOut keeps its unconditional reset and ticks
        // reset stale state only without a play connection.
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
            // task-224/230 P1: reset stale state between connections ONLY when there is no play
            // connection at all. Never reset while a connection is being established (player may
            // be null while Challenge/hello/ModeState/OpenGui were already processed).
            Minecraft mcNow = Minecraft.getInstance();
            if (mcNow != null && mcNow.getConnection() == null) {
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
            // task-126: never assume a Forge event is @Cancelable; an unguarded setCanceled can throw
            // UnsupportedOperationException inside the client tick loop (actionbar stays locked by the
            // server packet guard even if a future loader makes this event informational).
            if (event.isCancelable()) {
                try {
                    event.setCanceled(true);
                } catch (UnsupportedOperationException ignored) {
                    // non-cancelable in this loader: server-side C2S deny still applies
                }
            }
            event.setSwingHand(false);
        }
    }

    /**
     * task-126 P0: cancel a local interaction prediction only when the event really supports it.
     *
     * <p>Forge 45.2.16 (1.19.4) fires {@code PlayerInteractEvent.RightClickEmpty} and
     * {@code LeftClickEmpty} from the client for empty-hand clicks on air. Those two subclasses are
     * <b>NOT @Cancelable</b> (the base class and the block/item/entity-click subclasses are checked
     * in {@code EventCancelabilityAuditTest}). Calling {@code setCanceled(true)} on them throws
     * {@link UnsupportedOperationException}, which previously escaped the event handler and crashed
     * the locked client when right/left clicking air. They carry no block/entity prediction to
     * suppress, so they are left untouched; the server C2S allow/deny guard remains authoritative.</p>
     *
     * @return true only when the event was actually canceled and marked FAIL
     */
    static boolean cancelLocalInteract(PlayerInteractEvent event) {
        if (event == null || !event.isCancelable()) {
            return false;
        }
        try {
            event.setCanceled(true);
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
        try {
            event.setCancellationResult(InteractionResult.FAIL);
        } catch (Throwable ignored) {
            // not all subclasses accept a result
        }
        return true;
    }

    /** Local interaction prediction (block break/place/use/entity interact) is suppressed too. */
    @SubscribeEvent
    public static void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getEntity())) {
            cancelLocalInteract(event);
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
