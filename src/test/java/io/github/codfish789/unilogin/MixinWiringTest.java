package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

/**
 * Locks the NeoForge 47.1.106 Mixin wiring without requiring Minecraft classes on the test
 * classpath: verifies the mixin config/refmap resources, the official -> SRG method mappings and
 * the compiled mixin bytecode (target class, HEAD + cancel @Inject, server-side-only references).
 */
class MixinWiringTest {
    private static String resource(String path) throws Exception {
        try (InputStream in = MixinWiringTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing classpath resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String classAscii(String path) throws Exception {
        try (InputStream in = MixinWiringTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing class bytes " + path);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void mixinConfigAndRefmapMatchForge47SRGNames() throws Exception {
        JsonObject cfg = JsonParser.parseString(resource("/unilogin.mixins.json")).getAsJsonObject();
        assertTrue(cfg.get("required").getAsBoolean());
        assertEquals("0.8", cfg.get("minVersion").getAsString());
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.mixin", cfg.get("package").getAsString());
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
                            "io/github/codfish789/unilogin/mixin/ServerLoginPacketListenerImplMixin")
                    .get("handleAcceptedLogin").getAsString(), section + ": handleAcceptedLogin -> SRG");
            assertEquals("m_7741_",
                    map.getAsJsonObject("io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin")
                            .get("handleCustomCommandSuggestions").getAsString(),
                    section + ": handleCustomCommandSuggestions -> SRG");
        }
    }

    @Test
    void mixinBytecodeDeclaresExpectedTargetsHeadCancelInjectionsAndNoClientTypes() throws Exception {
        String login = classAscii("/io/github/codfish789/unilogin/mixin/ServerLoginPacketListenerImplMixin.class");
        assertTrue(login.contains("net/minecraft/server/network/ServerLoginPacketListenerImpl"), "login target");
        assertTrue(login.contains("handleAcceptedLogin"), "login target method");
        assertTrue(login.contains("org/spongepowered/asm/mixin/Mixin"), "@Mixin present");
        assertTrue(login.contains("org/spongepowered/asm/mixin/injection/Inject"), "@Inject present");
        assertTrue(login.contains("HEAD"), "@At HEAD present");
        assertTrue(login.contains("cancellable"), "cancellable=true present");
        assertTrue(login.contains("org/spongepowered/asm/mixin/injection/callback/CallbackInfo"), "CallbackInfo");
        assertTrue(login.contains("unilogin$rejectDuplicateLogin"), "handler method");
        assertFalse(login.contains("net/minecraft/client/"), "no client classes in login mixin");

        String tab = classAscii("/io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin.class");
        assertTrue(tab.contains("net/minecraft/server/network/ServerGamePacketListenerImpl"), "tab target");
        assertTrue(tab.contains("handleCustomCommandSuggestions"), "tab target method");
        assertTrue(tab.contains("net/minecraft/network/protocol/game/ServerboundCommandSuggestionPacket"),
                "packet parameter type");
        assertTrue(tab.contains("org/spongepowered/asm/mixin/injection/Inject"), "@Inject present");
        assertTrue(tab.contains("HEAD"), "@At HEAD present");
        assertTrue(tab.contains("cancellable"), "cancellable=true present");
        assertTrue(tab.contains("unilogin$blockLockedCommandSuggestions"), "handler method");
        assertFalse(tab.contains("net/minecraft/client/"), "no client classes in tab mixin");

        String connector = classAscii("/io/github/codfish789/unilogin/mixin/UniLoginMixinConnector.class");
        assertTrue(connector.contains("org/spongepowered/asm/mixin/connect/IMixinConnector"), "connector interface");
        assertTrue(connector.contains("unilogin.mixins.json"), "connector registers the config");
    }
}
