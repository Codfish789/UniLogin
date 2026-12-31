package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.mixin.EntityFireAccessor;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;

/** One server player and its pre-authentication snapshot, never shared between connections. */
final class PlayerVitals extends LockedVitals {
    private final ServerPlayerEntity player;
    private final NbtCompound food = new NbtCompound();
    private final NbtCompound current = new NbtCompound();
    private StatusEffectInstance blindness;

    PlayerVitals(ServerPlayerEntity player) {
        this.player = player;
    }

    @Override protected float getHealth() { return player.getHealth(); }
    @Override protected void setHealth(float value) { player.setHealth(Math.min(value, player.getMaxHealth())); }
    @Override protected int getAirSupply() { return player.getAir(); }
    @Override protected void setAirSupply(int value) { player.setAir(value); }

    @Override protected int getFireTicks() { return ((EntityFireAccessor) player).unilogin$getFireTicks(); }
    @Override protected void setFireTicks(int value) { ((EntityFireAccessor) player).unilogin$setFireTicks(value); }

    @Override
    protected void captureFood() {
        player.getHungerManager().serialize(food);
    }

    @Override
    protected void restoreFood() {
        // The vanilla food tag includes saturation and exhaustion even on dedicated servers
        // without setters. Let the regeneration/starvation timer advance at its normal rate.
        player.getHungerManager().serialize(current);
        food.putInt("foodTickTimer", current.getInt("foodTickTimer"));
        player.getHungerManager().deserialize(food);
    }

    @Override
    protected void blindness(boolean enabled) {
        if (!enabled && blindness == null) {
            return;
        }
        StatusEffectInstance active = player.getEffectInstance(StatusEffects.BLINDNESS);
        if (active != null && (active != blindness || active.getAmplifier() != 0
                || !active.isAmbient() || active.getDuration() > 60)) {
            blindness = null; // Do not replace or remove a pre-existing or stronger external effect.
            return;
        }
        if (!enabled) {
            if (active != null) {
                player.method_13069(StatusEffects.BLINDNESS);
            }
            blindness = null;
        } else if (active == null || active.getDuration() <= 20) {
            StatusEffectInstance next = new StatusEffectInstance(StatusEffects.BLINDNESS, 60, 0, true, false, false);
            player.method_2654(next);
            blindness = active == null ? next : active;
        }
    }
}
