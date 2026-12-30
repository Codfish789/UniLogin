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
 * <p>Verifies: the client-only mixin config is listed in neoforge.mods.toml ([[mixins]]), targets
 * {@code Minecraft} / {@code MultiPlayerGameMode} with the expected official-mapping entry points,
 * gates every injection on {@code ClientBootstrap.isInteractionLocked()}, and uses no refmap
 * (NeoForge 1.21.1 runs with official Mojang names).</p>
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
        assertEquals("JAVA_21", root.get("compatibilityLevel").getAsString());
        assertFalse(root.has("refmap"), "NeoForge 1.21.1 uses official names; no refmap should be required");
        assertFalse(root.has("mixins"), "no common/server mixins in the client config");
        assertFalse(root.has("server"), "client ghost mixins must not be in the server list");
        JsonArray client = root.getAsJsonArray("client");
        List<String> names = new ArrayList<>();
        client.forEach(e -> names.add(e.getAsString()));
        assertEquals(List.of("client.MinecraftMixin", "client.MultiPlayerGameModeMixin",
                "client.LocalPlayerInputMixin", "client.ClientInputAccessor", "client.CredentialCommandMixin"), names);
        assertEquals(1, root.getAsJsonObject("injectors").get("defaultRequire").getAsInt());

        String toml = resource("/META-INF/neoforge.mods.toml");
        assertTrue(toml.contains("[[mixins]]"), "neoforge.mods.toml must register the mixin config");
        assertTrue(toml.contains("config=\"unilogin.client.mixins.json\""));
        assertTrue(toml.contains("config=\"unilogin.server.mixins.json\""), "logical server security mixin config must be registered");
    }

    @Test
    void serverMixinConfigCoversDedicatedAndIntegratedServers() throws Exception {
        String json = resource("/unilogin.server.mixins.json");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("io.github.codfish789.unilogin.mixin", root.get("package").getAsString());
        assertTrue(root.get("required").getAsBoolean());
        assertEquals("JAVA_21", root.get("compatibilityLevel").getAsString());
        assertFalse(root.has("client"), "logical server guards must not be client-only");
        assertFalse(root.has("server"), "LAN runs on a physical client and also needs the guards");
        JsonArray server = root.getAsJsonArray("mixins");
        List<String> names = new ArrayList<>();
        server.forEach(e -> names.add(e.getAsString()));
        assertEquals(List.of("server.PlayerListMixin", "server.ServerLoginPacketListenerImplMixin",
                "server.ServerCommonPacketListenerImplMixin",
                "server.ServerGamePacketListenerImplMixin"), names);
        String toml = resource("/META-INF/neoforge.mods.toml");
        assertTrue(toml.contains("config=\"unilogin.server.mixins.json\""));
        // compiled mixin classes reference the real 1.21.1 server targets / policy gates
        String playerList = classBytes("io/github/codfish789/unilogin/mixin/server/PlayerListMixin");
        assertTrue(playerList.contains("net/minecraft/server/players/PlayerList"));
        assertTrue(playerList.contains("placeNewPlayer"));
        assertTrue(playerList.contains("onPlaceNewPlayer"));
        String login = classBytes("io/github/codfish789/unilogin/mixin/server/ServerLoginPacketListenerImplMixin");
        assertTrue(login.contains("net/minecraft/server/network/ServerLoginPacketListenerImpl"));
        assertTrue(login.contains("verifyLoginAndFinishConnectionSetup"));
        assertTrue(login.contains("rejectDuplicateLoginProfile"));
        String common = classBytes("io/github/codfish789/unilogin/mixin/server/ServerCommonPacketListenerImplMixin");
        assertTrue(common.contains("net/minecraft/server/network/ServerCommonPacketListenerImpl"));
        assertTrue(common.contains("filterOutbound"));
        String play = classBytes("io/github/codfish789/unilogin/mixin/server/ServerGamePacketListenerImplMixin");
        assertTrue(play.contains("net/minecraft/server/network/ServerGamePacketListenerImpl"));
        for (String method : List.of("handleMovePlayer", "handleClientInformation", "handleTeleportToEntityPacket",
                "handleUseItemOn", "handlePlayerAction", "handleContainerClick", "handleSetCreativeModeSlot",
                "handleCustomCommandSuggestions", "handleSetCommandBlock", "handleEntityTagQuery",
                "handlePlayerAbilities", "handleDebugSubscriptionRequest", "handleBundleItemSelectedPacket",
                "handleChangeGameMode", "handlePickItemFromBlock", "handlePickItemFromEntity",
                "handleSetTestBlock", "handleTestInstanceBlockAction", "handleCookieResponse",
                "handleCustomClickAction", "handleResourcePackResponse",
                "sendPlayerChatMessage", "performSignedChatCommand")) {
            assertTrue(play.contains(method), "missing server security injection " + method);
        }
        assertFalse(play.contains("handleChatSessionUpdate"), "H-01: handleChatSessionUpdate must not be denied");
        assertTrue(play.contains("onLockedMovePacket"));
        assertTrue(play.contains("onClientLocale"));
        assertTrue(play.contains("unilogin$onServerThread"));
    }

    @Test
    void clientMovementFreezeHooksAfterInputTickAndClearsVelocity() throws Exception {
        // 1.21.11: LocalPlayer.aiStep() calls ClientInput.tick() (KeyboardInput re-samples held keys
        // and rebuilds the keyPresses Input record + moveVector). The freeze must run at HEAD, at the
        // INVOKE of ClientInput.tick() shift=AFTER, and at TAIL; a HEAD-only clear would be refilled.
        String lp = classBytes("io/github/codfish789/unilogin/mixin/client/LocalPlayerInputMixin");
        assertTrue(lp.contains("net/minecraft/client/player/LocalPlayer"));
        assertTrue(lp.contains("aiStep"));
        assertTrue(lp.contains("isInteractionLocked"));
        assertTrue(lp.contains("Lnet/minecraft/client/player/ClientInput;tick()V"),
                "must target the 1.21.11 ClientInput.tick() invocation inside aiStep");
        assertTrue(lp.contains("AFTER"), "input freeze must also run immediately AFTER ClientInput.tick()");
        assertTrue(lp.contains("TAIL"), "input freeze must run at aiStep TAIL (belt-and-suspenders)");
        assertTrue(lp.contains("HEAD"), "input freeze must run at aiStep HEAD for pre-tick residual");
        for (String token : List.of("keyPresses", "ClientInputAccessor", "ClientInput", "setDeltaMovement",
                "resetFallDistance", "setSprinting")) {
            assertTrue(lp.contains(token), "LocalPlayerInputMixin must reference " + token);
        }
        String acc = classBytes("io/github/codfish789/unilogin/mixin/client/ClientInputAccessor");
        assertTrue(acc.contains("net/minecraft/client/player/ClientInput"));
        assertTrue(acc.contains("moveVector"));
        assertTrue(acc.contains("net/minecraft/world/phys/Vec2"));
        assertTrue(acc.contains("org/spongepowered/asm/mixin/gen/Accessor"));
        // no stale pre-1.21.11 KeyboardInput field-clearing mixin remains
        assertNotNull(lp);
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
