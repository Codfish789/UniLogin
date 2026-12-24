package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.fabric.client.LoginScreen;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the Minecraft 1.19.4 / Fabric API 0.87.2 adaptation against accidental regressions when
 * code is copied between branches. These are static/reflection checks against the real Yarn
 * 1.19.4 classes on the test classpath (no Minecraft client or server is launched here):
 *
 * <ul>
 *   <li>every client/server Mixin injection target method still exists with the expected shape;</li>
 *   <li>1.19.4-specific call sites used by the port compile against real 1.19.4 APIs
 *       ({@code ServerPlayerEntity#getWorld()} returns {@code ServerWorld},
 *       {@code CommandSource#sendFeedback(Text, boolean)}, {@code new Identifier(ns, path)},
 *       {@code ClickableWidget#renderButton(MatrixStack, ...)} public,
 *       {@code LoginScreen#render(MatrixStack, ...)});</li>
 *   <li>the jar metadata targets {@code ~1.19.4} and ships the void dimension data files.</li>
 * </ul>
 *
 * Runtime behaviour (mixin application, GUI rendering, isolation) is covered by the real dedicated
 * server / raw protocol E2E recorded in {@code docs/VERIFICATION.md}.
 */
public class Fabric1194AdaptationTest {
    private static Method method(Class<?> owner, String name, Class<?>... params) {
        try {
            // MinecraftClient#doAttack / handleBlockBreaking / doItemUse are private in Yarn 1.19.4;
            // Mixin targets declared (private or public) methods, so look them up with getDeclaredMethod.
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing method " + owner.getName() + "#" + name + " for 1.19.4", e);
        }
    }

    private static Class<?> mc(String name) {
        try {
            // initialize=false: only resolve the Yarn-mapped class shape, never touch game state.
            return Class.forName(name, false, Fabric1194AdaptationTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new AssertionError("missing Minecraft 1.19.4 class " + name, e);
        }
    }

    @Test
    void clientMixinTargetsExistIn1194() throws Exception {
        Class<?> client = mc("net.minecraft.client.MinecraftClient");
        Class<?> screen = mc("net.minecraft.client.gui.screen.Screen");
        method(client, "setScreen", screen);
        method(client, "doAttack");
        method(client, "handleBlockBreaking", boolean.class);
        method(client, "doItemUse");

        Class<?> interaction = mc("net.minecraft.client.network.ClientPlayerInteractionManager");
        Class<?> pos = mc("net.minecraft.util.math.BlockPos");
        Class<?> direction = mc("net.minecraft.util.math.Direction");
        Class<?> player = mc("net.minecraft.client.network.ClientPlayerEntity");
        Class<?> playerEntity = mc("net.minecraft.entity.player.PlayerEntity");
        Class<?> hand = mc("net.minecraft.util.Hand");
        Class<?> blockHit = mc("net.minecraft.util.hit.BlockHitResult");
        Class<?> entity = mc("net.minecraft.entity.Entity");
        Class<?> entityHit = mc("net.minecraft.util.hit.EntityHitResult");

        method(interaction, "attackBlock", pos, direction);
        method(interaction, "updateBlockBreakingProgress", pos, direction);
        method(interaction, "breakBlock", pos);
        method(interaction, "interactBlock", player, hand, blockHit);
        method(interaction, "interactItem", playerEntity, hand);
        method(interaction, "attackEntity", playerEntity, entity);
        method(interaction, "interactEntity", playerEntity, entity, hand);
        method(interaction, "interactEntityAtLocation", playerEntity, entity, entityHit, hand);
    }

    @Test
    void serverMixinTargetsExistIn1194() throws Exception {
        Class<?> handler = mc("net.minecraft.server.network.ServerPlayNetworkHandler");
        String[] oneArgTargets = {
                "onDisconnected", "onPlayerMove", "onCommandExecution", "onRequestCommandCompletions",
                "onClientSettings", "onPlayerAction", "onPlayerInteractBlock", "onPlayerInteractItem",
                "onPlayerInteractEntity", "onClickSlot", "onCreativeInventoryAction",
                "onPickFromInventory", "onUpdateSelectedSlot", "onButtonClick", "onCraftRequest",
                "onUpdateSign", "onUpdateBeacon", "onRenameItem", "onSelectMerchantTrade",
                "onClientCommand", "onClientStatus", "onVehicleMove", "onPlayerInput"
        };
        // Every injection point must exist as a single-packet-argument handler on 1.19.4.
        for (String name : oneArgTargets) {
            Method found = null;
            for (Method m : handler.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 1) {
                    found = m;
                    break;
                }
            }
            assertNotNull(found, "missing ServerPlayNetworkHandler#" + name + " for 1.19.4");
        }
        Class<?> manager = mc("net.minecraft.server.PlayerManager");
        Class<?> connection = mc("net.minecraft.network.ClientConnection");
        Class<?> serverPlayer = mc("net.minecraft.server.network.ServerPlayerEntity");
        method(manager, "onPlayerConnect", connection, serverPlayer);
    }

    @Test
    void oneNineFourApiCallSitesMatchRealClasses() throws Exception {
        Class<?> serverPlayer = mc("net.minecraft.server.network.ServerPlayerEntity");
        Class<?> serverWorld = mc("net.minecraft.server.world.ServerWorld");
        assertTrue(serverWorld.isAssignableFrom(serverPlayer.getMethod("getWorld").getReturnType()),
                "1.19.4 ServerPlayerEntity#getWorld() must already return ServerWorld");

        Class<?> source = mc("net.minecraft.server.command.ServerCommandSource");
        Class<?> text = mc("net.minecraft.text.Text");
        // 1.19.4 ServerCommandSource only has sendFeedback(Text, boolean); the Supplier overload is 1.20+.
        Method feedback = source.getMethod("sendFeedback", text, boolean.class);
        assertEquals(void.class, feedback.getReturnType());

        Class<?> identifier = mc("net.minecraft.util.Identifier");
        assertNotNull(identifier.getConstructor(String.class, String.class));

        Class<?> clickable = mc("net.minecraft.client.gui.widget.ClickableWidget");
        Class<?> matrixStack = mc("net.minecraft.client.util.math.MatrixStack");
        Method renderButton = clickable.getMethod("renderButton", matrixStack, int.class, int.class, float.class);
        assertTrue(Modifier.isPublic(renderButton.getModifiers()),
                "1.19.4 ClickableWidget#renderButton is public");
        assertNotNull(LoginScreen.class.getMethod("render", matrixStack, int.class, int.class, float.class));
    }

    @Test
    void metadataAndVoidDimensionResourcesTarget1194() throws Exception {
        String modJson = resource("/fabric.mod.json");
        assertTrue(modJson.contains("\"id\": \"unilogin\""), "mod id");
        assertTrue(modJson.contains("\"minecraft\": \"~1.19.4\""), "minecraft dependency must be ~1.19.4");
        assertTrue(modJson.contains("fabric-api"), "fabric-api runtime dependency");

        String dim = resource("/data/unilogin/dimension/void.json");
        assertTrue(dim.contains("\"type\": \"unilogin:void\""), "void dimension key");
        assertTrue(dim.contains("minecraft:flat"), "void generator type");
        assertTrue(dim.contains("minecraft:the_void"), "void biome");
        String dimType = resource("/data/unilogin/dimension_type/void.json");
        assertTrue(dimType.contains("\"natural\": true"), "void dimension type loaded");

        java.lang.reflect.Field serverChannel = UniLoginServer.class.getDeclaredField("CHANNEL");
        serverChannel.setAccessible(true);
        assertTrue(String.valueOf(serverChannel.get(null)).equals("unilogin:auth"), "server channel");
        Class<?> clientState = mc("io.github.codfish789.unilogin.fabric.client.ClientAuthState");
        java.lang.reflect.Field clientChannel = clientState.getDeclaredField("CHANNEL");
        clientChannel.setAccessible(true);
        assertTrue(String.valueOf(clientChannel.get(null)).equals("unilogin:auth"), "client channel");
    }

    private static String resource(String path) throws Exception {
        try (InputStream in = Fabric1194AdaptationTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
