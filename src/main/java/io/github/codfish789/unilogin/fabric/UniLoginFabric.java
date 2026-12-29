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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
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
        LOGGER.info("[UniLogin] Fabric 26.4.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
        // 1.21.x custom payloads must be registered on both ends before receivers/sends are used.
        UniLoginPayload.registerPayloadTypes();
        UniLoginServer server = new UniLoginServer();

        ServerLifecycleEvents.SERVER_STARTING.register(server::onServerStarting);
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server.onServerStarted();
            LOGGER.info("[UniLogin] chunk batch flow reset path: {}",
                    io.github.codfish789.unilogin.core.isolation.ChunkBatchFlowReset.fieldsAccessible()
                            ? "reflection (exact Fabric fields)" : "public-ack fallback");
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> server.onServerStopping());
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> server.onServerStopped());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            UniLoginServer cur = UniLoginServer.peek();
            if (cur != null) {
                cur.onJoin(handler.player);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
            UniLoginServer cur = UniLoginServer.peek();
            if (cur != null) {
                cur.onDisconnect(handler.player);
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
            return cur == null || cur.onChatMessage(sender, message.signedContent());
        });

        // Damage immunity for locked players (all sources).
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> ProtectionManager.allowDamage(entity));

        // Interaction guards (event layer; packet-level mixin + tick enforcement provide defence in depth).
        // task-36: when a locked interaction reaches this layer, also resync the affected block/inventory
        // to correct any client-side prediction (ghost holes / predicted placement/item changes).
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncBlock(sp, hitResult.getBlockPos());
                    cur.resyncBlock(sp, hitResult.getBlockPos().relative(hitResult.getDirection()));
                    cur.resyncInventory(sp);
                }
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            if (world.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncBlock(sp, pos);
                    cur.resyncInventory(sp);
                }
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClientSide()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world.isClientSide()) {
                return true;
            }
            if (player instanceof ServerPlayer sp && ProtectionManager.isLocked(sp)) {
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

        // Raw custom payload channel `unilogin:auth` via 26.4.1 CustomPayload/PacketCodec:
        // payload body = wire =
        // [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields).
        // The 26.4.1 payload codec writes/reads exactly those bytes; no extra wrapper exists.
        ServerPlayNetworking.registerGlobalReceiver(UniLoginPayload.ID, (payload, context) -> {
            ServerPlayer player = context.player();
            UUID playerId = player.getUUID();
            byte[] data = payload.oversized() ? new byte[0] : payload.data();
            boolean oversized = payload.oversized();
            MinecraftServer ms = player.level().getServer();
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
