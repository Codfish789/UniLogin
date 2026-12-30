package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

/**
 * 1.20.4 Forge runs Minecraft under SRG member names at runtime (unlike the MoJmap-runtime 1.21.1
 * branch), so the named Mixin targets must be translated by {@code unilogin.refmap.json}. This
 * static wiring test guards the refmap/config/manifest contract that caused a real production
 * startup failure when missing (InvalidInjectionException: verifyLoginAndFinishConnectionSetup).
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
    /**
     * Mixins whose target methods are written with official names and translated by the refmap.
     * The 2026-12-25 retrofit mixins (ServerCommonPacketListenerImplMixin / PlayerListMixin and the
     * new guards in ServerGamePacketListenerImplMixin) list both the official and the 1.20.4 SRG
     * name with {@code remap = false} (same pattern as 1.20.1-Forge), so they need no refmap entry.
     */
    private static final List<String> REFMAP_MIXINS = List.of(
            "ServerLoginPacketListenerImplMixin", "ServerGamePacketListenerImplMixin",
            "MinecraftMixin", "MultiPlayerGameModeMixin");

    @Test
    void configSplitsServerAndClientMixinsAndReferencesRefmap() throws Exception {
        JsonObject cfg = load("unilogin.mixins.json");
        assertEquals("JAVA_17", cfg.get("compatibilityLevel").getAsString());
        assertEquals("unilogin.refmap.json", cfg.get("refmap").getAsString());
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

    @Test
    void refmapCoversEveryMixinTargetWithSrgMemberNames() throws Exception {
        JsonObject refmap = load("unilogin.refmap.json");
        JsonObject mappings = refmap.getAsJsonObject("mappings");
        JsonObject searge = refmap.getAsJsonObject("data").getAsJsonObject("searge");
        List<String> all = new java.util.ArrayList<>(REFMAP_MIXINS);
        for (String simple : all) {
            String cls = "io/github/codfish789/unilogin/forge/mixin/" + simple;
            assertTrue(mappings.has(cls), "refmap missing mixin class " + cls);
            assertEquals(mappings.getAsJsonObject(cls), searge.getAsJsonObject(cls),
                    "mappings and data.searge must agree for " + cls);
            for (Map.Entry<String, com.google.gson.JsonElement> e : mappings.getAsJsonObject(cls).entrySet()) {
                assertTrue(e.getValue().getAsString().matches("[mf]_\\d+_"),
                        "non-SRG refmap value for " + cls + "." + e.getKey() + ": " + e.getValue());
            }
        }
        // Exact 1.20.4 SRG names derived from srg_to_official_1.20.4.tsrg (see docs/VERIFICATION.md).
        JsonObject login = mappings.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerLoginPacketListenerImplMixin");
        assertEquals("m_294778_", login.get("verifyLoginAndFinishConnectionSetup").getAsString());
        JsonObject game = mappings.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin");
        assertEquals("m_7741_", game.get("handleCustomCommandSuggestions").getAsString());
        JsonObject mc = mappings.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/MinecraftMixin");
        assertFalse(mc.has("screen"), "the public Minecraft.screen field is remapped by ForgeGradle");
        try (InputStream in = getClass().getResourceAsStream("/io/github/codfish789/unilogin/forge/mixin/MinecraftMixin.class")) {
            assertNotNull(in);
            String compiled = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertTrue(compiled.contains("net/minecraft/client/Minecraft"));
            assertTrue(compiled.contains("screen"));
            assertFalse(compiled.contains("org/spongepowered/asm/mixin/Shadow"));
        }
        assertEquals("m_91152_", mc.get("setScreen").getAsString());
        assertEquals("m_202354_", mc.get("startAttack").getAsString());
        assertEquals("m_91386_", mc.get("continueAttack").getAsString());
        assertEquals("m_91277_", mc.get("startUseItem").getAsString());
        JsonObject mpgm = mappings.getAsJsonObject("io/github/codfish789/unilogin/forge/mixin/MultiPlayerGameModeMixin");
        assertEquals("m_105269_", mpgm.get("startDestroyBlock").getAsString());
        assertEquals("m_105283_", mpgm.get("continueDestroyBlock").getAsString());
        assertEquals("m_105267_", mpgm.get("destroyBlock").getAsString());
        assertEquals("m_105276_", mpgm.get("stopDestroyBlock").getAsString());
        assertEquals("m_233732_", mpgm.get("useItemOn").getAsString());
        assertEquals("m_233721_", mpgm.get("useItem").getAsString());
        assertEquals("m_105223_", mpgm.get("attack").getAsString());
        assertEquals("m_105226_", mpgm.get("interact").getAsString());
        assertEquals("m_105230_", mpgm.get("interactAt").getAsString());
    }
}
