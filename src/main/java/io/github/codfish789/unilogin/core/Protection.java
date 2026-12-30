package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.AuthManager.Session;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.storage.PendingRestore;
import io.github.codfish789.unilogin.storage.PendingRestoreDao;
import io.github.codfish789.unilogin.storage.StorageException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.minecraft.util.TriState;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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
 * <p>NeoForge 21.1 (1.21.1) has no Bukkit-style move/container/inventory-click events and this
 * branch ships no Mixin: movement, teleport and container state are enforced on the server thread
 * every tick and through the available NeoForge 21.1 events. See docs/VERIFICATION.md for the
 * honest coverage matrix and residual gaps (e.g. same-tick inventory click packets, Tab-completion).</p>
 */
public final class Protection {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final String BACKUP_FORMAT = "unilogin:nbt-gzip-v1";

    private final AuthManager auth;
    private final ConcurrentHashMap<UUID, Anchor> anchors = new ConcurrentHashMap<>();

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
    public void onServerTick(ServerTickEvent.Post event) {
        try {
            auth.tick();
        } catch (Throwable t) {
            LOG.error("UniLogin: server tick error ({})", t.getClass().getSimpleName());
        }
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || AuthManager.isFakePlayer(p)) {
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
            // task-139: periodic sweep (every 8 ticks) for brain-based / direct target or anger
            // assignments that bypass LivingChangeTargetEvent (NeutralMob anger, ANGRY_AT memory).
            if ((p.tickCount & 7) == 0) {
                clearLockedTargets(p);
            }
            enforce(p, s);
        } catch (Throwable t) {
            LOG.error("UniLogin: protection tick failed for {} ({})", s.username, t.getClass().getSimpleName());
        }
    }

    private void enforce(ServerPlayer p, Session s) {
        // UX_STANDARD §5.2: spectators in unilogin:void stay at their private void spot; never pull
        // them back to the pre-auth overworld anchor and never touch their spectator abilities.
        if (s.voidIsolated) {
            enforceVoid(p, s);
            Anchor original = anchors.get(s.uuid);
            if (original != null) {
                maintainVitals(p, original, auth.config());
            }
            return;
        }
        Config cfg = auth.config();
        Anchor a = anchors.get(p.getUUID());
        if (a == null) {
            a = snapshotAnchor(p);
            anchors.put(p.getUUID(), a);
        }
        // Pull the player back to the anchor whenever position/dimension drifted (movement, teleport, portals).
        boolean wrongDim = p.level().dimension() != a.dimension;
        double distSq = p.position().distanceToSqr(a.x, a.y, a.z);
        if (wrongDim || distSq > 0.0004) {
            if (Boolean.getBoolean("unilogin.debug.mobs")) {
                LOG.info("UniLogin: [diag][anchor] enforce teleport from y={} to anchor y={} (distSq={})", p.getY(), a.y, distSq);
            }
            teleportToAnchor(p, a);
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        maintainVitals(p, a, cfg);
        if (p.containerMenu != p.inventoryMenu) {
            try {
                p.closeContainer();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        // Damage events enforce immunity without persisting invulnerable flags to player data.
        if ((p.getAbilities().mayfly || p.getAbilities().flying)) {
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
        // task-139/143 (anchor landing): ground the anchor so a mid-air lock/relock (knockback
        // before /logout, airborne join) lands on the ground instead of floating and being
        // pulled down into a "moved wrongly" kick. Grounded players keep their exact Y.
        a.y = groundedAnchorY(p);
        if (Boolean.getBoolean("unilogin.debug.mobs")) {
            LOG.info("UniLogin: [diag][anchor] snapshot y={} -> a.y={} at {},{}", p.getY(), a.y, p.getX(), p.getZ());
        }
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

    // A dimension-change callback can run synchronously inside the teleport itself. Authorize only
    // the player and destination of this transfer, including nested calls on the same server thread.
    private final ThreadLocal<Transfer> currentTransfer = new ThreadLocal<>();

    private record Transfer(ServerPlayer player, ServerLevel destination) {}

    private boolean isOurTransfer(ServerPlayer player, ResourceKey<Level> destination) {
        Transfer transfer = currentTransfer.get();
        return transfer != null && transfer.player() == player
                && transfer.destination().dimension().equals(destination);
    }

    private void transfer(ServerPlayer player, ServerLevel target, double x, double y, double z,
                          float yaw, float pitch) {
        Transfer previous = currentTransfer.get();
        currentTransfer.set(new Transfer(player, target));
        try {
            if (!player.teleportTo(target, x, y, z, java.util.Set.of(), yaw, pitch, true)) {
                throw new IllegalStateException("Player transfer rejected");
            }
            if (player.level() != target || Math.abs(player.getX() - x) > 0.01
                    || Math.abs(player.getY() - y) > 0.01 || Math.abs(player.getZ() - z) > 0.01) {
                throw new IllegalStateException("Player did not reach the requested destination");
            }
        } finally {
            if (previous == null) {
                currentTransfer.remove();
            } else {
                currentTransfer.set(previous);
            }
        }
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
            transfer(p, level, a.x, a.y, a.z, a.yaw, a.pitch);
            p.setDeltaMovement(Vec3.ZERO);
        } catch (Throwable t) {
            LOG.warn("UniLogin: anchor teleport failed for {} ({})", p.getGameProfile().name(), t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ pending_restore (optional features)

    /** Called on the main thread when an episode locks (join or /logout). Only join creates snapshots. */
    public void onLockStarted(Session s) {
        ServerPlayer p = auth.playerOf(s.uuid);
        if (p == null) {
            return;
        }
        // Security audit (task-139): a mob already chasing this player before the lock (e.g.
        // /logout while authenticated in explicit lockdown) must drop the acquired target;
        // blocking only new targets is not enough. Clears Mob.target, Brain memories and
        // last-hurt / persistent-anger references; after auth this guard is inactive again.
        clearLockedTargets(p);
        // UX_STANDARD §5.2: isolationMode=void -> spectator in the empty unilogin:void dimension.
        if (auth.isVoidIsolationEnabled()) {
            enterVoidIsolation(s, p);
            if (s.restoreBlocked) {
                return;
            }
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
            row.dimension = a.dimension.identifier().toString();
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
        if (!s.voidIsolated && cfg.safeSpawnEnabled) {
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
            transfer(p, level, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, p.getYRot(), p.getXRot());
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

    /**
     * 1.21.11: player NBT serialization moved to the ValueInput/ValueOutput (TagValueInput/TagValueOutput)
     * API. The inventoryBackup row is an authoritative snapshot of the full online inventory
     * (main + armor + offhand) plus the carried cursor stack, encoded as gzip NBT
     * (same "unilogin:nbt-gzip-v1" row format id; payload is the versioned inventory snapshot).
     */
    private static byte[] serializePlayer(ServerPlayer p) {
        try {
            net.minecraft.world.level.storage.TagValueOutput out = net.minecraft.world.level.storage.TagValueOutput
                    .createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, p.registryAccess());
            out.putInt("version", 2);
            p.getInventory().save(out.list("inventory", net.minecraft.world.ItemStackWithSlot.CODEC));
            // Inventory.save only covers main slots. clearContent also clears EntityEquipment.
        net.minecraft.world.entity.EntityEquipment equipment = new net.minecraft.world.entity.EntityEquipment();
        for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
            if (slot != net.minecraft.world.entity.EquipmentSlot.MAINHAND && !p.getItemBySlot(slot).isEmpty()) {
                equipment.set(slot, p.getItemBySlot(slot).copy());
            }
        }
        out.store("equipment", net.minecraft.world.entity.EntityEquipment.CODEC, equipment);
        net.minecraft.world.item.ItemStack cursor = p.containerMenu == null
                    ? net.minecraft.world.item.ItemStack.EMPTY : p.containerMenu.getCarried();
            if (cursor != null && !cursor.isEmpty()) {
                out.store("cursor", net.minecraft.world.item.ItemStack.CODEC, cursor);
            }
            CompoundTag tag = out.buildResult();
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
     * UX_STANDARD §4 ghost protection & C-12: delegate to {@link io.github.codfish789.unilogin.core.isolation.LockedPacketFilter#resyncBlock}
     * which enforces server-thread dispatch, reach &lt;= 16 blocks, world bounds, and loaded-chunk checks.
     */
    private void resyncBlock(ServerPlayer p, BlockPos pos) {
        io.github.codfish789.unilogin.core.isolation.LockedPacketFilter.resyncBlock(p, pos);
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
            if (s.voidIsolated && !restoreFromVoid(s, p, true)) {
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
                    tag = NbtIo.readCompressed(bis, NbtAccounter.unlimitedHeap());
                }
                if (tag == null) {
                    auditRestoreFailure(s, "unknown_format");
                    return false;
                }
                try {
                    // 1.21.11: restore the authoritative inventory snapshot (main + armor + offhand +
                    // carried cursor). The entity position/state is restored explicitly below.
                    net.minecraft.world.level.storage.ValueInput vin = net.minecraft.world.level.storage.TagValueInput
                            .create(net.minecraft.util.ProblemReporter.DISCARDING, p.registryAccess(), tag);
                    if (p.containerMenu != null && p.containerMenu != p.inventoryMenu) {
                        try {
                            p.closeContainer();
                        } catch (Throwable ignored) {
                        }
                    }
                    p.getInventory().clearContent();
                    p.getInventory().load(vin.listOrEmpty("inventory", net.minecraft.world.ItemStackWithSlot.CODEC));
                vin.read("equipment", net.minecraft.world.entity.EntityEquipment.CODEC).ifPresent(equipment -> {
                    for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                        if (slot != net.minecraft.world.entity.EquipmentSlot.MAINHAND && !equipment.get(slot).isEmpty()) {
                            p.setItemSlot(slot, equipment.get(slot).copy());
                        }
                    }
                });
                p.getInventory().setChanged();
                p.inventoryMenu.sendAllDataToRemote();
                    if (p.containerMenu != null) {
                        p.containerMenu.setCarried(net.minecraft.world.item.ItemStack.EMPTY);
                        vin.read("cursor", net.minecraft.world.item.ItemStack.CODEC).ifPresent(c -> {
                            if (c != null && !c.isEmpty()) {
                                p.containerMenu.setCarried(c);
                            }
                        });
                    }
                } catch (Throwable t) {
                    LOG.error("UniLogin: pending_restore deserialize/apply failed for {} ({}); fail-closed", s.username, t.getClass().getSimpleName());
                    auditRestoreFailure(s, "unknown_format");
                    return false;
                }
            }
            try {
                net.minecraft.resources.Identifier rl = net.minecraft.resources.Identifier.tryParse(row.dimension);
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
                transfer(p, level, row.posX, row.posY, row.posZ, row.yaw, row.pitch);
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
            net.minecraft.world.level.storage.TagValueOutput out = net.minecraft.world.level.storage.TagValueOutput
                    .createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, p.registryAccess());
            p.saveWithoutId(out);
            CompoundTag expected = out.buildResult();
            PlayerSaveVerifier verifier = new PlayerSaveVerifier(
                    srv.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                            .resolve(p.getUUID() + ".dat"), expected::get);
            // DedicatedPlayerList inherits this protected method from PlayerList.
            Method save = PlayerList.class.getDeclaredMethod("save", ServerPlayer.class);
            if (save.trySetAccessible()) {
                save.invoke(players, p);
            } else {
                // Some module configurations disallow deep reflection. Use the public save path.
                players.saveAll();
            }
            verifier.verify(input -> NbtIo.readCompressed(input, net.minecraft.nbt.NbtAccounter.create(64L << 20))::get);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: force save via PlayerList.save failed ({})", t.getClass().getSimpleName());
            return false;
        }
    }

    /** Called on the main thread after AUTHENTICATED was applied: restore abilities/effects, drop anchor. */
    public void onAuthenticated(Session s, ServerPlayer p) {
        if (s.voidIsolated) {
            restoreFromVoid(s, p, true);
        }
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
        if (s != null && s.voidIsolated) {
            ServerPlayer p = auth.playerOf(s.uuid);
            if (p != null) {
                restoreFromVoid(s, p, false);
            }
        }
        Anchor a = anchors.remove(s.uuid);
        if (a != null) {
            ServerPlayer p = auth.playerOf(s.uuid);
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
    }

    public void onPlayerLeft(UUID uuid) {
        anchors.remove(uuid);
    }

    // ------------------------------------------------------------------ UX_STANDARD §5 isolationMode=void

    private ServerLevel voidLevel() {
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return null;
        }
        try {
            return srv.getLevel(ResourceKey.create(Registries.DIMENSION,
                    Identifier.parse(IsolationPolicy.VOID_DIMENSION)));
        } catch (Throwable t) {
            return null;
        }
    }

    private void enterVoidIsolation(Session s, ServerPlayer p) {
        ServerLevel level = voidLevel();
        if (level == null) {
            LOG.error("UniLogin: isolationMode=void but dimension {} is unavailable; falling back to in-place lockdown", IsolationPolicy.VOID_DIMENSION);
            return;
        }
        try {
            if (!s.voidIsolated) {
                // Save the return anchor (dimension + position + rotation + original game mode).
                s.voidReturnDim = p.level().dimension().identifier().toString();
                s.voidReturnX = p.getX();
                s.voidReturnY = groundedAnchorY(p);
                s.voidReturnZ = p.getZ();
                s.voidReturnYaw = p.getYRot();
                s.voidReturnPitch = p.getXRot();
                s.voidReturnGameMode = p.gameMode.getGameModeForPlayer().getName();
                s.voidReturnValid = true;
                s.voidIsolated = true;
                // task-76 P1-2: void entry is complete; stop dropping pre-void world packets.
                auth.clearPreJoin(s.uuid);
            }
            anchors.computeIfAbsent(s.uuid, id -> snapshotAnchor(p));
            p.setGameMode(GameType.SPECTATOR);
            IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(s.uuid);
            transfer(p, level, spot.x(), spot.y(), spot.z(), p.getYRot(), p.getXRot());
            p.setDeltaMovement(Vec3.ZERO);
        } catch (Throwable t) {
            s.restoreBlocked = true;
            LOG.warn("UniLogin: void isolation failed for {} ({})", s.username, t.getClass().getSimpleName());
        }
    }

    private void enforceVoid(ServerPlayer p, Session s) {
        ServerLevel level = voidLevel();
        if (level == null) {
            return;
        }
        IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(s.uuid);
        boolean wrongDim = p.level() != level;
        // task-73: hard freeze - every tick, any position drift beyond epsilon is snapped back to
        // the per-player void spot while preserving the player's current look (yaw/pitch).
        boolean moved = wrongDim || IsolationPolicy.movedBeyond(p.getX(), p.getY(), p.getZ(),
                spot.x(), spot.y(), spot.z(), IsolationPolicy.VOID_MOVE_EPSILON);
        if (moved) {
            try {
                transfer(p, level, spot.x(), spot.y(), spot.z(), p.getYRot(), p.getXRot());
                p.setDeltaMovement(Vec3.ZERO);
                p.resetFallDistance();
                p.setOnGround(true);
            } catch (Throwable t) {
                LOG.warn("UniLogin: void anchor teleport failed for {} ({})", s.username, t.getClass().getSimpleName());
            }
        }
    }

    /**
     * Returns a void-isolated player to the saved anchor (dimension/position/rotation/original
     * game mode) - or to the overworld spawn + SURVIVAL when no anchor is known (crash recovery).
     * Called on auth success, timeout/kick, cleanup and disconnect; idempotent.
     */
    public boolean restoreFromVoid(Session s, ServerPlayer p, boolean authenticated) {
        if (s == null || p == null || !s.voidIsolated) {
            return true;
        }
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return false;
        }
        // Hardening 2.1 defense-in-depth: world/gamemode mutations must only run on the server
        // thread (disconnect hooks can fire off-thread in other loaders). Off-thread callers get
        // false without touching world state; the main-thread logout/cleanup path retries.
        if (!srv.isSameThread()) {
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
            String dimId = s.voidReturnValid ? IsolationPolicy.returnDimension(s.voidReturnDim) : IsolationPolicy.OVERWORLD_DIMENSION;
            ServerLevel level = null;
            try {
                level = srv.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dimId)));
            } catch (Throwable ignored) {
                // invalid dimension id -> overworld
            }
            boolean useAnchor = s.voidReturnValid && level != null;
            if (level == null) {
                level = srv.overworld();
                dimId = IsolationPolicy.OVERWORLD_DIMENSION;
            }
            if (level == null) {
                return false;
            }
            double x;
            double y;
            double z;
            float yaw;
            float pitch;
            if (useAnchor) {
                x = s.voidReturnX;
                y = s.voidReturnY;
                z = s.voidReturnZ;
                yaw = s.voidReturnYaw;
                pitch = s.voidReturnPitch;
            } else {
                BlockPos spawn = SafeSpawn.find(level);
                if (spawn == null) {
                    return false;
                }
                x = spawn.getX() + 0.5;
                y = spawn.getY();
                z = spawn.getZ() + 0.5;
                yaw = 0.0f;
                pitch = 0.0f;
            }
            GameType gm = s.voidReturnGameMode == null ? GameType.SURVIVAL : GameType.byName(s.voidReturnGameMode, GameType.SURVIVAL);
            try {
                p.setGameMode(gm);
            } catch (Throwable t) {
                p.setGameMode(GameType.SURVIVAL);
            }
            transfer(p, level, x, y, z, yaw, pitch);
            if (p.level() != level) {
                return false;
            }
            p.resetFallDistance();
            p.setDeltaMovement(Vec3.ZERO);
            s.voidIsolated = false;
            s.voidReturnValid = false;
            s.voidReturnDim = null;
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: void restore failed for {} ({})", s.username, t.getClass().getSimpleName());
            return false;
        } finally {
            synchronized (s) {
                s.isolationRestoring = false;
            }
        }
    }

    /**
     * Join-time recovery (crash / force-kill / stale playerdata): if the joining player is still in
     * unilogin:void, move them to the overworld spawn and restore SURVIVAL before the normal flow.
     */
    public boolean recoverFromVoidOnJoin(ServerPlayer p) {
        if (p == null) {
            return false;
        }
        try {
            String dim = p.level().dimension().identifier().toString();
            if (!IsolationPolicy.isVoidDimension(dim)) {
                return true;
            }
            MinecraftServer srv = auth.server();
            ServerLevel overworld = srv == null ? null : srv.overworld();
            if (overworld == null) {
                return false;
            }
            BlockPos spawn = SafeSpawn.find(overworld);
            if (spawn == null) {
                return false;
            }
            p.setGameMode(GameType.SURVIVAL);
            transfer(p, overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0.0f, 0.0f);
            if (p.level() != overworld) {
                return false;
            }
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            LOG.info("UniLogin: recovered {} from stale void isolation to the overworld spawn", p.getGameProfile().name());
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: void recovery on join failed ({})", t.getClass().getSimpleName());
            return false;
        }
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
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())
                && !isOurTransfer(p, p.level().dimension())) {
            Session session = auth.session(p.getUUID());
            if (session != null && session.voidIsolated) {
                enforceVoid(p, session);
                return;
            }
            Anchor a = anchors.get(p.getUUID());
            if (a != null && !p.level().dimension().equals(a.dimension)) {
                teleportToAnchor(p, a);
            }
        }
    }

    @SubscribeEvent
    public void onTravelToDimension(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())
                && !event.getDimension().equals(p.level().dimension())
                && !isOurTransfer(p, event.getDimension())) {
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
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            if (event.getEntity() instanceof ServerPlayer p) {
                resyncBlock(p, event.getPos());
            }
        }
    }

    @SubscribeEvent
    public void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }

    @SubscribeEvent
    public void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (locked(event.getEntity())) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer p) {
                resyncBlock(p, event.getPos());
            }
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

    /** 1.21.1 NeoForge: LivingAttackEvent/LivingHurtEvent were replaced by the cancellable incoming-damage event. */
    @SubscribeEvent
    public void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.config().damageImmunity && auth.isLocked(p.getUUID())) {
            event.setCanceled(true);
        }
    }

    /** Defence in depth: even if another handler un-cancels incoming damage, zero the final damage. */
    @SubscribeEvent
    public void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.config().damageImmunity && auth.isLocked(p.getUUID())) {
            event.setNewDamage(0.0f);
        }
    }

    @SubscribeEvent
    public void onTarget(LivingChangeTargetEvent event) {
        Config cfg = auth.config();
        if (cfg == null || !cfg.mobTargetImmunity) {
            return;
        }
        LivingEntity target = event.getNewAboutToBeSetTarget();
        if (target instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            // Security audit 2026-12-26 (1.21.11 verification of both vanilla paths):
            //  - MOB_TARGET (Mob#setTarget): uncancelled event assigns this.target = newTarget,
            //    so clearing a freshly-acquired target requires setNewAboutToBeSetTarget(null).
            //  - BEHAVIOR_TARGET (StartAttacking): the patched code checks isCanceled() and
            //    returns false (and also treats a null new target as "do not attack"), so cancel
            //    here - no memory is written with a null target.
            if (Boolean.getBoolean("unilogin.debug.mobs")) {
                LOG.info("UniLogin: [diag][mob] blocked setTarget for locked {} ({})",
                        p.getGameProfile().name(), event.getTargetType());
            }
            if (event.getTargetType() == LivingChangeTargetEvent.LivingTargetType.BEHAVIOR_TARGET) {
                event.setCanceled(true);
            } else {
                event.setNewAboutToBeSetTarget(null);
            }
        }
    }

    /**
     * Clears every target reference a mob may hold on this (now) locked player: Mob.target,
     * Brain ATTACK_TARGET / ANGRY_AT memories, last-hurt memory and NeutralMob persistent anger
     * (endermen/wolves/iron golems ...) that survives target clears. Best-effort per entity;
     * never throws out of the event handler.
     */
    private void clearLockedTargets(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Config cfg = auth.config();
        if (cfg == null || !cfg.mobTargetImmunity) {
            return;
        }
        MinecraftServer srv = auth.server();
        if (srv == null) {
            return;
        }
        int cleared = 0;
        try {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                    player.getX() - 64.0, player.getY() - 64.0, player.getZ() - 64.0,
                    player.getX() + 64.0, player.getY() + 64.0, player.getZ() + 64.0);
            for (ServerLevel level : srv.getAllLevels()) {
                if (level == null) {
                    continue;
                }
                for (net.minecraft.world.entity.Mob mob : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box)) {
                    try {
                        if (mob.getTarget() == player) {
                            mob.setTarget(null);
                            cleared++;
                        }
                        if (mob.getLastHurtByMob() == player) {
                            mob.setLastHurtByMob(null);
                            cleared++;
                        }
                        if (mob instanceof net.minecraft.world.entity.NeutralMob nm) {
                            net.minecraft.world.entity.EntityReference<net.minecraft.world.entity.LivingEntity> angerTarget =
                                    nm.getPersistentAngerTarget();
                            if (angerTarget != null && player.getUUID().equals(angerTarget.getUUID())) {
                                nm.setPersistentAngerTarget(null);
                                cleared++;
                            }
                            if (nm.getPersistentAngerEndTime() > 0) {
                                nm.setPersistentAngerEndTime(0);
                                cleared++;
                            }
                        }
                        net.minecraft.world.entity.ai.Brain<?> brain = mob.getBrain();
                        if (brain != null && brain.getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET).orElse(null) == player) {
                            brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ATTACK_TARGET);
                            cleared++;
                        }
                        if (brain != null) {
                            Object angryAt = brain.getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ANGRY_AT).orElse(null);
                            if (angryAt != null && player.getUUID().equals(angryAt)) {
                                brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.ANGRY_AT);
                                cleared++;
                            }
                        }
                    } catch (Throwable ignored) {
                        // best-effort per mob
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin: locked-player target clear failed ({})", t.getClass().getSimpleName());
        }
        if (cleared > 0 && Boolean.getBoolean("unilogin.debug.mobs")) {
            LOG.info("UniLogin: [diag][mob] cleared {} locked target link(s) for {}",
                    cleared, player.getGameProfile().name());
        }
    }

    /**
     * task-139/143: safe ground Y at the player's current column, used for join/relock anchors and
     * for the void return anchor saved before /logout. Scans at most 24 blocks down for a solid,
     * non-liquid block with two passable blocks above it. Falls back to the player's current Y
     * when no safe column exists. Void spot anchors (y=100) are separate.
     */
    private double groundedAnchorY(ServerPlayer p) {
        if (p == null) {
            return 0.0;
        }
        try {
            if (!(p.level() instanceof ServerLevel level)) {
                return p.getY();
            }
            int bx = (int) Math.floor(p.getX());
            int bz = (int) Math.floor(p.getZ());
            int minY = level.getMinY();
            int maxY = level.getMaxY() + 1;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            return IsolationPolicy.safeAnchorY(p.getY(), minY, maxY,
                    y -> {
                        pos.set(bx, y, bz);
                        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                        return !state.isAir() && state.getFluidState().isEmpty()
                                && state.isSolidRender();
                    },
                    y -> {
                        pos.set(bx, y, bz);
                        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                        return state.getFluidState().isEmpty()
                                && state.getCollisionShape(level, pos).isEmpty();
                    });
        } catch (Throwable t) {
            return p.getY();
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
            if (event.getPlayer() instanceof ServerPlayer p) {
                resyncBlock(p, event.getPos());
            }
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
    public void onPickup(ItemEntityPickupEvent.Pre event) {
        if (event.getPlayer() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            event.setCanPickup(TriState.FALSE);
        }
    }

    @SubscribeEvent
    public void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())
                && event.getContainer() != p.inventoryMenu) {
            // PlayerContainerEvent.Open is not cancellable in NeoForge 21.1: close immediately and
            // let the per-tick enforcement keep containerMenu == inventoryMenu while locked.
            try {
                p.closeContainer();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    @SubscribeEvent
    public void onSleep(CanPlayerSleepEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && auth.isLocked(p.getUUID())) {
            event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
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
