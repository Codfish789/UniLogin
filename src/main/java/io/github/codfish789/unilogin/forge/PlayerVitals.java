package io.github.codfish789.unilogin.forge;

import io.github.codfish789.unilogin.core.runtime.LockedVitals;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** One server player and its pre-authentication snapshot, never shared between connections. */
final class PlayerVitals extends LockedVitals {
    private final ServerPlayer player;
    private int food;
    private float saturation;
    private float exhaustion;
    private MobEffectInstance blindness;

    PlayerVitals(ServerPlayer player) {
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
        food = player.getFoodData().getFoodLevel();
        saturation = player.getFoodData().getSaturationLevel();
        exhaustion = player.getFoodData().getExhaustionLevel();
    }

    @Override
    protected void restoreFood() {
        player.getFoodData().setFoodLevel(food);
        player.getFoodData().setSaturation(saturation);
        player.getFoodData().setExhaustion(exhaustion);
    }

    @Override
    protected void blindness(boolean enabled) {
        if (!enabled && blindness == null) {
            return;
        }
        MobEffectInstance active = player.getEffect(MobEffects.BLINDNESS);
        if (active != null && (active != blindness || active.getAmplifier() != 0
                || !active.isAmbient() || active.getDuration() > 60)) {
            blindness = null; // Do not replace or remove a pre-existing or stronger external effect.
            return;
        }
        if (!enabled) {
            if (active != null) {
                player.removeEffect(MobEffects.BLINDNESS);
            }
            blindness = null;
        } else if (active == null || active.getDuration() <= 20) {
            MobEffectInstance next = new MobEffectInstance(MobEffects.BLINDNESS, 60, 0, true, false, false);
            player.addEffect(next);
            blindness = active == null ? next : active;
        }
    }
}
