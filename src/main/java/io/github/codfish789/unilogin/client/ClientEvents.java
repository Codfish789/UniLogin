package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.util.InputMappings;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.MovementInput;
import net.minecraft.world.dimension.DimensionType;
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
    private static boolean guiKeyWasDown;

    public ClientEvents() {
    }

    public static void registerKey(FMLClientSetupEvent event) {
        // 1.14.4 InputMappings: INPUT_INVALID / getInputByName(name).getKeyCode()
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
        ClientState.reset();
        ClientConfig.load();
    }

    @SubscribeEvent
    public void onLoggedOut(ClientPlayerNetworkEvent.LoggedOutEvent event) {
        ClientState.reset();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        // P0 waiting room: freeze local movement input while locked in unilogin:void. Looking
        // around (mouse/rotation) is untouched. Runs on both phases so input set by the key
        // handler cannot leak into this tick's travel.
        enforceVoidMovementLock();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ClientState.tick();
        try {
            // 1.14.4 KeyBinding has no consumeClick(): edge-detect isPressed() once per press.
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

    /** Player ticks happen inside the client tick; re-zero movement on both phases as well. */
    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        enforceVoidMovementLock();
    }

    private static boolean isVoidClient(Minecraft mc) {
        try {
            return mc != null && mc.world != null
                    && IsolationPolicy.VOID_DIMENSION.equals(
                            DimensionType.getKey(mc.world.dimension.getType()).toString());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * UX P0 2026-12-25: unauthenticated players in {@code unilogin:void} must be completely
     * unable to move (2b2t waiting-room style). The server pulls back every tick; this client-side
     * lock stops local movement prediction/input so the screen stays stable. View rotation is
     * never modified and players outside void (lockdown / authenticated) are not affected.
     */
    private static void enforceVoidMovementLock() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null || !ClientState.interactionLocked() || !isVoidClient(mc)) {
                return;
            }
            MovementInput input = mc.player.movementInput;
            if (input != null) {
                input.moveForward = 0.0F;
                input.moveStrafe = 0.0F;
                input.forwardKeyDown = false;
                input.backKeyDown = false;
                input.leftKeyDown = false;
                input.rightKeyDown = false;
                input.jump = false;
                input.sneak = false;
            }
            mc.player.setMotion(0.0D, 0.0D, 0.0D);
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
     * Local interaction prediction (block break/place/use/entity interact) is suppressed while a
     * UniLogin Challenge is pending. 1.14.4 has no InputEvent.ClickInputEvent, so the cancellable
     * PlayerInteractEvent subclasses (LeftClickBlock/RightClickBlock/RightClickItem/EntityInteract)
     * plus AttackEntityEvent are the client-side gate that prevents the prediction packets.
     */
    @SubscribeEvent
    public void onLocalInteract(PlayerInteractEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getPlayer())) {
            // 2026-12-25 audit: PlayerInteractEvent base / LeftClickEmpty / RightClickEmpty are
            // NOT @Cancelable — setCanceled(true) on them throws UnsupportedOperationException and
            // can crash the client on left/right click air. Only cancel cancelable subclasses.
            safeCancel(event);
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
            safeCancel(event);
        }
    }

    /** Never call setCanceled on a non-@Cancelable Forge event (guard against client crashes). */
    private static void safeCancel(net.minecraftforge.eventbus.api.Event event) {
        if (event == null || !event.isCancelable()) {
            return;
        }
        try {
            event.setCanceled(true);
        } catch (Throwable ignored) {
            // loader event not cancelable despite metadata: never crash the client tick
        }
    }

    /** Keep the GLFW reference alive for the default key handler; used by keyPressed on the screen. */
    public static int enterKeyCode() {
        return GLFW.GLFW_KEY_ENTER;
    }
}
