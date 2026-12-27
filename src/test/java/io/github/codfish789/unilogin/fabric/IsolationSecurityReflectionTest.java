package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.MessageType;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ServerLoginNetworkHandler;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.LiteralText;
import net.minecraft.text.TranslatableText;
import net.minecraft.util.Util;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * task-76/82/91 reflection acceptance against the real 1.16.5 Yarn classes:
 * <ul>
 *   <li>every C2S Play handler in {@code ServerPlayNetworkHandler} is either in the minimal
 *       allow-list or covered by a HEAD guard in {@code ServerPlayNetworkHandlerMixin} (the mixin
 *       source is checked for the exact handler method name); {@code onSpectatorTeleport} included;</li>
 *   <li>every name in the S2C security policy sets is a real 1.16.5 packet class and the runtime
 *       class-literal filter mirrors the policy counts;</li>
 *   <li>other-player chat / join-leave / death GameMessages are hidden while UniLogin's own
 *       NIL-sender LiteralText messages pass;</li>
 *   <li>1.16.5 client/server API targets used by the retrofit exist (openScreen, tickMovement,
 *       Input.tick(boolean), acceptPlayer, onPlayerConnect, client language field, ...).</li>
 * </ul>
 */
class IsolationSecurityReflectionTest {

    private static final String S2C_PKG = "net.minecraft.network.packet.s2c.play.";

    @Test
    void everyC2SHandlerIsAllowListedOrGuardedInMixin() throws Exception {
        Map<String, String> handlers = new LinkedHashMap<String, String>(); // handler method -> packet simple name
        for (Method m : ServerPlayNetworkHandler.class.getDeclaredMethods()) {
            if (!m.getName().startsWith("on") || m.getParameterCount() != 1) {
                continue;
            }
            Class<?> p = m.getParameterTypes()[0];
            if (!Packet.class.isAssignableFrom(p) || !p.getName().startsWith("net.minecraft.network.packet.c2s.play.")) {
                continue;
            }
            handlers.put(m.getName(), p.getSimpleName());
        }
        assertEquals(45, handlers.size(), "1.16.5 C2S Play handlers observed by reflection: " + handlers.keySet());
        Set<String> seenPackets = new LinkedHashSet<String>(handlers.values());
        assertEquals(45, seenPackets.size(), "every handler has a distinct 1.16.5 C2S packet class");

        Set<String> allow = IsolationSecurityPolicy.LOCKED_C2S_ALLOW;
        Set<String> deny = IsolationSecurityPolicy.LOCKED_C2S_DENY;
        String mixin = new String(Files.readAllBytes(io.github.codfish789.unilogin.core.util.J8.path(
                "src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerPlayNetworkHandlerMixin.java")),
                StandardCharsets.UTF_8);

        for (Map.Entry<String, String> e : handlers.entrySet()) {
            String handler = e.getKey();
            String packet = e.getValue();
            boolean allowed = allow.contains(packet);
            boolean denied = deny.contains(packet);
            assertTrue(allowed || denied, "handler " + handler + " packet " + packet + " must be allow-listed or denied");
            assertFalse(allowed && denied, "packet must not be both allowed and denied: " + packet);
            if (!allowed) {
                assertTrue(mixin.contains("@Inject(method = \"" + handler + "\""),
                        "deny guard missing in ServerPlayNetworkHandlerMixin for " + handler + " (" + packet + ")");
            }
        }
        for (String n : allow) {
            assertTrue(seenPackets.contains(n), "allow-list names a real 1.16.5 C2S handler packet: " + n);
        }
        for (String n : deny) {
            assertTrue(seenPackets.contains(n), "deny-list names a real 1.16.5 C2S handler packet: " + n);
        }
        // P0: spectator teleport to an online entity is a real 1.16.5 handler and is explicitly denied.
        assertTrue(handlers.containsValue("SpectatorTeleportC2SPacket"));
        assertTrue(deny.contains("SpectatorTeleportC2SPacket"));
        assertTrue(mixin.contains("@Inject(method = \"onSpectatorTeleport\""));
        // shared chat/command handler and look-only movement guard are present
        assertTrue(mixin.contains("@Inject(method = \"onGameMessage\""));
        assertTrue(mixin.contains("@Inject(method = \"onPlayerMove\""));
        assertTrue(mixin.contains("PlayerMoveC2SPacket.LookOnly"));
        // auth channel is handled by the Fabric receiver, not by a vanilla handler guard
        String entry = new String(Files.readAllBytes(io.github.codfish789.unilogin.core.util.J8.path(
                "src/main/java/io/github/codfish789/unilogin/fabric/UniLoginFabric.java")), StandardCharsets.UTF_8);
        assertTrue(entry.contains("ServerPlayNetworking.registerGlobalReceiver"));
    }

    @Test
    void policyNamesAreReal1165PacketsAndRuntimeFilterMirrorsThem() throws Exception {
        for (String n : IsolationSecurityPolicy.PRE_VOID_S2C_DROP) {
            assertNotNull(Class.forName(S2C_PKG + n), "pre-void drop names a real 1.16.5 S2C packet: " + n);
        }
        for (String n : IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP) {
            assertNotNull(Class.forName(S2C_PKG + n), "info drop names a real 1.16.5 S2C packet: " + n);
        }
        for (String n : IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            assertNotNull(Class.forName("net.minecraft.network.packet.c2s.play." + n), "real C2S deny class: " + n);
        }
        for (String n : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertNotNull(Class.forName("net.minecraft.network.packet.c2s.play." + n), "real C2S allow class: " + n);
        }
        assertEquals(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size(), LockedPacketFilter.preVoidDropClassCount(),
                "runtime pre-void class-literal set mirrors the policy set");
        assertEquals(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size(), LockedPacketFilter.lockedInfoDropClassCount(),
                "runtime locked-info class-literal set mirrors the policy set");
        assertEquals(46, LockedPacketFilter.preVoidDropClassCount());
        assertEquals(8, LockedPacketFilter.lockedInfoDropClassCount());
    }

    @Test
    void hiddenOtherPlayerMessagesButOwnUniLoginMessagesPass() {
        UUID nil = Util.NIL_UUID;
        UUID other = UUID.randomUUID();
        // UniLogin's own guide/confirmation/kick messages: LiteralText from sendMessage -> NIL sender
        assertFalse(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new LiteralText("[UniLogin] Not registered."), MessageType.CHAT, nil)));
        assertFalse(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new LiteralText("[UniLogin] Login successful. Welcome back!"), MessageType.CHAT, nil)));
        // other player's chat (either explicit speaker sender UUID or translatable chat broadcast)
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new LiteralText("Alice"), MessageType.CHAT, other)));
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("chat.type.text", "Alice", "hi"), MessageType.CHAT, nil)));
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("chat.type.announcement", "[Server]", "hi"), MessageType.SYSTEM, nil)));
        // join/leave and death messages
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("multiplayer.player.joined", "Alice"), MessageType.CHAT, nil)));
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("multiplayer.player.left", "Alice"), MessageType.CHAT, nil)));
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("death.attack.generic", "Alice"), MessageType.CHAT, other)));
        // own private message display key is hidden too; unrelated system messages without player info pass
        assertTrue(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("commands.message.display.incoming", "Alice", "hi"), MessageType.CHAT, nil)));
        assertFalse(LockedPacketFilter.isHiddenOtherPlayerMessage(
                new GameMessageS2CPacket(new TranslatableText("multiplayer.player.list.narration", 1, 1), MessageType.SYSTEM, nil)));
        assertFalse(LockedPacketFilter.isHiddenOtherPlayerMessage(null));
    }

    @Test
    void onePointSixFiveRetrofitApiTargetsExist() throws Exception {
        // client freeze mixin targets (Yarn 1.16.5)
        Method tickMovement = ClientPlayerEntity.class.getDeclaredMethod("tickMovement");
        assertNotNull(tickMovement);
        assertNotNull(Input.class.getMethod("tick", boolean.class), "Input.tick(boolean) is the AFTER injection target");
        assertNotNull(Input.class.getField("movementForward"));
        assertNotNull(Input.class.getField("jumping"));
        assertNotNull(Input.class.getField("sneaking"));
        // MinecraftClient.openScreen(Screen) (not 1.20.1 setScreen)
        assertNotNull(MinecraftClient.class.getMethod("openScreen", Screen.class));
        // 1.16.5 MinecraftClient.doAttack()/doItemUse()/handleBlockBreaking(boolean) are void
        // (1.20.1 doAttack returned boolean), so client Mixins must use CallbackInfo, not
        // CallbackInfoReturnable<Boolean> (real-client startup crash fix).
        assertEquals(void.class, MinecraftClient.class.getDeclaredMethod("doAttack").getReturnType());
        assertEquals(void.class, MinecraftClient.class.getDeclaredMethod("doItemUse").getReturnType());
        assertEquals(void.class,
                MinecraftClient.class.getDeclaredMethod("handleBlockBreaking", boolean.class).getReturnType());
        Method attackBlock = ClientPlayerInteractionManager.class.getMethod("attackBlock",
                net.minecraft.util.math.BlockPos.class, net.minecraft.util.math.Direction.class);
        assertNotNull(attackBlock);
        // 1.16.5 interactBlock/interactItem take a World parameter (1.20.1 does not); the
        // interaction-lock mixin's @Inject signatures must include it or the real client crashes
        // while loading this class on GameJoin.
        assertNotNull(ClientPlayerInteractionManager.class.getMethod("interactBlock",
                net.minecraft.client.network.ClientPlayerEntity.class,
                net.minecraft.client.world.ClientWorld.class,
                net.minecraft.util.Hand.class,
                net.minecraft.util.hit.BlockHitResult.class));
        assertNotNull(ClientPlayerInteractionManager.class.getMethod("interactItem",
                net.minecraft.entity.player.PlayerEntity.class,
                net.minecraft.world.World.class,
                net.minecraft.util.Hand.class));
        // server login pre-check target + PlayerManager guard target
        assertNotNull(ServerLoginNetworkHandler.class.getDeclaredMethod("acceptPlayer"));
        assertNotNull(ServerLoginNetworkHandler.class.getDeclaredField("profile"));
        assertNotNull(ServerLoginNetworkHandler.class.getDeclaredField("connection"));
        assertNotNull(PlayerManager.class.getMethod("onPlayerConnect", ClientConnection.class, ServerPlayerEntity.class));
        // late-locale source: client settings language field (read by the accessor mixin)
        Field lang = ClientSettingsC2SPacket.class.getDeclaredField("language");
        assertTrue(Modifier.isPrivate(lang.getModifiers()));
        // scoreboard / bossbar / player list API used by the meta resync and relock cleanup
        assertNotNull(net.minecraft.scoreboard.ServerScoreboard.class.getMethod("createChangePackets",
                net.minecraft.scoreboard.ScoreboardObjective.class));
        assertNotNull(net.minecraft.scoreboard.ServerScoreboard.class.getMethod("getObjectiveForSlot", int.class));
        assertNotNull(net.minecraft.entity.boss.BossBarManager.class.getMethod("getAll"));
        assertNotNull(net.minecraft.entity.boss.CommandBossBar.class.getMethod("getPlayers"));
        assertNotNull(net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.class.getMethod("getEntries"));
        assertNotNull(net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.class.getMethod("getAction"));
        // dedicated-server stripped getters: accessors target fields that exist in the server jar
        assertNotNull(net.minecraft.network.packet.s2c.play.GameMessageS2CPacket.class.getDeclaredField("message"));
        assertNotNull(net.minecraft.network.packet.s2c.play.GameMessageS2CPacket.class.getDeclaredField("location"));
        assertNotNull(net.minecraft.network.packet.s2c.play.GameMessageS2CPacket.class.getDeclaredField("sender"));
        assertNotNull(net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.class.getDeclaredField("action"));
        assertNotNull(net.minecraft.network.packet.s2c.play.PlayerListS2CPacket.class.getDeclaredField("entries"));
        // actionbar in 1.16.5 is TitleS2CPacket.Action.ACTIONBAR (no OverlayMessageS2CPacket)
        assertEquals("ACTIONBAR", net.minecraft.network.packet.s2c.play.TitleS2CPacket.Action.ACTIONBAR.name());
        assertThrows(ClassNotFoundException.class, () -> Class.forName(S2C_PKG + "OverlayMessageS2CPacket"));
        // 1.16.5 remapped runtime: ServerPlayNetworkHandler has sendPacket(Packet) for the outbound filter
        assertNotNull(ServerPlayNetworkHandler.class.getMethod("sendPacket", Packet.class));
    }
}
