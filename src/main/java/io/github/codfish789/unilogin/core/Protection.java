package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.AuthManager.Session;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.storage.PendingRestore;
import io.github.codfish789.unilogin.storage.PendingRestoreDao;
import io.github.codfish789.unilogin.storage.StorageException;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerSetSpawnEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unauthenticated-player protection (RUNTIME.md §5): event cancellations plus per-tick anchor
 * enforcement, chat/command interception, optional pending_restore snapshot/restore, and optional
 * blindness. Non-player entities and FakePlayers are never locked (only tracked online sessions).
 *
 * <p>1.20.1 Forge/NeoForge has no Bukkit-style move/container/inventory-click events and this
 * branch ships no Mixin: movement, teleport and container state are enforced on the server thread
 * every tick and through the available Forge events. See docs/VERIFICATION.md for the honest
 * coverage matrix and residual gaps (e.g. same-tick inventory click packets, Tab-completion).</p>
 */
public final class Protection {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final String BACKUP_FORMAT = "unilogin:nbt-gzip-v1";

    private final AuthManager auth;
    private final ConcurrentHashMap<UUID, Anchor> anchors = new ConcurrentHashMap<>();
    private final java.util.Set<String> warnedOnce = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    /** Thread-safe gate: our own isolation/rescue/anchor teleports may cross dimensions; portals may not. */
    private volatile boolean allowTravel;

    private static final class Anchor {
        ResourceKey<Level> dimension;
        double x;
        double y;
        double z;
        float yaw;
        float pitch;
        boolean hadMayFly;
        boolean hadFlying;
        float health;
        int food;
        float saturation;
        int air;
        int fireTicks;
        boolean hadBlindness;
        boolean blindnessApplied;
    }

    public Protection(AuthManager auth) {
        this.auth = auth;
    }

    // ------------------------------------------------------------------ anchors

    private boolean locked(Player player) {
        return player instanceof ServerPlayer sp && !AuthManager.isFakePlayer(sp) && auth.isLocked(sp.getUUID());
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            try {
                auth.tick();
            } catch (Throwable t) {
                LOG.error("UniLogin: server tick error ({})", t.getClass().getSimpleName());
            }
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p) || AuthManager.isFakePlayer(p)) {
            return;
        }
        Session s = auth.session(p.getUUID());
        if (s == null) {
            return;
        }
        if (s.restoreBlocked) {
            // pending_restore persistence failed: fail-closed, never continue with a half-locked state
            s.restoreBlocked = false;
            auth.sendKickPacketPublic(s, 37, 0);
            auth.disconnectPublic(s, "unilogin.kick.restoreFailed", java.util.Collections.emptyMap());
            auth.cleanupSession(s, true);
            return;
        }
        if (!auth.isLocked(p.getUUID())) {
            return;
        }
        try {
            enforce(p, s);
        } catch (Throwable t) {
            LOG.error("UniLogin: protection tick failed for {} ({})", s.username, t.getClass().getSimpleName());
        }
    }

    private void enforce(ServerPlayer p, Session s) {
        Config cfg = auth.config();
        Anchor a = anchors.get(p.getUUID());
        if (a == null) {
            a = snapshotAnchor(p);
            anchors.put(p.getUUID(), a);
        }
        // Pull the player back to the anchor whenever position/dimension drifted (movement, teleport, portals).
        boolean wrongDim = p.level().dimension() != a.dimension;
        double distSq = p.position().distanceToSqr(a.x, a.y, a.z);
        boolean voidFrozen = IsolationPolicy.movementFrozen(true, s.isolationVoidActive);
        // 2026-12-25 hard freeze: while void-isolated, check EVERY tick with a tiny epsilon (no
        // throttle). Rotations are not reset: look-only packets keep a.yaw/a.pitch in sync.
        boolean drifted = voidFrozen
                ? IsolationPolicy.movedBeyond(p.getX(), p.getY(), p.getZ(), a.x, a.y, a.z, IsolationPolicy.VOID_MOVE_EPSILON)
                : distSq > 0.0004;
        if (wrongDim || drifted) {
            teleportToAnchor(p, a);
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        if (voidFrozen) {
            p.setOnGround(true);
        }
        maintainVitals(p, a, cfg);
        if (p.containerMenu != p.inventoryMenu) {
            try {
                p.closeContainer();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        // Damage events enforce immunity without persisting invulnerable flags to player data.
        if (!s.isolationVoidActive && (p.getAbilities().mayfly || p.getAbilities().flying)) {
            p.getAbilities().mayfly = false;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }
    }

    private static void maintainVitals(ServerPlayer p, Anchor a, Config cfg) {
        // No healing, hunger refill, free air or extinguishing on logout/reconnect.
        if (cfg.damageImmunity) {
            if (p.getHealth() > a.health && a.health > 0.0f) {
                p.setHealth(a.health);
            }
            if (p.getRemainingFireTicks() != a.fireTicks) {
                p.setRemainingFireTicks(a.fireTicks);
            }
        } else {
            a.health = p.getHealth();
            a.fireTicks = p.getRemainingFireTicks();
        }
        if (cfg.oxygenLock) {
            if (p.getAirSupply() != a.air) {
                p.setAirSupply(a.air);
            }
        } else {
            a.air = p.getAirSupply();
        }
        if (cfg.hungerLock) {
            if (p.getFoodData().getFoodLevel() != a.food) {
                p.getFoodData().setFoodLevel(a.food);
            }
            if (p.getFoodData().getSaturationLevel() != a.saturation) {
                p.getFoodData().setSaturation(a.saturation);
            }
        } else {
            a.food = p.getFoodData().getFoodLevel();
            a.saturation = p.getFoodData().getSaturationLevel();
        }
        if (cfg.blindnessEnabled && !a.hadBlindness && !p.hasEffect(MobEffects.BLINDNESS)) {
            a.blindnessApplied = p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 20 * 5, 0, false, false, false));
        } else if (!cfg.blindnessEnabled && a.blindnessApplied) {
            p.removeEffect(MobEffects.BLINDNESS);
            a.blindnessApplied = false;
        }
    }

    private Anchor snapshotAnchor(ServerPlayer p) {
        Anchor a = new Anchor();
        a.dimension = p.level().dimension();
        a.x = p.getX();
        a.y = p.getY();
        a.z = p.getZ();
        a.yaw = p.getYRot();
        a.pitch = p.getXRot();
        a.health = p.getHealth();
        a.food = p.getFoodData().getFoodLevel();
        a.saturation = p.getFoodData().getSaturationLevel();
        a.air = p.getAirSupply();
        a.fireTicks = p.getRemainingFireTicks();
        try {
            a.hadMayFly = p.getAbilities().mayfly;
            a.hadFlying = p.getAbilities().flying;
            a.hadBlindness = p.hasEffect(MobEffects.BLINDNESS);
        } catch (Throwable ignored) {
            // ignore
        }
        return a;
    }

    private void teleportToAnchor(ServerPlayer p, Anchor a) {
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return;
        }
        ServerLevel level = srv.getLevel(a.dimension);
        if (level == null) {
            return;
        }
        try {
            runAllowingTravel(() -> p.teleportTo(level, a.x, a.y, a.z, a.yaw, a.pitch));
            p.setDeltaMovement(Vec3.ZERO);
        } catch (Throwable t) {
            LOG.warn("UniLogin: anchor teleport failed for {} ({})", p.getGameProfile().getName(), t.getClass().getSimpleName());
        }
    }

    /** Look-only movement for a locked player: adopt the camera yaw/pitch so later snap-backs never reset the view. */
    public void onLockedLook(ServerPlayer p, float yaw, float pitch) {
        if (p == null) {
            return;
        }
        Anchor a = anchors.get(p.getUUID());
        if (a != null && Float.isFinite(yaw) && Float.isFinite(pitch)) {
            a.yaw = yaw;
            a.pitch = pitch;
        }
    }

    /**
     * task-182: returns true when the move packet must be cancelled. In void hard-freeze the
     * position is snapped back to the anchor only when it actually changed; in explicit lockdown
     * only moved packets are cancelled (legacy tick pull-back snaps the player). An unchanged
     * PosRot / look-only packet returns false and passes to vanilla so the camera can turn
     * (a teleport<->PosRot loop would reset yaw/pitch; 1.20.6/1.21.1 real-client defect task-178).
     */
    public boolean onLockedMove(ServerPlayer p, double x, double y, double z, float yaw, float pitch) {
        if (p == null) {
            return false;
        }
        Session s = auth.session(p.getUUID());
        if (s == null || s.state == AuthManager.State.CLOSED) {
            return false;
        }
        Anchor a = anchors.get(p.getUUID());
        if (a == null) {
            return false;
        }
        boolean finiteLook = Float.isFinite(yaw) && Float.isFinite(pitch);
        if (finiteLook) {
            a.yaw = yaw;
            a.pitch = pitch;
        }
        boolean moved = MoveGuardPolicy.shouldCancelAndSnap(true,
                IsolationPolicy.movedBeyond(x, y, z, a.x, a.y, a.z, IsolationPolicy.VOID_MOVE_EPSILON));
        if (!IsolationPolicy.movementFrozen(true, s.isolationVoidActive)) {
            // explicit lockdown: cancel moved packets only (legacy tick pull-back snaps the player);
            // unchanged PosRot / look-only must reach vanilla so the camera can turn.
            return moved;
        }
        if (!moved) {
            return false;
        }
        float useYaw = finiteLook ? yaw : a.yaw;
        float usePitch = finiteLook ? pitch : a.pitch;
        try {
            p.setYRot(useYaw);
            p.setXRot(usePitch);
            p.connection.teleport(a.x, a.y, a.z, useYaw, usePitch);
        } catch (Throwable t) {
            LOG.debug("UniLogin: immediate void snap failed for {} ({})", s.username, t.getClass().getSimpleName());
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.setOnGround(true);
        return true;
    }

    private void runAllowingTravel(Runnable action) {
        boolean prev = allowTravel;
        allowTravel = true;
        try {
            action.run();
        } finally {
            allowTravel = prev;
        }
    }

    // ------------------------------------------------------------------ UX §5 isolation modes

    private void warnOnce(String key, String message) {
        if (warnedOnce.add(key)) {
            LOG.warn("UniLogin: {}", message);
        }
    }

    /** True when new/relocked episodes should isolate in the empty void dimension. */
    public boolean isVoidIsolationEnabled() {
        Config c = auth.config();
        return c != null && IsolationPolicy.voidUsable(c.isolationMode, c.safeSpawnEnabled, c.inventoryBackupEnabled);
    }

    /** True when the datapack-only {@code unilogin:void} dimension is present in this server. */
    public boolean isVoidWorldLoaded() {
        try {
            return voidLevel() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Logs the effective isolation mode and warns when void is blocked by strict protection options. */
    public void warnIsolationConfig() {
        Config c = auth.config();
        if (c == null) {
            return;
        }
        if (IsolationPolicy.MODE_VOID.equals(IsolationPolicy.normalizeMode(c.isolationMode)) && !isVoidIsolationEnabled()) {
            warnOnce("isolation-void-conflict",
                    "protocol.isolationMode=void is not supported together with protection.safeSpawn/inventoryBackup; using lockdown for those episodes");
        }
        if (isVoidIsolationEnabled()) {
            LOG.info("UniLogin: isolationMode=void: unauthenticated players are isolated in {} (spectator, per-player spots)",
                    IsolationPolicy.VOID_DIMENSION);
        }
    }

    /** Reload hook: only new/relocked episodes pick up the new isolation mode; warns on conflicts. */
    public void onConfigReloaded() {
        warnIsolationConfig();
    }

    private ServerLevel voidLevel() {
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(IsolationPolicy.VOID_DIMENSION);
        if (rl == null) {
            return null;
        }
        return srv.getLevel(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, rl));
    }

    private double[] overworldSpawnSpot() {
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return null;
        }
        ServerLevel ow = srv.overworld();
        if (ow == null) {
            return null;
        }
        BlockPos sp = SafeSpawn.find(ow);
        return sp == null ? null : new double[]{sp.getX() + 0.5, sp.getY(), sp.getZ() + 0.5};
    }

    private GameType defaultNonSpectatorGameType() {
        MinecraftServer srv = auth.server();
        GameType def = srv == null ? null : srv.getDefaultGameType();
        return def == null || def == GameType.SPECTATOR ? GameType.SURVIVAL : def;
    }

    /** Stale void rescue: return to the overworld safe spawn + non-spectator default gamemode. */
    public boolean rescueStaleVoid(ServerPlayer p) {
        if (p == null) {
            return false;
        }
        String cur = p.level().dimension().location().toString();
        if (!IsolationPolicy.isVoidDimension(cur)) {
            return false;
        }
        return rescueFromVoid(p);
    }

    boolean recoverFromVoidOnJoin(ServerPlayer p) {
        return !IsolationPolicy.isVoidDimension(p.level().dimension().location().toString())
                || rescueStaleVoid(p);
    }

    private boolean rescueFromVoid(ServerPlayer p) {
        try {
            MinecraftServer srv = auth.server();
            ServerLevel ow = srv == null ? null : srv.overworld();
            double[] spot = overworldSpawnSpot();
            if (ow == null || spot == null) {
                return false;
            }
            GameType gm = defaultNonSpectatorGameType();
            p.setGameMode(gm);
            runAllowingTravel(() -> p.teleportTo(ow, spot[0], spot[1], spot[2], 0f, 0f));
            if (p.level() != ow) {
                return false;
            }
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            LOG.info("UniLogin: void isolation: rescued {} from stale void playerdata to overworld spawn ({},{},{}) gamemode={}",
                    p.getGameProfile().getName(), spot[0], spot[1], spot[2], gm);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: void isolation: stale void rescue failed for {} ({})",
                    p.getGameProfile().getName(), t.getClass().getSimpleName());
            return false;
        }
    }

    private boolean enterVoidIsolation(Session s, ServerPlayer p, boolean saveReturn) {
        s.isolationVoidFailed = false;
        ServerLevel vw = voidLevel();
        if (vw == null) {
            s.isolationVoidFailed = true;
            warnOnce("void-dimension-missing", "protocol.isolationMode=void but dimension " + IsolationPolicy.VOID_DIMENSION
                    + " is not loaded; falling back to lockdown");
            return false;
        }
        GameType beforeGameType = p.gameMode.getGameModeForPlayer();
        Anchor prev = null;
        try {
            if (saveReturn) {
                String dim = p.level().dimension().location().toString();
                if (IsolationPolicy.isVoidDimension(dim)) {
                    if (!rescueFromVoid(p)) {
                        return false;
                    }
                    dim = p.level().dimension().location().toString();
                }
                s.isolationReturnDim = dim;
                s.isolationReturnX = p.getX();
                s.isolationReturnY = p.getY();
                s.isolationReturnZ = p.getZ();
                s.isolationReturnYaw = p.getYRot();
                s.isolationReturnPitch = p.getXRot();
                s.isolationReturnGameType = p.gameMode.getGameModeForPlayer();
            } else if (IsolationPolicy.isVoidDimension(p.level().dimension().location().toString())) {
                double[] spot = overworldSpawnSpot();
                if (spot == null) {
                    return false;
                }
                s.isolationReturnDim = IsolationPolicy.OVERWORLD_DIMENSION;
                s.isolationReturnX = spot[0];
                s.isolationReturnY = spot[1];
                s.isolationReturnZ = spot[2];
                s.isolationReturnYaw = 0f;
                s.isolationReturnPitch = 0f;
                s.isolationReturnGameType = defaultNonSpectatorGameType();
            }
            IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(s.uuid);
            prev = anchors.get(s.uuid);
            Anchor a = snapshotAnchor(p);
            a.dimension = vw.dimension();
            a.x = spot.x();
            a.y = spot.y();
            a.z = spot.z();
            a.yaw = 0f;
            a.pitch = 0f;
            if (prev != null) {
                a.hadMayFly = prev.hadMayFly;
                a.hadFlying = prev.hadFlying;
                a.health = prev.health;
                a.food = prev.food;
                a.saturation = prev.saturation;
                a.air = prev.air;
                a.fireTicks = prev.fireTicks;
                a.hadBlindness = prev.hadBlindness;
                a.blindnessApplied = prev.blindnessApplied;
            }
            anchors.put(s.uuid, a);
            // task-79: set the isolation flag + anchor BEFORE changeGameMode/teleport so the pre-void
            // outbound filter lets the Respawn/Position/void-chunk packets through.
            s.isolationVoidActive = true;
            p.setGameMode(GameType.SPECTATOR);
            runAllowingTravel(() -> p.teleportTo(vw, spot.x(), spot.y(), spot.z(), 0f, 0f));
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            p.setOnGround(true);
            LOG.info("UniLogin: void isolation: {} -> {} at ({},{},{}) [return {} ({},{},{}) gamemode={}]",
                    s.username, IsolationPolicy.VOID_DIMENSION, spot.x(), spot.y(), spot.z(),
                    s.isolationReturnDim, s.isolationReturnX, s.isolationReturnY, s.isolationReturnZ,
                    s.isolationReturnGameType);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: void isolation: enter failed for {} ({})", s.username, t.getClass().getSimpleName());
            s.isolationVoidActive = false;
            s.isolationVoidFailed = true;
            try {
                if (IsolationPolicy.isVoidDimension(p.level().dimension().location().toString()) && s.isolationReturnDim != null) {
                    // Half-entered: active flag re-armed so restoreFromVoid returns to the saved anchor.
                    s.isolationVoidActive = true;
                    restoreFromVoid(s, p);
                } else {
                    p.setGameMode(beforeGameType);
                }
            } catch (Throwable ignored) {
                // best effort rollback
            }
            // Roll back the provisional void anchor so the lockdown fallback anchors the real spot.
            if (prev != null) {
                anchors.put(s.uuid, prev);
            } else {
                anchors.remove(s.uuid);
            }
            return false;
        }
    }

    /**
     * Restores the original gamemode + position from the void and clears the void flag. Safe to
     * call repeatedly and before player data is saved (auth success, timeout/kick, disconnect).
     */
    public boolean restoreFromVoid(Session s, ServerPlayer p) {
        if (s == null || !s.isolationVoidActive || p == null) {
            return false;
        }
        MinecraftServer srv = auth.server();
        // Hardening 2.1 defense-in-depth: world/gamemode mutations must only run on the server
        // thread (disconnect hooks can fire off-thread in other loaders). Off-thread callers get
        // false without touching world state; the main-thread logout/cleanup path retries.
        if (srv != null && !srv.isSameThread()) {
            LOG.warn("UniLogin: void isolation: restoreFromVoid refused off server thread for {} ({})",
                    s.username, Thread.currentThread().getName());
            return false;
        }
        synchronized (s) {
            if (s.isolationRestoring) {
                return false;
            }
            s.isolationRestoring = true;
        }
        try {
            String dim = IsolationPolicy.returnDimension(s.isolationReturnDim);
            ResourceLocation rl = ResourceLocation.tryParse(dim);
            ServerLevel back = srv == null || rl == null ? null
                    : srv.getLevel(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, rl));
            double x = s.isolationReturnX;
            double y = s.isolationReturnY;
            double z = s.isolationReturnZ;
            float yaw = s.isolationReturnYaw;
            float pitch = s.isolationReturnPitch;
            if (back == null) {
                back = srv == null ? null : srv.overworld();
                double[] spot = overworldSpawnSpot();
                if (spot == null) {
                    return false;
                }
                x = spot[0];
                y = spot[1];
                z = spot[2];
                yaw = 0f;
                pitch = 0f;
            }
            if (back == null) {
                return false;
            }
            GameType gm = s.isolationReturnGameType == null ? defaultNonSpectatorGameType() : s.isolationReturnGameType;
            p.setGameMode(gm);
            final double tx = x, ty = y, tz = z;
            final float tyaw = yaw, tpitch = pitch;
            final ServerLevel target = back;
            runAllowingTravel(() -> p.teleportTo(target, tx, ty, tz, tyaw, tpitch));
            if (p.level() != target) {
                return false;
            }
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            s.isolationVoidActive = false;
            Anchor a = anchors.get(s.uuid);
            if (a == null) {
                a = snapshotAnchor(p);
                anchors.put(s.uuid, a);
            }
            a.dimension = back.dimension();
            a.x = x;
            a.y = y;
            a.z = z;
            a.yaw = yaw;
            a.pitch = pitch;
            LOG.info("UniLogin: void isolation: {} returned to {} at ({},{},{}) gamemode={}",
                    s.username, back.dimension().location(), x, y, z, gm);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: void isolation: return failed for {} ({})", s.username, t.getClass().getSimpleName());
            return false;
        } finally {
            synchronized (s) {
                s.isolationRestoring = false;
            }
        }
    }

    // ------------------------------------------------------------------ pending_restore (optional features)

    /** Called on the main thread when an episode locks (join or /logout). Only join creates snapshots. */
    public void onLockStarted(Session s) {
        ServerPlayer p = auth.playerOf(s.uuid);
        if (p == null) {
            return;
        }
        // Security audit 2026-12-26 (task-122 follow-up): a mob that was already chasing this
        // player before the lock (e.g. /logout while authenticated in explicit lockdown) must
        // drop the acquired target; blocking only new targets is not enough. Clears Mob.target,
        // Brain ATTACK_TARGET memory and last-hurt memory. After authentication this guard is
        // inactive again, so mobs may acquire new targets normally.
        clearLockedTargets(p);
        // UX standard §5: stale void playerdata is rescued first; void isolation then captures the
        // return anchor + gamemode and enters the empty dimension for this episode when enabled.
        if (!recoverFromVoidOnJoin(p)) {
            s.restoreBlocked = true;
            return;
        }
        if (isVoidIsolationEnabled() && enterVoidIsolation(s, p, true)) {
            // An older lockdown row still owns the inventory and the final return position.
            if (!s.restoreRowPresent) {
                return;
            }
        }
        Anchor a = anchors.get(s.uuid);
        if (a == null) {
            a = snapshotAnchor(p);
            anchors.put(s.uuid, a);
        }
        Config cfg = auth.config();
        // An explicit logout re-locks the player in place, without taking another snapshot.
        if (s.authenticatedOnce || (!s.restoreRowPresent && !cfg.inventoryBackupEnabled && !cfg.safeSpawnEnabled)) {
            return;
        }
        try {
            PendingRestore existing = auth.storage().read(c -> PendingRestoreDao.find(c, cfg.tablePrefix, s.arrival.playerKey));
            if (existing != null || s.restoreRowPresent) {
                applyPlacement(p, s, existing);
                return;
            }
            PendingRestore row = new PendingRestore();
            row.playerKey = s.arrival.playerKey;
            row.accountId = s.accountId;
            row.dimension = a.dimension.location().toString();
            row.posX = a.x;
            row.posY = a.y;
            row.posZ = a.z;
            row.yaw = a.yaw;
            row.pitch = a.pitch;
            row.createdAt = System.currentTimeMillis();
            row.updatedAt = row.createdAt;
            if (cfg.inventoryBackupEnabled) {
                byte[] backup = serializePlayer(p);
                if (backup == null) {
                    LOG.error("UniLogin: inventory snapshot serialization failed for {}; keeping inventory untouched", s.username);
                    s.restoreBlocked = true;
                    return;
                }
                row.inventoryBackup = backup;
                row.backupFormat = BACKUP_FORMAT;
                row.backupSha256 = io.github.codfish789.unilogin.crypto.CryptoUtil.sha256Hex(backup);
            }
            final PendingRestore frow = row;
            PendingRestore stored;
            try {
                stored = auth.storage().writeFull(c -> PendingRestoreDao.saveIfAbsent(c, cfg.tablePrefix, frow, frow.updatedAt));
            } catch (StorageException e) {
                LOG.error("UniLogin: pending_restore persistence failed for {} (FULL write); fail-closed", s.username);
                s.restoreBlocked = true;
                return;
            }
            applyPlacement(p, s, stored);
        } catch (Throwable t) {
            LOG.error("UniLogin: pending_restore setup failed for {} ({}); fail-closed", s.username, t.getClass().getSimpleName());
            s.restoreBlocked = true;
        }
    }

    private void applyPlacement(ServerPlayer p, Session s, PendingRestore row) {
        // A position-only restore must never authorize clearing the player's live inventory.
        if (row == null || !s.arrival.playerKey.equals(row.playerKey) || !validSnapshot(row)) {
            LOG.error("UniLogin: missing or invalid persisted restore for {}", s.username);
            s.restoreBlocked = true;
            return;
        }
        s.restoreRowPresent = true;
        Config cfg = auth.config();
        if (row.hasBackup()) {
            p.getInventory().clearContent();
        }
        if (!s.isolationVoidActive && cfg.safeSpawnEnabled) {
            if (!teleportToSafeSpawn(p)) {
                s.restoreBlocked = true;
            }
        }
    }

    static boolean validSnapshot(PendingRestore row) {
        // A saved return position must never designate the temporary isolation world.
        if (IsolationPolicy.isVoidDimension(row.dimension)) {
            return false;
        }
        if (!row.hasBackup()) {
            return row.inventoryBackup == null && row.backupFormat == null && row.backupSha256 == null;
        }
        return BACKUP_FORMAT.equals(row.backupFormat) && row.backupSha256 != null
                && io.github.codfish789.unilogin.crypto.CryptoUtil.sha256Hex(row.inventoryBackup)
                        .equalsIgnoreCase(row.backupSha256);
    }

    private boolean teleportToSafeSpawn(ServerPlayer p) {
        try {
            MinecraftServer srv = auth.server();
            if (srv == null) {
                return false;
            }
            ServerLevel level = srv.overworld();
            BlockPos spawn = SafeSpawn.find(level);
            if (spawn == null) {
                return false;
            }
            runAllowingTravel(() -> p.teleportTo(level, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, p.getYRot(), p.getXRot()));
            if (p.level() != level || Math.abs(p.getX() - (spawn.getX() + 0.5)) > 0.01
                    || Math.abs(p.getY() - spawn.getY()) > 0.01
                    || Math.abs(p.getZ() - (spawn.getZ() + 0.5)) > 0.01) {
                return false;
            }
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            p.setOnGround(true);
            // Freeze against the new location, leaving the persisted return coordinates untouched.
            Anchor anchor = anchors.get(p.getUUID());
            if (anchor != null) {
                anchor.dimension = p.level().dimension();
                anchor.x = p.getX();
                anchor.y = p.getY();
                anchor.z = p.getZ();
            }
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: safe spawn teleport failed ({})", t.getClass().getSimpleName());
            return false;
        }
    }

    private static byte[] serializePlayer(ServerPlayer p) {
        try {
            CompoundTag tag = new CompoundTag();
            p.saveWithoutId(tag);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            NbtIo.writeCompressed(tag, bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    public boolean hasPendingRestore(Session s) {
        return s.restoreRowPresent || s.restoreBlocked;
    }

    /**
     * Restores the pending_restore row before a player is released (SCHEMA.md §9.4): verify sha256
     * and format (fail-closed), replace inventory, teleport, force-save player data, delete row.
     * Any failure keeps the row and returns false (caller kicks with ERR_RESTORE_FAILED 37).
     */
    public boolean restoreBeforeAuthenticated(Session s, ServerPlayer p) {
        if (s.restoreBlocked) {
            return false;
        }
        Config cfg = auth.config();
        String key = s.arrival == null ? s.uuid.toString() : s.arrival.playerKey;
        try {
            PendingRestore row = auth.storage().read(c -> PendingRestoreDao.find(c, cfg.tablePrefix, key));
            if (row == null) {
                LOG.error("UniLogin: expected pending restore is missing for {}", s.username);
                return false;
            }
            if (!key.equals(row.playerKey) || IsolationPolicy.isVoidDimension(row.dimension)
                    || (!row.hasBackup() && !validSnapshot(row))) {
                auditRestoreFailure(s, "unknown_format");
                return false;
            }
            // Leave spectator mode before applying the saved state. A later void return
            // would overwrite the authoritative position with the temporary safe spawn.
            if (s.isolationVoidActive && !restoreFromVoid(s, p)) {
                auditRestoreFailure(s, "return_failed");
                return false;
            }
            if (row.hasBackup()) {
                if (!BACKUP_FORMAT.equals(row.backupFormat) || row.backupSha256 == null) {
                    LOG.error("UniLogin: pending_restore has unknown format for {}; fail-closed", s.username);
                    return false;
                }
                String actual = io.github.codfish789.unilogin.crypto.CryptoUtil.sha256Hex(row.inventoryBackup);
                if (!actual.equalsIgnoreCase(row.backupSha256)) {
                    LOG.error("UniLogin: pending_restore sha256 mismatch for {}; fail-closed", s.username);
                    auditRestoreFailure(s, "sha256_mismatch");
                    return false;
                }
                CompoundTag tag;
                try (ByteArrayInputStream bis = new ByteArrayInputStream(row.inventoryBackup)) {
                    tag = NbtIo.readCompressed(bis);
                }
                if (tag == null) {
                    auditRestoreFailure(s, "unknown_format");
                    return false;
                }
                try {
                    p.load(tag);
                } catch (Throwable t) {
                    LOG.error("UniLogin: pending_restore deserialize/apply failed for {} ({}); fail-closed", s.username, t.getClass().getSimpleName());
                    auditRestoreFailure(s, "unknown_format");
                    return false;
                }
            }
            try {
                net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(row.dimension);
                if (rl == null) {
                    auditRestoreFailure(s, "unknown_format");
                    return false;
                }
                ResourceKey<Level> dim = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        rl);
                ServerLevel level = auth.server() == null ? null : auth.server().getLevel(dim);
                if (level == null) {
                    LOG.error("UniLogin: pending_restore target dimension is unavailable for {}; fail-closed", s.username);
                    auditRestoreFailure(s, "unknown_format");
                    return false;
                }
                runAllowingTravel(() -> p.teleportTo(level, row.posX, row.posY, row.posZ, row.yaw, row.pitch));
                p.setDeltaMovement(Vec3.ZERO);
            } catch (Throwable t) {
                LOG.error("UniLogin: pending_restore teleport failed for {} ({}); fail-closed", s.username, t.getClass().getSimpleName());
                auditRestoreFailure(s, "unknown_format");
                return false;
            }
            if (!forceSavePlayer(p)) {
                LOG.error("UniLogin: forced player data save failed after restore for {}; fail-closed", s.username);
                auditRestoreFailure(s, "save_failed");
                return false;
            }
            Boolean deleted;
            try {
                deleted = auth.storage().write(c -> PendingRestoreDao.deleteIfUnchanged(c, cfg.tablePrefix, key, row.updatedAt));
            } catch (StorageException e) {
                auditRestoreFailure(s, "delete_failed");
                return false;
            }
            if (deleted == null || !deleted) {
                // 0 rows could mean a concurrent delete; verify the row is really gone before releasing.
                PendingRestore still = auth.storage().read(c -> PendingRestoreDao.find(c, cfg.tablePrefix, key));
                if (still != null) {
                    auditRestoreFailure(s, "delete_failed");
                    return false;
                }
            }
            s.restoreRowPresent = false;
            return true;
        } catch (Throwable t) {
            LOG.error("UniLogin: pending_restore restore failed for {} ({}); fail-closed", s.username, t.getClass().getSimpleName());
            auditRestoreFailure(s, "unknown_format");
            return false;
        }
    }

    private void auditRestoreFailure(Session s, String category) {
        Map<String, Object> detail = new java.util.LinkedHashMap<>();
        detail.put("reasonCategory", category);
        auth.audit().record("RESTORE_FAILURE", "ERROR", "SYSTEM", null, null, "restore", s.username, null,
                "ERROR", "ERR_RESTORE_FAILED", detail);
    }

    private boolean forceSavePlayer(ServerPlayer p) {
        try {
            MinecraftServer srv = auth.server();
            if (srv == null) {
                return false;
            }
            PlayerList players = srv.getPlayerList();
            if (players.getPlayer(p.getUUID()) != p) {
                return false;
            }
            CompoundTag expected = new CompoundTag();
            p.saveWithoutId(expected);
            PlayerSaveVerifier verifier = new PlayerSaveVerifier(
                    srv.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                            .resolve(p.getUUID() + ".dat"), expected::get);
            // DedicatedPlayerList inherits this protected method from PlayerList.
            Method save;
            try {
                save = PlayerList.class.getDeclaredMethod("save", ServerPlayer.class);
            } catch (NoSuchMethodException productionName) {
                save = PlayerList.class.getDeclaredMethod("m_6765_", ServerPlayer.class);
            }
            if (save.trySetAccessible()) {
                save.invoke(players, p);
            } else {
                // Some module configurations disallow deep reflection. Use the public save path.
                players.saveAll();
            }
            verifier.verify(input -> NbtIo.readCompressed(input)::get);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: force save via PlayerList.save failed ({})", t.getClass().getSimpleName());
            return false;
        }
    }

    /** Called on the main thread after AUTHENTICATED was applied: restore abilities/effects, drop anchor. */
    public void onAuthenticated(Session s, ServerPlayer p) {
        restoreFromVoid(s, p);
        Anchor a = anchors.remove(s.uuid);
        if (a != null) {
            try {
                p.getAbilities().mayfly = a.hadMayFly;
                p.getAbilities().flying = a.hadFlying && a.hadMayFly;
                p.onUpdateAbilities();
            } catch (Throwable ignored) {
                // ignore
            }
            if (a.blindnessApplied && !a.hadBlindness) {
                try {
                    p.removeEffect(MobEffects.BLINDNESS);
                } catch (Throwable ignored) {
                    // ignore
                }
            }
        }
        s.restoreRowPresent = false;
    }

    public void onCleanup(Session s) {
        ServerPlayer p = auth.playerOf(s.uuid);
        if (p != null) {
            try {
                restoreFromVoid(s, p);
            } catch (Throwable ignored) {
                // best effort; pre-disconnect restore already ran
            }
        }
        Anchor a = anchors.remove(s.uuid);
        if (a != null) {
            if (p != null) {
                try {
                    p.getAbilities().mayfly = a.hadMayFly;
                    p.getAbilities().flying = a.hadFlying && a.hadMayFly;
                    p.onUpdateAbilities();
                    if (a.blindnessApplied && !a.hadBlindness) {
                        p.removeEffect(MobEffects.BLINDNESS);
                    }
                } catch (Throwable ignored) {
                    // ignore
                }
            }
        }
        s.isolationVoidActive = false;
        s.isolationReturnDim = null;
        s.isolationReturnGameType = null;
    }

    public void onPlayerLeft(UUID uuid) {
        anchors.remove(uuid);
    }

    // ------------------------------------------------------------------ events

    @SubscribeEvent
    public void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !AuthManager.isFakePlayer(p)) {
            auth.onPlayerJoin(p);
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !AuthManager.isFakePlayer(p)) {
            MinecraftServer srv = auth.server();
            if (srv != null && !srv.isSameThread()) {
                // Hardening 2.1: PlayerLoggedOutEvent is expected on the server thread; hop
                // defensively rather than mutating world state from a networking thread.
                srv.execute(() -> auth.onPlayerLogout(p));
                return;
            }
            auth.onPlayerLogout(p);
        }
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            Anchor a = snapshotAnchor(p);
            anchors.put(p.getUUID(), a);
            if (auth.config().safeSpawnEnabled && !teleportToSafeSpawn(p)) {
                Session session = auth.session(p.getUUID());
                if (session != null) {
                    session.restoreBlocked = true;
                }
            }
        }
    }

    @SubscribeEvent
    public void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        // PlayerChangedDimensionEvent is NOT cancelable on Forge/NeoForge 1.20.1 (calling
        // setCanceled throws UnsupportedOperationException). It is only a notification; our own
        // void/rescue/anchor teleports are allowed via allowTravel, and an unexpected external
        // teleport of a locked player is pulled back to the anchor.
        if (allowTravel) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            Anchor a = anchors.get(p.getUUID());
            if (a != null && p.level().dimension() != a.dimension) {
                teleportToAnchor(p, a);
            }
        }
    }

    @SubscribeEvent
    public void onTravelDimension(EntityTravelToDimensionEvent event) {
        // Cancelable portal/dimension travel for locked players; never blocks our own isolation,
        // rescue or return teleports, which run inside runAllowingTravel.
        if (allowTravel) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onChat(ServerChatEvent event) {
        ServerPlayer p = event.getPlayer();
        if (p != null && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
            Session s = auth.session(p.getUUID());
            if (s != null) {
                auth.sendGuidePublic(s, "unilogin.chat.missingSlash");
            }
        }
    }

    @SubscribeEvent
    public void onCommand(CommandEvent event) {
        try {
            var source = event.getParseResults().getContext().getSource();
            Entity entity = source.getEntity();
            if (!(entity instanceof ServerPlayer p) || !auth.isLocked(p.getUUID())) {
                return;
            }
            String raw = event.getParseResults().getReader().getString();
            if (!allowedLockedCommand(raw)) {
                event.setCanceled(true);
                Session s = auth.session(p.getUUID());
                if (s != null) {
                    auth.sendGuidePublic(s, "unilogin.error.command_not_allowed");
                }
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin: command whitelist check error ({})", t.getClass().getSimpleName());
        }
    }

    public boolean allowedLockedCommand(String raw) {
        Config cfg = auth.config();
        String s = raw == null ? "" : raw.stripLeading();
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        int sp = 0;
        while (sp < s.length() && !Character.isWhitespace(s.charAt(sp))) {
            sp++;
        }
        String root = s.substring(0, sp).toLowerCase(java.util.Locale.ROOT);
        String rest = s.substring(sp).stripLeading();
        java.util.Set<String> loginRoots = new java.util.HashSet<>();
        loginRoots.add("login");
        if (cfg.aliasLogin != null && !cfg.aliasLogin.isEmpty()) {
            loginRoots.add(cfg.aliasLogin);
        }
        java.util.Set<String> registerRoots = new java.util.HashSet<>();
        registerRoots.add("register");
        if (cfg.aliasRegister != null && !cfg.aliasRegister.isEmpty()) {
            registerRoots.add(cfg.aliasRegister);
        }
        java.util.Set<String> uniloginRoots = new java.util.HashSet<>();
        uniloginRoots.add("unilogin");
        if (cfg.aliasUnilogin != null && !cfg.aliasUnilogin.isEmpty()) {
            uniloginRoots.add(cfg.aliasUnilogin);
        }
        if (loginRoots.contains(root) || registerRoots.contains(root)) {
            return true;
        }
        if (uniloginRoots.contains(root)) {
            int ep = 0;
            while (ep < rest.length() && !Character.isWhitespace(rest.charAt(ep))) {
                ep++;
            }
            String sub = rest.substring(0, ep).toLowerCase(java.util.Locale.ROOT);
            return "gui".equals(sub);
        }
        return cfg.preAuthWhitelist.contains(root);
    }

    @SubscribeEvent
    public void onInteract(PlayerInteractEvent event) {
        // Forge 1.20.1: LeftClickEmpty / RightClickEmpty are PlayerInteractEvent subclasses that are
        // NOT @Cancelable. Calling setCanceled(true) on them throws IllegalArgumentException
        // ("Attempted to cancel a uncancelable event") - the same class of crash as the 1.8.9
        // LivingSetAttackTargetEvent P0. They are client-side-only events and Protection is a
        // server-side listener, but guard anyway: never cancel a non-cancelable event.
        if (event instanceof PlayerInteractEvent.LeftClickEmpty || event instanceof PlayerInteractEvent.RightClickEmpty) {
            return;
        }
        if (locked(event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public void onInteractEntity(PlayerInteractEvent.EntityInteract event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public void onInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onLivingAttack(LivingAttackEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.config().damageImmunity && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.config().damageImmunity && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.config().damageImmunity && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onTarget(LivingChangeTargetEvent event) {
        if (!auth.config().mobTargetImmunity) {
            return;
        }
        LivingEntity target = event.getNewTarget();
        if (target instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            // Security audit 2026-12-26. Two different vanilla paths fire this event:
            //  - MOB_TARGET (Mob#setTarget): cancel keeps the current target, so clearing a
            //    freshly-acquired target requires setNewTarget(null) (sets target = null).
            //  - BEHAVIOR_TARGET (StartAttacking): the patched vanilla code calls
            //    memory.set(event.getNewTarget()) where MemoryAccessor#set is Optional.of(...)
            //    -> a null newTarget would throw NullPointerException on the server thread.
            //    That path already checks isCanceled() and returns false, so cancel there.
            if (event.getTargetType() == LivingChangeTargetEvent.LivingTargetType.BEHAVIOR_TARGET) {
                event.setCanceled(true);
            } else {
                event.setNewTarget(null);
            }
        }
    }

    /**
     * Clears every target reference a mob may hold on this (now) locked player: the Mob target
     * field, Brain ATTACK_TARGET memory (brain-based mobs), and last-hurt-by memories that would
     * immediately drive a re-target attempt. Best-effort per entity; never throws out of the
     * event handler.
     */
    private void clearLockedTargets(ServerPlayer player) {
        if (!auth.config().mobTargetImmunity) {
            return;
        }
        if (player == null) {
            return;
        }
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return;
        }
        try {
            for (ServerLevel level : srv.getAllLevels()) {
                if (level == null) {
                    continue;
                }
                for (Entity e : level.getAllEntities()) {
                    if (!(e instanceof Mob mob)) {
                        continue;
                    }
                    try {
                        if (mob.getTarget() == player) {
                            mob.setTarget(null);
                        }
                        Brain<?> brain = mob.getBrain();
                        if (brain != null && brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) == player) {
                            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
                        }
                        if (mob.getLastHurtByMob() == player) {
                            mob.setLastHurtByMob(null);
                        }
                    } catch (Throwable ignored) {
                        // best-effort per mob
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: locked-player target clear failed ({})", t.getClass().getSimpleName());
        }
    }

    @SubscribeEvent
    public void onMount(EntityMountEvent event) {
        if (event.isMounting() && event.getEntityMounting() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBreak(BlockEvent.BreakEvent event) {
        if (locked(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onToss(ItemTossEvent event) {
        if (locked(event.getPlayer())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onPickup(EntityItemPickupEvent event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onContainerOpen(PlayerContainerEvent.Open event) {
        // Forge 1.20.1: PlayerContainerEvent.Open is NOT @Cancelable (no annotation). Calling
        // setCanceled(true) here would throw IllegalArgumentException on the server thread when a
        // locked player opens any container. Close the freshly opened menu instead, exactly like
        // the 1.20.2/1.20.4 branches do.
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())
                && event.getContainer() != p.inventoryMenu) {
            try {
                p.closeContainer();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    @SubscribeEvent
    public void onSleep(PlayerSleepInBedEvent event) {
        if (locked(event.getEntity())) {
            event.setResult(Player.BedSleepingProblem.OTHER_PROBLEM);
        }
    }

    @SubscribeEvent
    public void onSetSpawn(PlayerSetSpawnEvent event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onPortal(PlayerEvent.PlayerChangedDimensionEvent event) {
        // handled in onChangedDimension; kept for clarity
    }
}
