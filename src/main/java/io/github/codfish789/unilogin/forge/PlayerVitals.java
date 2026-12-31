package io.github.codfish789.unilogin.forge;

import io.github.codfish789.unilogin.core.runtime.LockedVitals;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.PotionEffect;
import net.minecraft.init.MobEffects;

/** One server player and its pre-authentication snapshot, never shared between connections. */
final class PlayerVitals extends LockedVitals {
    private final EntityPlayerMP player;
    private final NBTTagCompound food = new NBTTagCompound();
    private final NBTTagCompound current = new NBTTagCompound();
    private PotionEffect blindness;

    // 1.13.2 only exposes setFire(seconds), which cannot preserve the exact tick count.
    private static final java.lang.reflect.Field FIRE = fireField();

    private static java.lang.reflect.Field fireField() {
        for (String name : new String[]{"fire", "field_190534_ay"}) {
            try {
                java.lang.reflect.Field field = net.minecraft.entity.Entity.class.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Try the production SRG name.
            }
        }
        return null;
    }

    PlayerVitals(EntityPlayerMP player) {
        this.player = player;
    }

    @Override protected float getHealth() { return player.getHealth(); }
    @Override protected void setHealth(float value) { player.setHealth(Math.min(value, player.getMaxHealth())); }
    @Override protected int getAirSupply() { return player.getAir(); }
    @Override protected void setAirSupply(int value) { player.setAir(value); }

    @Override
    protected int getFireTicks() {
        try {
            return FIRE == null ? 0 : FIRE.getInt(player);
        } catch (IllegalAccessException ignored) {
            return 0;
        }
    }

    @Override
    protected void setFireTicks(int value) {
        try {
            if (FIRE != null) {
                FIRE.setInt(player, value);
            }
        } catch (IllegalAccessException ignored) {
            // Leave the current timer alone if access is unavailable.
        }
    }

    @Override
    protected void captureFood() {
        player.getFoodStats().write(food);
    }

    @Override
    protected void restoreFood() {
        // The vanilla food tag includes saturation and exhaustion even on dedicated servers
        // without setters. Let the regeneration/starvation timer advance at its normal rate.
        player.getFoodStats().write(current);
        food.putInt("foodTickTimer", current.getInt("foodTickTimer"));
        player.getFoodStats().read(food);
    }

    @Override
    protected void blindness(boolean enabled) {
        if (!enabled && blindness == null) {
            return;
        }
        PotionEffect active = player.getActivePotionEffect(MobEffects.BLINDNESS);
        if (active != null && (active != blindness || active.getAmplifier() != 0
                || !active.isAmbient() || active.getDuration() > 60)) {
            blindness = null; // Do not replace or remove a pre-existing or stronger external effect.
            return;
        }
        if (!enabled) {
            if (active != null) {
                player.removePotionEffect(MobEffects.BLINDNESS);
            }
            blindness = null;
        } else if (active == null || active.getDuration() <= 20) {
            PotionEffect next = new PotionEffect(MobEffects.BLINDNESS, 60, 0, true, false, false);
            player.addPotionEffect(next);
            blindness = active == null ? next : active;
        }
    }
}
