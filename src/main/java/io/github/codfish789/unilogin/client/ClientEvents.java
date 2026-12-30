package io.github.codfish789.unilogin.client;

import com.mojang.blaze3d.platform.InputConstants;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fmlclient.registry.ClientRegistry;

import org.lwjgl.glfw.GLFW;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static KeyMapping guiKey;

    private ClientEvents() {
    }

    /** 1.17.1 has no RegisterKeyMappingsEvent; key mappings are registered imperatively. */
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
        // An unconditional reset here wiped challenge/helloSent/phase to DISCONNECTED (no initial
        // AuthScreen, local freeze off). Only defensively reset when no Challenge/hello/auth state
        // exists yet; LoggedOut keeps its unconditional reset and ticks reset stale state only
        // when there is no play connection at all.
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
            // connection at all. Never reset while a connection is being established (player may be
            // null while Challenge/hello/ModeState/OpenGui were already processed).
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
            // UX_STANDARD §5.2 defense-in-depth beside the InputMixin: while locked, kill any
            // residual local velocity and movement flags after the player tick.
            Minecraft mc = Minecraft.getInstance();
            if (ClientState.movementLocked() && mc.player != null) {
                mc.player.setDeltaMovement(0.0D, 0.0D, 0.0D);
                net.minecraft.client.player.Input in = mc.player.input;
                if (in != null) {
                    in.leftImpulse = 0.0F;
                    in.forwardImpulse = 0.0F;
                    in.up = false;
                    in.down = false;
                    in.left = false;
                    in.right = false;
                    in.jumping = false;
                    in.shiftKeyDown = false;
                }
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

    /**
     * task-124: only cancel an event when Forge says it is cancelable. In 1.17.1
     * PlayerInteractEvent's LeftClickEmpty / RightClickEmpty subclasses (fired on the client for
     * clicking air) are NOT @Cancelable, and calling setCanceled(true) on them throws
     * UnsupportedOperationException. Guarding here keeps the locked client from crashing on
     * left/right click in air while still cancelling the cancelable block/entity interact events.
     */
    private static void tryCancel(net.minecraftforge.eventbus.api.Event event) {
        try {
            if (event != null && event.isCancelable()) {
                event.setCanceled(true);
            }
        } catch (Throwable ignored) {
            // never let a local prediction guard crash the client event loop
        }
    }

    /**
     * Blocks attack/use/pick key mapping locally while a UniLogin Challenge is pending.
     * 1.17.1 has no InputEvent.InteractionKeyMappingTriggered; ClickInputEvent is its equivalent.
     */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.ClickInputEvent event) {
        if (ClientState.interactionLocked() && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            tryCancel(event);
            event.setSwingHand(false);
        }
    }

    /** Local interaction prediction (block break/place/use/entity interact) is suppressed too. */
    @SubscribeEvent
    public static void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            tryCancel(event);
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
            tryCancel(event);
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
