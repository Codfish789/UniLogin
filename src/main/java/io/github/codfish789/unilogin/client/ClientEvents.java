package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.util.InputMappings;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.MovementInput;
import net.minecraft.world.dimension.DimensionType;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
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
    private static final ClientSessionResetTracker SESSION_TRACKER = new ClientSessionResetTracker();

    public ClientEvents() {
    }

    public static void registerKey(FMLClientSetupEvent event) {
        // 1.13.2 InputMappings: INPUT_INVALID / getInputByName(name).getKeyCode()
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
    public void onClientTick(TickEvent.ClientTickEvent event) {
        // P0 waiting room: freeze local movement input while locked in unilogin:void. Looking
        // around (mouse/rotation) is untouched. Runs on both phases so input set by the key
        // handler cannot leak into this tick's travel.
        enforceVoidMovementLock();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 1.13.2 has no ClientPlayerNetworkEvent: ClientSessionResetTracker decides whether this
        // tick is a first observation, a same-connection tick, a new connection, or a real
        // disconnect. The old inline logic reset on the very first connected tick (comparing a
        // UUID with null), which wiped a freshly processed Challenge/ModeState (P1 task-159:
        // CHAT_MODE -> DISCONNECTED one tick later, first-connect /login gui never opened, local
        // lock off). First observation and "handshake already started" never reset.
        try {
            Minecraft mc = Minecraft.getInstance();
            Object connection = mc == null ? null : mc.getConnection();
            boolean connected = mc != null && mc.player != null && mc.world != null && connection != null;
            java.util.UUID currentPlayer = connected ? mc.player.getUniqueID() : null;
            boolean handshakeStarted = ClientState.helloSent || ClientState.challenge != null
                    || ClientState.phase != ClientState.Phase.DISCONNECTED;
            ClientSessionResetTracker.Action action = SESSION_TRACKER.onTick(
                    connected, currentPlayer, connection, handshakeStarted);
            if (action == ClientSessionResetTracker.Action.RESET) {
                // Real disconnect (or a new connection before any handshake): clear the whole
                // connection-scoped auth state, including helloSent, so a same-JVM reconnect
                // answers its first Challenge with ClientHello (hello locale / /login gui).
                ClientState.reset();
                ClientConfig.load();
            } else if (action == ClientSessionResetTracker.Action.REMEMBER_ONLY) {
                // First observation / new identity with handshake already in progress: record the
                // identity and reload config, but NEVER reset the freshly accepted Challenge.
                ClientConfig.load();
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        ClientState.tick();
        try {
            // 1.13.2 KeyBinding has no consumeClick(): edge-detect isPressed() once per press.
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
            mc.player.motionX = 0.0D;
            mc.player.motionY = 0.0D;
            mc.player.motionZ = 0.0D;
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
    }

    // ------------------------------------------------------------------ UX_STANDARD §4 local lock

    private static boolean isLocalPlayer(EntityPlayer p) {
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
        if (ClientState.interactionLocked() && isLocalPlayer(event.getEntityPlayer())) {
            // 2026-12-25 audit: PlayerInteractEvent base / LeftClickEmpty / RightClickEmpty are NOT
            // @Cancelable — calling setCanceled(true) on them crashes the client. Only cancel the
            // cancelable subclasses (LeftClickBlock/RightClickBlock/RightClickItem/EntityInteract*).
            safeCancel(event);
            try {
                event.setCancellationResult(EnumActionResult.FAIL);
            } catch (Throwable ignored) {
                // not all subclasses accept a result
            }
        }
    }

    /** Client-side attack prediction is suppressed while locked. */
    @SubscribeEvent
    public void onLocalAttack(AttackEntityEvent event) {
        if (ClientState.interactionLocked() && isLocalPlayer(event.getEntityPlayer())) {
            safeCancel(event);
        }
    }

    /** Clears remembered password and suppresses autofill on /logout, /unregister, /changepassword. */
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

    /** Catches server confirmation for custom aliases of /logout, /unregister, /changepassword. */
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
