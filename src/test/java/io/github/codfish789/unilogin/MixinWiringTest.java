package io.github.codfish789.unilogin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Static wiring tests for the UX_STANDARD §4 client-side ghost-protection mixins (no Minecraft
 * classes are loaded; the compiled main-output classes and resources are inspected as bytes).
 *
 * <p>Verifies: the client-only mixin config is listed in mods.toml ([[mixins]]), targets
 * {@code Minecraft} / {@code MultiPlayerGameMode} with the expected official-mapping entry points,
 * gates every injection on {@code ClientBootstrap.isInteractionLocked()}, and uses no refmap
 * (NeoForge 20.4 runs with official Mojang names at runtime; FML 2.0.17 reads [[mixins]]).</p>
 */
class MixinWiringTest {
    private static String resource(String name) throws Exception {
        try (var in = MixinWiringTest.class.getResourceAsStream(name)) {
            assertNotNull(in, "missing classpath resource " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String classBytes(String internalName) throws Exception {
        String path = internalName + ".class";
        try (var in = MixinWiringTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "missing compiled class " + internalName);
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }

    @Test
    void mixinConfigIsClientOnlyAndRegisteredInModMetadata() throws Exception {
        String json = resource("/unilogin.client.mixins.json");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("io.github.codfish789.unilogin.mixin", root.get("package").getAsString());
        assertTrue(root.get("required").getAsBoolean());
        assertEquals("0.8", root.get("minVersion").getAsString());
        assertEquals("JAVA_17", root.get("compatibilityLevel").getAsString());
        assertFalse(root.has("refmap"), "NeoForge 20.4 uses official names; no refmap should be required");
        assertFalse(root.has("mixins"), "no common/server mixins in the client config");
        assertFalse(root.has("server"), "client ghost mixins must not be in the server list");
        JsonArray client = root.getAsJsonArray("client");
        List<String> names = new ArrayList<>();
        client.forEach(e -> names.add(e.getAsString()));
        assertEquals(List.of("client.MinecraftMixin", "client.MultiPlayerGameModeMixin"), names);
        assertEquals(1, root.getAsJsonObject("injectors").get("defaultRequire").getAsInt());

        String toml = resource("/META-INF/mods.toml");
        assertTrue(toml.contains("[[mixins]]"), "mods.toml must register the mixin config");
        assertTrue(toml.contains("config=\"unilogin.client.mixins.json\""));
    }

    @Test
    void minecraftMixinBlocksAllLocalAttackAndUseEntryPoints() throws Exception {
        String b = classBytes("io/github/codfish789/unilogin/mixin/client/MinecraftMixin");
        assertTrue(b.contains("net/minecraft/client/Minecraft"), "mixin must target Minecraft");
        assertTrue(b.contains("isInteractionLocked"), "injections must be gated on the auth interaction lock");
        // private void continueAttack(boolean), private boolean startAttack(), private void startUseItem()
        assertTrue(b.contains("continueAttack"));
        assertTrue(b.contains("startAttack"));
        assertTrue(b.contains("startUseItem"));
        assertTrue(b.contains("org/spongepowered/asm/mixin/injection/Inject"));
        // must not contain a static state rule of its own: lock decision is delegated to ClientBootstrap
        assertTrue(b.contains("io/github/codfish789/unilogin/client/ClientBootstrap"));
    }

    @Test
    void multiplayerGameModeMixinBlocksBlockAndEntityInteractions() throws Exception {
        String b = classBytes("io/github/codfish789/unilogin/mixin/client/MultiPlayerGameModeMixin");
        assertTrue(b.contains("net/minecraft/client/multiplayer/MultiPlayerGameMode"));
        assertTrue(b.contains("isInteractionLocked"));
        for (String method : List.of("startDestroyBlock", "stopDestroyBlock", "continueDestroyBlock", "destroyBlock",
                "useItemOn", "useItem", "attack", "interact", "interactAt")) {
            assertTrue(b.contains(method), "missing mixin injection target " + method);
        }
        // early-return FAIL for use/interact methods, false for boolean break methods
        assertTrue(b.contains("net/minecraft/world/InteractionResult"));
        assertTrue(b.contains("FAIL"));
        assertTrue(b.contains("org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable"));
    }

    @Test
    void clientLockDecisionIsDelegatedToPurePolicy() throws Exception {
        // ClientBootstrap.isInteractionLocked delegates to ClientViewPolicy.interactionLocked; the
        // pure policy is covered by UxStandardTest.clientInteractionLockOnlyWhileAuthPending.
        String b = classBytes("io/github/codfish789/unilogin/client/ClientBootstrap");
        assertTrue(b.contains("isInteractionLocked"));
        assertTrue(b.contains("interactionLocked"));
        String p = classBytes("io/github/codfish789/unilogin/core/client/ClientViewPolicy");
        assertTrue(p.contains("interactionLocked"));
    }
}
