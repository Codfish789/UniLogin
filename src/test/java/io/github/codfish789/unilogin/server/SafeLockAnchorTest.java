package io.github.codfish789.unilogin.server;

import org.junit.Test;

import java.util.function.IntPredicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * task-131: pure unit tests for the safe ground scan used when capturing the lock anchor
 * (first enforceProtection tick after join, /logout relock, respawn). Zombie knockback can
 * leave the player airborne at /logout; anchoring at posY in mid-air made the client keep
 * reporting onGround=false while the server forced onGround=true -> vanilla
 * "floating too long" kick (~8s). The scan returns the highest solid block top below the
 * player's feet with two passable blocks above it (anchorY = groundY + 1.0).
 */
public class SafeLockAnchorTest {

    private static int scan(int startY, boolean[] ground, boolean[] open) {
        IntPredicate g = y -> y >= 0 && y < ground.length && ground[y];
        IntPredicate o = y -> y >= 0 && y < open.length && open[y];
        return UniLoginRuntime.findSafeGroundY(startY, 0, g, o);
    }

    private static boolean[] allOpen() {
        boolean[] open = new boolean[300];
        for (int i = 0; i < open.length; i++) {
            open[i] = true;
        }
        return open;
    }

    @Test
    public void standingOnFlatGroundKeepsTheSameY() {
        boolean[] ground = new boolean[300];
        ground[3] = true; // flat ground top at y=4.0
        boolean[] open = allOpen();
        // Player standing at posY=4.0: start=floor(4.0)=4 -> ground y=3 -> anchor 3+1=4.0.
        assertEquals(3, scan(4, ground, open));
        assertEquals(4.0D, scan(4, ground, open) + 1.0D, 0.0D);
    }

    @Test
    public void airborneKnockbackSnapsToHighestSafeGroundBelow() {
        boolean[] ground = new boolean[300];
        ground[3] = true;
        boolean[] open = allOpen();
        // Knockback at posY=7.6 (start=7): ground y=3 is the highest safe column -> anchorY=4.0.
        assertEquals(3, scan(7, ground, open));
        assertEquals(4.0D, scan(7, ground, open) + 1.0D, 0.0D);
        // If a solid platform exists at y=7 above the base ground, land on it (anchorY=8.0).
        boolean[] platform = new boolean[300];
        platform[3] = true;
        platform[7] = true;
        assertEquals(7, scan(12, platform, allOpen()));
        assertEquals(8.0D, scan(12, platform, allOpen()) + 1.0D, 0.0D);
        // A player inside a solid block is lifted on top of it when the room above is clear.
        boolean[] inside = new boolean[300];
        inside[5] = true;
        assertEquals(5, scan(5, inside, allOpen()));
    }

    @Test
    public void lowCeilingOrNoGroundFallsBackToMinimum() {
        boolean[] ground = new boolean[300];
        ground[3] = true;
        // One passable block above the ground only (ceiling at y=5): not enough room for the
        // 1.8-high player box (needs open y+1 and y+2) -> no safe column -> old posY fallback.
        boolean[] open = allOpen();
        open[4] = true;
        open[5] = false;
        assertEquals(Integer.MIN_VALUE, scan(8, ground, open));
        // Ceiling directly above the ground.
        boolean[] open2 = allOpen();
        open2[4] = false;
        assertEquals(Integer.MIN_VALUE, scan(8, ground, open2));
        // Void / no ground at all.
        assertEquals(Integer.MIN_VALUE, scan(200, new boolean[300], allOpen()));
    }

    @Test
    public void scanRangeBoundariesAndStartClamp() {
        boolean[] ground = new boolean[300];
        ground[253] = true;
        boolean[] open = allOpen();
        // startY is clamped to 255; open(254)/open(255) are true -> ground 253 accepted.
        assertEquals(253, scan(300, ground, open));
        // startY below the minimum / negative start -> no scan.
        assertEquals(Integer.MIN_VALUE, UniLoginRuntime.findSafeGroundY(-1, 0,
                y -> true, y -> true));
        assertEquals(Integer.MIN_VALUE, UniLoginRuntime.findSafeGroundY(3, 5,
                y -> true, y -> true));
        // A ground block above the player's start is never considered (only downward scan).
        boolean[] above = new boolean[300];
        above[10] = true;
        assertEquals(Integer.MIN_VALUE, scan(5, above, allOpen()));
        assertTrue(scan(5, above, allOpen()) < 0);
    }
}
