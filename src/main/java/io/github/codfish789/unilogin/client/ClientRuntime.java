package io.github.codfish789.unilogin.client;

import java.util.UUID;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.Input;
import net.minecraft.entity.player.ClientPlayerEntity;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Fabric 1.13.2 client-side runtime (the Fabric equivalent of the Forge ClientEvents/ClientBootstrap).
 * There is no Fabric API on 1.13.2, so the client tick / screen / input / network hooks come from
 * Mixins in {@code io.github.codfish789.unilogin.mixin.client}.
 *
 * <p>Responsibilities:</p>
 * <ul>
 *   <li>connection-scoped state reset: when the local player or network handler changes (or
 *       disappears after kick / disconnect), {@link ClientState#reset()} clears helloSent,
 *       challenge, mode, form, errors and pending tokens — the first Challenge of the new
 *       connection therefore re-sends ClientHello (hello locale + /login gui work again);</li>
 *   <li>{@link ClientState#tick()} (pending timeout etc.) and optional config reload;</li>
 *   <li>local movement input lock while a Challenge is pending: WASD/jump/sneak/sprint/fly inputs
 *       and velocity are zeroed AFTER the keyboard input was sampled; look (yaw/pitch) is never
 *       touched; the server-side anchor enforcement is the authoritative backstop;</li>
 *   <li>GUI mode popup prevention: while locked in GUI mode only {@link GuiUniLogin}, disconnect
 *       screens and an active switch to CHAT (T -> ChatScreen triggers ModeSwitch CHAT) are
 *       allowed; pause menu / inventory / other popups are suppressed and a missing GUI is
 *       restored;</li>
 *   <li>respawn: keeps the GUI available without resetting the auth state (same uuid/handler).</li>
 * </ul>
 */
public final class ClientRuntime {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    private static UUID lastClientPlayer;
    private static Object lastClientConnection;
    private static volatile net.minecraft.client.network.ClientPlayNetworkHandler activeHandler;
    private static volatile boolean initialised;
    private static Boolean lastLockLogged;

    private ClientRuntime() {
    }

    /** Client entrypoint ({@code UniLoginFabricClient}). */
    public static void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        try {
            ClientConfig.load();
        } catch (Throwable ignored) {
            // keep defaults
        }
        LOG.info("UniLogin {} client runtime initialised (mc=1.13.2, Legacy Fabric: Mixin hooks, no Fabric API)",
                io.github.codfish789.unilogin.UniLoginFabric.MOD_VERSION);
    }

    /** Called at the head of {@code MinecraftClient.tick()} on the client main thread. */
    public static void tick(MinecraftClient mc) {
        if (mc == null) {
            return;
        }
        try {
            Object connection = mc.getNetworkHandler();
            if (mc.player == null || mc.world == null || connection == null) {
                if (lastClientPlayer != null) {
                    lastClientPlayer = null;
                    lastClientConnection = null;
                    ClientState.reset();
                    LOG.info("UniLogin client: connection-scoped state reset (helloSent cleared for the next Challenge)");
                }
            } else if (lastClientConnection == null) {
                // First observation after startup or after a disconnect: only remember the
                // identity. A Challenge may already have been processed on the netty thread
                // before the first tick sees the player (it sends ClientHello immediately) —
                // resetting here would wipe that freshly accepted Challenge / helloSent.
                lastClientPlayer = mc.player.getUuid();
                lastClientConnection = connection;
            } else if (!mc.player.getUuid().equals(lastClientPlayer) || connection != lastClientConnection) {
                // New login OR a new ClientPlayNetworkHandler instance (same-JVM reconnect even
                // if no tick saw the null gap): reset before the first Challenge is handled on
                // the new connection.
                lastClientPlayer = mc.player.getUuid();
                lastClientConnection = connection;
                ClientState.reset();
                LOG.info("UniLogin client: new connection/local player detected; state reset (helloSent=false)");
                try {
                    ClientConfig.load();
                } catch (Throwable ignored) {
                    // keep defaults
                }
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        try {
            ClientState.tick();
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        try {
            boolean lockedNow = ClientState.interactionLocked();
            if (lastLockLogged == null || lastLockLogged.booleanValue() != lockedNow) {
                lastLockLogged = Boolean.valueOf(lockedNow);
                LOG.info("UniLogin client: local movement/interaction lock {}", lockedNow ? "ENGAGED" : "released");
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        try {
            enforceMovementLock(mc.player);
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        try {
            // GUI recovery: a locked GUI-mode player always has the UniLogin screen (e.g. after
            // respawn or if some screen got closed unexpectedly). ModeState(CHAT) / auth set
            // serverMode/phase first and then close the screen, so this never reopens it.
            if (mc.player != null && mc.world != null && ClientState.interactionLocked()
                    && ClientState.serverMode == Protocol.UI_MODE_GUI
                    && ClientState.phase == ClientState.Phase.GUI_OPEN
                    && (mc.currentScreen == null || mc.currentScreen instanceof GameMenuScreen)) {
                mc.setScreen(new GuiUniLogin());
            }
        } catch (Throwable ignored) {
            // never break the client tick loop
        }
        try {
            AutoClientProbe.tick(mc);
        } catch (Throwable ignored) {
            // probe must never break the client tick
        }
    }

    /** Handler instance currently delivering a UniLogin payload (set by ClientPlayNetworkHandlerMixin). */
    public static net.minecraft.client.network.ClientPlayNetworkHandler activeHandler() {
        return activeHandler;
    }

    public static void setActiveHandler(net.minecraft.client.network.ClientPlayNetworkHandler handler) {
        activeHandler = handler;
    }

    /** Kick / disconnect: drop every connection-scoped auth state so the next Challenge hello works. */
    public static void onConnectionClosed() {
        activeHandler = null;
        lastLockLogged = null;
        lastClientPlayer = null;
        lastClientConnection = null;
        try {
            ClientState.reset();
        } catch (Throwable ignored) {
            // ignore
        }
    }

    /** Called from ClientPlayNetworkHandler.onPlayerRespawn; auth state (uuid/handler) stays valid. */
    public static void onRespawn() {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && ClientState.interactionLocked() && ClientState.serverMode == Protocol.UI_MODE_GUI
                    && ClientState.phase == ClientState.Phase.GUI_OPEN && mc.currentScreen == null) {
                mc.setScreen(new GuiUniLogin());
            }
        } catch (Throwable ignored) {
            // never break respawn
        }
    }

    /**
     * Local movement lock (UX_STANDARD §4). Called after the keyboard input has been sampled
     * ({@code KeyboardInput.tick()} TAIL), again before movement is applied
     * ({@code ClientPlayerEntity.tickMovement()} HEAD) and from the client tick. Zeroes WASD /
     * jump / sneak / sprint / fly input and velocity; never touches yaw/pitch (look is allowed).
     */
    public static void enforceMovementLock(ClientPlayerEntity player) {
        if (player == null || !ClientState.interactionLocked()) {
            return;
        }
        Input in = player.input;
        if (in != null) {
            in.movementForward = 0.0F;
            in.movementSideways = 0.0F;
            in.pressingForward = false;
            in.pressingBack = false;
            in.pressingLeft = false;
            in.pressingRight = false;
            in.jumping = false;
            in.sneaking = false;
        }
        player.velocityX = 0.0D;
        player.velocityY = 0.0D;
        player.velocityZ = 0.0D;
        try {
            if (player.isSprinting()) {
                player.setSprinting(false);
            }
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            if (player.abilities != null) {
                player.abilities.flying = false;
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    /**
     * Whether {@code MinecraftClient.setScreen(screen)} may proceed. While a Challenge is pending
     * and the server UI mode is GUI: only the UniLogin screen, disconnect screens and CHAT
     * transitions are allowed. Opening the chat screen is treated as an explicit "switch to CHAT"
     * (sends ModeSwitch(CHAT) and closes the GUI). In CHAT mode or when authenticated everything
     * is allowed (vanilla behaviour).
     */
    public static boolean shouldAllowScreen(Screen screen) {
        if (!ClientState.interactionLocked()) {
            return true;
        }
        if (ClientState.serverMode != Protocol.UI_MODE_GUI && ClientState.phase != ClientState.Phase.GUI_OPEN) {
            return true; // CHAT mode: normal vanilla screens (chat, pause, ...)
        }
        if (screen == null) {
            // closing the GUI is only allowed when we are leaving GUI mode (switch to CHAT,
            // auth success, disconnect, ...). ESC is consumed by GuiUniLogin.keyPressed anyway.
            return ClientState.phase == ClientState.Phase.CHAT_MODE
                    || ClientState.phase == ClientState.Phase.AUTHENTICATED
                    || ClientState.phase == ClientState.Phase.DISCONNECTED
                    || ClientState.phase == ClientState.Phase.INCOMPATIBLE;
        }
        if (screen instanceof GuiUniLogin) {
            return true;
        }
        if (screen instanceof DisconnectedScreen) {
            return true; // real disconnect / connection lost must always be shown
        }
        if (screen instanceof ChatScreen) {
            // active user request to use chat commands (T): switch the server to CHAT mode AND
            // let the chat screen open in the same key press (task-158 audit clarification: the
            // first T now both sends ModeSwitch(CHAT) and opens the chat screen instead of only
            // switching; the previous two-press flow was intentional but unnecessary).
            // sendModeSwitch closes the old GUI via setScreen(null) — allowed because phase is
            // now CHAT_MODE — and returns true so the outer setScreen(ChatScreen) proceeds.
            try {
                ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
            } catch (Throwable ignored) {
                // even if the switch send fails locally, still allow the chat screen (commands are
                // routed by the server-side guard and the mode is re-synced on ModeState)
            }
            return true;
        }
        // pause menu (ESC), inventory, crafting, sign editing, other mod popups: block them all.
        return false;
    }
}
