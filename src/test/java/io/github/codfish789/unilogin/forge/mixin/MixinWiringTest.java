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

import net.minecraft.network.play.client.CTabCompletePacket;
import net.minecraft.network.play.ServerPlayNetHandler;
import net.minecraft.network.login.ServerLoginNetHandler;
import net.minecraft.network.login.client.CLoginStartPacket;

import org.junit.jupiter.api.Test;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards the Forge 1.15.2 (Mixin 0.8.2) wiring without starting a Minecraft server: the config/refmap
 * resources are present, the refmap carries the 1.15.2 MCP -> SRG method names used by the compiled
 * annotations, the mixin classes target the right vanilla classes and inject at HEAD with cancel,
 * and the guard's null-safe paths are inert.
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
        assertTrue(cfg.has("mixins"), "mixins array present");
        assertFalse(cfg.has("server"), "integrated servers must load the same login guards");
        String server = cfg.getAsJsonArray("mixins").toString();
        assertEquals(2, cfg.getAsJsonArray("mixins").size(), "exactly the two reviewed server mixins");
        assertTrue(server.contains("ServerLoginPacketListenerImplMixin"), "login guard mixin in common list");
        assertTrue(server.contains("ServerGamePacketListenerImplMixin"), "tab guard mixin in common list");
        if (cfg.has("client")) {
            assertEquals(0, cfg.getAsJsonArray("client").size(), "no client mixins");
        }

        JsonObject ref = JsonParser.parseString(resource("/unilogin.refmap.json")).getAsJsonObject();
        for (String section : new String[]{"mappings", "searge"}) {
            JsonObject map = "searge".equals(section) ? ref.getAsJsonObject("data").getAsJsonObject(section)
                    : ref.getAsJsonObject(section);
            assertNotNull(map, "refmap section " + section);
            assertEquals("func_147316_a", map.getAsJsonObject(
                            "io/github/codfish789/unilogin/forge/mixin/ServerLoginPacketListenerImplMixin")
                    .get("processLoginStart").getAsString(), section + ": processLoginStart -> SRG");
            assertEquals("func_195518_a",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("processTabComplete").getAsString(),
                    section + ": processTabComplete -> SRG");
            assertEquals("func_211148_a(Lnet/minecraft/network/IPacket;Lio/netty/util/concurrent/GenericFutureListener;)V",
                    map.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin")
                            .get("sendPacket(Lnet/minecraft/network/IPacket;Lio/netty/util/concurrent/GenericFutureListener;)V").getAsString());
        }
    }

    @Test
    void mixinHandlersTargetVanillaAtHeadAndCancel() throws Exception {
        assertHeadCancel(ServerLoginPacketListenerImplMixin.class, "unilogin$rejectDuplicateLogin",
                "processLoginStart", ServerLoginNetHandler.class, CLoginStartPacket.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$blockLockedCommandSuggestions",
                "processTabComplete", ServerPlayNetHandler.class,
                CTabCompletePacket.class);
        assertHeadCancel(ServerGamePacketListenerImplMixin.class, "unilogin$filterLockedView",
                "sendPacket(Lnet/minecraft/network/IPacket;Lio/netty/util/concurrent/GenericFutureListener;)V",
                ServerPlayNetHandler.class, net.minecraft.network.IPacket.class,
                io.netty.util.concurrent.GenericFutureListener.class);
        assertNotNull(ServerPlayNetHandler.class.getDeclaredMethod("sendPacket",
                net.minecraft.network.IPacket.class, io.netty.util.concurrent.GenericFutureListener.class));
        // 1.15.2 target mapping sanity: the mapped dev names exist on the real vanilla classes and
        // the refmap maps them onto the SRG methods present in the production runtime jar.
        assertNotNull(ServerLoginNetHandler.class.getDeclaredMethod("processLoginStart", CLoginStartPacket.class));
        assertNotNull(ServerPlayNetHandler.class.getDeclaredMethod("processTabComplete", CTabCompletePacket.class));
        // Both handlers must stay server/shared-side compatible (no client-only parameter types).
        for (Method m : ServerLoginPacketListenerImplMixin.class.getDeclaredMethods()) {
            if (m.getName().startsWith("unilogin$")) {
                assertFalse(Arrays.toString(m.getParameterTypes()).contains("net.minecraft.client."), "no client-only types");
            }
        }
    }

    @Test
    void loginGuardsLoadBeforeTheModConstructorOnBothPhysicalSides() throws Exception {
        String build = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("build.gradle")),
                StandardCharsets.UTF_8);
        String mod = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/io/github/codfish789/unilogin/UniLoginMod.java")), StandardCharsets.UTF_8);
        String connector = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/io/github/codfish789/unilogin/forge/mixin/UniLoginMixinConnector.java")),
                StandardCharsets.UTF_8);
        assertTrue(build.contains("MixinConfigs") && build.contains("'unilogin.mixins.json'"));
        assertFalse(mod.contains("Mixins.addConfiguration("), "late registration can hit loaded classes");
        assertFalse(connector.contains("DEDICATED_SERVER"));
        assertTrue(connector.contains("Mixins.addConfiguration(\"unilogin.mixins.json\")"));
    }

    @Test
    void guardIsInertWithoutAServerRuntime() {
        assertFalse(ForgeLoginGuard.isLocked(null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, new com.mojang.authlib.GameProfile(null, "DupUser")));
    }
}
