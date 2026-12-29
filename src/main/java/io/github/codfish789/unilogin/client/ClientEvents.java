package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ClientResetPolicy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.util.InputMappings;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.MovementInput;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import org.lwjgl.glfw.GLFW;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static KeyBinding guiKey;
    private static boolean guiKeyWasDown;

    /**
     * UX_STANDARD §4/§5.2 client-side local movement lock (void / lockdown waiting room): while a
     * UniLogin Challenge is pending and the session is not authenticated, the local WASD/jump/
     * sneak input is replaced by a frozen MovementInput that suppresses all movement each tick
     * (the camera/view may still turn). The original input object is restored on auth/relog.
     */
    private static MovementInput savedNormalInput;

    private static final class FrozenMovementInput extends MovementInput {
        @Override
        public void func_225607_a_(boolean sneaking) {
            this.moveStrafe = 0.0F;
            this.moveForward = 0.0F;
            this.forwardKeyDown = false;
            this.backKeyDown = false;
            this.leftKeyDown = false;
            this.rightKeyDown = false;
            this.jump = false;
            this.sneaking = false;
        }
    }

    private static void applyLocalMovementLock() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null) {
                return;
            }
            MovementInput cur = mc.player.movementInput;
            if (ClientState.interactionLocked()) {
                if (!(cur instanceof FrozenMovementInput)) {
                    savedNormalInput = cur;
                    mc.player.movementInput = new FrozenMovementInput();
                }
            } else if (cur instanceof FrozenMovementInput) {
                // Auth success / disconnect / exempt session: restore normal WASD input.
                if (savedNormalInput != null) {
                    mc.player.movementInput = savedNormalInput;
                }
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
    }

    public ClientEvents() {
    }

    public static void registerKey(FMLClientSetupEvent event) {
        // 1.15.2 InputMappings: INPUT_INVALID / getInputByName(name).getKeyCode()
        int code = InputMappings.INPUT_INVALID.getKeyCode();
        String configured = ClientConfig.keybind();
        if (configured != null && !configured.isEmpty() && !"NONE".equalsIgnoreCase(configured)) {
            try {
                code = InputMappings.getInputByName(configured).getKeyCode();
            } catch (Throwable ignored) {
                code = InputMappings.INPUT_INVALID.getKeyCode();
            }
        }
        guiKey = new KeyBinding("key.unilogin.toggle", code, "key.categories.misc");
        ClientRegistry.registerKeyBinding(guiKey);
    }

    @SubscribeEvent
    public void onLoggedIn(ClientPlayerNetworkEvent.LoggedInEvent event) {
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
        applyLocalMovementLock();
        try {
            // 1.15.2 KeyBinding has no consumeClick(): edge-detect isPressed() once per press.
            if (guiKey != null) {
                boolean down = guiKey.isPressed();
                if (down && !guiKeyWasDown) {
                    ClientState.requestGuiByKey();
                }
                guiKeyWasDown = down;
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

    /**
     * P0 audit (task-138, Forge 31.2.57): Event#setCanceled throws UnsupportedOperationException
     * on non-@Cancelable events. Forge fires the client-only PlayerInteractEvent.RightClickEmpty /
     * LeftClickEmpty subclasses (and the base class) which are NOT @Cancelable: calling
     * setCanceled there crashed/looped the client tick while locked. Only cancel when
     * isCancelable() is true and guard the call too. Empty clicks carry no prediction, so nothing
     * needs to be cancelled for them.
     */
    private static boolean cancelLocal(Event event) {
        if (event == null || !event.isCancelable()) {
            return false;
        }
        try {
            event.setCanceled(true);
            return true;
        } catch (UnsupportedOperationException notCancelable) {
            return false;
        }
    }

    /** Blocks attack/use/pick key mapping locally while a UniLogin Challenge is pending. */
    @SubscribeEvent
    public void onInteractionKey(InputEvent.ClickInputEvent event) {
        if (ClientState.interactionLocked() && (event.isAttack() || event.isUseItem() || event.isPickBlock())) {
            if (cancelLocal(event)) {
                event.setSwingHand(false);
            }
        }
    }

    /** Local interaction prediction (block break/place/use/entity interact) is suppressed too. */
    @SubscribeEvent
    public void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            // Only cancelable subclasses (LeftClickBlock / RightClickBlock / RightClickItem /
            // EntityInteract / EntityInteractSpecific). Non-cancelable base/RightClickEmpty/
            // LeftClickEmpty are left alone (no crash, no prediction to suppress).
            if (!cancelLocal(event)) {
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
            cancelLocal(event);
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
