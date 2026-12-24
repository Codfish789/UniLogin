package io.github.codfish789.unilogin.forge.mixin;


import io.github.codfish789.unilogin.testutil.J8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CTabCompletePacket;
import net.minecraft.network.play.ServerPlayNetHandler;
import net.minecraft.network.login.ServerLoginNetHandler;
import net.minecraft.network.login.client.CLoginStartPacket;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards the Forge 1.16.5 (Mixin 0.8.4) wiring without starting a Minecraft server: the
 * config/refmap resources are present, the refmap carries the official -> SRG method names used by
 * the compiled annotations, the mixin classes target the right vanilla classes and inject at
 * HEAD/TAIL, the 2-arg send overload and the inbound channelRead0 choke point are wired, and the
 * guard's null-safe paths are inert.
 */
class MixinWiringTest {
    private static String resource(String path) throws Exception {
        try (InputStream in = MixinWiringTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing classpath resource " + path);
            return new String(J8.readAllBytes(in), StandardCharsets.UTF_8);
        }
    }

    private static byte[] classBytes(Class<?> type) throws Exception {
        String path = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(path)) {
            assertNotNull(in, "missing class bytes " + path);
            return J8.readAllBytes(in);
        }
    }

    private static void assertHeadCancel(Class<?> mixin, String handler, String targetMethod,
                                         Class<?> targetClass, Class<?>... params) throws Exception {
        Class<?>[] full = Arrays.copyOf(params, params.length + 1);
        full[params.length] = CallbackInfo.class;
        Method m = mixin.getDeclaredMethod(handler, full);
        Inject inject = m.getAnnotation(Inject.class);
        assertNotNull(inject, handler + " must carry @Inject");
        assertEquals(1, inject.method().length, "exactly one target method");
        assertEquals(targetMethod, inject.method()[0], "target method");
        assertEquals(1, inject.at().length, "exactly one @At");
        At at = inject.at()[0];
        assertEquals("HEAD", at.value(), "must inject at HEAD");
        assertTrue(inject.cancellable(), "must be cancellable");
        // @Mixin has CLASS retention, so verify the declared target from the class constant pool.
        String pool = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);
        assertTrue(pool.contains(targetClass.getName().replace('.', '/')), "class target " + targetClass.getName());
    }

    @Test
    void mixinConfigAndRefmapMatchTheCompiledAnnotations() throws Exception {
        JsonObject cfg = JsonParser.parseString(resource("/unilogin.mixins.json")).getAsJsonObject();
        assertTrue(cfg.get("required").getAsBoolean());
        assertEquals("0.8", cfg.get("minVersion").getAsString());
        assertEquals("JAVA_8", cfg.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.forge.mixin", cfg.get("package").getAsString());
        assertEquals("unilogin.refmap.json", cfg.get("refmap").getAsString());
        assertEquals(1, cfg.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        // Server mixins are SERVER-ONLY: the common "mixins" list must stay empty so the physical
        // client (MixinEnvironment side CLIENT) never prepares them.
        assertTrue(cfg.has("mixins"), "mixins array present");
        assertEquals(0, cfg.getAsJsonArray("mixins").size(),
                "common mixins list must be empty; server-only mixins belong in the 'server' list");
        assertTrue(cfg.has("server"), "server list present");
        String server = cfg.getAsJsonArray("server").toString();
        assertEquals(3, cfg.getAsJsonArray("server").size(), "exactly the three reviewed server mixins");
        assertTrue(server.contains("ServerLoginPacketListenerImplMixin"), "login guard mixin in server list");
        assertTrue(server.contains("ServerGamePacketListenerImplMixin"), "outbound/send/move guard mixin in server list");
        assertTrue(server.contains("ConnectionMixin"), "C2S deny-by-default read choke point in server list");
        if (cfg.has("client")) {
            assertEquals(0, cfg.getAsJsonArray("client").size(), "no client mixins in the server config");
        }

        JsonObject ref = JsonParser.parseString(resource("/unilogin.refmap.json")).getAsJsonObject();
        for (String section : new String[]{"mappings", "searge"}) {
            JsonObject map = "searge".equals(section) ? ref.getAsJsonObject("data").getAsJsonObject(section)
                    : ref.getAsJsonObject(section);
            assertNotNull(map, "refmap section " + section);
            assertEquals("func_147316_a", map.getAsJsonObject(
                            "io/github/codfish789/unilogin/forge/mixin/ServerLoginPacketListenerImplMixin")
                    .get("handleHello").getAsString(), section + ": handleHello -> SRG");
            JsonObject game = map.getAsJsonObject(
                    "io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin");
            assertEquals("func_195518_a", game.get("handleCustomCommandSuggestions").getAsString(),
                    section + ": handleCustomCommandSuggestions -> SRG");
            assertEquals("func_147347_a", game.get("handleMovePlayer").getAsString(),
                    section + ": handleMovePlayer -> SRG (void freeze)");
            assertEquals("func_147359_a", game.get("send").getAsString(),
                    section + ": send(IPacket) -> SRG (outbound filter)");
            assertEquals("func_211148_a",
                    game.get("send(Lnet/minecraft/network/IPacket;Lio/netty/util/concurrent/GenericFutureListener;)V")
                            .getAsString(),
                    section + ": 2-arg send(IPacket, listener) -> SRG (task-104 chat uses this overload)");
            JsonObject input = map.getAsJsonObject("io/github/codfish789/unilogin/client/mixin/InputMixin");
            assertNotNull(input, section + ": InputMixin refmap section");
            assertEquals("func_225607_a_", input.get("tick").getAsString(),
                    section + ": client MovementInputFromOptions.tick -> SRG (movement input lock)");
        }
    }

    @Test
    void connectionChokePointAndOutboundFilterWiring() throws Exception {
        Class<?> connMixin = Class.forName("io.github.codfish789.unilogin.forge.mixin.ConnectionMixin");
        Method inbound = Arrays.stream(connMixin.getDeclaredMethods())
                .filter(m -> m.getName().equals("unilogin$filterLockedInbound")).findFirst().orElse(null);
        assertNotNull(inbound, "ConnectionMixin inbound handler present");
        Inject in = inbound.getAnnotation(Inject.class);
        assertNotNull(in, "C2S choke-point handler carries @Inject");
        assertTrue(in.method()[0].contains("channelRead0"), "targets NetworkManager.channelRead0");
        assertTrue(in.method()[0].contains("net/minecraft/network/IPacket"), "1.16.5 IPacket descriptor");
        assertTrue(in.cancellable(), "C2S deny cancels the read");
        assertTrue(Arrays.stream(connMixin.getDeclaredFields()).anyMatch(f -> f.getName().equals("field_150744_m")),
                "NetworkManager.packetListener shadow uses the 1.16.5 runtime SRG field name field_150744_m");

        Class<?> gameMixin = ServerGamePacketListenerImplMixin.class;
        Method outbound = Arrays.stream(gameMixin.getDeclaredMethods())
                .filter(m -> m.getName().equals("unilogin$filterOutbound")).findFirst().orElse(null);
        assertNotNull(outbound, "outbound filter handler present");
        Inject out = outbound.getAnnotation(Inject.class);
        assertNotNull(out, "outbound filter carries @Inject");
        assertEquals("send", out.method()[0], "intercepts ServerPlayNetHandler.send(IPacket)");
        assertTrue(out.cancellable(), "outbound filter cancels dropped packets");
        Method outListener = Arrays.stream(gameMixin.getDeclaredMethods())
                .filter(m -> m.getName().equals("unilogin$filterOutboundWithListener")).findFirst().orElse(null);
        assertNotNull(outListener, "2-arg send overload filter handler present (task-104)");
        Inject outL = outListener.getAnnotation(Inject.class);
        assertNotNull(outL, "2-arg outbound filter carries @Inject");
        assertTrue(outL.method()[0].contains("GenericFutureListener"), "targets send(IPacket, GenericFutureListener)");
        assertTrue(outL.method()[0].contains("net/minecraft/network/IPacket"), "1.16.5 IPacket descriptor");
        assertTrue(outL.cancellable(), "2-arg outbound filter cancels dropped packets");
        assertTrue(Arrays.stream(gameMixin.getDeclaredMethods())
                        .anyMatch(m -> m.getName().equals("unilogin$beginPreVoidWindow")),
                "constructor hook marks the pre-void window");
    }

    @Test
    void mixinHandlersTargetVanillaAtHeadAndCancel() throws Exception {
        assertHeadCancel(ServerLoginPacketListenerImplMixin.class, "unilogin$rejectDuplicateLogin",
                "handleHello", ServerLoginNetHandler.class, CLoginStartPacket.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$blockLockedCommandSuggestions",
                "handleCustomCommandSuggestions", ServerPlayNetHandler.class,
                CTabCompletePacket.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$freezeVoidMovement",
                "handleMovePlayer", ServerPlayNetHandler.class, CPlayerPacket.class);
        // Server handlers must stay server/shared-side compatible (no client-only parameter types).
        for (Method m : ServerGamePacketListenerImplMixin.class.getDeclaredMethods()) {
            if (m.getName().startsWith("unilogin$")) {
                assertFalse(Arrays.toString(m.getParameterTypes()).contains("net.minecraft.client."), "no client-only types");
            }
        }
    }

    @Test
    void registrationIsDedicatedServerForServerConfigAndClientForInputMixin() throws Exception {
        String mod = J8.readString(J8.path(
                "src/main/java/io/github/codfish789/unilogin/UniLoginMod.java"));
        String connector = J8.readString(J8.path(
                "src/main/java/io/github/codfish789/unilogin/forge/mixin/UniLoginMixinConnector.java"));
        for (String src : new String[]{mod, connector}) {
            assertTrue(src.contains("FMLLoader.getDist() == Dist.DEDICATED_SERVER"),
                    "mixin registration must be gated on the dedicated server dist");
            assertTrue(src.contains("Mixins.addConfiguration(\"unilogin.mixins.json\")"),
                    "dedicated server registers the server mixin config");
            assertTrue(src.contains("Mixins.addConfiguration(\"unilogin.client.mixins.json\")"),
                    "physical client registers the client-only movement-input mixin config");
        }
        assertTrue(mod.contains("if (isDedicatedServer())"), "constructor path branches on dedicated server");
        assertTrue(connector.contains("if (dedicated)"), "connector path branches on dedicated server");
    }

    @Test
    void clientMovementInputMixinIsClientOnlyAndWiredToClientState() throws Exception {
        JsonObject cfg = JsonParser.parseString(resource("/unilogin.client.mixins.json")).getAsJsonObject();
        assertTrue(cfg.get("required").getAsBoolean());
        assertEquals("0.8", cfg.get("minVersion").getAsString());
        assertEquals("io.github.codfish789.unilogin.client.mixin", cfg.get("package").getAsString());
        assertEquals("JAVA_8", cfg.get("compatibilityLevel").getAsString());
        assertEquals("unilogin.refmap.json", cfg.get("refmap").getAsString());
        assertEquals(0, cfg.getAsJsonArray("mixins").size());
        assertEquals(0, cfg.getAsJsonArray("server").size());
        assertEquals(1, cfg.getAsJsonArray("client").size(), "client config holds only the client mixin");
        assertTrue(cfg.getAsJsonArray("client").toString().contains("InputMixin"));

        Class<?> mixin = Class.forName("io.github.codfish789.unilogin.client.mixin.InputMixin");
        Method m = mixin.getDeclaredMethod("unilogin$freezeMovementInput", boolean.class, CallbackInfo.class);
        Inject inject = m.getAnnotation(Inject.class);
        assertNotNull(inject, "client input mixin must carry @Inject");
        assertEquals("tick", inject.method()[0], "targets MovementInputFromOptions.tick(boolean)");
        assertEquals("TAIL", inject.at()[0].value(), "zeroes input AFTER vanilla computed it (HEAD would be overwritten)");
        String pool = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);
        assertTrue(pool.contains("net/minecraft/util/MovementInputFromOptions"), "targets the 1.16.5 vanilla input class");
        assertTrue(pool.contains("io/github/codfish789/unilogin/client/ClientState"), "gated by ClientState");
    }

    @Test
    void guardIsInertWithoutAServerRuntime() {
        assertFalse(ForgeLoginGuard.isLocked(null));
        assertFalse(ForgeLoginGuard.isVoidFrozen(null));
        assertFalse(ForgeLoginGuard.shouldDropOutbound(null, null));
        assertFalse(ForgeLoginGuard.freezeVoidMovement(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, new com.mojang.authlib.GameProfile(null, "DupUser")));
    }
}
