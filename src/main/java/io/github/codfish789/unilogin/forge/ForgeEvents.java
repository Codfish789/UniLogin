package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.brigadier.ParseResults;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LoginExemptionPolicy;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** All Forge event hooks: lifecycle, commands, chat, protections and lock enforcement. */
public final class ForgeEvents {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    /**
     * task-122 audit: tracks each online player's locked state so an existing mob target is cleared
     * exactly when a player becomes locked (join or /logout relock) - the cancelable
     * LivingChangeTargetEvent only prevents NEW targets. Removed again once the player is unlocked.
     */
    private static final Map<UUID, Boolean> LAST_LOCKED = new ConcurrentHashMap<>();

    private ForgeEvents() {
    }

    public static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    static final double MAX_RESYNC_REACH_SQ = 16.0D * 16.0D;

    static boolean isFakePlayer(Entity entity) {
        // Forge no longer ships a FakePlayer base type on this line. Match the
        // server-side class hierarchy only, never a client-controlled player name.
        if (!(entity instanceof ServerPlayer)) {
            return false;
        }
        for (Class<?> type = entity.getClass(); type != ServerPlayer.class; type = type.getSuperclass()) {
            if ("FakePlayer".equals(type.getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    static boolean isWithinResyncReach(double px, double py, double pz, int bx, int by, int bz) {
        double dx = (bx + 0.5D) - px;
        double dy = (by + 0.5D) - py;
        double dz = (bz + 0.5D) - pz;
        return dx * dx + dy * dy + dz * dz <= MAX_RESYNC_REACH_SQ;
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        UniLoginMod.startServer(event.getServer());
        UniLoginCommands.registerConfiguredAliases(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        UniLoginMod.stopServer();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        UniLoginCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        AuthManager rm = rm();
        if (rm == null || !(event.getEntity() instanceof ServerPlayer player) || isFakePlayer(player)) {
            return;
        }
        // 2026-12-25 P1-2: PlayerListMixin already created the session at the very start of
        // placeNewPlayer so the pre-void outbound filter drops the login-world chunk/entity/
        // position burst. A session existing here means it was prepared early; do not re-join.
        if (rm.hasSession(player.getUUID())) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        joinSession(rm, server, player);
    }

    /**
     * 2026-12-25 P1-2: called at HEAD of {@code PlayerList.placeNewPlayer}, BEFORE vanilla sends
     * the Login packet's overworld chunks / entities / position. Creating the locked session here
     * makes the outbound pre-void filter active for the entire join window (0 overworld chunk /
     * entity / position packets) until the player has been moved into {@code unilogin:void}. The
     * regular PlayerLoggedInEvent path stays as a fallback and skips when a session already exists.
     */
    public static void prepareEarlyJoin(ServerPlayer player) {
        try {
            AuthManager rm = rm();
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (rm == null || server == null || player == null || player.getUUID() == null || isFakePlayer(player)) {
                return;
            }
            if (rm.hasSession(player.getUUID())) {
                return;
            }
            joinSession(rm, server, player);
        } catch (Throwable t) {
            // Never break vanilla placeNewPlayer; the PlayerLoggedInEvent path still runs.
            LOG.error("UniLogin early join preparation failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Shared by the login guard and both early and fallback join paths. */
    public static boolean isExemptJoin(MinecraftServer server, String playerName, Config cfg) {
        if (server == null || playerName == null || cfg == null) {
            return false;
        }
        boolean dedicated = server.isDedicatedServer();
        boolean published = !dedicated && server.isPublished();
        boolean owner = false;
        if (published && cfg.lan.authEnabled && cfg.lan.hostBypass) {
            try {
                com.mojang.authlib.GameProfile profile = server.getSingleplayerProfile();
                String ownerName = profile == null ? null : profile.getName();
                owner = ownerName != null && !ownerName.isEmpty() && ownerName.equalsIgnoreCase(playerName);
            } catch (Throwable ignored) {
                // An unavailable owner identity cannot grant the host exemption.
            }
        }
        return LoginExemptionPolicy.isLoginExempt(dedicated, server.usesAuthentication(), cfg.auth.enableInOnlineMode,
                published, cfg.lan.authEnabled, cfg.lan.hostBypass, owner);
    }

    private static void joinSession(AuthManager rm, MinecraftServer server, ServerPlayer player) {
        Config cfg = rm.config();
        boolean onlineMode = server.usesAuthentication();
        boolean exempt = isExemptJoin(server, player.getScoreboardName(), cfg);
        boolean strong = false;
        if (!exempt) {
            if (LoginExemptionPolicy.verifiedByOnlineMode(server.isDedicatedServer(), onlineMode, cfg.auth.enableInOnlineMode)) {
                strong = true; // online-mode session already verified by Mojang
            }
            if (!strong) {
                strong = TrueUuidBridge.isStrongPremium(player);
            }
        }
        rm.onPlayerJoin(player.getUUID(), player.getScoreboardName(), player.getUUID(), exempt, strong);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        AuthManager rm = rm();
        if (rm == null || !(event.getEntity() instanceof ServerPlayer player) || isFakePlayer(player)) {
            return;
        }
        UUID id = player.getUUID();
        MinecraftServer srv = player.getServer();
        // 1.20.6: PlayerList.remove (which fires PlayerLoggedOutEvent) is called from
        // ServerGamePacketListenerImpl.onDisconnect on the netty thread for server-initiated
        // kicks/timeouts. World/gamemode mutation (void return teleport, title clear) must run on
        // the server thread. Defer asynchronously with server.execute (never block/wait here).
        if (srv != null && !srv.isSameThread()) {
            try {
                srv.execute(() -> {
                    try {
                        rm.prepareDisconnect(id);
                    } catch (Throwable t) {
                        LOG.warn("UniLogin disconnect restore failed: {}", t.getClass().getSimpleName());
                    } finally {
                        try {
                            rm.onPlayerQuit(id);
                        } catch (Throwable t) {
                            LOG.warn("UniLogin quit cleanup failed: {}", t.getClass().getSimpleName());
                        }
                    }
                });
            } catch (Throwable t) {
                // Server stopping: reconnect rescue covers a stale void playerdata.
                try {
                    rm.onPlayerQuit(id);
                } catch (Throwable ignored) {
                    // best effort
                }
            }
            return;
        }
        // UX_STANDARD §5: best-effort return from the void before the playerdata is saved.
        try {
            rm.prepareDisconnect(id);
        } catch (Throwable t) {
            LOG.warn("UniLogin disconnect restore failed: {}", t.getClass().getSimpleName());
        } finally {
            try {
                rm.onPlayerQuit(id);
            } catch (Throwable t) {
                LOG.warn("UniLogin quit cleanup failed: {}", t.getClass().getSimpleName());
            }
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getEntity() instanceof ServerPlayer player && !isFakePlayer(player)) {
            rm.onRespawn(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        AuthManager rm = rm();
        if (rm == null) {
            return;
        }
        try {
            rm.tick();
        } catch (Throwable t) {
            LOG.error("UniLogin tick failed: {}", t.getClass().getSimpleName());
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isFakePlayer(player)) {
                continue;
            }
            try {
                // 2026-12-25: do NOT poll player.getLanguage() every tick. Locale updates are
                // event-driven from ServerboundClientInformationPacket (handleClientInformation
                // TAIL) so a mod client's ClientHello locale=zh_cn is not immediately overwritten
                // by its still-English physical settings on the next tick. Late ClientSettings
                // from no-hello/vanilla clients still refresh via the same handler.
                boolean locked = rm.isLocked(player.getUUID());
                Boolean wasLocked = LAST_LOCKED.put(player.getUUID(), locked);
                if (locked && !Boolean.TRUE.equals(wasLocked)) {
                    clearMobTargetsForLocked(player);
                }
                if (locked) {
                    // task-139/143: periodic sweep (every 8 ticks) for brain-based / direct target
                    // or anger assignments that bypass LivingChangeTargetEvent.
                    if ((player.tickCount & 7) == 0) {
                        clearMobTargetsForLocked(player);
                    }
                    if (rm.isVoidIsolated(player.getUUID())) {
                        // UX_STANDARD §5: void isolation keeps the player at the per-UUID void spot as
                        // a spectator; the lockdown anchor (main world) must not pull them back.
                        enforceVoidAnchor(player, rm);
                    } else {
                        enforceLock(player, rm);
                    }
                }
            } catch (Throwable t) {
                LOG.error("UniLogin player tick guard failed: {}", t.getClass().getSimpleName());
            }
        }
        if (LAST_LOCKED.size() > server.getPlayerList().getPlayerCount() + 8) {
            LAST_LOCKED.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        }
    }

    /**
     * task-122/139/143: clear mob targeting state for a locked player: attack target, attacker /
     * lastHurtBy links, NeutralMob persistent anger, and brain ATTACK_TARGET / ANGRY_AT memories
     * (brain-based mobs such as piglins can target without calling setTarget). Called on the lock
     * transition and every 8 ticks while locked, for mobs within 64 blocks. New targets are blocked
     * by onTarget (LivingChangeTargetEvent); damage is independently cancelled. Gated by
     * protection.mobTargetImmunity (default true). Auth simply stops the block: targeting resumes.
     */
    private static void clearMobTargetsForLocked(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        AuthManager rm = rm();
        if (rm == null || rm.config() == null || rm.config().protection == null
                || !rm.config().protection.mobTargetImmunity) {
            return;
        }
        try {
            AABB box = new AABB(player.getX() - 64.0, player.getY() - 64.0, player.getZ() - 64.0,
                    player.getX() + 64.0, player.getY() + 64.0, player.getZ() + 64.0);
            for (ServerLevel level : player.getServer().getAllLevels()) {
                for (Mob mob : level.getEntitiesOfClass(Mob.class, box)) {
                    try {
                        if (mob.getTarget() == player) {
                            mob.setTarget(null);
                        }
                        if (mob.getLastHurtByMob() == player) {
                            mob.setLastHurtByMob(null);
                        }
                        if (mob instanceof NeutralMob nm) {
                            if (player.getUUID().equals(nm.getPersistentAngerTarget())) {
                                nm.setPersistentAngerTarget(null);
                            }
                            if (nm.getRemainingPersistentAngerTime() > 0) {
                                nm.setRemainingPersistentAngerTime(0);
                            }
                        }
                        Brain<?> brain = mob.getBrain();
                        if (brain != null) {
                            if (brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) == player) {
                                brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
                            }
                            Object angryAt = brain.getMemory(MemoryModuleType.ANGRY_AT).orElse(null);
                            if (angryAt != null && player.getUUID().equals(angryAt)) {
                                brain.eraseMemory(MemoryModuleType.ANGRY_AT);
                            }
                        }
                    } catch (Throwable ignored) {
                        // best-effort per mob
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin clear mob targets failed: {}", t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ commands / chat

    @SubscribeEvent
    public static void onServerChat(ServerChatEvent event) {
        AuthManager rm = rm();
        if (rm == null) {
            return;
        }
        ServerPlayer player = event.getPlayer();
        if (player == null || isFakePlayer(player) || !rm.isLocked(player.getUUID())) {
            return;
        }
        // Cancel only; never rewrite or forge signed chat content.
        event.setCanceled(true);
        String raw = event.getRawText();
        if (raw == null || !raw.startsWith("/")) {
            rm.sendLocalized(player.getUUID(), "unilogin.chat.missingSlash", "prefix", rm.prefix(player.getUUID()));
        }
    }

    @SubscribeEvent
    public static void onCommand(CommandEvent event) {
        AuthManager rm = rm();
        if (rm == null) {
            return;
        }
        ParseResults<CommandSourceStack> parsed = event.getParseResults();
        if (parsed == null) {
            return;
        }
        CommandSourceStack src = parsed.getContext().getSource();
        if (!(src.getEntity() instanceof ServerPlayer player) || isFakePlayer(player)) {
            return;
        }
        if (!rm.isLocked(player.getUUID())) {
            return;
        }
        if (!isCommandAllowedWhileLocked(rm.config(), parsed.getReader().getString())) {
            event.setCanceled(true);
            rm.sendLocalized(player.getUUID(), "unilogin.error.command_not_allowed");
        }
    }

    static boolean isCommandAllowedWhileLocked(Config cfg, String raw) {
        if (cfg == null) {
            return false;
        }
        String s = raw == null ? "" : raw;
        int idx = 0;
        while (idx < s.length() && Character.isWhitespace(s.charAt(idx))) {
            idx++;
        }
        s = s.substring(idx);
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        String root;
        String rest;
        int sp = s.indexOf(' ');
        if (sp < 0) {
            root = s;
            rest = "";
        } else {
            root = s.substring(0, sp);
            rest = s.substring(sp + 1);
        }
        root = root.toLowerCase(Locale.ROOT);
        if (root.indexOf(':') >= 0) {
            root = root.substring(root.indexOf(':') + 1);
        }
        return preAuthAllowed(cfg, root, rest);
    }

    private static boolean preAuthAllowed(Config cfg, String root, String rest) {
        Config.Commands cc = cfg.commands;
        String[] loginRoots = {"login", "l", cc.aliases.login};
        String[] registerRoots = {"register", "reg", cc.aliases.register};
        for (String r : loginRoots) {
            if (r != null && root.equals(r.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        for (String r : registerRoots) {
            if (r != null && root.equals(r.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        for (String w : cc.preAuthWhitelist) {
            if (w != null && root.equals(w.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        if (("unilogin".equals(root) || "ul".equals(root)
                || (cc.aliases.unilogin != null && root.equals(cc.aliases.unilogin.toLowerCase(Locale.ROOT))))) {
            String r = rest == null ? "" : rest;
            int i = 0;
            while (i < r.length() && r.charAt(i) == ' ') {
                i++;
            }
            return "gui".equals(r.substring(i));
        }
        return false;
    }

    // ------------------------------------------------------------------ lock enforcement

    private static boolean locked(Player player) {
        AuthManager rm = rm();
        return rm != null && player instanceof ServerPlayer sp && !isFakePlayer(sp) && rm.isLocked(sp.getUUID());
    }

    private static void cancel(Event event) {
        // task-122 audit: never call setCanceled on a non-cancelable Forge event (1.8.9's
        // LivingSetAttackTargetEvent P0). Every event we rely on for protection is @Cancelable in
        // Forge 47/48/52 (see docs/VERIFICATION audit matrix); PlayerContainerEvent.Open /
        // PlayerSleepInBedEvent / RightClickEmpty / LeftClickEmpty are not and have dedicated
        // non-cancelable fallbacks (closeContainer, BedSleepingProblem, bullet actions) instead.
        if (event == null || !event.isCancelable()) {
            return;
        }
        try {
            event.setCanceled(true);
        } catch (UnsupportedOperationException ignored) {
            // event is not cancelable in this loader version
        }
    }

    /**
     * UX_STANDARD §4 ghost protection: send the authoritative block state (the block plus the
     * vertically adjacent ones) and the authoritative inventory back to the client after a blocked
     * interaction, so vanilla/no-mod clients never keep a predicted ghost hole/block or ghost item.
     * Safe to call on the server thread; scheduled one tick after the cancelled event.
     */
    private static volatile Field floatingFlagField;
    private static volatile Field floatingTicksField;
    private static volatile boolean floatingFieldsResolved;

    static void resetVanillaFloating(ServerPlayer p) {
        if (p == null || p.connection == null) {
            return;
        }
        try {
            if (!floatingFieldsResolved) {
                synchronized (ForgeEvents.class) {
                    if (!floatingFieldsResolved) {
                        Class<?> c = p.connection.getClass();
                        for (String name : new String[]{"clientIsFloating", "f_9736_"}) {
                            try {
                                Field f = c.getDeclaredField(name);
                                f.setAccessible(true);
                                floatingFlagField = f;
                                break;
                            } catch (Throwable ignored) {
                            }
                        }
                        for (String name : new String[]{"aboveGroundTickCount", "f_9737_"}) {
                            try {
                                Field f = c.getDeclaredField(name);
                                f.setAccessible(true);
                                floatingTicksField = f;
                                break;
                            } catch (Throwable ignored) {
                            }
                        }
                        floatingFieldsResolved = true;
                    }
                }
            }
            if (floatingFlagField != null && floatingFlagField.getBoolean(p.connection)) {
                floatingFlagField.setBoolean(p.connection, false);
            }
            if (floatingTicksField != null && floatingTicksField.getInt(p.connection) != 0) {
                floatingTicksField.setInt(p.connection, 0);
            }
        } catch (Throwable ignored) {
            // field layout differs
        }
    }

    public static void resyncBlock(ServerPlayer p, BlockPos pos) {
        if (p == null || pos == null) {
            return;
        }
        MinecraftServer srv = p.getServer();
        if (srv == null) {
            return;
        }
        if (!srv.isSameThread()) {
            srv.execute(() -> resyncBlock(p, pos));
            return;
        }
        if (p.connection == null || p.level() == null) {
            return;
        }
        if (!isWithinResyncReach(p.getX(), p.getY(), p.getZ(), pos.getX(), pos.getY(), pos.getZ())) {
            resyncInventory(p);
            return;
        }
        try {
            Level level = p.level();
            if (level.hasChunkAt(pos)) {
                BlockState state = level.getBlockState(pos);
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(pos, state));
            }
            BlockPos above = pos.above();
            if (isWithinResyncReach(p.getX(), p.getY(), p.getZ(), above.getX(), above.getY(), above.getZ())
                    && level.hasChunkAt(above)) {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                        above, level.getBlockState(above)));
            }
            BlockPos below = pos.below();
            if (isWithinResyncReach(p.getX(), p.getY(), p.getZ(), below.getX(), below.getY(), below.getZ())
                    && level.hasChunkAt(below)) {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                        below, level.getBlockState(below)));
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin block resync failed: {}", t.getClass().getSimpleName());
        }
        resyncInventory(p);
    }

    public static void resyncInventory(ServerPlayer p) {
        if (p == null || p.connection == null) {
            return;
        }
        MinecraftServer srv = p.getServer();
        if (srv == null) {
            return;
        }
        if (!srv.isSameThread()) {
            srv.execute(() -> resyncInventory(p));
            return;
        }
        try {
            p.inventoryMenu.broadcastChanges();
        } catch (Throwable t) {
            LOG.debug("UniLogin inventory resync failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Schedule a block+inventory resync for the next server tick (after the event was cancelled). */
    private static void scheduleResync(ServerPlayer p, BlockPos pos) {
        if (p == null) {
            return;
        }
        if (p.getServer() != null) {
            p.getServer().execute(() -> {
                AuthManager rm = rm();
                if (rm != null && rm.isLocked(p.getUUID())) {
                    resyncBlock(p, pos);
                }
            });
        } else {
            resyncBlock(p, pos);
        }
    }

    /**
     * UX_STANDARD §5 void mode: keep the spectator at their per-UUID void spot and close any
     * non-default container; damage/interaction protections remain active as defence in depth.
     */
    private static void enforceVoidAnchor(ServerPlayer p, AuthManager rm) {
        double[] a = rm.anchor(p.getUUID());
        // 2026-12-25 hard freeze: no 250ms throttle. Every tick, any drift beyond 1e-4 (or a wrong
        // dimension) is pulled back immediately. The current look is preserved (never reset the
        // camera); look-only packets update the anchor rotation from ForgeIsolationGuard.
        float lookYaw = p.getYRot();
        float lookPitch = p.getXRot();
        if (a != null) {
            String dim = rm.anchorDimension(p.getUUID());
            String curDim = p.level().dimension().location().toString();
            boolean wrongDim = dim != null && !dim.equals(curDim);
            double dx = p.getX() - a[0];
            double dy = p.getY() - a[1];
            double dz = p.getZ() - a[2];
            if (wrongDim || IsolationPolicy.movedBeyond(dx, dy, dz, 0.0, 0.0, 0.0, IsolationPolicy.VOID_MOVE_EPSILON)) {
                rm.onLookPacket(p.getUUID(), lookYaw, lookPitch);
                ServerLevel target = (ServerLevel) p.level();
                if (wrongDim) {
                    ResourceLocation rl = ResourceLocation.tryParse(dim);
                    if (rl != null) {
                        ServerLevel lvl = p.getServer() == null ? null
                                : p.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, rl));
                        if (lvl != null) {
                            target = lvl;
                        }
                    }
                }
                p.teleportTo(target, a[0], a[1], a[2],
                        Collections.<net.minecraft.world.entity.RelativeMovement>emptySet(),
                        lookYaw, lookPitch);
            }
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0F;
        p.setOnGround(true);
        resetVanillaFloating(p);
        if (p.containerMenu != p.inventoryMenu) {
            p.closeContainer();
        }
        p.getAbilities().flying = false;
    }

    private static void enforceLock(ServerPlayer p, AuthManager rm) {
        double[] a = rm.anchor(p.getUUID());
        // 2026-12-25: never reset the player's camera; the pull-back carries the CURRENT yaw/pitch.
        float lookYaw = p.getYRot();
        float lookPitch = p.getXRot();
        if (a != null) {
            String dim = rm.anchorDimension(p.getUUID());
            String curDim = p.level().dimension().location().toString();
            boolean wrongDim = dim != null && !dim.equals(curDim);
            double dx = p.getX() - a[0];
            double dy = p.getY() - a[1];
            double dz = p.getZ() - a[2];
            if (wrongDim || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 0.08) {
                ServerLevel target = (ServerLevel) p.level();
                if (wrongDim) {
                    ResourceLocation rl = ResourceLocation.tryParse(dim);
                    if (rl != null) {
                        ServerLevel lvl = p.getServer() == null ? null
                                : p.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, rl));
                        if (lvl != null) {
                            target = lvl;
                        }
                    }
                }
                p.teleportTo(target, a[0], a[1], a[2], Collections.<net.minecraft.world.entity.RelativeMovement>emptySet(),
                        lookYaw, lookPitch);
            }
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0F;
        p.setOnGround(true);
        resetVanillaFloating(p);
        if (p.containerMenu != p.inventoryMenu) {
            p.closeContainer();
        }
        p.getAbilities().flying = false;
    }

    // ------------------------------------------------------------------ protection hooks

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent event) {
        if (event.getEntity() != null && locked(event.getEntity())) {
            cancel(event);
            // UX_STANDARD §4: resync the real block state + inventory so the client never keeps a
            // ghost hole/block or a ghost item from local prediction after a cancelled interact.
            if (event.getEntity() instanceof ServerPlayer p) {
                scheduleResync(p, event.getPos());
            }
        }
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() != null && locked(event.getEntity())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingUseItem(LivingEntityUseItemEvent.Start event) {
        LivingEntity e = event.getEntity();
        if (e instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingUseItemTick(LivingEntityUseItemEvent.Tick event) {
        LivingEntity e = event.getEntity();
        if (e instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onTarget(LivingChangeTargetEvent event) {
        AuthManager rm = rm();
        if (rm == null || rm.config() == null || rm.config().protection == null
                || !rm.config().protection.mobTargetImmunity) {
            return;
        }
        LivingEntity target = event.getNewTarget();
        if (target instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p) {
                scheduleResync(p, event.getPos());
            }
        }
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof ServerPlayer p && locked(p)) {
            cancel(event);
            scheduleResync(p, event.getPos());
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p && p.getServer() != null) {
                final ServerPlayer fp = p;
                p.getServer().execute(() -> resyncInventory(fp));
            }
        }
    }

    @SubscribeEvent
    public static void onPickup(EntityItemPickupEvent event) {
        if (event.getEntity() != null && locked(event.getEntity())) {
            cancel(event);
            if (event.getEntity() instanceof ServerPlayer p && p.getServer() != null) {
                final ServerPlayer fp = p;
                p.getServer().execute(() -> resyncInventory(fp));
            }
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() != null && locked(event.getEntity())) {
            cancel(event);
            final ServerPlayer p = (ServerPlayer) event.getEntity();
            if (p.getServer() != null) {
                p.getServer().execute(() -> {
                    AuthManager rm = rm();
                    if (rm != null && rm.isLocked(p.getUUID())) {
                        p.closeContainer();
                        resyncInventory(p);
                    }
                });
            }
        }
    }

    @SubscribeEvent
    public static void onMount(EntityMountEvent event) {
        Entity mounting = event.getEntityMounting();
        Entity mounted = event.getEntityBeingMounted();
        if ((mounting instanceof ServerPlayer a && locked(a)) || (mounted instanceof ServerPlayer b && locked(b))) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onTravelDimension(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            AuthManager rm = rm();
            ResourceKey<Level> target = event.getDimension();
            String targetId = target == null ? null : target.location().toString();
            String currentId = p.level().dimension().location().toString();
            // UX_STANDARD §5: the void isolation feature itself needs dimension changes: entering
            // unilogin:void, returning to the anchor on auth, and rescuing stale void playerdata.
            // Those transitions are allowed; every other unauthenticated portal/dimension travel is
            // still cancelled (lockdown keeps the player in place).
            boolean isolationTravel = IsolationPolicy.isVoidDimension(currentId)
                    || IsolationPolicy.isVoidDimension(targetId)
                    || (rm != null && rm.isVoidIsolated(p.getUUID()));
            if (!isolationTravel) {
                cancel(event);
            }
        }
    }

    @SubscribeEvent
    public static void onSleep(PlayerSleepInBedEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            try {
                event.setResult(Player.BedSleepingProblem.OTHER_PROBLEM);
            } catch (Throwable ignored) {
                // not fatal
            }
            cancel(event);
        }
    }
}
