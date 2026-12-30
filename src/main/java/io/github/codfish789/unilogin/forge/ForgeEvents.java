package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.ParseResults;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LoginExemptionPolicy;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fmllegacy.server.ServerLifecycleHooks;
import net.minecraftforge.fmlserverevents.FMLServerStartingEvent;
import net.minecraftforge.fmlserverevents.FMLServerStoppingEvent;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/** All Forge event hooks: lifecycle, commands, chat, protections and lock enforcement. */
public final class ForgeEvents {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    private ForgeEvents() {
    }

    public static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    static final double MAX_RESYNC_REACH_SQ = 16.0D * 16.0D;

    static boolean isFakePlayer(Entity entity) {
        return entity instanceof FakePlayer;
    }

    static boolean isWithinResyncReach(double px, double py, double pz, int bx, int by, int bz) {
        double dx = (bx + 0.5D) - px;
        double dy = (by + 0.5D) - py;
        double dz = (bz + 0.5D) - pz;
        return dx * dx + dy * dy + dz * dz <= MAX_RESYNC_REACH_SQ;
    }

    @SubscribeEvent
    public static void onServerStarting(FMLServerStartingEvent event) {
        UniLoginMod.startServer(event.getServer());
        UniLoginCommands.registerConfiguredAliases(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(FMLServerStoppingEvent event) {
        UniLoginMod.stopServer();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        UniLoginCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        AuthManager rm = rm();
        if (rm == null || !(event.getPlayer() instanceof ServerPlayer player) || isFakePlayer(player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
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

    /**
     * RUNTIME §3.6: online-mode dormancy and singleplayer/LAN exemptions disable authentication as a
     * whole (no anti-impersonation, no lock, no pending_restore, no events). Shared by the
     * PlayerLoggedInEvent path and the pre-Play duplicate-connection guard so both agree exactly.
     *
     * <p>DedicatedServer.isPublished() is ALWAYS true in vanilla/Forge, so LAN checks must only
     * apply to the integrated server (never use isPublished() alone to exempt dedicated players).</p>
     */
    public static boolean isExemptJoin(MinecraftServer server, String playerName, Config cfg) {
        if (server == null || playerName == null || cfg == null) {
            return false;
        }
        boolean dedicated = server.isDedicatedServer();
        boolean published = !dedicated && server.isPublished();
        boolean owner = false;
        if (published && cfg.lan.authEnabled && cfg.lan.hostBypass) {
            try {
                String ownerName = server.getSingleplayerName();
                owner = ownerName != null && !ownerName.isEmpty() && ownerName.equalsIgnoreCase(playerName);
            } catch (Throwable ignored) {
                // An unavailable owner identity cannot grant the host exemption.
            }
        }
        return LoginExemptionPolicy.isLoginExempt(dedicated, server.usesAuthentication(), cfg.auth.enableInOnlineMode,
                published, cfg.lan.authEnabled, cfg.lan.hostBypass, owner);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getPlayer() instanceof ServerPlayer player && !isFakePlayer(player)) {
            rm.onPlayerQuit(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getPlayer() instanceof ServerPlayer player && !isFakePlayer(player)) {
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
        Set<UUID> lockedIds = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isFakePlayer(player)) {
                continue;
            }
            try {
                String lang = player.getLanguage();
                if (lang != null) {
                    rm.onLocaleUpdate(player.getUUID(), lang);
                }
                if (rm.isLocked(player.getUUID())) {
                    enforceLock(player, rm);
                    lockedIds.add(player.getUUID());
                }
            } catch (Throwable t) {
                LOG.error("UniLogin player tick guard failed: {}", t.getClass().getSimpleName());
            }
        }
        if (rm.config().protection.mobTargetImmunity && !lockedIds.isEmpty()) {
            // task-124 P0: LivingSetAttackTargetEvent is NOT cancelable in Forge 37.1.1; clear any
            // stale target/anger reference to a locked player across all levels every tick
            // (mobs that were already targeting the player before the lock, or were re-targeted
            // through a path that does not go through Mob.setTarget's event).
            clearMobsTargetingLocked(server, lockedIds);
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
        String raw = event.getMessage();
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
        String raw = parsed.getReader().getString();
        if (raw == null) {
            raw = "";
        }
        String s = raw;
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
        if (!preAuthAllowed(rm.config(), root, rest)) {
            event.setCanceled(true);
            rm.sendLocalized(player.getUUID(), "unilogin.error.command_not_allowed");
        }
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

    /**
     * task-124 P0 audit: Forge 37.1.1 Event.setCanceled(true) throws
     * {@code UnsupportedOperationException} when the event class is not annotated
     * {@code @Cancelable} (EventBus 5.0.3 EventSubclassTransformer only injects
     * isCancelable()=true for @Cancelable classes; see Event.setCanceled bytecode). Never rely on
     * catching that exception as a control-flow "not cancelable" signal. We check isCancelable()
     * first, log and return false for non-cancelable events, and only then call setCanceled(true).
     * Callers of known non-cancelable events use non-cancel mechanisms instead (see onTarget,
     * onSleep, onContainerOpen). Returns true only when the event was actually cancelled.
     */
    static boolean cancel(Event event) {
        if (event == null) {
            return false;
        }
        try {
            if (!event.isCancelable()) {
                LOG.debug("UniLogin skip non-cancelable event {}", event.getClass().getSimpleName());
                return false;
            }
            event.setCanceled(true);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin event cancel failed for {}: {}", event.getClass().getSimpleName(),
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * task-124 P0: defense-in-depth sweep for the non-cancelable LivingSetAttackTargetEvent.
     * Clears every mob (in any level) whose target / lastHurtByMob / lastHurtByPlayer / neutral
     * anger target points at a locked player. Runs every server tick while at least one player is
     * locked; Mob.setTarget(null) re-enters onTarget with target==null which returns immediately
     * (no recursion, no cancel attempt).
     */
    private static void clearMobsTargetingLocked(MinecraftServer server, Set<UUID> lockedIds) {
        for (ServerLevel level : server.getAllLevels()) {
            try {
                for (Entity e : level.getAllEntities()) {
                    if (!(e instanceof Mob mob)) {
                        continue;
                    }
                    try {
                        boolean matched = false;
                        LivingEntity target = mob.getTarget();
                        if (target != null && lockedIds.contains(target.getUUID())) {
                            mob.setTarget(null);
                            matched = true;
                        }
                        LivingEntity hurtBy = mob.getLastHurtByMob();
                        if (hurtBy != null && lockedIds.contains(hurtBy.getUUID())) {
                            mob.setLastHurtByMob(null);
                            matched = true;
                        }
                        if (mob instanceof NeutralMob nm) {
                            UUID angryAt = nm.getPersistentAngerTarget();
                            if (angryAt != null && lockedIds.contains(angryAt)) {
                                nm.setPersistentAngerTarget(null);
                                nm.setRemainingPersistentAngerTime(0);
                                matched = true;
                            }
                        }
                        if (matched) {
                            mob.setLastHurtByPlayer(null);
                        }
                    } catch (Throwable ignored) {
                        // per-mob best effort; never break the server tick
                    }
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin locked-target sweep failed: {}", t.getClass().getSimpleName());
            }
        }
    }

    private static void enforceLock(ServerPlayer p, AuthManager rm) {
        boolean frozenVoid = rm.isVoidFrozen(p.getUUID());
        double[] a = rm.anchor(p.getUUID());
        if (a != null) {
            String dim = rm.anchorDimension(p.getUUID());
            String curDim = p.getLevel().dimension().location().toString();
            boolean wrongDim = dim != null && !dim.equals(curDim);
            double dx = p.getX() - a[0];
            double dy = p.getY() - a[1];
            double dz = p.getZ() - a[2];
            // UX_STANDARD §5.2: in void the position is frozen with zero tolerance: any deviation
            // (or a wrong dimension) is snapped back on this very tick, while the player's current
            // look direction is preserved (mouse-look is allowed; only position is frozen).
            // Legacy lockdown keeps its historical 0.08 block tolerance and resets the view.
            double tolerance = frozenVoid ? 1.0e-4 : 0.08;
            if (wrongDim || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > tolerance) {
                ServerLevel target = (ServerLevel) p.getLevel();
                if (wrongDim) {
                    ResourceLocation rl = ResourceLocation.tryParse(dim);
                    if (rl != null) {
                        ServerLevel lvl = p.getServer() == null ? null
                                : p.getServer().getLevel(ResourceKey.create(Registry.DIMENSION_REGISTRY, rl));
                        if (lvl != null) {
                            target = lvl;
                        }
                    }
                }
                float yaw = frozenVoid ? p.getYRot() : (float) a[3];
                float pitch = frozenVoid ? p.getXRot() : (float) a[4];
                p.teleportTo(target, a[0], a[1], a[2], yaw, pitch);
            }
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.hasImpulse = false;
        p.setOnGround(true);
        resetVanillaFloating(p);
        p.fallDistance = 0.0F;
        if (p.containerMenu != p.inventoryMenu) {
            p.closeContainer();
        }
        p.getAbilities().flying = false;
    }

    // ------------------------------------------------------------------ protection hooks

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

    /**
     * UX_STANDARD §4: when a locked player's interaction/use is cancelled server-side, send the
     * real block state (target + neighbours) back to that client so client-side prediction never
     * leaves a "ghost" hole/block. Enforces main-thread execution, reach <= 16 blocks, and
     * loaded-chunk checks to prevent off-thread access or unloaded chunk-load DoS.
     */
    static void resyncBlock(ServerPlayer p, BlockPos pos) {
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
        if (p.connection == null || p.getLevel() == null) {
            return;
        }
        if (!isWithinResyncReach(p.getX(), p.getY(), p.getZ(), pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        try {
            ServerLevel level = p.getLevel();
            if (level.hasChunkAt(pos)) {
                p.connection.send(new ClientboundBlockUpdatePacket(level, pos));
            }
            for (Direction d : Direction.values()) {
                BlockPos neighbor = pos.relative(d);
                if (isWithinResyncReach(p.getX(), p.getY(), p.getZ(), neighbor.getX(), neighbor.getY(), neighbor.getZ())
                        && level.hasChunkAt(neighbor)) {
                    p.connection.send(new ClientboundBlockUpdatePacket(level, neighbor));
                }
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    /** Re-sends the authoritative inventory/menu contents after a cancelled use/attack/toss (main thread only). */
    static void resyncInventory(ServerPlayer p) {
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
            p.inventoryMenu.sendAllDataToRemote();
            if (p.containerMenu != null && p.containerMenu != p.inventoryMenu) {
                p.containerMenu.sendAllDataToRemote();
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p) {
                try {
                    event.setCancellationResult(InteractionResult.FAIL);
                } catch (Throwable ignored) {
                    // not a cancelable-result subclass
                }
                resyncBlock(p, event.getPos());
                resyncInventory(p);
            }
        }
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p) {
                resyncInventory(p);
            }
        }
    }

    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntityLiving() instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntityLiving() instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntityLiving() instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onLivingUseItem(LivingEntityUseItemEvent.Start event) {
        LivingEntity e = event.getEntityLiving();
        if (e instanceof ServerPlayer p && locked(p)) {
            cancel(event);
            resyncInventory(p);
        }
    }

    @SubscribeEvent
    public static void onLivingUseItemTick(LivingEntityUseItemEvent.Tick event) {
        LivingEntity e = event.getEntityLiving();
        if (e instanceof ServerPlayer p && locked(p)) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public static void onTarget(LivingSetAttackTargetEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.mobTargetImmunity) {
            return;
        }
        LivingEntity target = event.getTarget();
        if (!(target instanceof ServerPlayer p) || !locked(p)) {
            return;
        }
        // task-124 P0: 1.17.1 Forge 37.1.1 LivingSetAttackTargetEvent is NOT @Cancelable
        // (javap: no Cancelable annotation; Event.setCanceled throws UnsupportedOperationException).
        // It is a post-assignment notification fired by Mob.setTarget AFTER the target field was
        // written (Mob.setTarget bytecode: putfield target; ForgeHooks.onLivingSetAttackTarget).
        // Protection therefore clears the attacker's target instead of cancelling the event:
        // Mob.setTarget(null) re-enters this handler with target==null (returns immediately, no
        // recursion, no cancel attempt) and leaves the mob with no target. Also drop stale
        // lastHurtByMob / lastHurtByPlayer / neutral-anger references to the locked player.
        LivingEntity attacker = event.getEntityLiving();
        if (attacker instanceof Mob mob) {
            try {
                UUID lockedId = p.getUUID();
                boolean matched = false;
                LivingEntity current = mob.getTarget();
                if (current == target || (current != null && lockedId.equals(current.getUUID()))) {
                    mob.setTarget(null);
                    matched = true;
                }
                LivingEntity hurtBy = mob.getLastHurtByMob();
                if (hurtBy != null && lockedId.equals(hurtBy.getUUID())) {
                    mob.setLastHurtByMob(null);
                    matched = true;
                }
                if (mob instanceof NeutralMob nm && lockedId.equals(nm.getPersistentAngerTarget())) {
                    nm.setPersistentAngerTarget(null);
                    nm.setRemainingPersistentAngerTime(0);
                    matched = true;
                }
                if (matched) {
                    mob.setLastHurtByPlayer(null);
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin locked-target clear failed: {}", t.getClass().getSimpleName());
            }
        }
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p) {
                resyncBlock(p, event.getPos());
                resyncInventory(p);
            }
        }
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof ServerPlayer p && locked(p)) {
            cancel(event);
            resyncBlock(p, event.getPos());
            resyncInventory(p);
        }
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p) {
                resyncInventory(p);
            }
        }
    }

    @SubscribeEvent
    public static void onPickup(EntityItemPickupEvent event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            cancel(event);
            if (event.getPlayer() instanceof ServerPlayer p) {
                resyncInventory(p);
            }
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getPlayer() != null && locked(event.getPlayer())) {
            // task-124: PlayerContainerEvent.Open is NOT @Cancelable in Forge 37.1.1 and must not
            // be cancelled (setCanceled throws UnsupportedOperationException). The lock is enforced
            // by resyncInventory + closing the container on the next server tick below; all
            // container-click C2S packets are already dropped by ConnectionMixin's deny-by-default.
            final ServerPlayer p = (ServerPlayer) event.getPlayer();
            resyncInventory(p);
            if (p.getServer() != null) {
                p.getServer().execute(() -> {
                    AuthManager rm = rm();
                    if (rm != null && rm.isLocked(p.getUUID())) {
                        p.closeContainer();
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
        // UX_STANDARD §5.2: unilogin:void has no portal/command entry. Only UniLogin's own locked
        // isolation logic may put a player into the datapack dimension; every other travel into it
        // (e.g. an operator's /execute in unilogin:void run tp) is refused.
        if (IsolationPolicy.isVoidDimension(event.getDimension().location().toString())) {
            AuthManager rm = rm();
            boolean byUniLoginIsolation = event.getEntity() instanceof ServerPlayer p && rm != null && rm.isLocked(p.getUUID());
            if (!byUniLoginIsolation) {
                cancel(event);
                return;
            }
        }
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            String from = p.getLevel().dimension().location().toString();
            String to = event.getDimension().location().toString();
            // Forge also raises this event for ServerPlayer.teleportTo across dimensions. The
            // UniLogin-managed void-isolation moves must be allowed or the teleport is silently
            // cancelled; a locked player already in void may not leave it, and all other portal/
            // dimension travel stays blocked (UX_STANDARD §5.2).
            AuthManager rm = rm();
            boolean allowed = rm != null ? rm.allowLockedTravel(p.getUUID(), from, to)
                    : IsolationPolicy.allowLockedTravel(from, to);
            if (!allowed) {
                cancel(event);
            }
        }
    }

    @SubscribeEvent
    public static void onSleep(PlayerSleepInBedEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            // task-124: PlayerSleepInBedEvent is NOT @Cancelable in Forge 37.1.1; do not call
            // setCanceled. Setting the result to OTHER_PROBLEM makes vanilla startSleepInBed
            // return without sleeping (no bed use / no night skip for a locked player).
            try {
                event.setResult(Player.BedSleepingProblem.OTHER_PROBLEM);
            } catch (Throwable ignored) {
                // not fatal
            }
        }
    }
}
