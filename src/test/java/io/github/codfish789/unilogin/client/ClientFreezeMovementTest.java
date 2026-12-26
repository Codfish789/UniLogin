package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

/**
 * task-249 P2 (legacy-client task-245): 1.14.4 locked-void movement freeze was incomplete.
 *
 * <p>Real-client freeze test measured transient displacement (maxDev W 0.1764 / S 0.1942 /
 * A 0.1493 / D 0.0784 / W+SPACE 0.0784 / W+SPACE+SPRINT 0.8566) while 1.15.2 with the same harness
 * was all 0.0. Root cause: 1.14.4 only zeroed the live KeyboardInput fields from ClientTick /
 * PlayerTick events; vanilla's KeyboardInput.tick() still ran afterwards and re-populated
 * moveForward/moveStrafe/jump before travel. The fix (same as 1.15.2/1.20.1) replaces
 * {@code mc.player.movementInput} with a {@code FrozenMovementInput extends MovementInput}
 * whose {@code tick(boolean,boolean)} always zeroes every field, restoring the original input
 * after auth/leave.</p>
 *
 * <p>task-253 follow-up: 1.14.4 has no void dimension and defaults to lockdown. The original
 * task-249 condition {@code ClientState.interactionLocked() && isVoidClient(mc)} was inert for
 * real clients (lockdown freeze still measured W 0.1746 / S 0.1568 / ...). The freeze must apply
 * on {@code ClientState.interactionLocked()} alone, exactly like 1.15.2/1.20.1.</p>
 */
class ClientFreezeMovementTest {
    @Test
    void frozenInputTickAlwaysZerosEveryMovementFieldEvenWithKeysDown() {
        ClientEvents.FrozenMovementInput in = new ClientEvents.FrozenMovementInput();
        in.moveForward = 1.0F;
        in.moveStrafe = -0.5F;
        in.forwardKeyDown = true;
        in.backKeyDown = true;
        in.leftKeyDown = true;
        in.rightKeyDown = true;
        in.jump = true;
        in.sneak = true;
        // Vanilla calls tick(boolean, boolean) after key sampling; the frozen subclass must wipe
        // every field regardless of arguments/key state.
        in.tick(true, true);
        assertZeroed(in, "tick(true,true)");
        in.moveForward = 0.75F;
        in.moveStrafe = 0.25F;
        in.jump = true;
        in.tick(false, false);
        assertZeroed(in, "tick(false,false)");
    }

    private static void assertZeroed(ClientEvents.FrozenMovementInput in, String phase) {
        assertEquals(0.0F, in.moveForward, 0.0F, "moveForward " + phase);
        assertEquals(0.0F, in.moveStrafe, 0.0F, "moveStrafe " + phase);
        assertFalse(in.forwardKeyDown, "forwardKeyDown " + phase);
        assertFalse(in.backKeyDown, "backKeyDown " + phase);
        assertFalse(in.leftKeyDown, "leftKeyDown " + phase);
        assertFalse(in.rightKeyDown, "rightKeyDown " + phase);
        assertFalse(in.jump, "jump " + phase);
        assertFalse(in.sneak, "sneak " + phase);
    }

    @Test
    void sourcePinsFrozenReplacementBeforeVanillaInputTickAndRestorePath() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java")), StandardCharsets.UTF_8);
        int frozen = src.indexOf("class FrozenMovementInput extends MovementInput");
        assertTrue(frozen > 0, "FrozenMovementInput subclass missing");
        int tick = src.indexOf("public void tick(boolean", frozen);
        assertTrue(tick > 0, "FrozenMovementInput must override tick(boolean,boolean)");
        String tickBody = src.substring(tick, Math.min(src.length(), tick + 700));
        for (String zero : new String[]{"moveStrafe = 0.0F", "moveForward = 0.0F", "forwardKeyDown = false",
                "backKeyDown = false", "leftKeyDown = false", "rightKeyDown = false", "jump = false", "sneak = false"}) {
            assertTrue(tickBody.contains(zero), "frozen tick must zero " + zero);
        }

        int enforce = src.indexOf("private static void enforceVoidMovementLock()");
        assertTrue(enforce > 0, "enforceVoidMovementLock anchor");
        String body = src.substring(enforce, Math.min(src.length(), enforce + 3600));
        assertTrue(body.indexOf("if (ClientState.interactionLocked()) {") > 0,
                "lock applies whenever ClientState.interactionLocked() (lockdown - 1.14.4 has no void)");
        assertFalse(body.contains("interactionLocked() && isVoidClient") || body.contains("isVoidClient(mc)"),
                "task-253: no void-only gate may remain; 1.14.4 defaults to lockdown");
        int replace = body.indexOf("mc.player.movementInput = new FrozenMovementInput()");
        assertTrue(replace > 0, "must replace the live KeyboardInput with FrozenMovementInput");
        assertTrue(body.indexOf("savedNormalInput = cur") > 0, "must remember original input");
        assertTrue(body.indexOf("mc.player.movementInput = savedNormalInput") > 0,
                "must restore normal WASD input after auth/leave");
        assertTrue(body.indexOf("mc.player.setMotion(0.0D, 0.0D, 0.0D)") > 0, "velocity still zeroed every tick");
        // Look-only freedom must stay untouched by the freeze.
        String enforceOnly = body.substring(0, body.indexOf("// ------------------------------------------------------------------ UX_STANDARD"));
        assertFalse(enforceOnly.contains("setYRot") || enforceOnly.contains("setXRot")
                || enforceOnly.contains("rotationYaw") || enforceOnly.contains("rotationPitch"),
                "freeze must never touch camera rotation");

        // Freeze runs on ClientTick both phases (before the phase != END return) and on PlayerTick.
        int clientTick = src.indexOf("public void onClientTick(");
        assertTrue(clientTick > 0, "onClientTick anchor");
        int tickCall = src.indexOf("enforceVoidMovementLock();", clientTick);
        int phaseGate = src.indexOf("event.phase != TickEvent.Phase.END", clientTick);
        assertTrue(tickCall > 0 && phaseGate > 0 && tickCall < phaseGate,
                "ClientTick must enforce freeze on both phases, before the END-only return");
        int playerTick = src.indexOf("public void onPlayerTick(");
        assertTrue(playerTick > 0 && src.indexOf("enforceVoidMovementLock();", playerTick) > 0,
                "PlayerTick must re-apply the frozen input after player updates");
    }
}
