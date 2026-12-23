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
        String mixins = cfg.getAsJsonArray("mixins").toString();
        assertTrue(mixins.contains("ServerLoginPacketListenerImplMixin"), "login guard mixin enabled");
        assertTrue(mixins.contains("ServerGamePacketListenerImplMixin"), "tab guard mixin enabled");
        assertEquals(2, cfg.getAsJsonArray("mixins").size(), "exactly the two reviewed mixins are enabled");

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
    void guardIsInertWithoutAServerRuntime() {
        assertFalse(ForgeLoginGuard.isLocked(null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, null));
        assertFalse(ForgeLoginGuard.rejectDuplicateLogin(null, new com.mojang.authlib.GameProfile(null, "DupUser")));
    }
}
