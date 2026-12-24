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
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards the Forge 47.x Mixin wiring without starting a Minecraft server: the config/refmap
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
        // task-78: new injections list both the official (dev) and SRG (production runtime)
        // method names with remap=false; older refmap-remapped injections keep one name.
        assertTrue(inject.method().length >= 1, "at least one target method");
        assertTrue(Arrays.stream(inject.method()).anyMatch(t -> t.equals(targetMethod) || t.startsWith(targetMethod + "(")),
                "target method " + targetMethod + " in " + Arrays.toString(inject.method()));
        if (inject.method().length == 1) {
            assertEquals(targetMethod, inject.method()[0], "single target method");
        } else {
            assertFalse(inject.remap(), "dual official+SRG targets use remap=false");
            assertTrue(Arrays.stream(inject.method()).anyMatch(t -> t.matches("m_\\d+_(\\(.*)?")),
                    "dual targets include the SRG name: " + Arrays.toString(inject.method()));
        }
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
        assertTrue(server.contains("PlayerListMixin"), "early-join pre-void guard mixin in server list");
        if (cfg.has("client")) {
            assertEquals(0, cfg.getAsJsonArray("client").size(), "no client mixins");
        }

        JsonObject ref = JsonParser.parseString(resource("/unilogin.refmap.json")).getAsJsonObject();
        for (String section : new String[]{"mappings", "searge"}) {
            JsonObject map = "searge".equals(section) ? ref.getAsJsonObject("data").getAsJsonObject(section)
                    : ref.getAsJsonObject(section);
            assertNotNull(map, "refmap section " + section);
            assertEquals("m_10055_", map.getAsJsonObject(
                            "io/github/codfish789/unilogin/forge/mixin/ServerLoginPacketListenerImplMixin")
                    .get("handleAcceptedLogin").getAsString(), section + ": handleAcceptedLogin -> SRG");
            assertEquals("m_7741_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("handleCustomCommandSuggestions").getAsString(),
                    section + ": handleCustomCommandSuggestions -> SRG");
        }
    }

    @Test
    void mixinHandlersTargetVanillaAtHeadAndCancel() throws Exception {
        assertHeadCancel(ServerLoginPacketListenerImplMixin.class, "unilogin$rejectDuplicateLogin",
                "handleAcceptedLogin", ServerLoginPacketListenerImpl.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$blockLockedCommandSuggestions",
                "handleCustomCommandSuggestions", ServerGamePacketListenerImpl.class,
                ServerboundCommandSuggestionPacket.class);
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
        assertTrue(mod.contains("if (!isDedicatedServer())"), "constructor path returns early on clients");
        assertTrue(connector.contains("if (!dedicated)"), "connector path returns early on clients");
    }

    @Test
    void guardIsInertWithoutAServerRuntime() {
        assertFalse(ForgeLoginGuard.isLocked(null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, new com.mojang.authlib.GameProfile(null, "DupUser")));
    }
}
