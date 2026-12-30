package io.github.codfish789.unilogin.fabric;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.Box;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Server tick loop hook (registered as a vanilla {@link net.minecraft.util.Tickable} from the
 * MinecraftServer mixin). Drives the AuthManager tick (countdown/actionbar/attempts, no-client
 * grace fallback), drains main-thread tasks queued by Netty callbacks, propagates late
 * ClientSettings locale changes and enforces the lockdown anchor every tick (position pull-back
 * without throttling, zero velocity/fall, grounded, look preserved).
 */
public final class UniLoginTicker {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static volatile long lastMobClearLogAt;

    private UniLoginTicker() {
    }

    public static void tick(MinecraftServer server) {
        FabricBridge.drainMainQueue();
        AuthManager rm = UniLoginFabric.runtime();
        if (rm == null) {
            return;
        }
        try {
            rm.tick();
        } catch (Throwable t) {
            LOG.error("UniLogin tick failed: {}", t.getClass().getSimpleName());
        }
        if (server == null) {
            return;
        }
        try {
            for (ServerPlayerEntity p : server.getPlayerManager().getPlayers()) {
                if (p == null) {
                    continue;
                }
                try {
                    String lang = playerLanguage(p);
                    if (lang != null) {
                        rm.onLocaleUpdate(p.getUuid(), lang);
                    }
                    if (rm.isLocked(p.getUuid())) {
                        enforceLock(p, rm);
                    }
                } catch (Throwable t) {
                    LOG.error("UniLogin player tick guard failed: {}", t.getClass().getSimpleName());
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin tick player scan failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Reads the negotiated locale from the ServerPlayerEntity's String field (language). */
    private static String playerLanguage(ServerPlayerEntity p) {
        try {
            for (Field f : ServerPlayerEntity.class.getDeclaredFields()) {
                if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    Object v = f.get(p);
                    if (v instanceof String) {
                        return (String) v;
                    }
                }
            }
        } catch (Throwable ignored) {
            // field layout differs: ClientSettings packets still update the locale
        }
        return null;
    }

    /**
     * 2b2t-style lockdown: every tick a locked player is pulled back to the stored anchor
     * (epsilon far below one movement packet, so no throttling); velocity/fall are zeroed and the
     * player kept grounded. The current look direction is preserved (look-only is allowed).
     */
    private static void enforceLock(ServerPlayerEntity p, AuthManager rm) {
        double[] a = rm.anchor(p.getUuid());
        if (a != null) {
            String dim = rm.anchorDimension(p.getUuid());
            String cur = FabricBridge.dimensionOf(p);
            boolean wrongDim = dim != null && cur != null && !dim.equals(cur);
            double dx = p.x - a[0];
            double dy = p.y - a[1];
            double dz = p.z - a[2];
            if (wrongDim || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 1.0E-4) {
                try {
                    if (p.networkHandler != null) {
                        p.networkHandler.requestTeleport(a[0], a[1], a[2], p.yaw, p.pitch);
                    }
                } catch (Throwable ignored) {
                    // best effort; next tick retries
                }
            }
        }
        p.velocityX = 0.0D;
        p.velocityY = 0.0D;
        p.velocityZ = 0.0D;
        p.fallDistance = 0.0F;
        p.onGround = true;
        // NOTE (task-158): no unconditional heal here. It would resurrect a /kill'ed locked player
        // (health 0 -> 20) and the vanilla PERFORM_RESPAWN request would then be ignored because
        // health > 0. Damage immunity is enforced by the ServerPlayerEntity.damage Mixin instead;
        // out-of-world damage (/kill) stays allowed so death -> respawn -> onRespawn works.
        try {
            p.velocityModified = true;
        } catch (Throwable ignored) {
            // field unavailable in this build: server position is authoritative anyway
        }
        if (rm.config().protection.mobTargetImmunity) {
            clearNearbyMobTargets(p);
        }
    }

    /**
     * 1.13.2-Fabric has no Forge LivingSetAttackTargetEvent; instead of cancelling (which was not
     * even cancelable on Forge 1.13.2) the tick loop clears the attack/revenge target of every
     * mob within 24 blocks that is targeting a locked player, so a locked player is not chased,
     * damaged or killed while waiting to authenticate. Authenticated players are unaffected.
     */
    private static void clearNearbyMobTargets(ServerPlayerEntity p) {
        try {
            Box box = new Box(p.x - 24.0D, p.y - 24.0D, p.z - 24.0D,
                    p.x + 24.0D, p.y + 24.0D, p.z + 24.0D);
            List<MobEntity> mobs = p.world.getEntitiesInBox(MobEntity.class, box);
            for (MobEntity mob : mobs) {
                if (mob == null || (Object) mob == (Object) p) {
                    continue;
                }
                boolean changed = false;
                LivingEntity target = mob.getTarget();
                if (target == p) {
                    mob.setTarget(null);
                    changed = true;
                }
                if (mob.getAttacker() == p) {
                    mob.setAttacker(null);
                    changed = true;
                }
                // Clear any other LivingEntity/PlayerEntity reference fields pointing at the locked
                // player (attacking, attackingPlayer, ...) via type-based reflection so this also
                // works in the intermediary-remapped production jar.
                if (clearLivingRefs(mob, p)) {
                    changed = true;
                }
                if (changed) {
                    long now = System.currentTimeMillis();
                    if (now - lastMobClearLogAt > 2000L) {
                        lastMobClearLogAt = now;
                        LOG.info("UniLogin cleared attack target of {} (locked player {}) - Fabric tick enforcement",
                                mob.getName().getString(), p.getGameProfile().getName());
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin mob target clear failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Nulls every LivingEntity/PlayerEntity-typed field of the mob that references the locked player. */
    private static boolean clearLivingRefs(LivingEntity mob, ServerPlayerEntity p) {
        boolean changed = false;
        for (Class<?> c = mob.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                if (!LivingEntity.class.isAssignableFrom(f.getType())) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    if (f.get(mob) == p) {
                        f.set(mob, null);
                        changed = true;
                    }
                } catch (Throwable ignored) {
                    // final or inaccessible field: skip
                }
            }
        }
        return changed;
    }
}
