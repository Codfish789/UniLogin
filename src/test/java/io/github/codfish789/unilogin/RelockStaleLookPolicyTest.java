package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;

/**
 * follow-up H (port of 1.17.1 follow-up G to 1.21.11-NeoForge): after a cross-dimension relock the
 * client can send a stale respawn PosRot at the void dimension spawn ((8.5,65,8.5), yaw=-180,
 * hasRot=true) before the anchor teleport is processed. onLockedMovePacket used to setYRot(packet
 * yaw) and teleport with it unconditionally -> locked look 0 -> -180 (task-246 main r2 single
 * look=180). Fix: adopt packet look only for near-anchor movement; far/NaN/Inf stale teleport
 * artifacts use the server's current (anchor) look. task-251 thread gate, task-178 movedBeyond
 * only-moved snap and the mixin thread gate remain untouched.
 */
class RelockStaleLookPolicyTest {
    private static final Path AUTH = Path.of(
            "src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
    private static final Path MIXIN = Path.of(
            "src/main/java/io/github/codfish789/unilogin/mixin/server/ServerGamePacketListenerImplMixin.java");

    private static String read(Path p) throws Exception {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static String moveBody() throws Exception {
        String src = read(AUTH);
        int i = src.indexOf("public boolean onLockedMovePacket(");
        assertTrue(i >= 0, "onLockedMovePacket missing");
        int e = src.indexOf("/** task-82", i);
        if (e < 0) e = src.indexOf("public void resyncVisibilityAfterAuth(", i);
        assertTrue(e > i, "onLockedMovePacket end marker missing");
        return src.substring(i, e);
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }

    @Test
    void nearAnchorMovementKeepsPacketLook() {
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(0.0));
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(0.3), "one-tick W nudge keeps mouse look while walking");
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(3.0));
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(MoveGuardPolicy.STALE_TELEPORT_DISTANCE));
    }

    @Test
    void farStaleRespawnPacketDoesNotAdoptItsRotation() {
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(65.0), "far movement is suspicious");
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(500000.0), "void-spawn respawn PosRot is far from anchor");
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(Double.NaN), "NaN must fail closed");
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(Double.POSITIVE_INFINITY), "Infinity must fail closed");
    }

    @Test
    void onLockedMovePacketChoosesLookByMovedDistanceBeforeRotationAndTeleport() throws Exception {
        String b = moveBody();
        int moved = b.indexOf("IsolationPolicy.movedBeyond(");
        int dist = b.indexOf("double movedDistance = Math.sqrt(");
        int decide = b.indexOf("MoveGuardPolicy.shouldAdoptPacketLook(movedDistance)");
        int setRot = b.indexOf("player.setYRot(yaw);");
        int teleport = b.indexOf("player.connection.teleport(");
        assertTrue(moved >= 0 && dist > moved, "distance computed after movedBeyond gate (task-178 only-moved snap)");
        assertTrue(decide > dist, "policy decision after distance");
        assertTrue(setRot > decide, "packet rotation (setYRot/setXRot) only applied after the decision");
        assertTrue(teleport > setRot, "teleport uses chosen yaw/pitch after rotation decision");
        assertTrue(b.contains("adoptPacketLook = MoveGuardPolicy.shouldAdoptPacketLook(movedDistance);"));
        assertTrue(b.contains("if (!adoptPacketLook) {") && b.contains("yaw = player.getYRot();")
                && b.contains("pitch = player.getXRot();"), "stale artifact snaps with server current (anchor) look");
        assertTrue(b.contains("if (adoptPacketLook && packet.hasRotation() && Float.isFinite(yaw) && Float.isFinite(pitch)) {"),
                "packet rotation adoption gated by adoptPacketLook");
        assertEquals(1, count(b, "player.setYRot(yaw);"), "single gated rotation application (no unconditional setYRot)");
        assertEquals(1, count(b, "packet.getYRot(player.getYRot())"), "packet yaw only read into yaw variable");
        assertTrue(b.contains("!moved") || b.contains("if (hasPosition && moved)"), "only-moved snap condition preserved");
    }

    @Test
    void mixinThreadGateStillOnlyCallsOnLockedMovePacketOnServerThread() throws Exception {
        String m = read(MIXIN);
        int i = m.indexOf("private void unilogin$lockedMove(");
        assertTrue(i >= 0);
        int e = m.indexOf("@Inject", i + 20);
        String body = e > i ? m.substring(i, e) : m.substring(i);
        int gate = body.indexOf("MoveGuardPolicy.decide(locked, auth.isServerThread())");
        int call = body.indexOf("auth.onLockedMovePacket(p, packet)");
        assertTrue(gate >= 0 && call > gate, "task-251 thread gate preserved: onLockedMovePacket only after HANDLE_NOW");
    }
}