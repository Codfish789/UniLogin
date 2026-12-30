package io.github.codfish789.unilogin.core.isolation;

/**
 * Locked-player damage/targeting policy (task-158, 1.13.2-Fabric P1 audit fix; the same rules as
 * the 1.13.2-Forge branch where the locked player had damage disabled and mob targets cleared).
 *
 * <p>While a player is locked (unauthenticated Challenge pending, default lockdown):</p>
 * <ul>
 *   <li>every damage source is cancelled — hostile mobs, arrows, fire, fall, drowning, cactus,
 *       starvation, other players, etc.;</li>
 *   <li><b>except</b> out-of-world damage (vanilla {@code /kill} uses
 *       {@code DamageSource.OUT_OF_WORLD}), which stays possible so admin kill → respawn handling
 *       (onRespawn anchor re-capture, death-message hiding) still works;</li>
 *   <li>hostile mobs must not acquire a locked player as their attack target
 *       ({@code MobEntity.setTarget} cancelled; additionally a 24-block tick sweep clears any
 *       target/attacker fields that were set anyway).</li>
 * </ul>
 * After authentication / for exempt sessions the rules are inactive (normal vanilla damage).
 * These pure predicates are unit-tested in {@code ProtectionPolicyTest}; the Fabric mixins and the
 * tick sweep call them.
 */
public final class ProtectionPolicy {
    private ProtectionPolicy() {
    }

    /** Whether damage to a locked player with the given flags must be cancelled. */
    public static boolean cancelsDamage(boolean locked, boolean outOfWorld) {
        return locked && !outOfWorld;
    }

    /** Whether a mob must be prevented from targeting this (locked) player. */
    public static boolean blocksMobTarget(boolean locked, boolean targetIsPlayer) {
        return locked && targetIsPlayer;
    }

    /** Only nearby block corrections may inspect loaded server chunks. */
    public static boolean isWithinResyncReach(double px, double py, double pz, int bx, int by, int bz) {
        double dx = bx + 0.5D - px;
        double dy = by + 0.5D - py;
        double dz = bz + 0.5D - pz;
        return dx * dx + dy * dy + dz * dz <= 16.0D * 16.0D;
    }
}
