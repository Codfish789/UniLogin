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
 * follow-up G (1.17.1 relock real-client P2): after a cross-dimension relock, the client can send
 * a stale respawn PosRot at the void dimension spawn (observed (8.5,65,8.5), yaw=-180, hasRot=true)
 * before the anchor teleport is processed. freezeVoidMovement adopted that packet's yaw/pitch and
 * teleported the player with yaw=-180, flipping the locked look 0 -> -180 (r1/r2 lookStableDiff=180,
 * intermittent vs the harness baseline; r0=0.00). Fix: only adopt packet look for a near-anchor
 * movement (<= STALE_TELEPORT_DISTANCE); far/stale teleport artifacts snap using the server's
 * current (anchor) look. Mouse-look while walking near the anchor keeps working (small moves still
 * adopt packet yaw/pitch; look-only packets pass vanilla).
 */
class RelockStaleLookPolicyTest {
    private static final Path GUARD = Path.of(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeLoginGuard.java");
    private static final Path EVENTS = Path.of(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeEvents.java");

    private static String read(Path p) throws Exception {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static String freezeBody() throws Exception {
        String src = read(GUARD);
        int i = src.indexOf("public static boolean freezeVoidMovement(");
        assertTrue(i >= 0, "freezeVoidMovement missing");
        int e = src.indexOf("\n    public static ", i + 20);
        if (e < 0) e = src.length();
        return src.substring(i, e);
    }

    @Test
    void nearAnchorMovementKeepsPacketLook() {
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(0.0), "no displacement: keep packet look");
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(0.3), "one-tick W nudge adopts its look");
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(3.0), "small movement adopts its look");
        assertTrue(MoveGuardPolicy.shouldAdoptPacketLook(MoveGuardPolicy.STALE_TELEPORT_DISTANCE),
                "distance at the threshold is still plausible");
    }

    @Test
    void farStaleRespawnPacketDoesNotAdoptItsRotation() {
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(65.0), "far movement is suspicious");
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(500000.0), "stale respawn/spawn PosRot is far from anchor");
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(Double.NaN), "NaN must fail closed");
        assertFalse(MoveGuardPolicy.shouldAdoptPacketLook(Double.POSITIVE_INFINITY), "Infinity must fail closed");
    }

    @Test
    void freezeVoidMovementChoosesLookByMovedDistanceBeforeTeleport() throws Exception {
        String b = freezeBody();
        int moved = b.indexOf("IsolationPolicy.movedBeyond(");
        int dist = b.indexOf("double movedDistance = Math.sqrt(");
        int decide = b.indexOf("MoveGuardPolicy.shouldAdoptPacketLook(movedDistance)");
        int teleport = b.indexOf("player.connection.teleport(a[0], a[1], a[2], yaw, pitch)");
        assertTrue(moved >= 0 && dist > moved, "distance computed after movedBeyond gate");
        assertTrue(decide > dist, "policy decision after distance");
        assertTrue(teleport > decide, "teleport uses the chosen yaw/pitch after decision");
        assertTrue(b.contains("adoptPacketLook ? packet.getYRot(player.getYRot()) : player.getYRot()"),
                "near anchor: packet yaw; far stale: server current yaw");
        assertTrue(b.contains("adoptPacketLook ? packet.getXRot(player.getXRot()) : player.getXRot()"),
                "near anchor: packet pitch; far stale: server current pitch");
        assertEquals(1, count(b, "packet.getYRot(player.getYRot())"), "packet yaw must never be used unconditionally");
        assertEquals(1, count(b, "packet.getXRot(player.getXRot())"), "packet pitch must never be used unconditionally");
        assertTrue(b.contains("!MoveGuardPolicy.shouldCancelAndSnap(true, moved)"), "task-197 moved gate preserved");
        assertTrue(b.contains("server.isSameThread()"), "threading fix (server.execute off netty thread) preserved");
    }

    @Test
    void perTickEnforcementStillPreservesCurrentLookInVoid() throws Exception {
        String src = read(EVENTS);
        int i = src.indexOf("private static void enforceLock(");
        assertTrue(i >= 0);
        String body = src.substring(i, Math.min(src.length(), i + 2200));
        assertTrue(body.contains("float yaw = frozenVoid ? p.getYRot() : (float) a[3];"),
                "frozen void enforcement keeps current look (does not reset to anchorYaw)");
        assertTrue(body.contains("float pitch = frozenVoid ? p.getXRot() : (float) a[4];"));
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }
}