package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.Brain;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameMode;
import net.minecraft.world.Heightmap;

/**
 * Unauthenticated-player protection ("lock") enforcement. Packet-level interception lives in the
 * server mixin and Fabric interaction callbacks; this class owns the per-session anchor, per-tick
 * enforcement (position pull-back, velocity/fall/fire/hunger/oxygen reset, container close) and
 * damage immunity.
 */
public final class ProtectionManager {
    private ProtectionManager() {
    }

    public static boolean damageImmunityEnabled() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv == null || srv.config == null || srv.config.protection.damageImmunity;
    }

    public static boolean hungerLockEnabled() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv == null || srv.config == null || srv.config.protection.hungerLock;
    }

    public static boolean oxygenLockEnabled() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv == null || srv.config == null || srv.config.protection.oxygenLock;
    }

    public static boolean mobTargetImmunityEnabled() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv == null || srv.config == null || srv.config.protection.mobTargetImmunity;
    }

    public static boolean blindnessEnabled() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv != null && srv.config != null && srv.config.protection.blindnessEnabled;
    }

    private static void snapshotVitals(AuthSession s, ServerPlayerEntity player) {
        if (s == null || player == null || s.vitalSnapshotSaved) {
            return;
        }
        s.savedHealth = player.getHealth();
        s.savedFoodLevel = player.getHungerManager().getFoodLevel();
        s.savedSaturation = player.getHungerManager().getSaturationLevel();
        s.savedAir = player.getAir();
        s.savedFireTicks = Math.max(0, player.getFireTicks());
        s.vitalSnapshotSaved = true;
    }

    private static void applyBlindness(AuthSession s, ServerPlayerEntity player) {
        if (s == null || player == null) {
            return;
        }
        try {
            if (!player.hasStatusEffect(StatusEffects.BLINDNESS)) {
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 20 * 5, 0, false, false, false));
                s.blindnessApplied = true;
            }
        } catch (Throwable ignored) {
            // best-effort status effect
        }
    }

    private static void clearBlindness(AuthSession s, ServerPlayerEntity player) {
        if (s == null || !s.blindnessApplied) {
            return;
        }
        s.blindnessApplied = false;
        if (player != null) {
            try {
                player.removeStatusEffect(StatusEffects.BLINDNESS);
            } catch (Throwable ignored) {
                // best-effort status effect cleanup
            }
        }
    }

    public static void onLock(AuthSession s, ServerPlayerEntity player) {
        if (s.anchored) {
            return;
        }
        s.anchored = true;
        s.anchorDimension = player.getEntityWorld().getRegistryKey().getValue().toString();
        s.anchorX = player.getX();
        s.anchorY = player.getY();
        s.anchorZ = player.getZ();
        s.anchorYaw = player.getYaw();
        s.anchorPitch = player.getPitch();
        s.savedAllowFlying = player.getAbilities().allowFlying;
        s.savedFlying = player.getAbilities().flying;
        snapshotVitals(s, player);
        player.getAbilities().allowFlying = false;
        player.getAbilities().flying = false;
        try {
            player.sendAbilitiesUpdate();
        } catch (Throwable ignored) {
            // best-effort sync
        }
        if (blindnessEnabled()) {
            applyBlindness(s, player);
        }
        clearMobTargetsForLocked(player);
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
        // task-43: stale void playerdata (crash / forced disconnect): return to the overworld safe
        // spawn + default gamemode first; then continue with the normal flow (which may re-enter void).
        String curDim = player.getEntityWorld().getRegistryKey().getValue().toString();
        boolean joinedInVoid = IsolationPolicy.isVoidDimension(curDim);
        if (joinedInVoid) {
            rescueFromVoid(s, player);
            curDim = player.getEntityWorld().getRegistryKey().getValue().toString();
            joinedInVoid = IsolationPolicy.isVoidDimension(curDim);
        }
        // task-43: void isolation mode (default lockdown keeps the normal anchor below).
        if (!joinedInVoid && voidIsolationEffective()) {
            if (enterVoidIsolation(s, player, true)) {
                return;
            }
            // void dimension unavailable -> fall through to the lockdown anchor (enter warned once)
        }
        s.anchorDimension = player.getEntityWorld().getRegistryKey().getValue().toString();
        s.anchorX = player.getX();
        s.anchorY = player.getY();
        s.anchorZ = player.getZ();
        s.anchorYaw = player.getYaw();
        s.anchorPitch = player.getPitch();
        s.lastCorrectionAt = 0;
    }

    public static void onUnlock(AuthSession s, ServerPlayerEntity player) {
        // task-43: leave the void before restoring the normal lock/unlock state (restores gamemode + position).
        restoreFromVoid(s, player);
        clearBlindness(s, player);
        s.vitalSnapshotSaved = false;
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
        if (s.isolationVoidActive) {
            restoreFromVoid(s, player);
        }
        s.vitalSnapshotSaved = false;
        s.anchored = false;
        onLock(s, player);
        // task-43: in void isolation mode a fresh /logout episode saves the current main-world point
        // as the new return anchor, switches to spectator and moves to the per-player void spot.
        if (voidIsolationEffective()) {
            enterVoidIsolation(s, player, true);
        }
    }

    // ------------------------------------------------------------------ task-43 void isolation

    private static final String VOID_DIM = IsolationPolicy.VOID_DIMENSION;
    private static final String OVERWORLD_DIM = IsolationPolicy.OVERWORLD_DIMENSION;

    private static boolean voidIsolationEffective() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv != null && srv.isVoidIsolationEnabled();
    }

    private static ServerWorld voidWorld(ServerPlayerEntity player) {
        if (player == null || serverOf(player) == null) {
            return null;
        }
        Identifier id = Identifier.tryParse(VOID_DIM);
        return id == null ? null : serverOf(player).getWorld(RegistryKey.of(RegistryKeys.WORLD, id));
    }

    /** 1.21.11: ServerPlayerEntity no longer exposes getServer(); resolve it through its world. */
    private static MinecraftServer serverOf(ServerPlayerEntity player) {
        return player == null ? null : player.getEntityWorld().getServer();
    }

    private static void resetSavedAbilities(AuthSession s, ServerPlayerEntity player) {
        s.savedAllowFlying = player.getAbilities().allowFlying;
        s.savedFlying = player.getAbilities().flying;
    }

    private static double[] overworldSpawnSpot(ServerPlayerEntity player) {
        if (player == null || serverOf(player) == null) {
            return null;
        }
        ServerWorld ow = serverOf(player).getOverworld();
        if (ow == null) {
            return null;
        }
        BlockPos sp = ow.getSpawnPoint().getPos();
        int y = ow.getTopY(Heightmap.Type.MOTION_BLOCKING, sp.getX(), sp.getZ());
        if (y <= ow.getBottomY()) {
            y = sp.getY();
        }
        return new double[]{sp.getX() + 0.5, y, sp.getZ() + 0.5};
    }

    private static GameMode defaultNonSpectatorGameMode(ServerPlayerEntity player) {
        GameMode def = player == null || serverOf(player) == null
                ? null : serverOf(player).getDefaultGameMode();
        return def == null || def == GameMode.SPECTATOR ? GameMode.SURVIVAL : def;
    }

    /**
     * Rescue a player whose saved playerdata left them in {@code unilogin:void} (crash, forced
     * kill, network partition before a restore could run): overworld safe spawn + default
     * non-spectator gamemode; the return anchor is filled with that safe spawn so a later
     * authentication in void mode still returns to a real world.
     */
    private static boolean rescueFromVoid(AuthSession s, ServerPlayerEntity player) {
        try {
            double[] spot = overworldSpawnSpot(player);
            ServerWorld ow = serverOf(player) == null ? null : serverOf(player).getOverworld();
            if (spot == null || ow == null) {
                return false;
            }
            GameMode gm = defaultNonSpectatorGameMode(player);
            player.changeGameMode(gm);
            player.teleport(ow, spot[0], spot[1], spot[2], java.util.Set.of(), 0f, 0f, true);
            player.setVelocity(0.0, 0.0, 0.0);
            player.fallDistance = 0f;
            player.setOnGround(true);
            s.isolationReturnDim = OVERWORLD_DIM;
            s.isolationReturnX = spot[0];
            s.isolationReturnY = spot[1];
            s.isolationReturnZ = spot[2];
            s.isolationReturnYaw = 0f;
            s.isolationReturnPitch = 0f;
            s.isolationReturnGameMode = gm;
            resetSavedAbilities(s, player);
            UniLoginFabric.LOGGER.info("[UniLogin] void isolation: rescued {} from stale void playerdata to overworld spawn ({},{},{}) gamemode={}",
                    s.username, spot[0], spot[1], spot[2], gm);
            return true;
        } catch (Throwable t) {
            UniLoginFabric.LOGGER.warn("[UniLogin] void isolation: stale void rescue failed for {}: {}",
                    s.username, t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Moves a locked player into the empty void dimension as a spectator at their deterministic
     * per-UUID spot. With {@code saveCurrent} the current dimension/position/gamemode becomes the
     * return anchor. The protection anchor is switched to the void spot (tick enforcement then
     * keeps the player there and never pulls them back to the overworld while unauthenticated).
     */
    private static boolean enterVoidIsolation(AuthSession s, ServerPlayerEntity player, boolean saveCurrent) {
        ServerWorld vw = voidWorld(player);
        if (vw == null) {
            // task-76: mark failed so the pre-void outbound filter stops and lockdown can work.
            s.isolationVoidFailed = true;
            UniLoginServer srv = UniLoginServer.peek();
            if (srv != null) {
                srv.warnOnce("void-dimension-missing", "protocol.isolationMode=void but dimension "
                        + VOID_DIM + " is not loaded; falling back to lockdown");
            }
            return false;
        }
        GameMode previousGameMode = player.interactionManager.getGameMode();
        try {
            if (saveCurrent) {
                String dim = player.getEntityWorld().getRegistryKey().getValue().toString();
                if (IsolationPolicy.isVoidDimension(dim)) {
                    // Never save the void as a return point; fall back to the overworld safe spawn.
                    if (!rescueFromVoid(s, player)) {
                        s.isolationReturnDim = OVERWORLD_DIM;
                        s.isolationReturnX = 0.5;
                        s.isolationReturnY = 100.0;
                        s.isolationReturnZ = 0.5;
                        s.isolationReturnYaw = 0f;
                        s.isolationReturnPitch = 0f;
                        s.isolationReturnGameMode = defaultNonSpectatorGameMode(player);
                    }
                } else {
                    s.isolationReturnDim = dim;
                    s.isolationReturnX = player.getX();
                    s.isolationReturnY = player.getY();
                    s.isolationReturnZ = player.getZ();
                    s.isolationReturnYaw = player.getYaw();
                    s.isolationReturnPitch = player.getPitch();
                    s.isolationReturnGameMode = player.interactionManager.getGameMode();
                }
            }
            IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(s.playerId);
            // task-76: flip the isolation flag/anchor BEFORE changeGameMode+teleport so the
            // pre-void outbound filter lets the Respawn/PositionLook/void-chunk packets through.
            s.isolationVoidFailed = false;
            s.isolationVoidActive = true;
            s.anchorDimension = VOID_DIM;
            s.anchorX = spot.x();
            s.anchorY = spot.y();
            s.anchorZ = spot.z();
            s.anchorYaw = 0f;
            s.anchorPitch = 0f;
            s.lastCorrectionAt = 0;
            player.changeGameMode(GameMode.SPECTATOR);
            player.teleport(vw, spot.x(), spot.y(), spot.z(), java.util.Set.of(), 0f, 0f, true);
            player.setVelocity(0.0, 0.0, 0.0);
            player.fallDistance = 0f;
            UniLoginFabric.LOGGER.info("[UniLogin] void isolation: {} -> {} at ({},{},{}) [return {} ({},{},{}) gamemode={}]",
                    s.username, VOID_DIM, spot.x(), spot.y(), spot.z(), s.isolationReturnDim,
                    s.isolationReturnX, s.isolationReturnY, s.isolationReturnZ, s.isolationReturnGameMode);
            return true;
        } catch (Throwable t) {
            UniLoginFabric.LOGGER.warn("[UniLogin] void isolation: enter failed for {}: {}", s.username,
                    t.getClass().getSimpleName());
            s.isolationVoidActive = false;
            s.isolationVoidFailed = true;
            try {
                player.changeGameMode(previousGameMode == null || previousGameMode == GameMode.SPECTATOR
                        ? defaultNonSpectatorGameMode(player) : previousGameMode);
            } catch (Throwable ignored) {
                // best-effort restore; lockdown anchor follows
            }
            return false;
        }
    }

    /**
     * Restores the original gamemode + position from the void and clears the void flag. Safe to
     * call repeatedly and before the player data is saved (kick/timeout/disconnect/auth success).
     * Missing/invalid return dimension falls back to the overworld spawn; the void is never a
     * valid return target. Keeps the protection anchor on the returned spot so an intervening
     * protection tick cannot pull the player back before the lock is released.
     */
    public static boolean restoreFromVoid(AuthSession s, ServerPlayerEntity player) {
        if (s == null || !s.isolationVoidActive || player == null) {
            return false;
        }
        // HARDENING §2.1 defense-in-depth (1.21.1-Fabric crash): never mutate world/gamemode state off the
        // server thread. Fabric DISCONNECT is hopped to the server thread in UniLoginServer.onDisconnect;
        // any remaining off-thread caller is refused here (callers already defer/schedule).
        MinecraftServer srv = serverOf(player);
        if (srv != null && !srv.isOnThread()) {
            return false;
        }
        // Serialize concurrent restore attempts: the first caller takes the session; a second concurrent
        // call blocks on the session monitor, then sees isolationVoidActive == false and becomes a no-op
        // (the player can never be teleported twice).
        synchronized (s) {
            if (!s.isolationVoidActive) {
                return false;
            }
            return restoreFromVoidLocked(s, player);
        }
    }

    private static boolean restoreFromVoidLocked(AuthSession s, ServerPlayerEntity player) {
        try {
            String dim = IsolationPolicy.returnDimension(s.isolationReturnDim);
            Identifier id = Identifier.tryParse(dim);
            var key = RegistryKey.of(RegistryKeys.WORLD, id);
            ServerWorld back = serverOf(player) == null ? null : serverOf(player).getWorld(key);
            double x = s.isolationReturnX;
            double y = s.isolationReturnY;
            double z = s.isolationReturnZ;
            float yaw = s.isolationReturnYaw;
            float pitch = s.isolationReturnPitch;
            if (back == null) {
                back = serverOf(player) == null ? null : serverOf(player).getOverworld();
                double[] spot = overworldSpawnSpot(player);
                if (spot != null) {
                    x = spot[0];
                    y = spot[1];
                    z = spot[2];
                    yaw = 0f;
                    pitch = 0f;
                }
                dim = OVERWORLD_DIM;
            }
            if (back == null) {
                return false;
            }
            GameMode gm = s.isolationReturnGameMode == null
                    ? defaultNonSpectatorGameMode(player) : s.isolationReturnGameMode;
            player.changeGameMode(gm);
            boolean ok = player.teleport(back, x, y, z, java.util.Set.of(), yaw, pitch, true);
            if (!ok) {
                double[] spot = overworldSpawnSpot(player);
                if (spot != null && serverOf(player) != null && serverOf(player).getOverworld() != null) {
                    back = serverOf(player).getOverworld();
                    x = spot[0];
                    y = spot[1];
                    z = spot[2];
                    yaw = 0f;
                    pitch = 0f;
                    player.teleport(back, x, y, z, java.util.Set.of(), yaw, pitch, true);
                }
            }
            player.setVelocity(0.0, 0.0, 0.0);
            player.fallDistance = 0f;
            player.setOnGround(true);
            s.isolationVoidActive = false;
            s.isolationVoidFailed = false;
            s.anchorDimension = back.getRegistryKey().getValue().toString();
            s.anchorX = x;
            s.anchorY = y;
            s.anchorZ = z;
            s.anchorYaw = yaw;
            s.anchorPitch = pitch;
            s.lastCorrectionAt = 0;
            UniLoginFabric.LOGGER.info("[UniLogin] void isolation: {} returned to {} at ({},{},{}) gamemode={}",
                    s.username, s.anchorDimension, x, y, z, gm);
            return true;
        } catch (Throwable t) {
            UniLoginFabric.LOGGER.warn("[UniLogin] void isolation: return failed for {}: {}", s.username,
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Clears already-acquired mob targets, last-attacker links, and brain ATTACK_TARGET / ANGRY_AT
     * memories of nearby mobs targeting a locked player.
     */
    public static void clearMobTargetsForLocked(ServerPlayerEntity player) {
        MinecraftServer srv = serverOf(player);
        if (player == null || srv == null || !mobTargetImmunityEnabled()) {
            return;
        }
        try {
            Box box = Box.from(player.getEntityPos()).expand(64.0);
            for (ServerWorld world : srv.getWorlds()) {
                for (MobEntity mob : world.getEntitiesByClass(MobEntity.class, box, m -> true)) {
                    try {
                        if (mob.getTarget() == player) {
                            mob.setTarget(null);
                        }
                        if (mob.getAttacker() == player) {
                            mob.setAttacker(null);
                        }
                        Brain<?> brain = mob.getBrain();
                        if (brain != null) {
                            if (brain.getOptionalMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) == player) {
                                brain.forget(MemoryModuleType.ATTACK_TARGET);
                            }
                            Object angryAt = brain.getOptionalMemory(MemoryModuleType.ANGRY_AT).orElse(null);
                            if (player.getUuid().equals(angryAt)) {
                                brain.forget(MemoryModuleType.ANGRY_AT);
                            }
                        }
                    } catch (Throwable ignored) {
                        // best-effort per mob
                    }
                }
            }
        } catch (Throwable ignored) {
            // best-effort; never break the protection tick on a mob scan error
        }
    }

    public static boolean isLocked(ServerPlayerEntity player) {
        UniLoginServer server = UniLoginServer.peek();
        return server != null && server.isLockedPlayer(player);
    }

    /** Fabric ALLOW_DAMAGE hook: locked players are immune to all damage sources when damageImmunity is enabled. */
    public static boolean allowDamage(LivingEntity entity) {
        if (!damageImmunityEnabled()) {
            return true;
        }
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
        String dim = p.getEntityWorld().getRegistryKey().getValue().toString();
        boolean wrongDimension = !dim.equals(s.anchorDimension);
        double dx = p.getX() - s.anchorX;
        double dy = p.getY() - s.anchorY;
        double dz = p.getZ() - s.anchorZ;
        boolean moved = wrongDimension || Math.abs(dx) > 0.05 || Math.abs(dy) > 0.05 || Math.abs(dz) > 0.05;
        boolean voidLock = IsolationPolicy.movementFrozen(s.anchored, s.isolationVoidActive);
        float lookYaw = p.getYaw();
        float lookPitch = p.getPitch();
        if (voidLock) {
            // task-73: void hard freeze — checked EVERY tick, any drift/wrong dimension pulled back
            // immediately with NO 250ms throttle; the player's current camera yaw/pitch is preserved
            // and never reset (look-only packets are allowed through; anchors follow the camera).
            boolean voidMoved = wrongDimension
                    || IsolationPolicy.movedBeyond(dx, dy, dz, 0.0, 0.0, 0.0, IsolationPolicy.VOID_MOVE_EPSILON);
            if (voidMoved) {
                s.lastCorrectionAt = now;
                s.anchorYaw = lookYaw;
                s.anchorPitch = lookPitch;
                if (wrongDimension) {
                    Identifier id = Identifier.tryParse(s.anchorDimension);
                    ServerWorld target = id == null ? null : serverOf(p).getWorld(RegistryKey.of(RegistryKeys.WORLD, id));
                    if (target != null) {
                        p.teleport(target, s.anchorX, s.anchorY, s.anchorZ, java.util.Set.of(), lookYaw, lookPitch, true);
                    } else {
                        p.refreshPositionAndAngles(s.anchorX, s.anchorY, s.anchorZ, lookYaw, lookPitch);
                    }
                } else {
                    p.refreshPositionAndAngles(s.anchorX, s.anchorY, s.anchorZ, lookYaw, lookPitch);
                    try {
                        p.networkHandler.requestTeleport(s.anchorX, s.anchorY, s.anchorZ, lookYaw, lookPitch);
                    } catch (Throwable ignored) {
                        // position will be re-synced next tick
                    }
                }
            }
        } else if (moved) {
            if (wrongDimension) {
                Identifier id = Identifier.tryParse(s.anchorDimension);
                ServerWorld target = id == null ? null : serverOf(p).getWorld(RegistryKey.of(RegistryKeys.WORLD, id));
                if (target != null) {
                    p.teleport(target, s.anchorX, s.anchorY, s.anchorZ, java.util.Set.of(), s.anchorYaw, s.anchorPitch, true);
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
        snapshotVitals(s, p);
        if (damageImmunityEnabled()) {
            if (s.savedHealth > 0.0f && p.getHealth() > s.savedHealth) {
                p.setHealth(s.savedHealth);
            }
            // Freeze fire ticks at the pre-lock snapshot so /logout cannot extinguish existing fire,
            // while preventing new fire ticks from accumulating while locked.
            if (s.savedFireTicks == 0) {
                if (p.getFireTicks() > 0) {
                    p.setFireTicks(0);
                }
            } else if (p.getFireTicks() != s.savedFireTicks) {
                p.setFireTicks(s.savedFireTicks);
            }
        } else {
            s.savedHealth = p.getHealth();
            s.savedFireTicks = Math.max(0, p.getFireTicks());
        }
        if (oxygenLockEnabled()) {
            if (p.getAir() != s.savedAir) {
                p.setAir(s.savedAir);
            }
        } else {
            s.savedAir = p.getAir();
        }
        if (hungerLockEnabled()) {
            if (p.getHungerManager().getFoodLevel() != s.savedFoodLevel) {
                p.getHungerManager().setFoodLevel(s.savedFoodLevel);
            }
            if (p.getHungerManager().getSaturationLevel() != s.savedSaturation) {
                p.getHungerManager().setSaturationLevel(s.savedSaturation);
            }
        } else {
            s.savedFoodLevel = p.getHungerManager().getFoodLevel();
            s.savedSaturation = p.getHungerManager().getSaturationLevel();
        }
        if (blindnessEnabled()) {
            applyBlindness(s, p);
        } else if (s.blindnessApplied) {
            clearBlindness(s, p);
        }
        // Never keep a non-default container open while locked.
        if (p.currentScreenHandler != null && p.currentScreenHandler != p.playerScreenHandler) {
            try {
                p.closeHandledScreen();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        if (mobTargetImmunityEnabled()) {
            Entity attacker = p.getAttacker();
            if (attacker != null) {
                p.setAttacker(null);
            }
            if ((p.age & 7) == 0) {
                clearMobTargetsForLocked(p);
            }
        }
        if (p.getVehicle() != null) {
            p.stopRiding();
        }
    }
}
