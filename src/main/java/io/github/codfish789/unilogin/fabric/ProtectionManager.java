package io.github.codfish789.unilogin.fabric;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

/**
 * Unauthenticated-player protection ("lock") enforcement. Packet-level interception lives in the
 * server mixin and Fabric interaction callbacks; this class owns the per-session anchor, per-tick
 * enforcement (position pull-back, velocity/fall/fire/hunger/oxygen reset, container close) and
 * damage immunity.
 */
public final class ProtectionManager {
    private ProtectionManager() {
    }

    public static void onLock(AuthSession s, ServerPlayerEntity player) {
        if (s.anchored) {
            return;
        }
        s.anchored = true;
        s.anchorDimension = player.getWorld().getRegistryKey().getValue().toString();
        s.anchorX = player.getX();
        s.anchorY = player.getY();
        s.anchorZ = player.getZ();
        s.anchorYaw = player.getYaw();
        s.anchorPitch = player.getPitch();
        s.savedAllowFlying = player.getAbilities().allowFlying;
        s.savedFlying = player.getAbilities().flying;
        player.getAbilities().allowFlying = false;
        player.getAbilities().flying = false;
        try {
            player.sendAbilitiesUpdate();
        } catch (Throwable ignored) {
            // best-effort sync
        }
    }

    /**
     * Re-captures the anchor from the player's current (final) position. Fabric's JOIN event fires
     * before vanilla finishes placing the player, so onJoin's anchor can be stale; onPrepared runs
     * after the join has completed and refreshes it before the Challenge is sent. Does not touch
     * saved ability flags.
     */
    public static void refreshAnchor(AuthSession s, ServerPlayerEntity player) {
        if (!s.anchored || player == null) {
            return;
        }
        s.anchorDimension = player.getWorld().getRegistryKey().getValue().toString();
        s.anchorX = player.getX();
        s.anchorY = player.getY();
        s.anchorZ = player.getZ();
        s.anchorYaw = player.getYaw();
        s.anchorPitch = player.getPitch();
        s.lastCorrectionAt = 0;
    }

    public static void onUnlock(AuthSession s, ServerPlayerEntity player) {
        s.anchored = false;
        player.getAbilities().allowFlying = s.savedAllowFlying;
        player.getAbilities().flying = s.savedFlying && s.savedAllowFlying;
        player.fallDistance = 0f;
        try {
            player.sendAbilitiesUpdate();
        } catch (Throwable ignored) {
            // best-effort sync
        }
    }

    /** /logout: lock again in place, keeping current position as the new anchor (no inventory backup). */
    public static void onRelock(AuthSession s, ServerPlayerEntity player) {
        s.anchored = false;
        onLock(s, player);
    }

    public static boolean isLocked(ServerPlayerEntity player) {
        UniLoginServer server = UniLoginServer.peek();
        return server != null && server.isLockedPlayer(player);
    }

    /** Fabric ALLOW_DAMAGE hook: locked players are immune to all damage sources. */
    public static boolean allowDamage(LivingEntity entity) {
        return !(entity instanceof ServerPlayerEntity sp) || !isLocked(sp);
    }

    /** Per-tick enforcement for every locked session (called from the server tick event). */
    public static void tick(MinecraftServer ms, UniLoginServer server) {
        long now = System.currentTimeMillis();
        for (AuthSession s : server.sessions.values()) {
            if (s.closed || !s.anchored) {
                continue;
            }
            if (s.state != io.github.codfish789.unilogin.api.AuthState.UNAUTHENTICATED
                    && s.state != io.github.codfish789.unilogin.api.AuthState.AUTHENTICATING) {
                continue;
            }
            ServerPlayerEntity p = server.playerOf(s);
            if (p == null) {
                continue;
            }
            try {
                enforce(s, p, now);
            } catch (Throwable t) {
                UniLoginFabric.LOGGER.debug("[UniLogin] protection tick error for {}: {}", s.username, t.getClass().getSimpleName());
            }
        }
    }

    private static void enforce(AuthSession s, ServerPlayerEntity p, long now) {
        String dim = p.getWorld().getRegistryKey().getValue().toString();
        boolean wrongDimension = !dim.equals(s.anchorDimension);
        double dx = p.getX() - s.anchorX;
        double dy = p.getY() - s.anchorY;
        double dz = p.getZ() - s.anchorZ;
        boolean moved = wrongDimension || Math.abs(dx) > 0.05 || Math.abs(dy) > 0.05 || Math.abs(dz) > 0.05;
        if (moved) {
            if (wrongDimension) {
                Identifier id = Identifier.tryParse(s.anchorDimension);
                ServerWorld target = id == null ? null : p.getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD, id));
                if (target != null) {
                    p.teleport(target, s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                } else {
                    p.refreshPositionAndAngles(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                }
            } else if (now - s.lastCorrectionAt >= 250) {
                s.lastCorrectionAt = now;
                p.refreshPositionAndAngles(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                try {
                    p.networkHandler.requestTeleport(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                } catch (Throwable ignored) {
                    // position will be re-synced next tick
                }
            }
        }
        p.setVelocity(0.0, 0.0, 0.0);
        p.fallDistance = 0f;
        p.setOnGround(true);
        if (p.getFireTicks() > 0) {
            p.setFireTicks(0);
        }
        int maxAir = Math.max(300, p.getMaxAir());
        if (p.getAir() < maxAir) {
            p.setAir(maxAir);
        }
        if (p.getHungerManager().getFoodLevel() < 20) {
            p.getHungerManager().setFoodLevel(20);
        }
        if (p.getHungerManager().getSaturationLevel() < 5f) {
            p.getHungerManager().setSaturationLevel(5f);
        }
        // Never keep a non-default container open while locked.
        if (p.currentScreenHandler != null && p.currentScreenHandler != p.playerScreenHandler) {
            try {
                p.closeHandledScreen();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        // Clear any mob target lock-on (damage is also blocked by ALLOW_DAMAGE).
        Entity attacker = p.getAttacker();
        if (attacker != null) {
            p.setAttacker(null);
        }
        if (p.getVehicle() != null) {
            p.stopRiding();
        }
    }
}
