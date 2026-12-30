package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

/**
 * Forge 50 (1.20.5+) runs Minecraft with official Mojang member names at runtime: {@code reobf}
 * is disabled and no refmap/SRG translation is needed. This static wiring test guards the no-refmap
 * mixin config + manifest contract and verifies that every official-name target our server/client
 * mixins reference actually exists on the 1.20.6 classpath.
 */
final class MixinWiringTest {
    private static JsonObject load(String path) throws Exception {
        try (InputStream in = MixinWiringTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "missing classpath resource " + path);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static final List<String> SERVER_MIXINS = List.of(
            "ServerLoginPacketListenerImplMixin", "ServerGamePacketListenerImplMixin",
            "ServerCommonPacketListenerImplMixin", "PlayerListMixin");
    private static final List<String> CLIENT_MIXINS = List.of(
            "MinecraftMixin", "MultiPlayerGameModeMixin", "ClientPacketListenerMixin");

    @Test
    void configSplitsServerAndClientMixinsWithoutRefmapOnForge50() throws Exception {
        JsonObject cfg = load("unilogin.mixins.json");
        // Forge 50.1.51 bundles Mixin 0.8.5, which only recognises up to JAVA_17 as a config
        // compatibility level (JAVA_21 is rejected at launch). The mod itself is compiled for
        // Java 21 / class major 65 and Forge does not reobf; JAVA_17 here is only the Mixin
        // annotation compatibility enum, validated by a real 1.20.6 server launch.
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString(),
                "Forge 50.1.51 Mixin 0.8.5 accepts only JAVA_17 compatibility enum on Java 21");
        assertFalse(cfg.has("refmap"), "Forge 50 official runtime: no SRG refmap may be configured");
        assertNull(MixinWiringTest.class.getClassLoader().getResourceAsStream("unilogin.refmap.json"),
                "stale SRG refmap must not be packaged for Forge 50 official runtime");
        assertFalse(cfg.has("server"), "LAN guards must also load on integrated servers");
        String build = java.nio.file.Files.readString(java.nio.file.Path.of("build.gradle"));
        assertTrue(build.contains("MixinConfigs") && build.contains("unilogin.mixins.json"));
        String mod = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/io/github/codfish789/unilogin/UniLoginMod.java"));
        assertFalse(mod.contains("Mixins.addConfiguration("), "register before mod construction");
        List<String> server = cfg.getAsJsonArray("mixins").asList().stream().map(e -> e.getAsString()).toList();
        List<String> client = cfg.getAsJsonArray("client").asList().stream().map(e -> e.getAsString()).toList();
        assertEquals(SERVER_MIXINS, server);
        assertEquals(CLIENT_MIXINS, client);
        assertEquals(1, cfg.get("injectors").getAsJsonObject().get("defaultRequire").getAsInt());
        assertTrue(server.contains("PlayerListMixin") && server.contains("ServerCommonPacketListenerImplMixin"),
                "early-join + outbound-filter mixins must be shared by dedicated and integrated servers");
        assertTrue(!client.contains("PlayerListMixin") && !client.contains("ServerCommonPacketListenerImplMixin"),
                "early-join / outbound filter mixins must never be client mixins");
    }

    private static Set<String> methodNames(Class<?> cls) {
        return Arrays.stream(cls.getDeclaredMethods()).map(Method::getName).collect(Collectors.toSet());
    }

    @Test
    void officialRuntimeTargetsExistForEveryMixin() throws Exception {
        // Server login/config: duplicate gate before vanilla disconnectAllPlayersWithProfile.
        assertTrue(methodNames(Class.forName("net.minecraft.server.network.ServerLoginPacketListenerImpl"))
                        .contains("verifyLoginAndFinishConnectionSetup"),
                "ServerLoginPacketListenerImpl.verifyLoginAndFinishConnectionSetup");
        // Play listener: central shouldHandleMessage allow-list gate + explicit spectate/move/suggest/locale hooks.
        Set<String> sgl = methodNames(Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl"));
        assertTrue(sgl.containsAll(List.of("shouldHandleMessage", "handleTeleportToEntityPacket", "handleMovePlayer",
                "handleCustomCommandSuggestions", "handleClientInformation")), "SGL targets: " + sgl);
        // Common listener owns both send overloads (pre-void + locked-info filter).
        Set<String> common = methodNames(Class.forName("net.minecraft.server.network.ServerCommonPacketListenerImpl"));
        assertTrue(common.contains("send"), "ServerCommonPacketListenerImpl.send overloads");
        // Early join at PlayerList.placeNewPlayer HEAD (3-arg 1.20.2+ signature).
        assertTrue(methodNames(Class.forName("net.minecraft.server.players.PlayerList")).contains("placeNewPlayer"),
                "PlayerList.placeNewPlayer");
        // Client interaction lock targets (official names, no refmap).
        Set<String> mc = methodNames(Class.forName("net.minecraft.client.Minecraft"));
        assertTrue(mc.containsAll(List.of("setScreen", "startAttack", "continueAttack", "startUseItem")),
                "Minecraft client targets: " + mc);
        Field screen = Class.forName("net.minecraft.client.Minecraft").getDeclaredField("screen");
        assertEquals("net.minecraft.client.gui.screens.Screen", screen.getType().getName());
        Set<String> mpgm = methodNames(Class.forName("net.minecraft.client.multiplayer.MultiPlayerGameMode"));
        assertTrue(mpgm.containsAll(List.of("startDestroyBlock", "continueDestroyBlock", "destroyBlock",
                "stopDestroyBlock", "useItemOn", "useItem", "attack", "interact", "interactAt")),
                "MultiPlayerGameMode targets: " + mpgm);
    }
}
