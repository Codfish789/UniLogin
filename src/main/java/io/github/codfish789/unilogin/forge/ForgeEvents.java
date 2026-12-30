package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Field;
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

import net.minecraft.command.CommandSource;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.container.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.pathfinding.PathNavigator;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.CommandEvent;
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
import net.minecraftforge.fml.event.server.FMLServerStartingEvent;
import net.minecraftforge.fml.event.server.FMLServerStoppingEvent;
import net.minecraftforge.fml.server.ServerLifecycleHooks;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * All Forge 1.15.2 event hooks: lifecycle, commands, chat, protections and lock enforcement.
 * 1.15.2 adaptation: commands register from {@code FMLServerStartingEvent#getCommandDispatcher}
 * (no {@code RegisterCommandsEvent} yet), {@code DimensionType} names dimensions,
 * {@code ServerWorld#getSpawnPoint}/{@code teleport}, {@code openContainer}/{@code container},
 * {@code setGameType}/{@code interactionManager}, {@code Vec3d}/{@code setMotion}, and online/LAN
 * checks use {@code isServerInOnlineMode}/{@code getPublic}/{@code getServerOwner}.
 */
public final class ForgeEvents {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    public ForgeEvents() {
    }

    public static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    @SubscribeEvent
    public void onServerStarting(FMLServerStartingEvent event) {
        UniLoginMod.startServer(event.getServer());
        // 1.15.2 has no RegisterCommandsEvent: register the UniLogin command tree directly on the
        // dispatcher exposed by FMLServerStartingEvent, after the runtime config is loaded.
        UniLoginCommands.register(event.getCommandDispatcher());
    }

    @SubscribeEvent
    public void onServerStopping(FMLServerStoppingEvent event) {
        UniLoginMod.stopServer();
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
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        AuthManager rm = rm();
        if (rm == null || !(event.getPlayer() instanceof ServerPlayerEntity) || isFakePlayer(event.getPlayer())) {
            return;
        }
        ServerPlayerEntity player = (ServerPlayerEntity) event.getPlayer();
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        Config cfg = rm.config();
        boolean onlineMode = server.isServerInOnlineMode();
        String name = player.getScoreboardName();
        boolean exempt = isExemptJoin(server, name, cfg);
        boolean strong = false;
        if (!exempt) {
            if (LoginExemptionPolicy.verifiedByOnlineMode(server.isDedicatedServer(), onlineMode, cfg.auth.enableInOnlineMode)) {
                strong = true; // online-mode session already verified by Mojang
            }
            if (!strong) {
                strong = TrueUuidBridge.isStrongPremium(player);
            }
        }
        rm.onPlayerJoin(player.getUniqueID(), name, player.getUniqueID(), exempt, strong);
        if (!exempt && rm.isLocked(player.getUniqueID())) {
            LockedPlayerView.sendOwned(player,
                    new SPlayerListItemPacket(SPlayerListItemPacket.Action.ADD_PLAYER, player));
        }
    }

    /**
     * RUNTIME §3.6: online-mode dormancy and singleplayer/LAN exemptions disable authentication as a
     * whole (no anti-impersonation, no lock, no pending_restore, no events). Shared by the
     * PlayerLoggedInEvent path and the pre-Play duplicate-connection guard so both agree exactly.
     *
     * <p>DedicatedServer.getPublic() is ALWAYS true in vanilla/Forge, so LAN checks must only
     * apply to the integrated server (never use getPublic() alone to exempt dedicated players).</p>
     */
    public static boolean isExemptJoin(MinecraftServer server, String playerName, Config cfg) {
        if (server == null || playerName == null || cfg == null) {
            return false;
        }
        boolean dedicated = server.isDedicatedServer();
        boolean published = !dedicated && server.getPublic();
        boolean owner = false;
        if (published && cfg.lan.authEnabled && cfg.lan.hostBypass) {
            try {
                String ownerName = server.getServerOwner();
                owner = ownerName != null && !ownerName.isEmpty() && ownerName.equalsIgnoreCase(playerName);
            } catch (Throwable ignored) {
                // An unavailable owner identity cannot grant the host exemption.
            }
        }
        return LoginExemptionPolicy.isLoginExempt(dedicated, server.isServerInOnlineMode(), cfg.auth.enableInOnlineMode,
                published, cfg.lan.authEnabled, cfg.lan.hostBypass, owner);
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getPlayer() instanceof ServerPlayerEntity && !isFakePlayer(event.getPlayer())) {
            rm.onPlayerQuit(event.getPlayer().getUniqueID());
        }
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getPlayer() instanceof ServerPlayerEntity && !isFakePlayer(event.getPlayer())) {
            rm.onRespawn(event.getPlayer().getUniqueID());
        }
    }

    /**
     * 1.15.2 keeps the negotiated locale in a private field without a mapped getter; read it
     * reflectively (dev name {@code language}, production SRG {@code field_71148_cg}).
     */
    private static String playerLanguage(ServerPlayerEntity player) {
        try {
            Field f = ServerPlayerEntity.class.getDeclaredField("language");
            f.setAccessible(true);
            Object v = f.get(player);
            return v instanceof String ? (String) v : null;
        } catch (Throwable ignored) {
            // fall through to SRG name
        }
        try {
            Field f = ServerPlayerEntity.class.getDeclaredField("field_71148_cg");
            f.setAccessible(true);
            Object v = f.get(player);
            return v instanceof String ? (String) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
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
        for (ServerPlayerEntity player : server.getPlayerList().getPlayers()) {
            if (isFakePlayer(player)) {
                continue;
            }
            try {
                String lang = playerLanguage(player);
                if (lang != null) {
                    rm.onLocaleUpdate(player.getUniqueID(), lang);
                }
                if (rm.isLocked(player.getUniqueID())) {
                    lockedIds.add(player.getUniqueID());
                    enforceLock(player, rm);
                }
            } catch (Throwable t) {
                LOG.error("UniLogin player tick guard failed: {}", t.getClass().getSimpleName());
            }
        }
        // P0 (task-138): LivingSetAttackTargetEvent is NOT @Cancelable in Forge 31.2.57 (javap
        // verified). Besides clearing the target inside onTarget, sweep every loaded mob in every
        // dimension each tick so mobs that already held a target/revenge/attacking-player reference
        // when the player got locked (e.g. /logout) - or re-acquired one without firing the event -
        // drop it. Locked players only; after auth the sweep stops touching them, so normal mob
        // targeting/damage resumes.
        if (rm.config().protection.mobTargetImmunity && !lockedIds.isEmpty()) {
            try {
                sweepLockedMobTargets(server, lockedIds);
            } catch (Throwable t) {
                LOG.error("UniLogin mob target sweep failed: {}", t.getClass().getSimpleName());
            }
        }
    }

    // ------------------------------------------------------------------ commands / chat

    @SubscribeEvent
    public void onServerChat(ServerChatEvent event) {
        AuthManager rm = rm();
        if (rm == null) {
            return;
        }
        ServerPlayerEntity player = event.getPlayer();
        if (player == null || isFakePlayer(player) || !rm.isLocked(player.getUniqueID())) {
            return;
        }
        // Plain chat only (commands go through CommandEvent); cancel the broadcast.
        event.setCanceled(true);
        String raw = event.getMessage();
        if (raw == null || !raw.startsWith("/")) {
            rm.sendLocalized(player.getUniqueID(), "unilogin.chat.missingSlash", "prefix", rm.prefix(player.getUniqueID()));
        }
    }

    @SubscribeEvent
    public void onCommand(CommandEvent event) {
        AuthManager rm = rm();
        if (rm == null) {
            return;
        }
        ParseResults<CommandSource> parsed = event.getParseResults();
        if (parsed == null) {
            return;
        }
        CommandSource src = parsed.getContext().getSource();
        if (!(src.getEntity() instanceof ServerPlayerEntity) || isFakePlayer(src.getEntity())) {
            return;
        }
        ServerPlayerEntity player = (ServerPlayerEntity) src.getEntity();
        if (!rm.isLocked(player.getUniqueID())) {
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
            rm.sendLocalized(player.getUniqueID(), "unilogin.error.command_not_allowed");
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

    private static boolean locked(Entity entity) {
        AuthManager rm = rm();
        return rm != null && entity instanceof ServerPlayerEntity && !isFakePlayer(entity)
                && rm.isLocked(((ServerPlayerEntity) entity).getUniqueID());
    }

    /**
     * P0 audit (task-138): Forge 31.2.57 {@code Event#setCanceled(true)} throws
     * {@link UnsupportedOperationException} on non-@Cancelable events. Every cancel call goes
     * through this helper which checks {@link Event#isCancelable()} first and also guards the
     * call. Returns whether the event was really cancelled so callers can avoid side effects for
     * informational events (e.g. client-only PlayerInteractEvent.RightClickEmpty/LeftClickEmpty).
     */
    private static boolean cancel(Event event) {
        if (event == null || !event.isCancelable()) {
            return false;
        }
        try {
            event.setCanceled(true);
            return true;
        } catch (UnsupportedOperationException ignored) {
            // defensive: annotation says cancelable but this loader refuses the call
            return false;
        }
    }

    private static void enforceLock(ServerPlayerEntity p, AuthManager rm) {
        double[] a = rm.anchor(p.getUniqueID());
        if (a != null) {
            String dim = rm.anchorDimension(p.getUniqueID());
            String curDim = ForgeBridge.dimensionOf(p);
            boolean wrongDim = dim != null && !dim.equals(curDim);
            double dx = p.getPosX() - a[0];
            double dy = p.getPosY() - a[1];
            double dz = p.getPosZ() - a[2];
            boolean voidFreeze = IsolationPolicy.isVoidDimension(dim);
            double moved = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
            // 1.15.2 void (2b2t-style waiting room): the player is completely frozen in the void
            // spot. Any position packet that moves them is corrected on the very next server tick
            // (no 250ms throttle); only the view direction may change (yaw/pitch kept as-is).
            // Lockdown keeps the original 0.08 movement grace.
            if (wrongDim || moved > (voidFreeze ? 1.0E-3D : 0.08D)) {
                ServerWorld target = p.getServerWorld();
                if (wrongDim) {
                    try {
                        DimensionType type = DimensionType.byName(new ResourceLocation(dim));
                        ServerWorld lvl = type == null || p.getServer() == null ? null : p.getServer().getWorld(type);
                        if (lvl != null) {
                            target = lvl;
                        }
                    } catch (Throwable ignored) {
                        // malformed dimension id: keep current world anchor
                    }
                }
                try {
                    ForgeBridge.beginInternalTeleport();
                    float yaw = voidFreeze ? p.rotationYaw : (float) a[3];
                    float pitch = voidFreeze ? p.rotationPitch : (float) a[4];
                    p.teleport(target, a[0], a[1], a[2], yaw, pitch);
                } catch (Throwable ignored) {
                    // best effort; next tick retries
                } finally {
                    ForgeBridge.endInternalTeleport();
                }
            }
        }
        p.setMotion(Vec3d.ZERO);
        p.fallDistance = 0.0F;
        p.onGround = true;
        resetVanillaFloating(p);
        if (p.openContainer != null && p.openContainer != p.container) {
            p.closeContainer();
        }
        p.abilities.isFlying = false;
    }

    // ------------------------------------------------------------------ protection hooks

    /**
     * UX_STANDARD §4: when a locked player's interaction/use is cancelled server-side, send the
     * real block state (target + neighbours) back to that client so client-side prediction never
     * leaves a "ghost" hole/block. Uses the server's authoritative level state.
     */
    private static volatile Field floatingFlagField;
    private static volatile Field floatingTicksField;
    private static volatile boolean floatingFieldsResolved;

    static void resetVanillaFloating(ServerPlayerEntity p) {
        if (p == null || p.connection == null) {
            return;
        }
        try {
            if (!floatingFieldsResolved) {
                synchronized (ForgeEvents.class) {
                    if (!floatingFieldsResolved) {
                        Class<?> c = p.connection.getClass();
                        for (String name : new String[]{"floating", "field_184345_D"}) {
                            try {
                                Field f = c.getDeclaredField(name);
                                f.setAccessible(true);
                                floatingFlagField = f;
                                break;
                            } catch (Throwable ignored) {
                            }
                        }
                        for (String name : new String[]{"floatingTickCount", "field_147365_f"}) {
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

    static void resyncBlock(ServerPlayerEntity p, BlockPos pos) {
        if (p == null || pos == null) {
            return;
        }
        MinecraftServer srv = p.getServer();
        if (srv == null) {
            return;
        }
        if (!srv.isOnExecutionThread()) {
            srv.execute(() -> resyncBlock(p, pos));
            return;
        }
        if (p.connection == null || p.world == null) {
            return;
        }
        if (!isWithinResyncReach(p.getPosX(), p.getPosY(), p.getPosZ(), pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        try {
            if (p.world.isBlockPresent(pos)) {
                p.connection.sendPacket(new SChangeBlockPacket(p.world, pos));
            }
            for (Direction d : Direction.values()) {
                BlockPos neighbor = pos.offset(d);
                if (isWithinResyncReach(p.getPosX(), p.getPosY(), p.getPosZ(), neighbor.getX(), neighbor.getY(), neighbor.getZ())
                        && p.world.isBlockPresent(neighbor)) {
                    p.connection.sendPacket(new SChangeBlockPacket(p.world, neighbor));
                }
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    /** Re-sends the authoritative inventory/container slot contents after a cancelled action (main thread only). */
    static void resyncInventory(ServerPlayerEntity p) {
        if (p == null || p.connection == null) {
            return;
        }
        MinecraftServer srv = p.getServer();
        if (srv == null) {
            return;
        }
        if (!srv.isOnExecutionThread()) {
            srv.execute(() -> resyncInventory(p));
            return;
        }
        try {
            Container c = p.openContainer != null ? p.openContainer : p.container;
            if (c == null) {
                return;
            }
            for (int i = 0; i < c.inventorySlots.size(); i++) {
                ItemStack stack = c.inventorySlots.get(i).getStack();
                p.connection.sendPacket(new SSetSlotPacket(c.windowId, i, stack.copy()));
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    @SubscribeEvent
    public void onInteract(PlayerInteractEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            ServerPlayerEntity p = (ServerPlayerEntity) player;
            // P0 audit: the PlayerInteractEvent base, RightClickEmpty and LeftClickEmpty are NOT
            // @Cancelable in Forge 31.2.57; only the concrete server-side subclasses
            // (LeftClickBlock/RightClickBlock/RightClickItem/EntityInteract/EntityInteractSpecific)
            // are. Empty clicks are client-only and carry no block/entity prediction, so an
            // uncancelable event is simply left untouched (no setCanceled -> no crash).
            if (!cancel(event)) {
                return;
            }
            try {
                event.setCancellationResult(ActionResultType.FAIL);
            } catch (Throwable ignored) {
                // not all subclasses accept a result
            }
            BlockPos pos = event.getPos();
            if (pos != null) {
                resyncBlock(p, pos);
            }
            resyncInventory(p);
        }
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            cancel(event);
            resyncInventory((ServerPlayerEntity) player);
        }
    }

    @SubscribeEvent
    public void onLivingAttack(LivingAttackEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntityLiving() instanceof ServerPlayerEntity && locked(event.getEntityLiving())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onLivingHurt(LivingHurtEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntityLiving() instanceof ServerPlayerEntity && locked(event.getEntityLiving())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingDamageEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.damageImmunity) {
            return;
        }
        if (event.getEntityLiving() instanceof ServerPlayerEntity && locked(event.getEntityLiving())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onLivingUseItem(LivingEntityUseItemEvent.Start event) {
        LivingEntity e = event.getEntityLiving();
        if (e instanceof ServerPlayerEntity && locked(e)) {
            cancel(event);
            resyncInventory((ServerPlayerEntity) e);
        }
    }

    @SubscribeEvent
    public void onLivingUseItemTick(LivingEntityUseItemEvent.Tick event) {
        LivingEntity e = event.getEntityLiving();
        if (e instanceof ServerPlayerEntity && locked(e)) {
            cancel(event);
        }
    }

    // ------------------------------------------------------------------ mob targeting P0 (task-138)

    /** Cached reflective access to LivingEntity#attackingPlayer (1.15.2: lastHurtByPlayer analog). */
    private static volatile Field attackingPlayerField;
    private static volatile boolean attackingPlayerFieldResolved;
    private static volatile long lastTargetClearLogAt;

    private static Field attackingPlayerField() {
        if (!attackingPlayerFieldResolved) {
            synchronized (ForgeEvents.class) {
                if (!attackingPlayerFieldResolved) {
                    for (String name : new String[]{"attackingPlayer", "field_70717_bb"}) {
                        try {
                            Field f = LivingEntity.class.getDeclaredField(name);
                            f.setAccessible(true);
                            attackingPlayerField = f;
                            break;
                        } catch (Throwable ignored) {
                            // try the SRG name next
                        }
                    }
                    attackingPlayerFieldResolved = true;
                }
            }
        }
        return attackingPlayerField;
    }

    private static boolean isLockedPlayerRef(Entity e, Set<UUID> lockedIds) {
        return e instanceof ServerPlayerEntity && lockedIds.contains(((ServerPlayerEntity) e).getUniqueID());
    }

    /**
     * Clears every AI/retaliation reference a mob holds to a currently locked player. 1.15.2
     * equivalents of lastHurtByMob/lastHurtByPlayer: {@code revengeTarget} (getRevengeTarget/
     * setRevengeTarget) and the protected {@code attackingPlayer} field; {@code lastAttackedEntity}
     * (the mob's own last victim) is cleared too; bees keep their anger in the revenge/anger state
     * (BeeEntity overrides setRevengeTarget), and navigation is reset. Returns true if anything
     * was cleared. Never throws: a single bad mob must not break the server tick.
     */
    static boolean clearMobLockedRefs(MobEntity mob, Set<UUID> lockedIds) {
        if (mob == null || lockedIds == null || lockedIds.isEmpty()) {
            return false;
        }
        boolean cleared = false;
        try {
            if (isLockedPlayerRef(mob.getAttackTarget(), lockedIds)) {
                mob.setAttackTarget(null);
                cleared = true;
            }
        } catch (Throwable ignored) {
            // never break entity ticking
        }
        try {
            if (isLockedPlayerRef(mob.getRevengeTarget(), lockedIds)) {
                mob.setRevengeTarget(null);
                cleared = true;
            }
        } catch (Throwable ignored) {
            // never break entity ticking
        }
        try {
            if (isLockedPlayerRef(mob.getLastAttackedEntity(), lockedIds)) {
                mob.setLastAttackedEntity(null);
                cleared = true;
            }
        } catch (Throwable ignored) {
            // never break entity ticking
        }
        try {
            Field f = attackingPlayerField();
            if (f != null) {
                Object v = f.get(mob);
                if (v instanceof ServerPlayerEntity && lockedIds.contains(((ServerPlayerEntity) v).getUniqueID())) {
                    f.set(mob, null);
                    cleared = true;
                }
            }
        } catch (Throwable ignored) {
            // field unavailable: target/revenge clear above is authoritative
        }
        if (cleared) {
            try {
                PathNavigator nav = mob.getNavigator();
                if (nav != null) {
                    nav.clearPath();
                }
            } catch (Throwable ignored) {
                // path API unavailable on this subclass
            }
        }
        return cleared;
    }

    private static void noteTargetClear(MobEntity mob) {
        long now = System.currentTimeMillis();
        if (now - lastTargetClearLogAt < 1000L) {
            return;
        }
        lastTargetClearLogAt = now;
        String name;
        try {
            name = mob.getName().getString();
        } catch (Throwable t) {
            name = mob.getClass().getSimpleName();
        }
        LOG.info("UniLogin cleared AI/retaliation target of {} pointing at a locked player (LivingSetAttackTargetEvent is not cancelable)",
                name);
    }

    /** Every-tick sweep over all loaded mobs in all dimensions; only references to locked players are cleared. */
    private static void sweepLockedMobTargets(MinecraftServer server, Set<UUID> lockedIds) {
        if (server == null || lockedIds == null || lockedIds.isEmpty()) {
            return;
        }
        for (ServerWorld world : server.getWorlds()) {
            if (world == null) {
                continue;
            }
            try {
                world.getEntities().forEach(e -> {
                    if (e instanceof MobEntity) {
                        try {
                            if (clearMobLockedRefs((MobEntity) e, lockedIds)) {
                                noteTargetClear((MobEntity) e);
                            }
                        } catch (Throwable ignored) {
                            // never break the server tick for one entity
                        }
                    }
                });
            } catch (Throwable t) {
                LOG.debug("UniLogin mob sweep failed for one world: {}", t.getClass().getSimpleName());
            }
        }
    }

    @SubscribeEvent
    public void onTarget(LivingSetAttackTargetEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.mobTargetImmunity) {
            return;
        }
        LivingEntity target = event.getTarget();
        if (!(target instanceof ServerPlayerEntity) || !locked(target)) {
            return;
        }
        // P0 (task-138 / javap-verified Forge 31.2.57): LivingSetAttackTargetEvent is NOT
        // @Cancelable. Event#setCanceled throws UnsupportedOperationException and the old
        // helper call silently swallowed it, leaving zombies/skeletons free to target and hurt
        // a locked player. The event fires from MobEntity.setAttackTarget AFTER the target field
        // was assigned: clear the target back to null, drop retaliation memories (revengeTarget =
        // lastHurtByMob, attackingPlayer = lastHurtByPlayer, lastAttackedEntity), reset the path
        // and let the next-tick sweep cover every dimension. The re-entrant event triggered by
        // setAttackTarget(null) has a null target and is ignored above. After auth the player is
        // no longer locked, so this handler/sweep leave mob AI completely untouched.
        LivingEntity mob = event.getEntityLiving();
        if (!(mob instanceof MobEntity)) {
            return;
        }
        try {
            Set<UUID> ids = new HashSet<>();
            ids.add(((ServerPlayerEntity) target).getUniqueID());
            MobEntity m = (MobEntity) mob;
            if (clearMobLockedRefs(m, ids)) {
                noteTargetClear(m);
            }
        } catch (Throwable ignored) {
            // best effort; the every-tick sweep retries
        }
    }

    @SubscribeEvent
    public void onBreak(BlockEvent.BreakEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            ServerPlayerEntity p = (ServerPlayerEntity) player;
            cancel(event);
            resyncBlock(p, event.getPos());
            resyncInventory(p);
        }
    }

    @SubscribeEvent
    public void onPlace(BlockEvent.EntityPlaceEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof ServerPlayerEntity && locked(entity)) {
            ServerPlayerEntity p = (ServerPlayerEntity) entity;
            cancel(event);
            resyncBlock(p, event.getPos());
            resyncInventory(p);
        }
    }

    @SubscribeEvent
    public void onToss(ItemTossEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            cancel(event);
            resyncInventory((ServerPlayerEntity) player);
        }
    }

    @SubscribeEvent
    public void onPickup(EntityItemPickupEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            cancel(event);
            resyncInventory((ServerPlayerEntity) player);
        }
    }

    @SubscribeEvent
    public void onContainerOpen(PlayerContainerEvent.Open event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            final ServerPlayerEntity p = (ServerPlayerEntity) player;
            // P0 audit (Forge 31.2.57): PlayerContainerEvent/Open/Close are NOT @Cancelable, so
            // there is no cancel to call. Close the container immediately and resync the
            // inventory; also schedule a close on the next server task as a belt-and-braces
            // fallback (the per-tick enforceLock closes any still-open non-inventory container).
            resyncInventory(p);
            try {
                p.closeContainer();
            } catch (Throwable ignored) {
                // already closed
            }
            resyncInventory(p);
            if (p.getServer() != null) {
                p.getServer().execute(() -> {
                    AuthManager rm = rm();
                    if (rm != null && rm.isLocked(p.getUniqueID())) {
                        try {
                            p.closeContainer();
                        } catch (Throwable ignored) {
                            // already closed
                        }
                        resyncInventory(p);
                    }
                });
            }
        }
    }

    @SubscribeEvent
    public void onMount(EntityMountEvent event) {
        Entity mounting = event.getEntityMounting();
        Entity mounted = event.getEntityBeingMounted();
        if ((mounting instanceof ServerPlayerEntity && locked(mounting))
                || (mounted instanceof ServerPlayerEntity && locked(mounted))) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onTravelDimension(EntityTravelToDimensionEvent event) {
        // Internal isolation/return teleports must pass; only vanilla/portal/command travel is gated.
        if (ForgeBridge.isInternalTeleport()) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayerEntity && locked(event.getEntity())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onSleep(PlayerSleepInBedEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            // P0 audit (Forge 31.2.57): PlayerSleepInBedEvent is NOT @Cancelable. Deny via its
            // result enum only - no setCanceled here.
            try {
                event.setResult(PlayerEntity.SleepResult.OTHER_PROBLEM);
            } catch (Throwable ignored) {
                // not fatal
            }
        }
    }
}
