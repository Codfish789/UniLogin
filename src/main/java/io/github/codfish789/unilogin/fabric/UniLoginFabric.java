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
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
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
        LOGGER.info("[UniLogin] Fabric 1.21.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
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

        // 1.20.1 chat signing: cancel before broadcast via the official Fabric event; never modify
        // the signed message (no chat-validation kick, no fabricated signatures).
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            UniLoginServer cur = UniLoginServer.peek();
            return cur == null || cur.onChatMessage(sender, message.getContent().getString());
        });

        // Damage immunity for locked players (all sources).
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> ProtectionManager.allowDamage(entity));

        // Interaction guards (event layer; packet-level mixin + tick enforcement provide defence in depth).
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            return player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp) ? ActionResult.FAIL : ActionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            return player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp) ? ActionResult.FAIL : ActionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            return player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp) ? ActionResult.FAIL : ActionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            return player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp) ? ActionResult.FAIL : ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (world.isClient()) {
                return new TypedActionResult<>(ActionResult.PASS, stack);
            }
            if (player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)) {
                return new TypedActionResult<>(ActionResult.FAIL, stack);
            }
            return new TypedActionResult<>(ActionResult.PASS, stack);
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world.isClient()) {
                return true;
            }
            return !(player instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp));
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> FabricCommands.register(dispatcher));

        // Raw CustomPayload channel `unilogin:auth`: payload body = wire =
        // [discriminator u8 = messageType] || appFrame("ULGN" | 0x0001 | messageType | fields).
        // Fabric's 1.21.1 payload codec writes/reads exactly those bytes; no extra wrapper exists.
        PayloadTypeRegistry.playC2S().register(UniLoginPayload.ID, UniLoginPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(UniLoginPayload.ID, UniLoginPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(UniLoginPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            UUID playerId = player.getUuid();
            byte[] data = payload.oversized() ? new byte[0] : payload.data();
            boolean oversized = payload.oversized();
            context.server().execute(() -> {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.handleInbound(playerId, data, oversized);
                }
            });
        });

        LOGGER.info("[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)");
    }
}
