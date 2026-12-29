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
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LoginExemptionPolicy;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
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
     * task-126 / 1.20.1-Forge task-122 parity: per-player lock state on the previous tick, used to
     * detect lock transitions (join lock, /logout relock) and clear EXISTING mob targets. Cleared
     * for players who are no longer online when the map grows beyond the online count.
     */
    private static final Map<UUID, Boolean> LAST_LOCKED = new ConcurrentHashMap<>();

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
        // task-78: PlayerListMixin created a filter-only placeholder at the very start of
        // placeNewPlayer so the pre-void outbound filter drops the login-world chunk/entity/
        // position burst. 1.19.4 Forge promotes that placeholder here (player is now in the
        // PlayerList and has a connection) so the full join can run. A real session existing here
        // means the early-join flow already completed; do not re-join.
        if (rm.hasSession(player.getUUID()) && !rm.hasPendingEarlyJoin(player.getUUID())) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        joinSession(rm, server, player);
    }

    /**
     * task-78 P1-2: called at HEAD of {@code PlayerList.placeNewPlayer}, BEFORE vanilla sends the
     * Login packet's overworld chunks / entities / position. On 1.19.4 the playerdata load runs
     * before the play connection exists and before {@code players.add}, so a full session created
     * here cannot teleport (bridge.player() is still null). This hook therefore installs only a
     * filter-only placeholder ({@code AuthManager.onPlayerEarlyJoin}) that keeps the outbound
     * pre-void and locked-info filters active for the whole join window (0 overworld chunk / entity
     * / position packets); {@code PlayerLoggedInEvent} then promotes it through the regular
     * {@link #joinSession} path once the player is in the PlayerList with a live connection.
     * Exempt (online-mode dormant / LAN) joins are left untouched.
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
            Config cfg = rm.config();
            if (isExemptJoin(server, player.getScoreboardName(), cfg)) {
                return; // auth dormant / LAN exempt: never drop world data for this player
            }
            // 1.19.4 Forge placeNewPlayer runs the player-data load BEFORE the connection exists
            // and before players.add: creating the full session here would run the void teleport
            // while bridge.player() is still null (fallback to lockdown). Install only the
            // filter-only placeholder; PlayerLoggedInEvent promotes it (see onPlayerLoggedIn).
            rm.onPlayerEarlyJoin(player.getUUID(), player.getScoreboardName());
        } catch (Throwable t) {
            // Never break vanilla placeNewPlayer; the PlayerLoggedInEvent path still runs.
            LOG.error("UniLogin early join preparation failed: {}", t.getClass().getSimpleName());
        }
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

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getEntity() instanceof ServerPlayer player && !isFakePlayer(player)) {
            rm.onPlayerQuit(player.getUUID());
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
                String lang = player.getLanguage();
                // 1.19.4 Forge: hello clients' locale is authoritative (ClientHello.locale). The
                // tick poll of the vanilla settings language would override it with the client's
                // default en_US right after hello and flash the reminder group to English; late
                // explicit ClientSettings changes for hello clients are delivered immediately by
                // the handleClientInformation mixin hook instead.
                if (lang != null && !rm.usesClientHelloLocale(player.getUUID())) {
                    rm.onLocaleUpdate(player.getUUID(), lang);
                }
                boolean locked = rm.isLocked(player.getUUID());
                Boolean wasLocked = LAST_LOCKED.put(player.getUUID(), locked);
                if (locked && !Boolean.TRUE.equals(wasLocked)) {
                    // LivingChangeTargetEvent (@Cancelable in Forge 45.2.16) blocks only NEW target
                    // changes; a mob that already targeted this player before the join lock / relock
                    // is cleared here. Uses server-side state only (no client player access).
                    if (rm.config().protection.mobTargetImmunity) {
                        clearMobTargetsForLocked(player);
                    }
                }
                if (locked) {
                    enforceLock(player, rm);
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
     * task-126 audit: clear mobs that already had a now-locked player as attack target / last-hurt
     * memory. {@code Mob#setTarget(null)} fires the (cancelable) target-change events again; the
     * re-entrant call is ignored by {@link #onTarget} because the new target is null. Best effort
     * per entity; never lets a mob tick exception escape.
     */
    private static void clearMobTargetsForLocked(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        try {
            for (ServerLevel level : player.getServer().getAllLevels()) {
                for (Entity entity : level.getAllEntities()) {
                    if (entity instanceof Mob mob) {
                        try {
                            if (mob.getTarget() == player) {
                                mob.setTarget(null);
                            }
                            if (mob.getLastHurtByMob() == player) {
                                mob.setLastHurtByMob(null);
                            }
                        } catch (Throwable ignored) {
                            // best-effort per mob
                        }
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
        // Cancel only; never rewrite or forge signed chat content. ServerChatEvent is @Cancelable
        // in Forge 45.2.16; route through the audited helper (no unguarded setCanceled).
        if (!cancel(event)) {
            return;
        }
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
            if (!cancel(event)) {
                return; // CommandEvent is @Cancelable; defensive, never run a disallowed command
            }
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

    /**
     * task-126: cancel only events that are really @Cancelable (Forge 45.2.16 audit).
     *
     * <p>Forge's {@code Event.setCanceled(true)} throws {@link UnsupportedOperationException} for
     * non-@Cancelable events. The old helper swallowed that exception; this one also checks
     * {@link Event#isCancelable()} first and returns whether the event was actually canceled so
     * callers can avoid side effects (resync/guidance) for informational events.</p>
     *
     * <p>1.19.4 audit facts: cancelable — ServerChatEvent, CommandEvent, PlayerInteractEvent</p>
     * {LeftClickBlock, RightClickBlock, RightClickItem, EntityInteract, EntityInteractSpecific},
     * AttackEntityEvent, LivingAttackEvent, LivingHurtEvent, LivingDamageEvent,
     * LivingEntityUseItemEvent.Start/Tick, LivingChangeTargetEvent,
     * BlockEvent.BreakEvent/EntityPlaceEvent, ItemTossEvent, EntityItemPickupEvent,
     * EntityMountEvent, EntityTravelToDimensionEvent.
     * <b>Not cancelable</b> — PlayerInteractEvent base + RightClickEmpty/LeftClickEmpty (client-only),
     * PlayerContainerEvent.Open, PlayerSleepInBedEvent, LivingSetAttackTargetEvent.
     * The non-cancelable ones have explicit fallbacks (empty click: no-op; container: deferred
     * closeContainer + packet deny; sleep: result OTHER_PROBLEM; pre-existing mob target:
     * clearMobTargetsForLocked on lock transition; new targets: cancelable LivingChangeTargetEvent).
     */
    private static boolean cancel(Event event) {
        if (event == null || !event.isCancelable()) {
            return false;
        }
        try {
            event.setCanceled(true);
            return true;
        } catch (UnsupportedOperationException ignored) {
            return false; // defensive: annotation says cancelable but the event refuses
        }
    }

    private static void enforceLock(ServerPlayer p, AuthManager rm) {
        double[] a = rm.anchor(p.getUUID());
        boolean voidLocked = rm.isVoidLocked(p.getUUID());
        if (a != null) {
            String dim = rm.anchorDimension(p.getUUID());
            String curDim = p.getLevel().dimension().location().toString();
            boolean wrongDim = dim != null && !dim.equals(curDim);
            double dx = p.getX() - a[0];
            double dy = p.getY() - a[1];
            double dz = p.getZ() - a[2];
            // task-78: never reset the player's camera; look-only packets stay allowed and the
            // snap-back / pull-back carries the player's CURRENT yaw/pitch.
            float lookYaw = p.getYRot();
            float lookPitch = p.getXRot();
            boolean voidMoved = wrongDim || IsolationPolicy.movedBeyond(dx, dy, dz, 0.0, 0.0, 0.0,
                    IsolationPolicy.VOID_MOVE_EPSILON);
            boolean lockdownMoved = wrongDim || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 0.08;
            if (voidLocked ? voidMoved : lockdownMoved) {
                if (voidLocked) {
                    // Hard freeze: no 250ms throttle, every drift/wrong dimension is pulled back this
                    // tick with the current look. Look-only packets do not reach here (position same).
                    rm.onLookPacket(p.getUUID(), lookYaw, lookPitch);
                }
                ServerLevel target = (ServerLevel) p.getLevel();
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
    public static void resyncBlock(ServerPlayer p, BlockPos pos) {
        if (p == null || pos == null) {
            return;
        }
        // task-196 P2: HEAD hooks may call this on the Netty thread; packet writes/level reads
        // must run on the server thread. Defer off-thread calls via server.execute.
        net.minecraft.server.MinecraftServer srv = p.getServer();
        if (srv == null) {
            return;
        }
        if (MoveGuardPolicy.shouldDeferResync(srv.isSameThread())) {
            try {
                srv.execute(() -> resyncBlock(p, pos));
            } catch (Throwable ignored) {
                // server stopping/connection closing: best-effort resync
            }
            return;
        }
        if (p.connection == null || p.getLevel() == null) {
            return;
        }
        if (!isWithinResyncReach(p.getX(), p.getY(), p.getZ(), pos.getX(), pos.getY(), pos.getZ())) {
            return;
        }
        try {
            ServerLevel level = (ServerLevel) p.getLevel();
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

    /** Re-sends the authoritative inventory/menu contents after a cancelled use/attack/toss. */
    public static void resyncInventory(ServerPlayer p) {
        if (p == null || p.connection == null) {
            return;
        }
        // task-196 P2: defer off-thread inventory resync to the server thread.
        net.minecraft.server.MinecraftServer srv = p.getServer();
        if (srv == null) {
            return;
        }
        if (MoveGuardPolicy.shouldDeferResync(srv.isSameThread())) {
            try {
                srv.execute(() -> resyncInventory(p));
            } catch (Throwable ignored) {
                // server stopping/connection closing: best-effort resync
            }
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
        if (event.getEntity() != null && locked(event.getEntity())) {
            // task-126: PlayerInteractEvent.RightClickEmpty / LeftClickEmpty are NOT @Cancelable in
            // Forge 45.2.16 (the base class and the block/item/entity-click subclasses are). Only
            // proceed when the event was really canceled; an informational empty-click event has no
            // block prediction to resync and must never cause setCanceled to throw on the event bus.
            if (!cancel(event)) {
                return;
            }
            if (event.getEntity() instanceof ServerPlayer p) {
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
        if (event.getEntity() != null && locked(event.getEntity())) {
            cancel(event);
            if (event.getEntity() instanceof ServerPlayer p) {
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
        // AUDIT (Forge 45.2.16): LivingHurtEvent IS @Cancelable (the Forge source uses the
        // fully-qualified @net.minecraftforge.eventbus.api.Cancelable; verified by runtime
        // annotation reflection in EventCancelabilityAuditTest). Cancelling here is effective.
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
            resyncInventory(p);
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
        AuthManager manager = rm();
        if (manager == null || !manager.config().protection.mobTargetImmunity) {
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
        if (event.getEntity() != null && locked(event.getEntity())) {
            cancel(event);
            if (event.getEntity() instanceof ServerPlayer p) {
                resyncInventory(p);
            }
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (event.getEntity() != null && locked(event.getEntity())) {
            // AUDIT (Forge 45.2.16): PlayerContainerEvent.Open is NOT @Cancelable -> cancel() is a
            // no-op. The fallback below is authoritative: resync inventory, then closeContainer on
            // the next server tick (packet-level container clicks are denied by the mixin as well).
            cancel(event);
            final ServerPlayer p = (ServerPlayer) event.getEntity();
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
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            String from = p.getLevel().dimension().location().toString();
            String to = event.getDimension().location().toString();
            // Forge also raises this event for ServerPlayer.teleportTo across dimensions. The
            // UniLogin void-isolation moves (overworld <-> unilogin:void) must be allowed or the
            // teleport is silently cancelled; all other portal/dimension travel stays blocked.
            if (!IsolationPolicy.allowLockedTravel(from, to)) {
                cancel(event);
            }
        }
    }

    @SubscribeEvent
    public static void onSleep(PlayerSleepInBedEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && locked(p)) {
            // AUDIT (Forge 45.2.16): PlayerSleepInBedEvent is NOT @Cancelable -> cancel() is a
            // no-op; the BedSleepingProblem result below is what blocks the sleep.
            try {
                event.setResult(Player.BedSleepingProblem.OTHER_PROBLEM);
            } catch (Throwable ignored) {
                // not fatal
            }
            cancel(event);
        }
    }
}
