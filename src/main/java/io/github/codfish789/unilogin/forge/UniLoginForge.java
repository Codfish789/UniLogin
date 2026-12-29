package io.github.codfish789.unilogin.forge;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Forge 26.4.1 common entrypoint. Wires lifecycle, networking, commands, chat and interaction
 * hooks to the shared {@link UniLoginServer} runtime. EventBus 7 (Forge 26.x) uses static
 * {@code Event.BUS.addListener(...)}; cancellable buses take a {@code Predicate} returning
 * {@code true} to cancel. No {@code setCanceled} call exists anywhere in this class.
 */
@Mod(UniLoginForge.MOD_ID)
public final class UniLoginForge {
    public static final String MOD_ID = "unilogin";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static volatile UniLoginServer server;

    public UniLoginForge() {
        LOGGER.info("[UniLogin] Forge 26.4.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
        ForgeNetwork.register();
        final UniLoginServer s = new UniLoginServer();
        server = s;

        ServerStartingEvent.BUS.addListener(e -> s.onServerStarting(e.getServer()));
        ServerStartedEvent.BUS.addListener(e -> {
            s.onServerStarted();
            LOGGER.info("[UniLogin] chunk batch flow reset path: {}",
                    io.github.codfish789.unilogin.core.isolation.ChunkBatchFlowReset.fieldsAccessible()
                            ? "reflection (exact Fabric fields)" : "public-ack fallback");
        });
        ServerStoppingEvent.BUS.addListener(e -> s.onServerStopping());
        ServerStoppedEvent.BUS.addListener(e -> { s.onServerStopped(); server = null; });

        PlayerEvent.PlayerLoggedInEvent.BUS.addListener(e -> {
            if (e.getEntity() instanceof ServerPlayer sp) {
                s.onJoin(sp);
            }
        });
        PlayerEvent.PlayerLoggedOutEvent.BUS.addListener(e -> {
            if (e.getEntity() instanceof ServerPlayer sp) {
                // task-169: PlayerLoggedOutEvent may fire off the server thread (kick/timeout);
                // restoreFromVoid mutates world/gamemode, so defer onDisconnect to the server thread.
                try {
                    net.minecraft.server.MinecraftServer ms =
                            sp.level() == null ? null : sp.level().getServer();
                    if (ms != null && !ms.isSameThread()) {
                        try {
                            ms.execute(() -> s.onDisconnect(sp));
                        } catch (Throwable ignored) {
                            // server stopping: vanilla cleanup/reconnect rescue cover the playerdata
                        }
                        return;
                    }
                } catch (Throwable ignored) {
                    // thread check unavailable: preserve the historical direct call
                }
                s.onDisconnect(sp);
            }
        });
        TickEvent.ServerTickEvent.Post.BUS.addListener(e -> s.onTick(e.server()));

        // Chat: cancellable predicate returns true to cancel before broadcast; signed message is
        // never modified (no chat-validation kick).
        ServerChatEvent.BUS.addListener(e -> !s.onChatMessage(e.getPlayer(), e.getRawText()));

        // Damage immunity for locked players (pre-knockback/armor durability via LivingAttackEvent).
        LivingAttackEvent.BUS.addListener(e -> !ProtectionManager.allowDamage(e.getEntity()));

        // Target clearing: LivingChangeTargetEvent is cancellable in Forge 26.4.1 (both
        // BEHAVIOR_TARGET and MOB_TARGET use the same bus); never call setCanceled (EventBus 7
        // uses predicate return true), and additionally setNewTarget(null).
        LivingChangeTargetEvent.BUS.addListener(e -> {
            LivingEntity target = e.getNewTarget();
            if (!ProtectionManager.allowMobTarget(target)) {
                e.setNewTarget(null);
                return true;
            }
            return false;
        });

        // Interaction guards (event layer; packet mixin + tick enforcement are defence in depth).
        // Only cancellable subclasses return true; RightClickEmpty/LeftClickEmpty are NOT
        // cancellable (plain EventBus) and are handled as observers that only resync inventory.
        PlayerInteractEvent.RightClickBlock.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getEntity());
            if (sp == null) {
                return false;
            }
            s.resyncBlock(sp, e.getPos());
            s.resyncBlock(sp, e.getPos().relative(e.getFace()));
            s.resyncInventory(sp);
            return true;
        });
        PlayerInteractEvent.LeftClickBlock.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getEntity());
            if (sp == null) {
                return false;
            }
            s.resyncBlock(sp, e.getPos());
            s.resyncInventory(sp);
            return true;
        });
        PlayerInteractEvent.RightClickItem.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getEntity());
            if (sp == null) {
                return false;
            }
            s.resyncInventory(sp);
            return true;
        });
        PlayerInteractEvent.RightClickEmpty.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getEntity());
            if (sp != null) {
                s.resyncInventory(sp);
            }
        });
        PlayerInteractEvent.LeftClickEmpty.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getEntity());
            if (sp != null) {
                s.resyncInventory(sp);
            }
        });
        AttackEntityEvent.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getEntity());
            if (sp == null) {
                return false;
            }
            s.resyncInventory(sp);
            return true;
        });
        BlockEvent.BreakEvent.BUS.addListener(e -> {
            ServerPlayer sp = lockedPlayer(e.getPlayer());
            if (sp == null) {
                return false;
            }
            s.resyncBlock(sp, e.getPos());
            return true;
        });

        RegisterCommandsEvent.BUS.addListener(e -> ForgeCommands.register(e.getDispatcher()));

        // Client bootstrap is loaded only on the physical client (reflection avoids any
        // client-class constant in this common entrypoint; dedicated servers never resolve it).
        try {
            Object dist = Class.forName("net.minecraftforge.fml.loading.FMLEnvironment")
                    .getField("dist").get(null);
            if (dist != null && "CLIENT".equals(dist.toString())) {
                Class.forName("io.github.codfish789.unilogin.forge.client.UniLoginForgeClient")
                        .getMethod("init").invoke(null);
            }
        } catch (Throwable t) {
            LOGGER.debug("[UniLogin] client bootstrap not loaded ({})", t.getClass().getSimpleName());
        }

        LOGGER.info("[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)");
    }

    private static ServerPlayer lockedPlayer(Player player) {
        if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
            return sp;
        }
        return null;
    }
}
