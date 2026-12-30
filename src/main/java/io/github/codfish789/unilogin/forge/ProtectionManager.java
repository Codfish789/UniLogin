package io.github.codfish789.unilogin.forge;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.ChunkBatchFlowReset;
import io.github.codfish789.unilogin.core.isolation.VoidReturnPolicy;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.resources.Identifier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Unauthenticated-player protection ("lock") enforcement. Packet-level interception lives in the
 * server mixin and Fabric interaction callbacks; this class owns the per-session anchor, per-tick
 * enforcement (position pull-back, velocity/fall/fire/hunger/oxygen reset, container close) and
 * damage immunity.
 */
public final class ProtectionManager {
    private ProtectionManager() {
    }

    private static UniLoginConfig.Protection protectionConfig() {
        UniLoginServer srv = UniLoginServer.peek();
        return srv != null && srv.config != null && srv.config.protection != null
                ? srv.config.protection
                : UniLoginConfig.defaults().protection;
    }

    public static void onLock(AuthSession s, ServerPlayer player) {
        if (s.anchored) {
            return;
        }
        s.anchored = true;
        s.anchorDimension = player.level().dimension().identifier().toString();
        s.anchorX = player.getX();
        // task-146 P1: anchor Y = real ground top (never mid-air /logout anchor). Standing
        // returns the unchanged feet Y; no safe column -> current Y fallback.
        s.anchorY = safeAnchorY(player);
        s.anchorZ = player.getZ();
        s.anchorYaw = player.getYRot();
        s.anchorPitch = player.getXRot();
        s.savedAllowFlying = player.getAbilities().mayfly;
        s.savedFlying = player.getAbilities().flying;
        // Capture pre-lock vitals so tick enforcement clamps to them without refilling above them.
        s.savedHealth = player.getHealth();
        s.savedFoodLevel = player.getFoodData().getFoodLevel();
        s.savedSaturationLevel = player.getFoodData().getSaturationLevel();
        s.savedAirSupply = player.getAirSupply();
        s.savedFireTicks = Math.max(0, player.getRemainingFireTicks());
        player.getAbilities().mayfly = false;
        player.getAbilities().flying = false;
        try {
            player.onUpdateAbilities();
        } catch (Throwable ignored) {
            // best-effort sync
        }
        UniLoginConfig.Protection prot = protectionConfig();
        if (prot.mobTargetImmunity) {
            clearLockedTargets(player);
        }
        if (prot.blindnessEnabled) {
            applyBlindness(s, player);
        }
    }

    private static void applyBlindness(AuthSession s, ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            if (!player.hasEffect(MobEffects.BLINDNESS)) {
                player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 220, 0, false, false, false));
                s.appliedBlindness = true;
            } else if (s.appliedBlindness) {
                MobEffectInstance cur = player.getEffect(MobEffects.BLINDNESS);
                if (cur == null || cur.getDuration() < 80) {
                    player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 220, 0, false, false, false));
                }
            }
        } catch (Throwable ignored) {
            // best-effort visual effect
        }
    }

    public static void clearBlindnessIfApplied(AuthSession s, ServerPlayer player) {
        if (s == null || !s.appliedBlindness) {
            return;
        }
        s.appliedBlindness = false;
        if (player == null) {
            return;
        }
        try {
            player.removeEffect(MobEffects.BLINDNESS);
        } catch (Throwable ignored) {
            // best-effort cleanup
        }
    }

    /**
     * Re-captures the anchor from the player's current (final) position. Fabric's JOIN event fires
     * before vanilla finishes placing the player, so onJoin's anchor can be stale; onPrepared runs
     * after the join has completed and refreshes it before the Challenge is sent. Does not touch
     * saved ability flags.
     */
    public static void refreshAnchor(AuthSession s, ServerPlayer player) {
        if (!s.anchored || player == null) {
            return;
        }
        // task-43: stale void playerdata (crash / forced disconnect): return to the overworld safe
        // spawn + default gamemode first; then continue with the normal flow (which may re-enter void).
        String curDim = player.level().dimension().identifier().toString();
        boolean joinedInVoid = IsolationPolicy.isVoidDimension(curDim);
        if (joinedInVoid) {
            rescueFromVoid(s, player);
            curDim = player.level().dimension().identifier().toString();
            joinedInVoid = IsolationPolicy.isVoidDimension(curDim);
        }
        // task-43: void isolation mode (default lockdown keeps the normal anchor below).
        if (!joinedInVoid && voidIsolationEffective()) {
            if (enterVoidIsolation(s, player, true)) {
                return;
            }
            // void dimension unavailable -> fall through to the lockdown anchor (enter warned once)
        }
        s.anchorDimension = player.level().dimension().identifier().toString();
        s.anchorX = player.getX();
        s.anchorY = safeAnchorY(player);
        s.anchorZ = player.getZ();
        s.anchorYaw = player.getYRot();
        s.anchorPitch = player.getXRot();
        s.lastCorrectionAt = 0;
    }

    /**
     * Safe feet Y for an anchor: scan downward (max 64) for a full solid non-liquid ground block
     * whose two cells above (feet + head) are non-solid and non-liquid. Returns ground top
     * (blockY + 1). Standing on ground returns the unchanged feet Y; unloaded chunk or no safe
     * column falls back to posY (never void-drop / far teleport). Mirrors 1.10.2/1.11.2
     * safeAnchorY with the 1.9.4 two-block clearance rule, adapted to 26.4.1 block-state API.
     */
    private static double safeAnchorY(ServerPlayer p) {
        try {
            if (p == null || p.level() == null) {
                return p == null ? 0.0D : p.getY();
            }
            int fx = (int) Math.floor(p.getX());
            int fz = (int) Math.floor(p.getZ());
            int startY = (int) Math.floor(p.getY());
            int minY = Math.max(p.level().getMinY() + 1, startY - 64);
            for (int y = startY; y >= minY; y--) {
                BlockPos feet = new BlockPos(fx, y, fz);
                if (!p.level().isLoaded(feet)) {
                    return p.getY();
                }
                BlockPos below = new BlockPos(fx, y - 1, fz);
                BlockPos head = new BlockPos(fx, y + 1, fz);
                BlockState bsBelow = p.level().getBlockState(below);
                if (!bsBelow.isSolid() || bsBelow.isAir()
                        || !bsBelow.getFluidState().isEmpty()
                        || !bsBelow.isCollisionShapeFullBlock(p.level(), below)) {
                    continue;
                }
                BlockState bsFeet = p.level().getBlockState(feet);
                BlockState bsHead = p.level().getBlockState(head);
                boolean feetFree = !bsFeet.isSolid() && bsFeet.getFluidState().isEmpty();
                boolean headFree = !bsHead.isSolid() && bsHead.getFluidState().isEmpty();
                if (feetFree && headFree) {
                    return (double) y;
                }
            }
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] anchor ground scan failed ({}), keeping posY={}",
                    t.getClass().getSimpleName(), p == null ? 0.0D : p.getY());
        }
        UniLoginForge.LOGGER.info("[UniLogin] anchor ground scan fallback keeps posY={}",
                p == null ? 0.0D : p.getY());
        return p == null ? 0.0D : p.getY();
    }

    /**
     * task-146: clear pre-existing mobs that target a (newly) locked player. New targets are
     * rejected in LivingChangeTargetEvent (Forge 26.4.1 CancellableEventBus predicate); this
     * sweep covers targets acquired while authenticated before /logout.
     */
    public static void clearLockedTargets(ServerPlayer p) {
        if (p == null || p.level() == null) {
            return;
        }
        try {
            int cleared = 0;
            for (Entity e : p.level().getAllEntities()) {
                if (e instanceof net.minecraft.world.entity.Mob mob && mob.getTarget() == p) {
                    mob.setTarget(null);
                    cleared++;
                }
                if (e instanceof LivingEntity le && le.getLastHurtByMob() == p) {
                    le.setLastHurtByMob(null);
                }
            }
            if (p.getLastHurtByMob() != null) {
                p.setLastHurtByMob(null);
            }
            if (cleared > 0) {
                UniLoginForge.LOGGER.info("[UniLogin] cleared {} mob target(s) of locked player {}", cleared, p.getName().getString());
            }
        } catch (Throwable t) {
            UniLoginForge.LOGGER.debug("[UniLogin] clearLockedTargets failed: {}", t.getClass().getSimpleName());
        }
    }

    public static void onUnlock(AuthSession s, ServerPlayer player) {
        // task-43: leave the void before restoring the normal lock/unlock state (restores gamemode + position).
        // task-160: auth-success path only -> resume chunk tracking for the target level.
        restoreFromVoid(s, player, true);
        clearBlindnessIfApplied(s, player);
        s.anchored = false;
        s.savedFoodLevel = -1;
        s.savedSaturationLevel = -1f;
        s.savedAirSupply = Integer.MIN_VALUE;
        s.savedFireTicks = 0;
        player.getAbilities().mayfly = s.savedAllowFlying;
        player.getAbilities().flying = s.savedFlying && s.savedAllowFlying;
        player.fallDistance = 0f;
        try {
            player.onUpdateAbilities();
        } catch (Throwable ignored) {
            // best-effort sync
        }
    }

    /** /logout: lock again in place, keeping current position as the new anchor (no inventory backup). */
    public static void onRelock(AuthSession s, ServerPlayer player) {
        if (s.isolationVoidActive) {
            restoreFromVoid(s, player);
        }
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

    private static ServerLevel voidWorld(ServerPlayer player) {
        if (player == null || serverOf(player) == null) {
            return null;
        }
        Identifier id = Identifier.tryParse(VOID_DIM);
        return id == null ? null : serverOf(player).getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    /** 26.4.1: ServerPlayer no longer exposes getServer(); resolve it through its world. */
    private static MinecraftServer serverOf(ServerPlayer player) {
        return player == null ? null : player.level().getServer();
    }

    private static void resetSavedAbilities(AuthSession s, ServerPlayer player) {
        s.savedAllowFlying = player.getAbilities().mayfly;
        s.savedFlying = player.getAbilities().flying;
    }

    private static double[] overworldSpawnSpot(ServerPlayer player) {
        if (player == null || serverOf(player) == null) {
            return null;
        }
        ServerLevel ow = serverOf(player).overworld();
        if (ow == null) {
            return null;
        }
        BlockPos sp = ow.getRespawnData().pos();
        int y = ow.getHeight(Heightmap.Types.MOTION_BLOCKING, sp.getX(), sp.getZ());
        if (y <= ow.getMinY()) {
            y = sp.getY();
        }
        return new double[]{sp.getX() + 0.5, y, sp.getZ() + 0.5};
    }

    private static GameType defaultNonSpectatorGameMode(ServerPlayer player) {
        GameType def = player == null || serverOf(player) == null
                ? null : serverOf(player).getDefaultGameType();
        return def == null || def == GameType.SPECTATOR ? GameType.SURVIVAL : def;
    }

    /**
     * Rescue a player whose saved playerdata left them in {@code unilogin:void} (crash, forced
     * kill, network partition before a restore could run): overworld safe spawn + default
     * non-spectator gamemode; the return anchor is filled with that safe spawn so a later
     * authentication in void mode still returns to a real world.
     */
    private static boolean rescueFromVoid(AuthSession s, ServerPlayer player) {
        try {
            double[] spot = overworldSpawnSpot(player);
            ServerLevel ow = serverOf(player) == null ? null : serverOf(player).overworld();
            if (spot == null || ow == null) {
                return false;
            }
            GameType gm = defaultNonSpectatorGameMode(player);
            player.setGameMode(gm);
            player.teleportTo(ow, spot[0], spot[1], spot[2], java.util.Set.of(), 0f, 0f, true);
            player.setDeltaMovement(0.0, 0.0, 0.0);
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
            UniLoginForge.LOGGER.info("[UniLogin] void isolation: rescued {} from stale void playerdata to overworld spawn ({},{},{}) gamemode={}",
                    s.username, spot[0], spot[1], spot[2], gm);
            return true;
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] void isolation: stale void rescue failed for {}: {}",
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
    private static boolean enterVoidIsolation(AuthSession s, ServerPlayer player, boolean saveCurrent) {
        ServerLevel vw = voidWorld(player);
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
        GameType previousGameMode = player.gameMode();
        try {
            if (saveCurrent) {
                String dim = player.level().dimension().identifier().toString();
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
                    s.isolationReturnYaw = player.getYRot();
                    s.isolationReturnPitch = player.getXRot();
                    s.isolationReturnGameMode = player.gameMode();
                }
            }
            IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(s.playerId);
            // task-76: flip the isolation flag/anchor BEFORE setGameMode+teleport so the pre-void
            // outbound filter lets the Respawn/PositionLook/void-chunk packets through.
            s.isolationVoidFailed = false;
            s.isolationVoidActive = true;
            s.anchorDimension = VOID_DIM;
            s.anchorX = spot.x();
            s.anchorY = spot.y();
            s.anchorZ = spot.z();
            s.anchorYaw = 0f;
            s.anchorPitch = 0f;
            s.lastCorrectionAt = 0;
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(vw, spot.x(), spot.y(), spot.z(), java.util.Set.of(), 0f, 0f, true);
            player.setDeltaMovement(0.0, 0.0, 0.0);
            player.fallDistance = 0f;
            UniLoginForge.LOGGER.info("[UniLogin] void isolation: {} -> {} at ({},{},{}) [return {} ({},{},{}) gamemode={}]",
                    s.username, VOID_DIM, spot.x(), spot.y(), spot.z(), s.isolationReturnDim,
                    s.isolationReturnX, s.isolationReturnY, s.isolationReturnZ, s.isolationReturnGameMode);
            return true;
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] void isolation: enter failed for {}: {}", s.username,
                    t.getClass().getSimpleName());
            s.isolationVoidActive = false;
            s.isolationVoidFailed = true;
            try {
                player.setGameMode(previousGameMode == null || previousGameMode == GameType.SPECTATOR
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
    public static boolean restoreFromVoid(AuthSession s, ServerPlayer player) {
        return restoreFromVoid(s, player, false);
    }

    /**
     * task-169 (ported from 26.4.1-Fabric e28a09b / task-160): {@code resumeChunkTracking} is true
     * ONLY for the auth-success return ({@link #onUnlock}, including admin force-login/auto-login).
     * Disconnect/kick/timeout restores ({@code disconnect()} after the Disconnect packet,
     * {@code onPreDisconnectRestore}, {@code onRelock} / {@code /logout}, reconnect rescue) keep
     * the old behaviour: restore the game mode and playerdata position but do NOT re-open chunk
     * streaming before the client is gone (avoids post-Disconnect ECONNRESET / lost-kick).
     */
    /**
     * Hardening (void-restore concurrency): server-thread only + serialized + reentrancy-guarded.
     * Off-thread callers (e.g. Netty DISCONNECT) must defer via server.execute; they get false here
     * and never mutate world state. A second concurrent/repeated call cannot teleport twice: the
     * lock is held for the whole restore and the isolationVoidActive flag is re-checked inside it.
     */
    public static boolean restoreFromVoid(AuthSession s, ServerPlayer player, boolean resumeChunkTracking) {
        if (s == null || player == null || !s.isolationVoidActive) {
            return false;
        }
        if (serverOf(player) != null && !serverOf(player).isSameThread()) {
            return false;
        }
        synchronized (s) {
            if (!s.isolationVoidActive || s.isolationRestoring) {
                return false;
            }
            s.isolationRestoring = true;
            try {
                return restoreFromVoidLocked(s, player, resumeChunkTracking);
            } finally {
                s.isolationRestoring = false;
            }
        }
    }

    private static boolean restoreFromVoidLocked(AuthSession s, ServerPlayer player, boolean resumeChunkTracking) {
        if (s == null || !s.isolationVoidActive || player == null) {
            return false;
        }
        try {
            String dim = IsolationPolicy.returnDimension(s.isolationReturnDim);
            Identifier id = Identifier.tryParse(dim);
            var key = ResourceKey.create(Registries.DIMENSION, id);
            ServerLevel back = serverOf(player) == null ? null : serverOf(player).getLevel(key);
            double x = s.isolationReturnX;
            double y = s.isolationReturnY;
            double z = s.isolationReturnZ;
            float yaw = s.isolationReturnYaw;
            float pitch = s.isolationReturnPitch;
            if (back == null) {
                back = serverOf(player) == null ? null : serverOf(player).overworld();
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
            GameType gm = s.isolationReturnGameMode == null
                    ? defaultNonSpectatorGameMode(player) : s.isolationReturnGameMode;
            player.setGameMode(gm);
            boolean ok = player.teleportTo(back, x, y, z, java.util.Set.of(), yaw, pitch, true);
            if (!ok) {
                double[] spot = overworldSpawnSpot(player);
                if (spot != null && serverOf(player) != null && serverOf(player).overworld() != null) {
                    back = serverOf(player).overworld();
                    x = spot[0];
                    y = spot[1];
                    z = spot[2];
                    yaw = 0f;
                    pitch = 0f;
                    player.teleportTo(back, x, y, z, java.util.Set.of(), yaw, pitch, true);
                }
            }
            boolean moved = player.level() == back;
            player.setDeltaMovement(0.0, 0.0, 0.0);
            player.fallDistance = 0f;
            player.setOnGround(true);
            s.isolationVoidActive = false;
            s.isolationVoidFailed = false;
            s.anchorDimension = back.dimension().identifier().toString();
            s.anchorX = x;
            s.anchorY = y;
            s.anchorZ = z;
            s.anchorYaw = yaw;
            s.anchorPitch = pitch;
            s.lastCorrectionAt = 0;
            // task-169 complete P0 fix (Fabric e28a09b): two layers are required.
            //  1. 26.4.1 ServerPlayer.teleport(TeleportTransition) does not call
            //     ServerChunkCache.move; the client on LevelLoadingScreen sends no movement.
            //  2. The join-time chunk batch (ChunkBatchStart + LevelChunkWithLight + Finished) was
            //     dropped by the pre-void outbound filter, so no ServerboundChunkBatchReceivedPacket
            //     ack ever arrived -> PlayerChunkSender.unacknowledgedBatches=1 == max=1 forever ->
            //     sendNextChunks returns permanently; no dimension ever sends chunks again.
            // Reset the flow counters, then explicitly move chunk tracking for the target level.
            // Only the auth-success path resumes; disconnect/kick/logout do not touch tracking.
            if (VoidReturnPolicy.shouldResumeChunkTracking(resumeChunkTracking, moved,
                    s.isolationVoidDisconnecting)) {
                try {
                    if (!resetSuppressedChunkBatchFlow(player)) {
                        UniLoginForge.LOGGER.warn("[UniLogin] chunk batch flow reset failed for {}; chunk streaming may stall",
                                s.username);
                    }
                    back.getChunkSource().move(player);
                } catch (Throwable t) {
                    UniLoginForge.LOGGER.warn("[UniLogin] chunk tracking resume failed for {}: {}",
                            s.username, t.getClass().getSimpleName());
                }
            }
            UniLoginForge.LOGGER.info("[UniLogin] void isolation: {} returned to {} at ({},{},{}) gamemode={}",
                    s.username, s.anchorDimension, x, y, z, gm);
            return true;
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] void isolation: return failed for {}: {}", s.username,
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * task-169: reset the vanilla {@code PlayerChunkSender} flow-control counters that the
     * join-time pre-void filter deadlocked. Primary path is the exact Fabric e28a09b reflection
     * reset ({@code unacknowledgedBatches=0}, {@code batchQuota=1.0f}; {@code pendingChunks}
     * untouched). If private reflection is unavailable (e.g. module encapsulation), fall back to
     * the public 26.4.1 ack method {@code onChunkBatchReceivedByClient(9.0f)}: javap shows it
     * decrements 1->0, sets {@code batchQuota=1.0f} at zero, restores {@code maxUnacknowledgedBatches=10}
     * and the constructor-default desired rate 9.0f — the same state a first real client ack
     * produces. Returns true if either path ran; a failure is logged at WARN by the caller.
     */
    private static boolean resetSuppressedChunkBatchFlow(ServerPlayer player) {
        try {
            if (player == null || player.connection == null) {
                return false;
            }
            if (ChunkBatchFlowReset.resetByReflection(player.connection)) {
                return true;
            }
            UniLoginForge.LOGGER.warn("[UniLogin] chunkSender reflection reset unavailable; trying public ack fallback");
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] chunkSender reflection reset failed ({}); trying public ack fallback",
                    t.getClass().getSimpleName());
        }
        try {
            ServerGamePacketListenerImpl connection = player == null ? null : player.connection;
            PlayerChunkSender sender = connection == null ? null : connection.chunkSender;
            if (sender != null) {
                sender.onChunkBatchReceivedByClient(9.0f);
                return true;
            }
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] public chunk batch ack reset failed ({}); chunk streaming may stall",
                    t.getClass().getSimpleName());
        }
        return false;
    }

    public static boolean isLocked(ServerPlayer player) {
        UniLoginServer server = UniLoginServer.peek();
        return server != null && server.isLockedPlayer(player);
    }

    /** Damage immunity hook: locked players are immune when protection.damageImmunity is enabled. */
    public static boolean allowDamage(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer sp) || !isLocked(sp)) {
            return true;
        }
        return !protectionConfig().damageImmunity;
    }

    /** Mob target immunity hook: mobs cannot acquire locked players when protection.mobTargetImmunity is enabled. */
    public static boolean allowMobTarget(LivingEntity target) {
        if (!(target instanceof ServerPlayer sp) || !isLocked(sp)) {
            return true;
        }
        return !protectionConfig().mobTargetImmunity;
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
            ServerPlayer p = server.playerOf(s);
            if (p == null) {
                continue;
            }
            try {
                // The vanilla connection tracks floating ticks separately from the entity's onGround flag.
                if (p.connection != null) {
                    p.connection.resetFlyingTicks();
                }
                enforce(s, p, now);
            } catch (Throwable t) {
                UniLoginForge.LOGGER.debug("[UniLogin] protection tick error for {}: {}", s.username, t.getClass().getSimpleName());
            }
        }
    }

    private static void enforce(AuthSession s, ServerPlayer p, long now) {
        String dim = p.level().dimension().identifier().toString();
        boolean wrongDimension = !dim.equals(s.anchorDimension);
        double dx = p.getX() - s.anchorX;
        double dy = p.getY() - s.anchorY;
        double dz = p.getZ() - s.anchorZ;
        boolean moved = wrongDimension || Math.abs(dx) > 0.05 || Math.abs(dy) > 0.05 || Math.abs(dz) > 0.05;
        boolean voidLock = IsolationPolicy.movementFrozen(s.anchored, s.isolationVoidActive);
        float lookYaw = p.getYRot();
        float lookPitch = p.getXRot();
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
                    ServerLevel target = id == null ? null : serverOf(p).getLevel(ResourceKey.create(Registries.DIMENSION, id));
                    if (target != null) {
                        p.teleportTo(target, s.anchorX, s.anchorY, s.anchorZ, java.util.Set.of(), lookYaw, lookPitch, true);
                    } else {
                        p.snapTo(s.anchorX, s.anchorY, s.anchorZ, lookYaw, lookPitch);
                    }
                } else {
                    p.snapTo(s.anchorX, s.anchorY, s.anchorZ, lookYaw, lookPitch);
                    try {
                        p.connection.teleport(s.anchorX, s.anchorY, s.anchorZ, lookYaw, lookPitch);
                    } catch (Throwable ignored) {
                        // position will be re-synced next tick
                    }
                }
            }
        } else if (moved) {
            if (wrongDimension) {
                Identifier id = Identifier.tryParse(s.anchorDimension);
                ServerLevel target = id == null ? null : serverOf(p).getLevel(ResourceKey.create(Registries.DIMENSION, id));
                if (target != null) {
                    p.teleportTo(target, s.anchorX, s.anchorY, s.anchorZ, java.util.Set.of(), s.anchorYaw, s.anchorPitch, true);
                } else {
                    p.snapTo(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                }
            } else if (now - s.lastCorrectionAt >= 250) {
                s.lastCorrectionAt = now;
                p.snapTo(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                try {
                    p.connection.teleport(s.anchorX, s.anchorY, s.anchorZ, s.anchorYaw, s.anchorPitch);
                } catch (Throwable ignored) {
                    // position will be re-synced next tick
                }
            }
        }
        p.setDeltaMovement(0.0, 0.0, 0.0);
        p.fallDistance = 0f;
        p.setOnGround(true);
        UniLoginConfig.Protection prot = protectionConfig();
        if (prot.damageImmunity) {
            if (s.savedHealth > 0.0f && p.getHealth() > s.savedHealth) {
                p.setHealth(s.savedHealth);
            }
            int capFire = Math.max(0, s.savedFireTicks);
            if (p.getRemainingFireTicks() != capFire) {
                p.setRemainingFireTicks(capFire);
            }
        } else {
            s.savedHealth = p.getHealth();
            s.savedFireTicks = Math.max(0, p.getRemainingFireTicks());
        }
        if (prot.oxygenLock && s.savedAirSupply != Integer.MIN_VALUE) {
            if (p.getAirSupply() != s.savedAirSupply) {
                p.setAirSupply(s.savedAirSupply);
            }
        } else {
            s.savedAirSupply = p.getAirSupply();
        }
        if (prot.hungerLock && s.savedFoodLevel >= 0) {
            if (p.getFoodData().getFoodLevel() != s.savedFoodLevel) {
                p.getFoodData().setFoodLevel(s.savedFoodLevel);
            }
            if (s.savedSaturationLevel >= 0f && p.getFoodData().getSaturationLevel() != s.savedSaturationLevel) {
                p.getFoodData().setSaturation(s.savedSaturationLevel);
            }
        } else {
            s.savedFoodLevel = p.getFoodData().getFoodLevel();
            s.savedSaturationLevel = p.getFoodData().getSaturationLevel();
        }
        if (prot.blindnessEnabled) {
            applyBlindness(s, p);
        } else if (s.appliedBlindness) {
            clearBlindnessIfApplied(s, p);
        }
        // Never keep a non-default container open while locked.
        if (p.containerMenu != null && p.containerMenu != p.inventoryMenu) {
            try {
                p.closeContainer();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        // Clear any mob target lock-on when mobTargetImmunity is enabled.
        if (prot.mobTargetImmunity) {
            Entity attacker = p.getLastHurtByMob();
            if (attacker != null) {
                p.setLastHurtByMob(null);
            }
        }
        if (p.getVehicle() != null) {
            p.stopRiding();
        }
    }
}
