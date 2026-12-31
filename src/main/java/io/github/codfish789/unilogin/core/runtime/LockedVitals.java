package io.github.codfish789.unilogin.core.runtime;

import io.github.codfish789.unilogin.core.config.Config;

/** Main-thread snapshot for one locked player entity. Replaced on respawn and on each relock. */
public abstract class LockedVitals {
    private boolean damageLocked;
    private boolean hungerLocked;
    private boolean oxygenLocked;
    private float health;
    private int air;
    private int fire;

    public final void enforce(Config.Protection protection) {
        // Snapshot each setting when it becomes active, including after a configuration reload.
        float current = getHealth();
        if (current <= 0.0F) {
            return; // Never resurrect a player, even while waiting for the respawn callback.
        }
        if (!damageLocked && !hungerLocked) {
            health = current;
        }
        if (!protection.damageImmunity) {
            health = Math.min(current, health);
        }
        if ((protection.damageImmunity || protection.hungerLock) && current != health) {
            // Frozen food must not provide free regeneration when damage is allowed.
            setHealth(health);
        }
        if (protection.damageImmunity) {
            if (!damageLocked) {
                fire = getFireTicks();
            } else if (getFireTicks() != fire) {
                setFireTicks(fire);
            }
        }
        if (protection.oxygenLock) {
            if (!oxygenLocked) {
                air = getAirSupply();
            } else if (getAirSupply() != air) {
                setAirSupply(air);
            }
        }
        if (protection.hungerLock) {
            if (!hungerLocked) {
                captureFood();
            } else {
                restoreFood();
            }
        }
        damageLocked = protection.damageImmunity;
        hungerLocked = protection.hungerLock;
        oxygenLocked = protection.oxygenLock;
        blindness(protection.blindness != null && protection.blindness.enabled);
    }

    public final void release() {
        blindness(false);
    }

    protected abstract float getHealth();
    protected abstract void setHealth(float value);
    protected abstract int getFireTicks();
    protected abstract void setFireTicks(int value);
    protected abstract int getAirSupply();
    protected abstract void setAirSupply(int value);
    protected abstract void captureFood();
    protected abstract void restoreFood();
    protected abstract void blindness(boolean enabled);
}
