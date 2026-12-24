package io.github.codfish789.unilogin.forge.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.client.mixin.InputMixin;
import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.client.player.Input;
import net.minecraft.network.Connection;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.PlayerList;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * Guards the 1.18.2-Forge Mixin wiring without starting a Minecraft server (retrofit of the
 * 1.20.1-Forge/task-93 and 1.17.1-Forge/task-96 tests):
 *
 * <ul>
 *   <li>the server config lists exactly the four reviewed server-only mixins and never puts them
 *       in the common/client list; the separate client config lists only {@code InputMixin};</li>
 *   <li>every {@code @Inject} target method name (official alternative) actually exists on the
 *       real 1.18.2 target class, and every dual official+SRG injection uses {@code remap=false}
 *       with an {@code m_xxxx_} SRG alternative (no stale 1.20.1 handler names);</li>
 *   <li>the client movement lock injects at TAIL of {@code Input.tick} (after KeyboardInput
 *       refilled traction input), never at HEAD, and the {@code MovementInputUpdateEvent} hook is
 *       present as a second belt-and-braces clear;</li>
 *   <li>the guard's null-safe paths are inert and client-only configs never register a server
 *       config on a physical client.</li>
 * </ul>
 */
class MixinWiringTest {
    private static String resource(String path) throws Exception {
        try (InputStream in = MixinWiringTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing classpath resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static byte[] classBytes(Class<?> type) throws Exception {
        String path = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(path)) {
            assertNotNull(in, "missing class bytes " + path);
            return in.readAllBytes();
        }
    }

    private static Set<String> declaredMethodNames(Class<?> type) {
        Set<String> names = new HashSet<>();
        for (Method m : type.getDeclaredMethods()) {
            names.add(m.getName());
        }
        return names;
    }

    private static void assertInjectTargetsExist(Class<?> mixin, Class<?> targetClass) {
        Set<String> targets = declaredMethodNames(targetClass);
        int injections = 0;
        for (Method m : mixin.getDeclaredMethods()) {
            Inject inject = m.getAnnotation(Inject.class);
            if (inject == null) {
                continue;
            }
            injections++;
            boolean officialFound = false;
            boolean srgFound = false;
            for (String ref : inject.method()) {
                String name = ref;
                int paren = name.indexOf('(');
                if (paren >= 0) {
                    name = name.substring(0, paren);
                }
                if (name.matches("m_\\d+_")) {
                    srgFound = true;
                } else if (targets.contains(name)) {
                    officialFound = true;
                }
            }
            assertTrue(officialFound || srgFound,
                    mixin.getSimpleName() + "." + m.getName() + " targets missing handler(s): "
                            + Arrays.toString(inject.method()));
            if (srgFound) {
                assertFalse(inject.remap(), "dual official+SRG injection must set remap=false: " + m.getName());
            }
        }
        assertTrue(injections > 0, "expected @Inject handlers in " + mixin.getSimpleName());
    }

    @Test
    void serverMixinConfigIsServerOnlyAndListsTheFourReviewedMixins() throws Exception {
        JsonObject cfg = JsonParser.parseString(resource("/unilogin.mixins.json")).getAsJsonObject();
        assertTrue(cfg.get("required").getAsBoolean());
        assertEquals("0.8", cfg.get("minVersion").getAsString());
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.forge.mixin", cfg.get("package").getAsString());
        assertEquals("unilogin.refmap.json", cfg.get("refmap").getAsString());
        assertEquals(1, cfg.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        assertTrue(cfg.has("mixins"), "mixins array present");
        assertEquals(0, cfg.getAsJsonArray("mixins").size(),
                "common mixins list must stay empty; server-only targets already loaded on a client must never be prepared there");
        if (cfg.has("client")) {
            assertEquals(0, cfg.getAsJsonArray("client").size(), "no client mixins in the server config");
        }
        assertEquals(4, cfg.getAsJsonArray("server").size(), "exactly the four reviewed server mixins");
        String server = cfg.getAsJsonArray("server").toString();
        for (String name : new String[]{"ServerLoginPacketListenerImplMixin", "ServerGamePacketListenerImplMixin",
                "PlayerListMixin", "ConnectionMixin"}) {
            assertTrue(server.contains(name), "missing server mixin " + name);
        }
    }

    @Test
    void clientMixinConfigOnlyRegistersTheInputLockOnClients() throws Exception {
        JsonObject cfg = JsonParser.parseString(resource("/unilogin.client.mixins.json")).getAsJsonObject();
        assertTrue(cfg.get("required").getAsBoolean());
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.client.mixin", cfg.get("package").getAsString());
        assertEquals(0, cfg.getAsJsonArray("mixins").size());
        assertEquals(0, cfg.getAsJsonArray("server").size());
        assertEquals(1, cfg.getAsJsonArray("client").size());
        assertEquals("InputMixin", cfg.getAsJsonArray("client").get(0).getAsString());
        assertEquals(1, cfg.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
    }

    @Test
    void mixinRegistrationSeparatesDedicatedServerAndPhysicalClientConfigs() throws Exception {
        String mod = Files.readString(Path.of("src/main/java/io/github/codfish789/unilogin/UniLoginMod.java"));
        String connector = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/mixin/UniLoginMixinConnector.java"));
        assertTrue(mod.contains("FMLLoader.getDist() == Dist.DEDICATED_SERVER"),
                "mixin registration must branch on the physical dist");
        assertTrue(mod.contains("Mixins.addConfiguration(\"unilogin.mixins.json\")"),
                "dedicated server registers the server-only config");
        assertTrue(mod.contains("Mixins.addConfiguration(\"unilogin.client.mixins.json\")"),
                "physical client registers only the client input-lock config");
        assertTrue(connector.contains("if (!dedicated)"), "connector path stays dedicated-server only");
        assertTrue(connector.contains("Mixins.addConfiguration(\"unilogin.mixins.json\")"),
                "connector only ever adds the server config");
    }

    @Test
    void everyServerMixinInjectionTargetsAReal1182Handler() throws Exception {
        assertInjectTargetsExist(ServerLoginPacketListenerImplMixin.class, ServerLoginPacketListenerImpl.class);
        assertInjectTargetsExist(ServerGamePacketListenerImplMixin.class, ServerGamePacketListenerImpl.class);
        assertInjectTargetsExist(PlayerListMixin.class, PlayerList.class);
        assertInjectTargetsExist(ConnectionMixin.class, Connection.class);
    }

    @Test
    void criticalGuardAndOutboundInjectionsUseDualNamesAndCorrectAt() throws Exception {
        // handleMovePlayer: HEAD + cancellable + dual official/SRG.
        Method move = ServerGamePacketListenerImplMixin.class.getDeclaredMethod("unilogin$handleLockedMove",
                net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject moveInj = move.getAnnotation(Inject.class);
        assertNotNull(moveInj);
        assertEquals("HEAD", moveInj.at()[0].value());
        assertTrue(moveInj.cancellable());
        assertFalse(moveInj.remap());
        assertTrue(Arrays.asList(moveInj.method()).contains("handleMovePlayer"));
        assertTrue(Arrays.asList(moveInj.method()).contains("m_7185_"));

        // handleTeleportToEntityPacket (P0 spectate) HEAD + cancel.
        Method spectate = ServerGamePacketListenerImplMixin.class.getDeclaredMethod("unilogin$denyTeleportToEntity",
                net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject spectateInj = spectate.getAnnotation(Inject.class);
        assertNotNull(spectateInj);
        assertEquals("HEAD", spectateInj.at()[0].value());
        assertTrue(spectateInj.cancellable());
        assertTrue(Arrays.asList(spectateInj.method()).contains("m_6936_"));

        // handleCustomCommandSuggestions keeps the existing locked Tab block.
        Method tab = ServerGamePacketListenerImplMixin.class.getDeclaredMethod("unilogin$blockLockedCommandSuggestions",
                net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject tabInj = tab.getAnnotation(Inject.class);
        assertNotNull(tabInj);
        assertEquals("HEAD", tabInj.at()[0].value());
        assertTrue(tabInj.cancellable());

        // Outbound send hook: both 1.18.2 send overloads, HEAD + cancellable, SRG m_141995_/m_9831_.
        Method send1 = ServerGamePacketListenerImplMixin.class.getDeclaredMethod("unilogin$filterOutbound",
                net.minecraft.network.protocol.Packet.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject s1 = send1.getAnnotation(Inject.class);
        assertNotNull(s1);
        assertEquals("HEAD", s1.at()[0].value());
        assertTrue(s1.cancellable());
        assertFalse(s1.remap());
        assertTrue(Arrays.asList(s1.method()).contains("m_141995_(Lnet/minecraft/network/protocol/Packet;)V"));
        Method send2 = ServerGamePacketListenerImplMixin.class.getDeclaredMethod("unilogin$filterOutboundWithListener",
                net.minecraft.network.protocol.Packet.class,
                io.netty.util.concurrent.GenericFutureListener.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject s2 = send2.getAnnotation(Inject.class);
        assertNotNull(s2);
        assertEquals("HEAD", s2.at()[0].value());
        assertTrue(s2.cancellable());
        assertFalse(s2.remap());
        assertTrue(Arrays.asList(s2.method()).contains("m_9831_(Lnet/minecraft/network/protocol/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V"));
        String pool = new String(classBytes(ServerGamePacketListenerImplMixin.class), StandardCharsets.ISO_8859_1);
        assertTrue(pool.contains("net/minecraft/server/network/ServerGamePacketListenerImpl"), "target class ref");
        assertTrue(pool.contains("m_141995_"), "1.18.2 send(Packet) SRG in compiled mixin");
        assertTrue(pool.contains("m_9831_"), "1.18.2 send(Packet, GenericFutureListener) SRG in compiled mixin");

        // handleClientInformation TAIL refresh.
        Method info = ServerGamePacketListenerImplMixin.class.getDeclaredMethod("unilogin$onClientInformation",
                net.minecraft.network.protocol.game.ServerboundClientInformationPacket.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject infoInj = info.getAnnotation(Inject.class);
        assertNotNull(infoInj);
        assertEquals("TAIL", infoInj.at()[0].value());
        assertTrue(Arrays.asList(infoInj.method()).contains("m_5617_"));

        // PlayerList early-join and Connection inbound guards also use 1.18.2 SRG alternatives.
        Method early = PlayerListMixin.class.getDeclaredMethod("unilogin$prepareEarlyJoin",
                Connection.class, net.minecraft.server.level.ServerPlayer.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject earlyInj = early.getAnnotation(Inject.class);
        assertNotNull(earlyInj);
        assertEquals("HEAD", earlyInj.at()[0].value());
        assertFalse(earlyInj.remap());
        assertTrue(Arrays.stream(earlyInj.method()).anyMatch(s -> s.startsWith("m_11261_(")));
        Method inbound = ConnectionMixin.class.getDeclaredMethod("unilogin$filterLockedInbound",
                io.netty.channel.ChannelHandlerContext.class,
                net.minecraft.network.protocol.Packet.class,
                org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
        Inject inboundInj = inbound.getAnnotation(Inject.class);
        assertNotNull(inboundInj);
        assertEquals("HEAD", inboundInj.at()[0].value());
        assertTrue(inboundInj.cancellable());
    }

    @Test
    void clientInputLockIsAppliedAfterVanillaInputTick() throws Exception {
        Method tick = Input.class.getDeclaredMethod("tick", boolean.class);
        assertNotNull(tick, "1.18.2 Input.tick(boolean) must exist");
        Method handler = null;
        for (Method m : InputMixin.class.getDeclaredMethods()) {
            if (m.getAnnotation(Inject.class) != null) {
                handler = m;
            }
        }
        assertNotNull(handler, "InputMixin must have an @Inject handler");
        Inject inject = handler.getAnnotation(Inject.class);
        assertEquals(1, inject.at().length);
        assertEquals("TAIL", inject.at()[0].value(),
                "movement input must be cleared AFTER Input.tick (KeyboardInput refills it; HEAD-only fails)");
        assertFalse(inject.remap());
        assertTrue(Arrays.asList(inject.method()).contains("tick"));
        assertTrue(Arrays.asList(inject.method()).contains("m_7606_"));
        String src = Files.readString(Path.of("src/main/java/io/github/codfish789/unilogin/client/mixin/InputMixin.java"));
        for (String field : new String[]{"leftImpulse = 0.0F", "forwardImpulse = 0.0F", "jumping = false",
                "shiftKeyDown = false", "up = false", "down = false", "left = false", "right = false"}) {
            assertTrue(src.contains(field), "InputMixin must clear " + field);
        }
        // Second belt-and-braces clear via Forge's client-only MovementInputUpdateEvent.
        Method mi = io.github.codfish789.unilogin.client.ClientEvents.class.getDeclaredMethod(
                "onMovementInput", net.minecraftforge.client.event.MovementInputUpdateEvent.class);
        assertNotNull(mi.getAnnotation(net.minecraftforge.eventbus.api.SubscribeEvent.class));
        String ce = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java"));
        assertTrue(ce.contains("in.leftImpulse = 0.0F") && ce.contains("in.forwardImpulse = 0.0F"));
        assertTrue(ce.contains("mc.player.setDeltaMovement(Vec3.ZERO)"));
        assertTrue(ce.contains("mc.player.setSprinting(false)"));
    }

    @Test
    void guardIsInertWithoutAServerRuntime() {
        assertFalse(ForgeLoginGuard.isLocked(null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, new com.mojang.authlib.GameProfile(null, "DupUser")));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeIsolationGuard.shouldFilterPreVoidOutbound(null, null));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeIsolationGuard.shouldFilterLockedInfo(null));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeIsolationGuard.handleLockedMove(null, null));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeIsolationGuard.shouldDropLockedChat(null));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeIsolationGuard.isJoinLeaveSystemMessage(null));
        assertTrue(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropLockedC2S(null));
    }
}
