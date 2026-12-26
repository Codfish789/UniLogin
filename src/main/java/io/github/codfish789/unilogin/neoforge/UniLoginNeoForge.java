package io.github.codfish789.unilogin.neoforge;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * NeoForge 26.4.1 common entrypoint. Wires lifecycle, networking (payload registrar), commands,
 * chat and protection events to the shared {@link UniLoginServer} runtime.
 *
 * <p>NeoForge 26.4.1 uses NeoForge Bus 8: {@code @SubscribeEvent} methods registered on
 * {@code NeoForge.EVENT_BUS} and the mod event bus for payload registration. Cancellation uses
 * the classic {@code ICancellableEvent.setCanceled(true)} (verified per event class). Events that
 * are NOT cancellable (RightClickEmpty / LeftClickEmpty, CanPlayerSleepEvent) are handled as
 * observers only: resync / {@code setProblem(OTHER_PROBLEM)} — never setCanceled.</p>
 */
@Mod(UniLoginNeoForge.MOD_ID)
public final class UniLoginNeoForge {
    public static final String MOD_ID = "unilogin";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private final UniLoginServer server;

    public UniLoginNeoForge(IEventBus modEventBus) {
        LOGGER.info("[UniLogin] NeoForge 26.4.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
        modEventBus.addListener(NeoForgeNetwork::onRegisterPayloads);
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            // task-185: 26.4.1 ClientNetworkRegistry.setup() additionally requires CLIENTBOUND
            // handlers in NetworkRegistry.CLIENTBOUND_HANDLERS, populated only by this client-only
            // event. Guarded so a dedicated server never loads the client event class.
            modEventBus.addListener(NeoForgeNetwork::onRegisterClientPayloads);
        }
        server = new UniLoginServer();
        NeoForge.EVENT_BUS.register(this);
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            try {
                Class.forName("io.github.codfish789.unilogin.neoforge.client.UniLoginNeoForgeClient")
                        .getMethod("init").invoke(null);
            } catch (Throwable t) {
                LOGGER.debug("[UniLogin] client bootstrap not loaded ({})", t.getClass().getSimpleName());
            }
        }
        LOGGER.info("[UniLogin] hooks registered (payload unilogin:auth, commands, protection, lifecycle)");
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent e) {
        server.onServerStarting(e.getServer());
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent e) {
        server.onServerStarted();
        LOGGER.info("[UniLogin] chunk batch flow reset path: {}",
                io.github.codfish789.unilogin.core.isolation.ChunkBatchFlowReset.fieldsAccessible()
                        ? "reflection (exact Fabric fields)" : "public-ack fallback");
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent e) {
        server.onServerStopping();
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent e) {
        server.onServerStopped();
    }

    @SubscribeEvent
    public void onJoin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            server.onJoin(sp);
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            // task-169: PlayerLoggedOutEvent may fire off the server thread (kick/timeout);
            // restoreFromVoid mutates world/gamemode, so defer onDisconnect to the server thread.
            try {
                net.minecraft.server.MinecraftServer ms =
                        sp.level() == null ? null : sp.level().getServer();
                if (ms != null && !ms.isSameThread()) {
                    try {
                        ms.execute(() -> server.onDisconnect(sp));
                    } catch (Throwable ignored) {
                        // server stopping: vanilla cleanup/reconnect rescue cover the playerdata
                    }
                    return;
                }
            } catch (Throwable ignored) {
                // thread check unavailable: preserve the historical direct call
            }
            server.onDisconnect(sp);
        }
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post e) {
        server.onTick(e.getServer());
    }

    @SubscribeEvent
    public void onChat(ServerChatEvent e) {
        if (!server.onChatMessage(e.getPlayer(), e.getRawText())) {
            e.setCanceled(true);
        }
    }

    /** Locked players are immune to all damage sources (cancellable NeoForge event). */
    @SubscribeEvent
    public void onIncomingDamage(LivingIncomingDamageEvent e) {
        if (!ProtectionManager.allowDamage(e.getEntity())) {
            e.setCanceled(true);
        }
    }

    /**
     * NeoForge 26.4.1 LivingChangeTargetEvent implements ICancellableEvent (both MOB_TARGET and
     * BEHAVIOR_TARGET use this same event; target type is reported by getTargetType). We both
     * clear the new target and cancel. Existing targets are swept by clearLockedTargets.
     */
    @SubscribeEvent
    public void onChangeTarget(LivingChangeTargetEvent e) {
        LivingEntity target = e.getNewAboutToBeSetTarget();
        if (target instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
            e.setNewAboutToBeSetTarget(null);
            e.setCanceled(true);
            return;
        }
        // Some target paths (behavior target/mob target) can be set without firing the event;
        // the tick sweep in ProtectionManager.clearLockedTargets covers those.
    }

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp == null) {
            return;
        }
        server.resyncBlock(sp, e.getPos());
        server.resyncBlock(sp, e.getPos().relative(e.getFace()));
        server.resyncInventory(sp);
        e.setCanceled(true);
    }

    @SubscribeEvent
    public void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp == null) {
            return;
        }
        server.resyncBlock(sp, e.getPos());
        server.resyncInventory(sp);
        e.setCanceled(true);
    }

    @SubscribeEvent
    public void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp == null) {
            return;
        }
        server.resyncInventory(sp);
        e.setCanceled(true);
    }

    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp != null) {
            server.resyncInventory(sp);
            e.setCanceled(true);
        }
    }

    // RightClickEmpty / LeftClickEmpty are NOT cancellable in NeoForge 26.4.1 (no ICancellableEvent):
    // observe only and resync inventory; never call setCanceled on them.
    @SubscribeEvent
    public void onRightClickEmpty(PlayerInteractEvent.RightClickEmpty e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp != null) {
            server.resyncInventory(sp);
        }
    }

    @SubscribeEvent
    public void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp != null) {
            server.resyncInventory(sp);
        }
    }

    @SubscribeEvent
    public void onAttackEntity(AttackEntityEvent e) {
        ServerPlayer sp = lockedPlayer(e.getEntity());
        if (sp != null) {
            server.resyncInventory(sp);
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BreakBlockEvent e) {
        ServerPlayer sp = lockedPlayer(e.getPlayer());
        if (sp != null) {
            server.resyncBlock(sp, e.getPos());
            e.setCanceled(true);
        }
    }

    /** CanPlayerSleepEvent is NOT cancellable (NeoForge 26.4.1): set a non-OK problem instead. */
    @SubscribeEvent
    public void onSleep(CanPlayerSleepEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
            e.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
        }
    }

    /** PlayerContainerEvent.Open is not cancellable: close any non-inventory container at once. */
    @SubscribeEvent
    public void onContainerOpen(PlayerContainerEvent.Open e) {
        if (e.getEntity() instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)
                && e.getContainer() != sp.inventoryMenu) {
            try {
                sp.closeContainer();
            } catch (Throwable ignored) {
                // tick enforcement will retry
            }
        }
    }

    @SubscribeEvent
    public void onSetSpawn(PlayerSetSpawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent e) {
        NeoForgeCommands.register(e.getDispatcher());
    }

    private static ServerPlayer lockedPlayer(Player player) {
        if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
            return sp;
        }
        return null;
    }
}
