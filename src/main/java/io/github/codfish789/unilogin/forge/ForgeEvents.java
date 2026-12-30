package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Field;
import java.util.Locale;

import com.mojang.brigadier.ParseResults;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LoginExemptionPolicy;

import net.minecraft.command.CommandSource;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.inventory.container.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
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
 * All Forge 1.14.4 event hooks: lifecycle, commands, chat, protections and lock enforcement.
 * 1.14.4 adaptation: commands register from {@code FMLServerStartingEvent#getCommandDispatcher}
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
        MinecraftServer s = event.getServer();
        // Same Forge-generation guard as 1.13.2: ChunkProviderServer can queue a dimension for
        // unload when its loaded-chunk map empties; keep the overworld permanently loaded so
        // Snooper / world lookups never see a missing overworld (extra safety, cheap no-op if
        // Forge already keeps it).
        try {
            net.minecraftforge.common.DimensionManager.keepLoaded(DimensionType.OVERWORLD, true);
            LOG.info("UniLogin kept overworld loaded (overworld auto-unload guard)");
        } catch (Throwable t) {
            LOG.warn("UniLogin could not set overworld keepLoaded: {}", t.getClass().getSimpleName());
        }
        // P1 task-137: Forge 1.14.4 has no Mixin runtime, but the public MinecraftServer
        // setPlayerList hook lets us install a DedicatedPlayerList subclass whose
        // canPlayerLogin() runs BEFORE vanilla's getPlayerByUUID/createPlayerForUser duplicate
        // kick and rejects only the newcomer (old same-UUID / same-name session preserved).
        // func_212504_a binds the player-data manager (normally called on the original list
        // during world load) and the world-border listener.
        if (s instanceof net.minecraft.server.dedicated.DedicatedServer
                && !(s.getPlayerList() instanceof UniLoginPlayerList)) {
            UniLoginPlayerList replacement = new UniLoginPlayerList(
                    (net.minecraft.server.dedicated.DedicatedServer) s);
            replacement.func_212504_a(s.getWorld(DimensionType.OVERWORLD));
            s.setPlayerList(replacement);
        }
        UniLoginMod.startServer(s);
        // 1.14.4 has no RegisterCommandsEvent: register the UniLogin command tree directly on the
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
        boolean guardedFromStart = !exempt && UniLoginChannelGuard.isCurrent(
                player.getUniqueID(), player.connection.netManager.channel());
        if (!exempt) {
            // Forge 1.14.4 / 28.2.x ships no Mixin runtime and has no login-phase event, so the
            // earliest plugin hook is PlayerLoggedInEvent. Refuse a duplicate newcomer here before
            // a UniLogin session is created; the existing session state is not touched. A
            // same-UUID newcomer may already have been disconnected by vanilla's own
            // duplicate-login check (documented 1.14.4 deviation; the pre-Play Mixin gate of
            // 1.14.4+ is unavailable).
            try {
                String reject = rm.preJoinReject(player.getUniqueID(), name, player.getUniqueID());
                if (reject != null) {
                    player.connection.disconnect(Components.fromLegacy(reject));
                    return;
                }
            } catch (Throwable t) {
                LOG.error("UniLogin duplicate-login guard failed: {}", t.getClass().getName());
            }
            if (!guardedFromStart && !UniLoginChannelGuard.install(player)) {
                LOG.error("UniLogin guard install failed for {}; disconnecting (fail-closed)", name);
                player.connection.disconnect(Components.fromLegacy(
                        "\u00a7cUniLogin: security guard could not be installed. Please reconnect."));
                return;
            }
        }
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
            if (!guardedFromStart) {
                // Integrated servers use the vanilla list and can only install at this event.
                rm.bridge().onRelockInfoHide(player.getUniqueID());
            }
            SPlayerListItemPacket self = new SPlayerListItemPacket(
                    SPlayerListItemPacket.Action.ADD_PLAYER, player);
            UniLoginChannelGuard.markMetaBypass(self);
            player.connection.sendPacket(self);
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
     * 1.14.4 keeps the negotiated locale in a private field without a mapped getter; read it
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
                    enforceLock(player, rm);
                } else if (rm.hasSession(player.getUniqueID())) {
                    // Authenticated UniLogin-managed player: a stale vanilla
                    // ServerPlayNetHandler.floating flag from the locked phase (or the last move
                    // packet right at auth) must never continue to 80 ("floating too long").
                    resetVanillaFloating(player);
                }
            } catch (Throwable t) {
                LOG.error("UniLogin player tick guard failed: {}", t.getClass().getSimpleName());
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
        cancel(event);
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
            cancel(event);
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

    private static void cancel(Event event) {
        // 2026-12-25 audit invariant (1.8.9/1.13.2 P0): NEVER call Event#setCanceled on a
        // non-@Cancelable event. 1.14.4 EventBus throws UnsupportedOperationException (swallowed
        // here previously), which silently disabled protections like LivingSetAttackTargetEvent.
        if (event == null || !event.isCancelable()) {
            return;
        }
        try {
            event.setCanceled(true);
        } catch (Throwable ignored) {
            // event is not cancelable in this loader version
        }
    }

    private static void enforceLock(ServerPlayerEntity p, AuthManager rm) {
        double[] a = rm.anchor(p.getUniqueID());
        if (a != null) {
            String dim = rm.anchorDimension(p.getUniqueID());
            String curDim = ForgeBridge.dimensionOf(p);
            boolean wrongDim = dim != null && !dim.equals(curDim);
            double dx = p.posX - a[0];
            double dy = p.posY - a[1];
            double dz = p.posZ - a[2];
            // 2b2t-style waiting room: every tick the server pulls a locked player back to the
            // anchor. The epsilon is far below one client movement packet so any position change
            // is corrected on the next tick (50 ms), without throttling. In void the anchor is
            // this UUID's deterministic unilogin:void spot; a hacked client cannot walk, fly or
            // teleport out. 1.14.4 has no Mixin/packet-level hook, so packet-level cancellation
            // is not available (documented deviation) - the tick-level correction is authoritative.
            if (wrongDim || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 1.0E-4) {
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
                    // Keep the player's current view direction: looking around is allowed, only
                    // the position is frozen/pulled back.
                    p.teleport(target, a[0], a[1], a[2], p.rotationYaw, p.rotationPitch);
                } catch (Throwable ignored) {
                    // best effort; next tick retries
                } finally {
                    ForgeBridge.endInternalTeleport();
                }
            }
        }
        p.setMotion(Vec3d.ZERO);
        // Force a zero-velocity sync so client-side momentum/flying cannot carry the player.
        p.velocityChanged = true;
        p.fallDistance = 0.0F;
        p.onGround = true;
        resetVanillaFloating(p);
        if (p.openContainer != null && p.openContainer != p.container) {
            p.closeContainer();
        }
        p.abilities.isFlying = false;
        // Default-difficulty safety + protection: no mob near a locked player may keep it as an
        // attack/revenge target (LivingSetAttackTargetEvent is NOT @Cancelable; clear safely).
        if (rm.config().protection.mobTargetImmunity) {
            clearNearbyMobTargets(p);
        }
    }

    /**
     * 1.14.4 ServerPlayNetHandler tracks private {@code floating} / {@code floatingTickCount}
     * (dev names; production SRG field_184345_D / field_147365_f, bytecode-verified). A stale
     * floating flag from the locked phase (or the last movement packet at auth) counts to 80 and
     * kicks a freshly authenticated player ("floating too long"). Reset both every locked tick,
     * at auth/relock, and each tick for authenticated UniLogin-managed players.
     */
    static void resetVanillaFloating(ServerPlayerEntity p) {
        if (p == null || p.connection == null) {
            return;
        }
        try {
            Class<?> c = p.connection.getClass();
            Field flag = findField(c, "floating", "field_184345_D");
            if (flag != null) {
                flag.setAccessible(true);
                if (flag.getBoolean(p.connection)) {
                    flag.setBoolean(p.connection, false);
                }
            }
            Field counter = findField(c, "floatingTickCount", "field_147365_f");
            if (counter != null) {
                counter.setAccessible(true);
                if (counter.getInt(p.connection) != 0) {
                    counter.setInt(p.connection, 0);
                }
            }
        } catch (Throwable ignored) {
            // field layout differs: grounded anchor + tick correction still apply
        }
    }

    private static Field findField(Class<?> c, String... names) {
        for (String name : names) {
            try {
                Field f = c.getDeclaredField(name);
                if (f != null) {
                    return f;
                }
            } catch (Throwable ignored) {
                // try next name
            }
        }
        return null;
    }

    /**
     * Safe AI target clear for a mob that selected a locked player (no setCanceled involved:
     * LivingSetAttackTargetEvent is NOT @Cancelable in Forge 1.14.4). Clears attack target,
     * revenge target, attacking-player grudge and the navigator path.
     */
    static void clearMobTarget(LivingEntity mob, ServerPlayerEntity lockedPlayer) {
        if (mob == null || lockedPlayer == null || mob == lockedPlayer) {
            return;
        }
        boolean cleared = false;
        try {
            if (mob instanceof MobEntity) {
                MobEntity m = (MobEntity) mob;
                if (m.getAttackTarget() == lockedPlayer) {
                    m.setAttackTarget(null);
                    cleared = true;
                }
                try {
                    m.getNavigator().clearPath();
                } catch (Throwable ignored) {
                    // path API unavailable on a subclass
                }
            }
        } catch (Throwable ignored) {
            // never break entity ticking
        }
        try {
            if (mob.getRevengeTarget() == lockedPlayer) {
                mob.setRevengeTarget(null);
                cleared = true;
            }
        } catch (Throwable ignored) {
            // never break entity ticking
        }
        try {
            Field f = findField(LivingEntity.class, "attackingPlayer", "field_70717_bb");
            if (f != null) {
                f.setAccessible(true);
                if (f.get(mob) == lockedPlayer) {
                    f.set(mob, null);
                    cleared = true;
                }
            }
        } catch (Throwable ignored) {
            // field name differs: target/revenge clear above is authoritative
        }
        if (cleared) {
            long now = System.currentTimeMillis();
            if (now - lastTargetClearLogAt >= 1000L) {
                lastTargetClearLogAt = now;
                String mobName;
                try {
                    mobName = mob.getName().getString();
                } catch (Throwable t) {
                    mobName = mob.getClass().getSimpleName();
                }
                LOG.info("UniLogin cleared attack target of {} (locked player {}) - LivingSetAttackTargetEvent is not cancelable",
                        mobName, lockedPlayer.getScoreboardName());
            }
        }
    }

    private static volatile long lastTargetClearLogAt;

    /** Per-tick sweep: no mob near a locked player keeps it as attack/revenge target. */
    private static void clearNearbyMobTargets(ServerPlayerEntity p) {
        try {
            if (p == null || p.world == null) {
                return;
            }
            AxisAlignedBB box = new AxisAlignedBB(p.posX - 24.0D, p.posY - 12.0D, p.posZ - 24.0D,
                    p.posX + 24.0D, p.posY + 12.0D, p.posZ + 24.0D);
            for (LivingEntity e : p.world.getEntitiesWithinAABB(LivingEntity.class, box)) {
                if (e == null || e == p || e instanceof ServerPlayerEntity) {
                    continue;
                }
                boolean had = false;
                if (e instanceof MobEntity && ((MobEntity) e).getAttackTarget() == p) {
                    had = true;
                }
                if (e.getRevengeTarget() == p) {
                    had = true;
                }
                if (had) {
                    clearMobTarget(e, p);
                }
            }
        } catch (Throwable ignored) {
            // never break the server tick
        }
    }

    // ------------------------------------------------------------------ protection hooks

    /**
     * UX_STANDARD §4: when a locked player's interaction/use is cancelled server-side, send the
     * real block state (target + neighbours) back to that client so client-side prediction never
     * leaves a "ghost" hole/block. Uses the server's authoritative level state.
     */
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
        if (!isWithinResyncReach(p.posX, p.posY, p.posZ, pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        try {
            if (p.world.isBlockLoaded(pos)) {
                p.connection.sendPacket(new SChangeBlockPacket(p.world, pos));
            }
            for (Direction d : Direction.values()) {
                BlockPos neighbor = pos.offset(d);
                if (isWithinResyncReach(p.posX, p.posY, p.posZ, neighbor.getX(), neighbor.getY(), neighbor.getZ())
                        && p.world.isBlockLoaded(neighbor)) {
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
            cancel(event);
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

    @SubscribeEvent
    public void onTarget(LivingSetAttackTargetEvent event) {
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.mobTargetImmunity) {
            return;
        }
        LivingEntity target = event.getTarget();
        LivingEntity mob = event.getEntityLiving();
        if (target instanceof ServerPlayerEntity && mob != null && locked(target)) {
            // LivingSetAttackTargetEvent is NOT @Cancelable in Forge 1.14.4: never call
            // setCanceled here. Clear the AI target/revenge/attacking-player/path instead, both
            // immediately and next server tick, and keep sweeping near locked players in
            // enforceLock. Without this, zombies/mobs keep targeting locked players.
            final ServerPlayerEntity lockedPlayer = (ServerPlayerEntity) target;
            clearMobTarget(mob, lockedPlayer);
            MinecraftServer srv = ServerLifecycleHooks.getCurrentServer();
            if (srv != null) {
                try {
                    srv.execute(() -> {
                        AuthManager rm = rm();
                        if (rm != null && rm.isLocked(lockedPlayer.getUniqueID())) {
                            clearMobTarget(mob, lockedPlayer);
                        }
                    });
                } catch (Throwable ignored) {
                    // best effort; the per-tick sweep in enforceLock retries
                }
            }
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
            // PlayerContainerEvent(.Open/.Close) is NOT @Cancelable in Forge 1.14.4: closing the
            // container next tick + resyncing inventory is the correct protection (no setCanceled).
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
            // PlayerSleepInBedEvent is NOT @Cancelable in Forge 1.14.4: deny via its result enum.
            try {
                event.setResult(PlayerEntity.SleepResult.OTHER_PROBLEM);
            } catch (Throwable ignored) {
                // not fatal
            }
        }
    }
}
