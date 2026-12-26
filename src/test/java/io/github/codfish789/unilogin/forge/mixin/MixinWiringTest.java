package io.github.codfish789.unilogin.forge.mixin;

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

import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards the Forge 37.1.1 (1.17.1) Mixin wiring without starting a Minecraft server: the config/refmap
 * resources are present, the refmap carries the official -> SRG method names used by the compiled
 * annotations, the mixin classes target the right vanilla classes and inject at HEAD with cancel,
 * and the guard's null-safe paths are inert.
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
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.forge.mixin", cfg.get("package").getAsString());
        assertEquals("unilogin.refmap.json", cfg.get("refmap").getAsString());
        assertEquals(1, cfg.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        // Both mixins are SERVER-ONLY: the common "mixins" list must stay empty so the physical
        // client (MixinEnvironment side CLIENT) never prepares them (task-33 regression).
        assertTrue(cfg.has("mixins"), "mixins array present");
        assertEquals(0, cfg.getAsJsonArray("mixins").size(),
                "common mixins list must be empty; server-only mixins belong in the 'server' list");
        assertTrue(cfg.has("server"), "server list present");
        String server = cfg.getAsJsonArray("server").toString();
        assertEquals(3, cfg.getAsJsonArray("server").size(), "exactly the three reviewed server mixins");
        assertTrue(server.contains("ServerLoginPacketListenerImplMixin"), "login guard mixin in server list");
        assertTrue(server.contains("ServerGamePacketListenerImplMixin"), "tab guard mixin in server list");
        assertTrue(server.contains("ConnectionMixin"), "C2S deny-by-default read choke point in server list");
        if (cfg.has("client")) {
            assertEquals(0, cfg.getAsJsonArray("client").size(), "no client mixins");
        }

        JsonObject ref = JsonParser.parseString(resource("/unilogin.refmap.json")).getAsJsonObject();
        for (String section : new String[]{"mappings", "searge"}) {
            JsonObject map = "searge".equals(section) ? ref.getAsJsonObject("data").getAsJsonObject(section)
                    : ref.getAsJsonObject(section);
            assertNotNull(map, "refmap section " + section);
            JsonObject loginMap = map.getAsJsonObject(
                    "io/github/codfish789/unilogin/forge/mixin/ServerLoginPacketListenerImplMixin");
            assertEquals("m_10055_", loginMap.get("handleAcceptedLogin").getAsString(),
                    section + ": handleAcceptedLogin -> SRG");
            assertEquals("f_10021_", loginMap.get("gameProfile").getAsString(),
                    section + ": @Shadow gameProfile -> SRG (1.17.1)");
            assertEquals("m_7741_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("handleCustomCommandSuggestions").getAsString(),
                    section + ": handleCustomCommandSuggestions -> SRG");
            assertEquals("m_7185_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("handleMovePlayer").getAsString(),
                    section + ": handleMovePlayer -> SRG (void freeze)");
            assertEquals("m_141995_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("send").getAsString(),
                    section + ": outbound send -> SRG (pre-void/tab filter)");
            assertEquals("m_9831_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("send(Lnet/minecraft/network/protocol/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V")
                            .getAsString(),
                    section + ": 2-arg send(Packet, listener) -> SRG (task-104 chat uses this overload)");
            assertEquals("m_7606_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/client/mixin/InputMixin")
                            .get("tick").getAsString(),
                    section + ": client Input.tick -> SRG (movement input lock)");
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
        assertTrue(in.method()[0].contains("channelRead0"), "targets Connection.channelRead0");
        assertTrue(in.cancellable(), "C2S deny cancels the read");
        assertTrue(Arrays.stream(connMixin.getDeclaredFields()).anyMatch(f -> f.getName().equals("f_129470_")),
                "Connection.packetListener shadow uses the 1.17.1 runtime SRG field name f_129470_");

        Class<?> gameMixin = ServerGamePacketListenerImplMixin.class;
        Method outbound = Arrays.stream(gameMixin.getDeclaredMethods())
                .filter(m -> m.getName().equals("unilogin$filterOutbound")).findFirst().orElse(null);
        assertNotNull(outbound, "outbound filter handler present");
        Inject out = outbound.getAnnotation(Inject.class);
        assertNotNull(out, "outbound filter carries @Inject");
        assertEquals("send", out.method()[0], "intercepts ServerGamePacketListenerImpl.send");
        assertTrue(out.cancellable(), "outbound filter cancels dropped packets");
        Method outListener = Arrays.stream(gameMixin.getDeclaredMethods())
                .filter(m -> m.getName().equals("unilogin$filterOutboundWithListener")).findFirst().orElse(null);
        assertNotNull(outListener, "2-arg send overload filter handler present (task-104)");
        Inject outL = outListener.getAnnotation(Inject.class);
        assertNotNull(outL, "2-arg outbound filter carries @Inject");
        assertTrue(outL.method()[0].contains("GenericFutureListener"), "targets send(Packet, GenericFutureListener)");
        assertTrue(outL.cancellable(), "2-arg outbound filter cancels dropped packets");
        assertTrue(Arrays.stream(gameMixin.getDeclaredMethods())
                        .anyMatch(m -> m.getName().equals("unilogin$beginPreVoidWindow")),
                "constructor hook marks the pre-void window");
    }

    @Test
    void mixinHandlersTargetVanillaAtHeadAndCancel() throws Exception {
        assertHeadCancel(ServerLoginPacketListenerImplMixin.class, "unilogin$rejectDuplicateLogin",
                "handleAcceptedLogin", ServerLoginPacketListenerImpl.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$blockLockedCommandSuggestions",
                "handleCustomCommandSuggestions", ServerGamePacketListenerImpl.class,
                ServerboundCommandSuggestionPacket.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$freezeVoidMovement",
                "handleMovePlayer", ServerGamePacketListenerImpl.class, ServerboundMovePlayerPacket.class);
        // Both handlers must stay server/shared-side compatible (no client-only parameter types).
        for (Method m : ServerLoginPacketListenerImplMixin.class.getDeclaredMethods()) {
            if (m.getName().startsWith("unilogin$")) {
                assertFalse(Arrays.toString(m.getParameterTypes()).contains("client"), "no client types");
            }
        }
    }

    @Test
    void registrationIsDedicatedServerOnly() throws Exception {
        // task-33: physical clients must not register/prepare the server-only mixin config.
        // UX 2026-12-25: the physical client registers ONLY its client-local InputMixin config.
        String mod = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/io/github/codfish789/unilogin/UniLoginMod.java"));
        String connector = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/mixin/UniLoginMixinConnector.java"));
        for (String src : new String[]{mod, connector}) {
            assertTrue(src.contains("FMLLoader.getDist() == Dist.DEDICATED_SERVER"),
                    "mixin registration must be gated to the dedicated server dist");
            assertTrue(src.contains("Mixins.addConfiguration(\"unilogin.mixins.json\")"),
                    "dedicated server still registers the mixin config");
        }
        assertTrue(mod.contains("if (isDedicatedServer())"), "server config is registered only on the dedicated server");
        assertTrue(mod.contains("Mixins.addConfiguration(\"unilogin.client.mixins.json\")"),
                "physical client registers the client-only movement-input mixin config");
        assertTrue(connector.contains("if (!dedicated)"), "connector path returns early on clients");
    }

    @Test
    void clientMovementInputMixinIsClientOnlyAndWiredToClientState() throws Exception {
        JsonObject cfg = JsonParser.parseString(resource("/unilogin.client.mixins.json")).getAsJsonObject();
        assertTrue(cfg.get("required").getAsBoolean());
        assertEquals("0.8", cfg.get("minVersion").getAsString());
        assertEquals("io.github.codfish789.unilogin.client.mixin", cfg.get("package").getAsString());
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString());
        assertEquals("unilogin.refmap.json", cfg.get("refmap").getAsString());
        assertEquals(0, cfg.getAsJsonArray("mixins").size());
        assertEquals(0, cfg.getAsJsonArray("server").size());
        assertEquals(1, cfg.getAsJsonArray("client").size(), "client config holds only the client mixin");
        assertTrue(cfg.getAsJsonArray("client").toString().contains("InputMixin"));

        Class<?> mixin = Class.forName("io.github.codfish789.unilogin.client.mixin.InputMixin");
        Method m = mixin.getDeclaredMethod("unilogin$freezeMovementInput", boolean.class, CallbackInfo.class);
        Inject inject = m.getAnnotation(Inject.class);
        assertNotNull(inject, "client input mixin must carry @Inject");
        assertEquals("tick", inject.method()[0], "targets Input.tick(boolean)");
        assertEquals("TAIL", inject.at()[0].value(), "zeroes input after vanilla computed it");
        String pool = new String(classBytes(mixin), StandardCharsets.ISO_8859_1);
        assertTrue(pool.contains("net/minecraft/client/player/KeyboardInput"), "targets the concrete KeyboardInput subclass (its tick(boolean) overrides Input.tick without super)");
        assertTrue(pool.contains("io/github/codfish789/unilogin/client/ClientState"), "gated by ClientState");
    }

    @Test
    void guardIsInertWithoutAServerRuntime() {
        assertFalse(ForgeLoginGuard.isLocked(null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, new com.mojang.authlib.GameProfile(null, "DupUser")));
    }

    @Test
    void inputFreezeTargetsConcreteKeyboardInputSubclass() throws Exception {
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/mixin/InputMixin.java")), StandardCharsets.UTF_8);
        assertTrue(src.contains("@Mixin(KeyboardInput.class)"),
                "1.17.1 KeyboardInput overrides Input.tick(boolean) without super -> must target KeyboardInput");
        assertTrue(src.contains("import net.minecraft.client.player.KeyboardInput;"));
        assertFalse(src.contains("@Mixin(Input.class)"), "base Input.tick injection is bypassed by KeyboardInput.tick");
        assertTrue(src.contains("@Inject(method = \"tick\", at = @At(\"TAIL\"))"), "zeroes after vanilla computed the input");
        assertTrue(src.contains("ClientState.movementLocked()"), "still gated by the client locked state");
    }
}