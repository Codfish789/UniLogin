package io.github.codfish789.unilogin.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v1.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.TypedActionResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.UUID;

/**
 * Fabric common entrypoint for Minecraft 1.16.5. Wires lifecycle, networking, commands, chat and
 * interaction hooks to the {@link UniLoginServer} runtime. Client-only GUI code lives exclusively
 * behind the client entrypoint; nothing referenced here loads client classes on a dedicated server.
 */
public final class UniLoginFabric implements ModInitializer {
    public static final String MOD_ID = "unilogin";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        io.github.codfish789.unilogin.core.logging.LogRedactionFilter.install();
        LOGGER.info("[UniLogin] Fabric 1.16.5 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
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

        // Interaction guards (event layer; packet-level mixin + tick enforcement provide defence in depth).
        // When a locked interaction reaches this layer, also resync the affected block/inventory to
        // correct any client-side prediction (ghost holes / predicted placement / item changes).
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient()) {
                return ActionResult.PASS;
            }
            ServerPlayerEntity sp = player instanceof ServerPlayerEntity ? (ServerPlayerEntity) player : null;
            if (sp != null && ProtectionManager.isLocked(sp)) {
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
            ServerPlayerEntity sp = player instanceof ServerPlayerEntity ? (ServerPlayerEntity) player : null;
            if (sp != null && ProtectionManager.isLocked(sp)) {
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
            ServerPlayerEntity sp = player instanceof ServerPlayerEntity ? (ServerPlayerEntity) player : null;
            if (sp != null && ProtectionManager.isLocked(sp)) {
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
            ServerPlayerEntity sp = player instanceof ServerPlayerEntity ? (ServerPlayerEntity) player : null;
            if (sp != null && ProtectionManager.isLocked(sp)) {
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
                return new TypedActionResult<ItemStack>(ActionResult.PASS, stack);
            }
            ServerPlayerEntity sp = player instanceof ServerPlayerEntity ? (ServerPlayerEntity) player : null;
            if (sp != null && ProtectionManager.isLocked(sp)) {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncInventory(sp);
                }
                return new TypedActionResult<ItemStack>(ActionResult.FAIL, stack);
            }
            return new TypedActionResult<ItemStack>(ActionResult.PASS, stack);
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
            if (world.isClient()) {
                return true;
            }
            ServerPlayerEntity sp = player instanceof ServerPlayerEntity ? (ServerPlayerEntity) player : null;
            if (sp != null && ProtectionManager.isLocked(sp)) {
                // Authoritative cancel + correction: the block is not broken server-side and the
                // player's client receives the real block state back.
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.resyncBlock(sp, pos);
                }
                return false;
            }
            return true;
        });

        // 1.16.5 Fabric API command callback: (dispatcher, dedicated).
        CommandRegistrationCallback.EVENT.register((dispatcher, dedicated) -> FabricCommands.register(dispatcher));

        // Raw CustomPayload channel: wire = [discriminator u8 = messageType] || appFrame.
        ServerPlayNetworking.registerGlobalReceiver(UniLoginServer.CHANNEL, (minecraftServer, player, handler, buf, responseSender) -> {
            int n = buf.readableBytes();
            boolean oversized = n > 4096;
            byte[] data;
            if (oversized) {
                data = new byte[0];
            } else {
                data = new byte[n];
                buf.readBytes(data);
            }
            UUID playerId = player.getUuid();
            minecraftServer.execute(() -> {
                UniLoginServer cur = UniLoginServer.peek();
                if (cur != null) {
                    cur.handleInbound(playerId, data, oversized);
                }
            });
        });

        LOGGER.info("[UniLogin] hooks registered (network channel unilogin:auth, commands, protection, lifecycle)");
    }
}