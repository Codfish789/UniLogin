package io.github.codfish789.unilogin.forge;

import java.util.Locale;

import com.mojang.brigadier.ParseResults;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.command.CommandSource;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.container.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.SChangeBlockPacket;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.RegistryKey;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.registry.Registry;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;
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
import net.minecraftforge.fml.event.server.FMLServerStartingEvent;
import net.minecraftforge.fml.event.server.FMLServerStoppingEvent;
import net.minecraftforge.fml.server.ServerLifecycleHooks;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/** All Forge event hooks: lifecycle, commands, chat, protections and lock enforcement. */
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
    }

    @SubscribeEvent
    public void onServerStopping(FMLServerStoppingEvent event) {
        UniLoginMod.stopServer();
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        UniLoginCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        AuthManager rm = rm();
        if (rm == null || !(event.getPlayer() instanceof ServerPlayerEntity)) {
            return;
        }
        ServerPlayerEntity player = (ServerPlayerEntity) event.getPlayer();
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        Config cfg = rm.config();
        boolean onlineMode = server.usesAuthentication();
        String name = player.getScoreboardName();
        boolean exempt = isExemptJoin(server, name, cfg);
        boolean strong = false;
        if (!exempt) {
            if (onlineMode && cfg.auth.enableInOnlineMode) {
                strong = true; // online-mode session already verified by Mojang
            }
            if (!strong) {
                strong = TrueUuidBridge.isStrongPremium(player);
            }
        }
        rm.onPlayerJoin(player.getUUID(), name, player.getUUID(), exempt, strong);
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
        boolean onlineMode = server.usesAuthentication();
        if (onlineMode && !cfg.auth.enableInOnlineMode) {
            return true; // online-mode dormancy
        }
        if (server.isDedicatedServer()) {
            return false;
        }
        if (!server.isPublished()) {
            return true; // plain singleplayer world
        }
        boolean exempt = !cfg.lan.authEnabled;
        if (!exempt && cfg.lan.hostBypass) {
            try {
                String owner = server.getSingleplayerName();
                if (owner != null && owner.equalsIgnoreCase(playerName)) {
                    exempt = true; // LAN host bypass
                }
            } catch (Throwable ignored) {
                // no host bypass if the singleplayer owner API is unavailable
            }
        }
        return exempt;
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getPlayer() instanceof ServerPlayerEntity) {
            rm.onPlayerQuit(event.getPlayer().getUUID());
        }
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        AuthManager rm = rm();
        if (rm != null && event.getPlayer() instanceof ServerPlayerEntity) {
            rm.onRespawn(event.getPlayer().getUUID());
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // Drain terminal disconnects only after the post-teleport teleport-confirm has been read.
        ForgeBridge.tickPendingDisconnects();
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
            try {
                String lang = player.getLanguage();
                if (lang != null) {
                    rm.onLocaleUpdate(player.getUUID(), lang);
                }
                if (rm.isLocked(player.getUUID())) {
                    enforceLock(player, rm);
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
        if (player == null || !rm.isLocked(player.getUUID())) {
            return;
        }
        // Plain chat only (commands go through CommandEvent in 1.16.5); cancel the broadcast.
        event.setCanceled(true);
        String raw = event.getMessage();
        if (raw == null || !raw.startsWith("/")) {
            rm.sendLocalized(player.getUUID(), "unilogin.chat.missingSlash", "prefix", rm.prefix(player.getUUID()));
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
        if (!(src.getEntity() instanceof ServerPlayerEntity)) {
            return;
        }
        ServerPlayerEntity player = (ServerPlayerEntity) src.getEntity();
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

    private static boolean locked(Entity entity) {
        AuthManager rm = rm();
        return rm != null && entity instanceof ServerPlayerEntity
                && rm.isLocked(((ServerPlayerEntity) entity).getUUID());
    }

    private static void cancel(Event event) {
        try {
            event.setCanceled(true);
        } catch (UnsupportedOperationException ignored) {
            // event is not cancelable in this loader version
        }
    }

    private static void enforceLock(ServerPlayerEntity p, AuthManager rm) {
        boolean frozenVoid = rm.isVoidFrozen(p.getUUID());
        double[] a = rm.anchor(p.getUUID());
        if (a != null) {
            String dim = rm.anchorDimension(p.getUUID());
            String curDim = p.level.dimension().location().toString();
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
                ServerWorld target = p.getLevel();
                if (wrongDim) {
                    try {
                        ResourceLocation rl = new ResourceLocation(dim);
                        ServerWorld lvl = p.getServer() == null ? null
                                : p.getServer().getLevel(RegistryKey.create(Registry.DIMENSION_REGISTRY, rl));
                        if (lvl != null) {
                            target = lvl;
                        }
                    } catch (Throwable ignored) {
                        // malformed dimension id: keep current world anchor
                    }
                }
                try {
                    ForgeBridge.beginInternalTeleport();
                    float yaw = frozenVoid ? p.yRot : (float) a[3];
                    float pitch = frozenVoid ? p.xRot : (float) a[4];
                    p.teleportTo(target, a[0], a[1], a[2], yaw, pitch);
                } catch (Throwable ignored) {
                    // best effort; next tick retries
                } finally {
                    ForgeBridge.endInternalTeleport();
                }
            }
        }
        p.setDeltaMovement(Vector3d.ZERO);
        p.hasImpulse = false;
        p.setOnGround(true);
        p.fallDistance = 0.0F;
        p.setAirSupply(p.getMaxAirSupply());
        p.setRemainingFireTicks(0);
        try {
            p.getFoodData().setFoodLevel(20);
        } catch (Throwable ignored) {
            // food API difference: not security relevant
        }
        if (p.containerMenu != p.inventoryMenu) {
            p.closeContainer();
        }
        p.abilities.flying = false;
    }

    // ------------------------------------------------------------------ protection hooks

    /**
     * UX_STANDARD §4: when a locked player's interaction/use is cancelled server-side, send the
     * real block state (target + neighbours) back to that client so client-side prediction never
     * leaves a "ghost" hole/block. Uses the server's authoritative level state.
     */
    private static void resyncBlock(ServerPlayerEntity p, BlockPos pos) {
        if (p == null || pos == null || p.connection == null || p.level == null) {
            return;
        }
        try {
            p.connection.send(new SChangeBlockPacket(p.level, pos));
            for (net.minecraft.util.Direction d : net.minecraft.util.Direction.values()) {
                p.connection.send(new SChangeBlockPacket(p.level,
                        pos.offset(d.getStepX(), d.getStepY(), d.getStepZ())));
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    /** Re-sends the authoritative inventory/container slot contents after a cancelled action. */
    private static void resyncInventory(ServerPlayerEntity p) {
        if (p == null || p.connection == null) {
            return;
        }
        try {
            Container c = p.containerMenu;
            if (c == null) {
                return;
            }
            for (int i = 0; i < c.slots.size(); i++) {
                ItemStack stack = c.slots.get(i).getItem();
                p.connection.send(new SSetSlotPacket(c.containerId, i, stack.copy()));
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
        if (event.getEntityLiving() instanceof ServerPlayerEntity && locked(event.getEntityLiving())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onLivingHurt(LivingHurtEvent event) {
        if (event.getEntityLiving() instanceof ServerPlayerEntity && locked(event.getEntityLiving())) {
            cancel(event);
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingDamageEvent event) {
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
        LivingEntity target = event.getTarget();
        if (!(target instanceof ServerPlayerEntity) || !locked(target)) {
            return;
        }
        // Forge 1.16.5 LivingSetAttackTargetEvent is NOT @Cancelable (verified in the Forge
        // bytecode: Event.setCanceled throws UnsupportedOperationException). cancel(event) is a
        // no-op here and previously left mobs free to target locked players. The event fires
        // from MobEntity.setTarget AFTER the target field was assigned, so clear the target
        // back to null (the re-entrant event with a null target is ignored by this handler)
        // and drop the retaliation memory (lastHurtByMob / lastHurtByPlayer).
        LivingEntity mob = event.getEntityLiving();
        if (mob == null) {
            return;
        }
        try {
            if (mob instanceof MobEntity) {
                MobEntity m = (MobEntity) mob;
                if (m.getTarget() != null) {
                    m.setTarget(null);
                }
            }
        } catch (Throwable ignored) {
            // best effort; never break the mob tick event loop
        }
        try {
            mob.setLastHurtByMob(null);
        } catch (Throwable ignored) {
            // best effort
        }
        try {
            mob.setLastHurtByPlayer(null);
        } catch (Throwable ignored) {
            // best effort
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
            cancel(event);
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
        // UX_STANDARD §5.2: unilogin:void has no portal/command entry. Only UniLogin's own locked
        // isolation logic (marked by ForgeBridge.beginInternalTeleport around its teleports) may
        // put a player into the datapack dimension; every other travel into it (e.g. an operator's
        // /execute in unilogin:void run tp, portals) is refused.
        String to = event.getDimension().location().toString();
        boolean internal = ForgeBridge.isInternalTeleport();
        if (IsolationPolicy.isVoidDimension(to) && !internal) {
            cancel(event);
            return;
        }
        if (event.getEntity() instanceof ServerPlayerEntity && locked(event.getEntity())) {
            // Forge also raises this event for ServerPlayer.teleportTo across dimensions.
            // UniLogin-managed void-isolation moves must be allowed or the teleport is silently
            // cancelled; a locked player already in void may not leave it, and all other portal/
            // dimension travel stays blocked (UX_STANDARD §5.2).
            AuthManager rm = rm();
            boolean allowed = internal || (rm != null && rm.allowLockedTravel(
                    event.getEntity().getUUID(),
                    ((ServerPlayerEntity) event.getEntity()).level.dimension().location().toString(), to));
            if (!allowed) {
                cancel(event);
            }
        }
    }

    @SubscribeEvent
    public void onSleep(PlayerSleepInBedEvent event) {
        PlayerEntity player = event.getPlayer();
        if (player instanceof ServerPlayerEntity && locked(player)) {
            try {
                event.setResult(PlayerEntity.SleepResult.OTHER_PROBLEM);
            } catch (Throwable ignored) {
                // not fatal
            }
            cancel(event);
        }
    }
}
