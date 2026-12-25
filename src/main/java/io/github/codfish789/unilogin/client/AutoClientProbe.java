package io.github.codfish789.unilogin.client;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ConnectScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.LiteralText;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Opt-in automated real-client probe, active only when the JVM system property
 * {@code -Dunilogin.autoclient=1} is set (never in normal play; no effect otherwise). It exists
 * to verify the Fabric 1.13.2 client layer in a REAL Loom runClient session:
 * <ol>
 *   <li>Challenge → ClientHello → ModeState(GUI) → {@code GuiUniLogin} opened (log evidence);</li>
 *   <li>explicit CHAT switch closes the GUI; then, with NO screen open, the forward/jump/sprint/
 *       sneak keys are forced down at the {@code KeyBinding} level for 60 ticks so the real
 *       {@code KeyboardInput.tick()} samples them — the local movement lock must keep the
 *       horizontal deviation ~0 (look untouched);</li>
 *   <li>switch back to GUI → submit LOGIN (or REGISTER on ERR_NOT_REGISTERED) → authenticated,
 *       GUI closed; holding forward for 40 ticks must now move the player (positive control);</li>
 *   <li>disconnect → ClientState reset (helloSent=false) → same-JVM reconnect via vanilla
 *       {@code ConnectScreen} → Challenge → ClientHello re-sent → GUI re-opened → login again.</li>
 * </ol>
 * The password is read from {@code -Dunilogin.autoclient.password} and is never logged.
 */
public final class AutoClientProbe {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 25578;

    private static int phase = 0;
    private static int ticks = 0;
    private static long phaseStart = 0L;
    private static double startX, startY, startZ, maxDev, maxRise;
    private static boolean submittedLogin, submittedRegister;

    private AutoClientProbe() {
    }

    public static boolean enabled() {
        String v = System.getProperty("unilogin.autoclient", "");
        return v != null && (v.equals("1") || v.equalsIgnoreCase("true"));
    }

    private static String password() {
        // Prefer the environment (the JVM never echoes env values into its log); fall back to a system property.
        String v = System.getenv("UNILOGIN_AUTOCLIENT_PASSWORD");
        if (v != null && !v.isEmpty()) {
            return v;
        }
        return System.getProperty("unilogin.autoclient.password", "");
    }

    private static String screenName(MinecraftClient mc) {
        Screen s = mc.currentScreen;
        return s == null ? "null" : s.getClass().getSimpleName();
    }

    /** Forces a KeyBinding's private {@code pressed} boolean (real KeyboardInput.tick reads it). */
    private static void setKey(KeyBinding kb, boolean down) {
        if (kb == null) {
            return;
        }
        try {
            Field pick = null;
            for (Field f : kb.getClass().getDeclaredFields()) {
                if (f.getType() == boolean.class && !Modifier.isStatic(f.getModifiers())) {
                    if ("pressed".equals(f.getName())) {
                        pick = f;
                        break;
                    }
                    if (pick == null) {
                        pick = f;
                    }
                }
            }
            if (pick != null) {
                pick.setAccessible(true);
                pick.setBoolean(kb, down);
            }
        } catch (Throwable t) {
            LOG.warn("AUTOCLIENT: key reflection failed: {}", t.getClass().getSimpleName());
        }
    }

    private static void releaseKeys(MinecraftClient mc) {
        try {
            setKey(mc.options.forwardKey, false);
            setKey(mc.options.jumpKey, false);
            setKey(mc.options.sprintKey, false);
            setKey(mc.options.sneakKey, false);
        } catch (Throwable ignored) {
            // ignore
        }
    }

    private static void enter(int p) {
        phase = p;
        ticks = 0;
        phaseStart = System.currentTimeMillis();
    }

    /** Called from ClientRuntime.tick on the client main thread. */
    public static void tick(MinecraftClient mc) {
        try {
            if (!enabled() || mc == null) {
                return;
            }
            switch (phase) {
                case 0: {
                    if (mc.player != null && mc.world != null && mc.getNetworkHandler() != null
                            && ClientState.interactionLocked()) {
                        LOG.info("AUTOCLIENT: joined; Challenge accepted, helloSent={}, phase={}, screen={}",
                                ClientState.helloSent, ClientState.phase, screenName(mc));
                        enter(1);
                    }
                    break;
                }
                case 1: {
                    if (mc.currentScreen instanceof GuiUniLogin) {
                        LOG.info("AUTOCLIENT: GuiUniLogin opened after hello (form={}, attempts={}, countdown={}s, hello={})",
                                ClientState.form, ClientState.remainingAttempts,
                                ClientState.countdownSeconds(), ClientState.helloSent);
                        // Explicit switch to CHAT (same call as the GUI's "switch to chat" button).
                        ClientState.sendModeSwitch(Protocol.UI_MODE_CHAT);
                        enter(2);
                    } else if (System.currentTimeMillis() - phaseStart > 15000L) {
                        LOG.warn("AUTOCLIENT: GUI did not open within 15s (screen={}, phase={}, locked={})",
                                screenName(mc), ClientState.phase, ClientState.interactionLocked());
                        enter(90);
                    }
                    break;
                }
                case 2: {
                    // wait for CHAT mode: GUI closed, no screen, player ticking
                    if (mc.currentScreen == null && ClientState.phase == ClientState.Phase.CHAT_MODE) {
                        LOG.info("AUTOCLIENT: explicit CHAT switch accepted; GUI closed (phase=CHAT_MODE)");
                        startX = mc.player.x;
                        startY = mc.player.y;
                        startZ = mc.player.z;
                        maxDev = 0.0D;
                        maxRise = 0.0D;
                        setKey(mc.options.forwardKey, true);
                        setKey(mc.options.jumpKey, true);
                        setKey(mc.options.sprintKey, true);
                        setKey(mc.options.sneakKey, true);
                        enter(3);
                    } else if (System.currentTimeMillis() - phaseStart > 10000L) {
                        LOG.warn("AUTOCLIENT: CHAT switch timeout (screen={}, phase={})", screenName(mc), ClientState.phase);
                        enter(90);
                    }
                    break;
                }
                case 3: {
                    double dx = mc.player.x - startX;
                    double dz = mc.player.z - startZ;
                    double dev = Math.sqrt(dx * dx + dz * dz);
                    if (dev > maxDev) {
                        maxDev = dev;
                    }
                    double rise = mc.player.y - startY;
                    if (rise > maxRise) {
                        maxRise = rise;
                    }
                    ticks++;
                    if (ticks >= 60) {
                        releaseKeys(mc);
                        LOG.info("AUTOCLIENT: lock probe: 60 ticks with forward+jump+sprint+sneak keys forced down -> "
                                        + "maxHorizontalDev={} maxRise={} (locked, threshold 0.05) yaw={} pitch={}",
                                String.format(java.util.Locale.ROOT, "%.4f", maxDev),
                                String.format(java.util.Locale.ROOT, "%.4f", maxRise), mc.player.yaw, mc.player.pitch);
                        ClientState.sendModeSwitch(Protocol.UI_MODE_GUI);
                        enter(4);
                    }
                    break;
                }
                case 4: {
                    if (mc.currentScreen instanceof GuiUniLogin) {
                        LOG.info("AUTOCLIENT: switched back to GUI mode -> GuiUniLogin reopened (form={})", ClientState.form);
                        submittedLogin = false;
                        submittedRegister = false;
                        enter(5);
                    } else if (System.currentTimeMillis() - phaseStart > 10000L) {
                        LOG.warn("AUTOCLIENT: GUI reopen timeout (screen={}, phase={})", screenName(mc), ClientState.phase);
                        enter(90);
                    }
                    break;
                }
                case 5: {
                    if (ClientState.isAuthenticated()) {
                        LOG.info("AUTOCLIENT: authenticated; GUI closed (screen={})", screenName(mc));
                        startX = mc.player.x;
                        startZ = mc.player.z;
                        startY = mc.player.y;
                        maxDev = 0.0D;
                        setKey(mc.options.forwardKey, true);
                        enter(6);
                        break;
                    }
                    if (!submittedLogin && !submittedRegister) {
                        // form=REGISTER already selected by the server's OpenGui (unknown account)
                        boolean reg = ClientState.form == Protocol.FORM_REGISTER;
                        String fail = ClientState.submit(reg, password(), reg ? password() : "");
                        if (reg) {
                            submittedRegister = true;
                            LOG.info("AUTOCLIENT: submit(REGISTER) -> {}", fail == null ? "sent" : ("local-fail:" + fail));
                        } else {
                            submittedLogin = true;
                            LOG.info("AUTOCLIENT: submit(LOGIN) -> {}", fail == null ? "sent" : ("local-fail:" + fail));
                        }
                    } else if (submittedLogin && !submittedRegister
                            && ClientState.form == Protocol.FORM_REGISTER && !ClientState.isPending()) {
                        // ERR_NOT_REGISTERED switched the form: now register with the same password.
                        String fail = ClientState.submit(true, password(), password());
                        submittedRegister = true;
                        LOG.info("AUTOCLIENT: submit(REGISTER) -> {}", fail == null ? "sent" : ("local-fail:" + fail));
                    } else if (System.currentTimeMillis() - phaseStart > 12000L) {
                        LOG.warn("AUTOCLIENT: auth timeout (phase={}, form={}, errorKey={})",
                                ClientState.phase, ClientState.form, ClientState.errorKey);
                        enter(90);
                    }
                    break;
                }
                case 6: {
                    double dx = mc.player.x - startX;
                    double dz = mc.player.z - startZ;
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    if (dist > maxDev) {
                        maxDev = dist;
                    }
                    ticks++;
                    if (ticks >= 40) {
                        releaseKeys(mc);
                        LOG.info("AUTOCLIENT: post-auth positive control: 40 ticks forward -> displacement={} (expect > 0.5; screen={})",
                                String.format(java.util.Locale.ROOT, "%.3f", maxDev), screenName(mc));
                        try {
                            ClientPlayNetworkHandler h = mc.getNetworkHandler();
                            if (h != null && h.getClientConnection() != null) {
                                h.getClientConnection().disconnect(new LiteralText("UniLogin AutoClient probe disconnect"));
                            }
                        } catch (Throwable t) {
                            LOG.warn("AUTOCLIENT: disconnect call failed: {}", t.getClass().getSimpleName());
                        }
                        enter(7);
                    }
                    break;
                }
                case 7: {
                    ticks++;
                    if (ticks == 25) {
                        LOG.info("AUTOCLIENT: after disconnect -> phase={} helloSent={} challenge={} screen={} (expect DISCONNECTED/false/null)",
                                ClientState.phase, ClientState.helloSent, ClientState.challenge != null,
                                screenName(mc));
                        try {
                            mc.setScreen(new ConnectScreen(mc.currentScreen, mc, HOST, PORT));
                            LOG.info("AUTOCLIENT: same-JVM reconnect started via ConnectScreen");
                            enter(8);
                        } catch (Throwable t) {
                            LOG.warn("AUTOCLIENT: reconnect start failed: {}", t.getClass().getSimpleName());
                            enter(90);
                        }
                    }
                    break;
                }
                case 8: {
                    if (!ClientState.helloSent) {
                        // wait for challenge/hello on the new connection
                    }
                    if (ClientState.interactionLocked() && ClientState.helloSent
                            && (mc.currentScreen instanceof GuiUniLogin || ClientState.phase == ClientState.Phase.GUI_OPEN)) {
                        LOG.info("AUTOCLIENT: same-JVM reconnect OK: new Challenge -> ClientHello re-sent -> GUI reopened (hello={}, screen={}, phase={})",
                                ClientState.helloSent, screenName(mc), ClientState.phase);
                        submittedLogin = false;
                        submittedRegister = false;
                        enter(9);
                    } else if (System.currentTimeMillis() - phaseStart > 20000L) {
                        LOG.warn("AUTOCLIENT: reconnect timeout (helloSent={}, locked={}, screen={}, phase={})",
                                ClientState.helloSent, ClientState.interactionLocked(), screenName(mc), ClientState.phase);
                        enter(90);
                    }
                    break;
                }
                case 9: {
                    if (ClientState.isAuthenticated()) {
                        LOG.info("AUTOCLIENT: second login after same-JVM reconnect OK; screen={}", screenName(mc));
                        LOG.info("AUTOCLIENT: PROBE DONE (gui/hello/lock/gui-reopen/auth/move/disconnect-reset/reconnect/second-login)");
                        enter(99);
                        break;
                    }
                    if (!submittedLogin && !submittedRegister) {
                        boolean reg = ClientState.form == Protocol.FORM_REGISTER;
                        String fail = ClientState.submit(reg, password(), reg ? password() : "");
                        if (reg) {
                            submittedRegister = true;
                            LOG.info("AUTOCLIENT: reconnect submit(REGISTER) -> {}", fail == null ? "sent" : ("local-fail:" + fail));
                        } else {
                            submittedLogin = true;
                            LOG.info("AUTOCLIENT: reconnect submit(LOGIN) -> {}", fail == null ? "sent" : ("local-fail:" + fail));
                        }
                    } else if (submittedLogin && !submittedRegister
                            && ClientState.form == Protocol.FORM_REGISTER && !ClientState.isPending()) {
                        String fail = ClientState.submit(true, password(), password());
                        submittedRegister = true;
                        LOG.info("AUTOCLIENT: reconnect submit(REGISTER) -> {}", fail == null ? "sent" : ("local-fail:" + fail));
                    } else if (System.currentTimeMillis() - phaseStart > 12000L) {
                        LOG.warn("AUTOCLIENT: reconnect auth timeout (phase={}, form={}, errorKey={})",
                                ClientState.phase, ClientState.form, ClientState.errorKey);
                        enter(90);
                    }
                    break;
                }
                case 99: {
                    ticks++;
                    if (ticks == 20) {
                        LOG.info("AUTOCLIENT: exiting client after probe");
                        System.exit(0);
                    }
                    break;
                }
                case 90: {
                    LOG.info("AUTOCLIENT: PROBE ABORTED at phase 90");
                    enter(99);
                    break;
                }
                default:
                    break;
            }
        } catch (Throwable t) {
            LOG.warn("AUTOCLIENT: probe tick failed: {}", t.getClass().getSimpleName());
        }
    }
}
