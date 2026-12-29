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
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import org.lwjgl.glfw.GLFW;

/** Client-only event handlers: network resets, tick and the optional GUI key binding. */
public final class ClientEvents {
    private static KeyBinding guiKey;
    private static boolean guiKeyWasDown;
    /** Original KeyboardInput replaced by FrozenMovementInput while the local lock is active. */
    private static MovementInput savedNormalInput;

    /**
     * task-249 P2 (legacy-client task-245): 1.14.4 previously only zeroed the fields of the live
     * KeyboardInput from ClientTick/PlayerTick events. Vanilla's KeyboardInput.tick() runs again
     * after those hooks and before travel, overwriting moveForward/moveStrafe/jump/sprint ->
     * transient client-side displacement (maxDev up to 0.86 for W+SPACE+SPRINT) before the server
     * snap pulled back. Same fix as 1.15.2/1.20.1: replace the input object with a frozen subclass
     * whose tick() always zeroes every movement field, so later key sampling cannot write into it.
     */
    static final class FrozenMovementInput extends MovementInput {
        @Override
        public void tick(boolean forward, boolean jump) {
            this.moveStrafe = 0.0F;
            this.moveForward = 0.0F;
            this.forwardKeyDown = false;
            this.backKeyDown = false;
            this.leftKeyDown = false;
            this.rightKeyDown = false;
            this.jump = false;
            this.sneak = false;
        }
    }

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
        // Forge fires LoggedIn AFTER Challenge -> ClientHello -> ModeState/OpenGui on some
        // versions/connections. An unconditional reset here wipes the accepted Challenge
        // (helloSent/challenge/phase -> DISCONNECTED, no initial GUI, local freeze off).
        // Only defensively reset when no Challenge/hello/auth state exists yet (1.16.5/1.17.1
        // pattern); LoggedOut keeps the unconditional reset.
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

    /**
     * UX P0 2026-12-25 / task-253: unauthenticated locked players (1.14.4 is lockdown-only;
     * there is no void dimension) must be completely unable to move. The server pulls back every
     * tick; this client-side lock replaces the movement input so local prediction stays at zero.
     * View rotation is never modified; unlocked / authenticated / exempt players are unaffected
     * and get their original input restored.
     */
    private static void enforceVoidMovementLock() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null) {
                return;
            }
            if (ClientState.interactionLocked()) {
                // task-249/task-253 P2: replace KeyboardInput with a frozen MovementInput subclass
                // whose tick(boolean,boolean) always zeroes every field. Merely zeroing the current
                // KeyboardInput fields was overwritten by the next vanilla input tick before
                // travel (transient 0.08-0.86 block displacement in legacy-client task-245/250).
                // task-253: condition MUST be interactionLocked() only - 1.14.4 has no void
                // dimension and defaults to lockdown; gating on isVoidClient made this whole fix
                // inert for real 1.14.4 clients (lockdown maxDev W 0.1746 / S 0.1568 / ...).
                MovementInput cur = mc.player.movementInput;
                if (!(cur instanceof FrozenMovementInput)) {
                    savedNormalInput = cur;
                    mc.player.movementInput = new FrozenMovementInput();
                }
                // Belt-and-braces immediate zero + zero velocity for the current tick; the
                // subclass override keeps it zero across vanilla's own tick() call.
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
            } else if (mc.player.movementInput instanceof FrozenMovementInput) {
                // Auth success / leave void / disconnect / exempt: restore normal WASD input.
                if (savedNormalInput != null) {
                    mc.player.movementInput = savedNormalInput;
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
