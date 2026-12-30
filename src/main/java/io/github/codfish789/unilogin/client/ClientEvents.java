package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.util.InputMappings;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResultType;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import org.lwjgl.glfw.GLFW;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static KeyBinding guiKey;

    public ClientEvents() {
    }

    public static void registerKey(FMLClientSetupEvent event) {
        int code = InputMappings.UNKNOWN.getValue();
        String configured = ClientConfig.keybind();
        if (configured != null && !configured.isEmpty() && !"NONE".equalsIgnoreCase(configured)) {
            try {
                code = InputMappings.getKey(configured).getValue();
            } catch (Throwable ignored) {
                code = InputMappings.UNKNOWN.getValue();
            }
        }
        guiKey = new KeyBinding("key.unilogin.toggle", code, "key.categories.misc");
        ClientRegistry.registerKeyBinding(guiKey);
    }

    @SubscribeEvent
    public void onLoggedIn(ClientPlayerNetworkEvent.LoggedInEvent event) {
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
    public void onLoggedOut(ClientPlayerNetworkEvent.LoggedOutEvent event) {
        ClientState.reset();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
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
                net.minecraft.util.MovementInput in = mc.player.input;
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

    private static boolean isLocalPlayer(PlayerEntity p) {
        try {
            Minecraft mc = Minecraft.getInstance();
            return p != null && mc != null && mc.player != null && p == mc.player;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Blocks attack/use/pick key mapping locally while a UniLogin Challenge is pending. */
    @SubscribeEvent
    public void onInteractionKey(InputEvent.ClickInputEvent event) {
        if (ClientState.interactionLocked() && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** Local interaction prediction (block break/place/use/entity interact) is suppressed too. */
    @SubscribeEvent
    public void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            try {
                event.setCanceled(true);
            } catch (UnsupportedOperationException notCancelable) {
                // Forge fires the client-only RightClickEmpty / LeftClickEmpty subclasses from
                // PlayerInteractEvent; they are NOT @Cancelable and carrying no block/entity
                // prediction, so there is nothing to cancel (never let setCanceled crash the
                // client tick loop while locked).
                return;
            }
            try {
                event.setCancellationResult(ActionResultType.FAIL);
            } catch (Throwable ignored) {
                // not all subclasses accept a result
            }
        }
    }

    /** Client-side attack prediction is suppressed while locked. */
    @SubscribeEvent
    public void onLocalAttack(AttackEntityEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onClientChat(ClientChatEvent event) {
        try {
            if (event != null) {
                ClientState.onLocalCommandSent(event.getMessage());
            }
        } catch (Throwable ignored) {
            // never disrupt client chat
        }
    }

    @SubscribeEvent
    public void onClientChatReceived(ClientChatReceivedEvent event) {
        try {
            if (event != null && event.getMessage() != null) {
                ClientState.onServerChatReceived(event.getMessage().getString());
            }
        } catch (Throwable ignored) {
            // never disrupt client chat
        }
    }

    /** Keep the GLFW reference alive for the default key handler; used by keyPressed on the screen. */
    public static int enterKeyCode() {
        return GLFW.GLFW_KEY_ENTER;
    }
}
