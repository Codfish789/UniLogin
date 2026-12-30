package io.github.codfish789.unilogin.forge;

import io.github.codfish789.unilogin.core.runtime.LockedVitals;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.potion.EffectInstance;
import net.minecraft.potion.Effects;

/** One server player and its pre-authentication snapshot, never shared between connections. */
final class PlayerVitals extends LockedVitals {
    private final ServerPlayerEntity player;
    private final CompoundNBT food = new CompoundNBT();
    private final CompoundNBT current = new CompoundNBT();
    private EffectInstance blindness;

    PlayerVitals(ServerPlayerEntity player) {
        this.player = player;
    }

    @Override protected float getHealth() { return player.getHealth(); }
    @Override protected void setHealth(float value) { player.setHealth(Math.min(value, player.getMaxHealth())); }
    @Override protected int getAirSupply() { return player.getAirSupply(); }
    @Override protected void setAirSupply(int value) { player.setAirSupply(value); }

    @Override protected int getFireTicks() { return player.getRemainingFireTicks(); }
    @Override protected void setFireTicks(int value) { player.setRemainingFireTicks(value); }

    @Override
    protected void captureFood() {
        player.getFoodData().addAdditionalSaveData(food);
    }

    @Override
    protected void restoreFood() {
        // The vanilla food tag includes saturation and exhaustion even on dedicated servers
        // without setters. Let the regeneration/starvation timer advance at its normal rate.
        player.getFoodData().addAdditionalSaveData(current);
        food.putInt("foodTickTimer", current.getInt("foodTickTimer"));
        player.getFoodData().readAdditionalSaveData(food);
    }

    @Override
    protected void blindness(boolean enabled) {
        if (!enabled && blindness == null) {
            return;
        }
        EffectInstance active = player.getEffect(Effects.BLINDNESS);
        if (active != null && (active != blindness || active.getAmplifier() != 0
                || !active.isAmbient() || active.getDuration() > 60)) {
            blindness = null; // Do not replace or remove a pre-existing or stronger external effect.
            return;
        }
        if (!enabled) {
            if (active != null) {
                player.removeEffect(Effects.BLINDNESS);
            }
            blindness = null;
        } else if (active == null || active.getDuration() <= 20) {
            EffectInstance next = new EffectInstance(Effects.BLINDNESS, 60, 0, true, false, false);
            player.addEffect(next);
            blindness = active == null ? next : active;
        }
    }
}
