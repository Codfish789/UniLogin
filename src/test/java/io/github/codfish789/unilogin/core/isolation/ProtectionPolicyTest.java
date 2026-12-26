package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * task-158 P1 policy: locked players are immune to every damage source except out-of-world
 * (vanilla /kill stays possible for respawn handling); hostile mobs are blocked from targeting a
 * locked player. After auth / for exempt sessions the rules are inactive.
 */
class ProtectionPolicyTest {
    @Test
    void lockedPlayersAreImmuneToAllNonOutOfWorldDamage() {
        assertTrue(ProtectionPolicy.cancelsDamage(true, false), "locked + zombie/arrow/fire/fall => cancelled");
        assertTrue(ProtectionPolicy.cancelsDamage(true, false));
    }

    @Test
    void outOfWorldDamageStillKillsLockedPlayerForRespawnHandling() {
        assertFalse(ProtectionPolicy.cancelsDamage(true, true), "OUT_OF_WORLD (/kill) stays allowed");
    }

    @Test
    void authenticatedPlayersTakeNormalDamage() {
        assertFalse(ProtectionPolicy.cancelsDamage(false, false), "authenticated => vanilla damage");
        assertFalse(ProtectionPolicy.cancelsDamage(false, true));
    }

    @Test
    void mobsCannotTargetLockedPlayers() {
        assertTrue(ProtectionPolicy.blocksMobTarget(true, true), "locked player target => blocked");
        assertFalse(ProtectionPolicy.blocksMobTarget(false, true), "authenticated player => normal targeting");
        assertFalse(ProtectionPolicy.blocksMobTarget(true, false), "non-player targets unaffected");
    }
}
