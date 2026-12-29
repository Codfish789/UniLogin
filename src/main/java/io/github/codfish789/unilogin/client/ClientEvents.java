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
import net.minecraftforge.client.ClientRegistry;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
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
        // task-224/230 P1: Forge fires LoggedIn AFTER Challenge -> ClientHello -> ModeState/OpenGui.
        // Only defensively reset when no Challenge/hello/auth state exists yet; LoggedOut keeps
        // its unconditional reset and ticks reset stale state only without a play connection.
        if (ClientResetPolicy.shouldResetOnJoin(ClientState.isAuthenticated(), ClientState.helloSent,
                ClientState.challenge != null)) {
            ClientState.reset();
        }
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
    public static void onInteractionKey(InputEvent.ClickInputEvent event) {
        if (ClientState.interactionLocked() && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            // Forge 40.2.34: ClickInputEvent is @Cancelable (verified by javap and the
            // EventCancelabilityAuditTest); guard anyway so a loader event change can never crash
            // the client tick loop while locked.
            if (event.isCancelable()) {
                try {
                    event.setCanceled(true);
                } catch (UnsupportedOperationException ignored) {
                    // non-cancelable in some loader version; server-side lock still applies
                }
            }
            try {
                event.setSwingHand(false);
            } catch (Throwable ignored) {
                // never break the client input event loop
            }
        }
    }

    /**
     * Local interaction prediction (block break/place/use/entity interact) is suppressed too.
     *
     * <p><b>P0 hotfix (task-125):</b> Forge fires the client-only {@code RightClickEmpty} /
     * {@code LeftClickEmpty} subclasses through this event when the player clicks air. Those
     * subclasses are NOT {@code @Cancelable} in Forge 40.2.34 (verified by javap); calling
     * {@code setCanceled(true)} on them throws {@code UnsupportedOperationException} and crashed
     * the locked client on a right/left click into empty space. They carry no block/entity
     * prediction or server-side action, so the local lock simply skips them; only cancelable
     * subclasses are cancelled (and get cancellationResult FAIL).</p>
     */
    @SubscribeEvent
    public static void onLocalInteract(PlayerInteractEvent event) {
        if (event == null || !ClientState.interactionLocked() || !isLocalPlayer(event.getPlayer())) {
            return;
        }
        cancelLocalInteraction(event);
    }

    /**
     * Applies the local locked-player cancellation to a {@link PlayerInteractEvent}. Returns true
     * only when the event was really cancelled. Non-cancelable events (base event / RightClickEmpty
     * / LeftClickEmpty) are skipped without throwing; the UOE catch is defense in depth for a
     * loader event whose runtime cancelability differs from its annotation.
     */
    static boolean cancelLocalInteraction(PlayerInteractEvent event) {
        if (event == null || !event.isCancelable()) {
            if (event != null) {
                LOG.debug("UniLogin local lock skipped non-cancelable {} (empty-click; no server action)",
                        event.getClass().getSimpleName());
            }
            return false;
        }
        try {
            event.setCanceled(true);
        } catch (UnsupportedOperationException ignored) {
            // non-cancelable at runtime: no prediction/server action to block, never crash
            return false;
        }
        try {
            event.setCancellationResult(InteractionResult.FAIL);
        } catch (Throwable ignored) {
            // not all subclasses accept a result
        }
        return true;
    }

    /** Client-side attack prediction is suppressed while locked. */
    @SubscribeEvent
    public static void onLocalAttack(AttackEntityEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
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
