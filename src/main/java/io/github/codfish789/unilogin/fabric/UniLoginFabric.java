package io.github.codfish789.unilogin.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.TypedActionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * Fabric common entrypoint. Wires lifecycle, networking, commands, chat and interaction hooks to
 * the {@link UniLoginServer} runtime. Client-only GUI code lives exclusively behind the client
 * entrypoint; nothing referenced here loads client classes on a dedicated server.
 */
public final class UniLoginFabric implements ModInitializer {
    public static final String MOD_ID = "unilogin";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        io.github.codfish789.unilogin.core.logging.LogRedactionFilter.install();
        LOGGER.info("[UniLogin] Fabric 1.20.4 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
        UniLoginServer server = new UniLoginServer();

        ServerLifecycleEvents.SERVER_STARTING.register(server::onServerStarting);
        ServerLifecycleEvents.SERVER_STARTED.register(s -> server.onServerStarted());
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> server.onServerStopping());
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> server.onServerStopped());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            UniLoginServer cur = UniLoginServer.peek();
            if (cur != null) {
                cur.onJoin(handler.player);
            }
        });
        // task-89: Fabric fires DISCONNECT from the Netty event loop on abrupt client drops; the
        // handler mutates server world/session state (void restore, session close), so marshal it
        // onto the server thread (the vanilla onDisconnected HEAD hook runs on the server thread
        // too and provides the pre-removal restore).
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
            UniLoginServer cur = UniLoginServer.peek();
            if (cur == null) {
                return;
            }
            Runnable task = () -> {
                UniLoginServer again = UniLoginServer.peek();
                if (again != null) {
                    again.onDisconnect(handler.player);
                }
            };
            if (s != null && !s.isOnThread()) {
                s.execute(task);
            } else {
                task.run();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(ms -> {
            UniLoginServer cur = UniLoginServer.peek();
            if (cur != null) {
                cur.onTick(ms);
            }
        });

        // 1.20.4 chat signing: cancel before broadcast via the official Fabric event; never modify
        // the signed message (no chat-validation kick, no fabricated signatures).
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            UniLoginServer cur = UniLoginServer.peek();
            return cur == null || cur.onChatMessage(sender, message.getContent().getString());
        });

        // Damage immunity for locked players (all sources).
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> ProtectionManager.allowDamage(entity));

        // Interaction guards (event layer; packet-level mixin + tick enforcement provide defence in depth).
        // task-36: when a locked interaction reaches this layer, also resync the affected block/inventory
        // to correct any client-side prediction (ghost holes / predicted placement/item changes).
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncBlock(sp, hitResult.getBlockPos());
                    cur.resyncBlock(sp, hitResult.getBlockPos().offset(hitResult.getSide()));
                    cur.resyncInventory(sp);
                }
                return ActionResult.FAIL;
            }
            return ActionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncBlock(sp, pos);
                    cur.resyncInventory(sp);
                }
                return ActionResult.FAIL;
            }
            return ActionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return ActionResult.FAIL;
            }
            return ActionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return ActionResult.FAIL;
            }
            return ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (world.isClient()) {
                return new TypedActionResult<>(ActionResult.PASS, stack);
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return new TypedActionResult<>(ActionResult.FAIL, stack);
            }
            return new TypedActionResult<>(ActionResult.PASS, stack);
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world.isClient()) {
                return true;
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                // Authoritative cancel + correction: the block is not broken server-side and the
                // player's client receives the real block state back (defence in depth if a break
                // attempt reaches this layer outside the packet guard).
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncBlock(sp, pos);
                }
                return false;
            }
            return true;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> FabricCommands.register(dispatcher));

        // Raw custom payload channel `unilogin:auth` via 1.20.4 FabricPacket/PacketType:
        // payload body = wire =
        // [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields).
        // The 1.20.4 payload codec writes/reads exactly those bytes; no extra wrapper exists.
        ServerPlayNetworking.registerGlobalReceiver(UniLoginPayload.TYPE, (payload, player, responseSender) -> {
            UUID playerId = player.getUuid();
            byte[] data = payload.oversized() ? new byte[0] : payload.data();
            boolean oversized = payload.oversized();
            MinecraftServer ms = player.getServer();
            Runnable task = () -> {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.handleInbound(playerId, data, oversized);
                }
            };
            if (ms != null) {
                ms.execute(task);
            } else {
                task.run();
            }
        });

        LOGGER.info("[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)");
    }
}
