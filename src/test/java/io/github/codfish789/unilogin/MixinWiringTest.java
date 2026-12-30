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
 * (NeoForge 20.2 runs with official Mojang names at runtime; FML 2.0.17 reads [[mixins]]).</p>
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
        assertFalse(root.has("refmap"), "NeoForge 20.2 uses official names; no refmap should be required");
        assertFalse(root.has("mixins"), "no common/server mixins in the client config");
        assertFalse(root.has("server"), "client ghost mixins must not be in the server list");
        JsonArray client = root.getAsJsonArray("client");
        List<String> names = new ArrayList<>();
        client.forEach(e -> names.add(e.getAsString()));
        assertEquals(List.of("client.ClientPacketListenerMixin", "client.MinecraftMixin", "client.MultiPlayerGameModeMixin", "client.CredentialCommandMixin"), names);
        assertEquals(1, root.getAsJsonObject("injectors").get("defaultRequire").getAsInt());

        String toml = resource("/META-INF/mods.toml");
        assertTrue(toml.contains("[[mixins]]"), "mods.toml must register the mixin configs");
        assertTrue(toml.contains("config=\"unilogin.client.mixins.json\""));
        assertTrue(toml.contains("config=\"unilogin.mixins.json\""), "mods.toml must register the common server guard config");
    }

    @Test
    void commonMixinConfigRegistersServerGuardsOnly() throws Exception {
        String json = resource("/unilogin.mixins.json");
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        assertEquals("io.github.codfish789.unilogin.mixin", root.get("package").getAsString());
        assertTrue(root.get("required").getAsBoolean());
        assertEquals("JAVA_17", root.get("compatibilityLevel").getAsString());
        assertFalse(root.has("refmap"), "NeoForge 20.2 uses official names; no refmap should be required");
        assertFalse(root.has("client"), "server guards must not be in the client list");
        JsonArray mixins = root.getAsJsonArray("mixins");
        List<String> names = new ArrayList<>();
        mixins.forEach(e -> names.add(e.getAsString()));
        assertEquals(List.of("ServerGamePacketListenerImplMixin", "ServerLoginPacketListenerImplMixin",
                "ServerCommonPacketListenerImplMixin"), names);
    }

    @Test
    void serverGuardsTargetLockedTabAndPrePlayDuplicateLogin() throws Exception {
        String tab = classBytes("io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin");
        assertTrue(tab.contains("net/minecraft/server/network/ServerGamePacketListenerImpl"));
        assertTrue(tab.contains("handleCustomCommandSuggestions"));
        assertTrue(tab.contains("net/minecraft/network/protocol/game/ServerboundCommandSuggestionPacket"));
        assertTrue(tab.contains("io/github/codfish789/unilogin/core/LoginGuard"));
        assertTrue(tab.contains("isLocked"));
        String login = classBytes("io/github/codfish789/unilogin/mixin/ServerLoginPacketListenerImplMixin");
        assertTrue(login.contains("net/minecraft/server/network/ServerLoginPacketListenerImpl"));
        assertTrue(login.contains("verifyLoginAndFinishConnectionSetup"));
        assertTrue(login.contains("com/mojang/authlib/GameProfile"));
        assertTrue(login.contains("rejectDuplicateLogin"));
        String guard = classBytes("io/github/codfish789/unilogin/core/LoginGuard");
        assertTrue(guard.contains("rejectDuplicateLogin"));
        assertTrue(guard.contains("isAuthDormant"));
        assertTrue(guard.contains("unilogin.kick.alreadyOnline"));
    }

    @Test
    void serverMixinDenyByDefaultListAndPreVoidGuardsAreWired() throws Exception {
        String b = classBytes("io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin");
        // P0 spectator teleport + every deny-by-default C2S handler target from the security policy
        for (String handler : List.of("handleTeleportToEntityPacket", "handleMovePlayer", "handlePlayerInput",
                "handleMoveVehicle", "handlePlayerAbilities", "handlePlayerAction", "handleUseItemOn", "handleUseItem",
                "handleInteract", "handleContainerClick", "handleContainerButtonClick", "handleSetCreativeModeSlot",
                "handlePickItem", "handlePlayerCommand", "handleRecipeBookSeenRecipePacket",
                "handleRecipeBookChangeSettingsPacket", "handleSeenAdvancements", "handleSetCommandBlock",
                "handleSetCommandMinecart", "handleRenameItem", "handleSetBeaconPacket", "handleSetStructureBlock",
                "handleSetJigsawBlock", "handleJigsawGenerate", "handleSelectTrade", "handleEditBook",
                "handleEntityTagQuery", "handleBlockEntityTagQuery", "handlePaddleBoat", "handleSetCarriedItem",
                "handleAnimate", "handleClientCommand", "handleContainerClose", "handlePlaceRecipe",
                "handleSignUpdate", "handleChangeDifficulty", "handleLockDifficulty",
                "handleConfigurationAcknowledged", "handlePingRequest",
                "sendPlayerChatMessage", "performChatCommand",
                "handleClientInformation", "onDisconnect")) {
            assertTrue(b.contains(handler), "missing server guard target " + handler);
        }
        assertFalse(b.contains("handleChatAck"), "H-01: must not drop ServerboundChatAckPacket");
        assertFalse(b.contains("handleChatSessionUpdate"), "H-01: must not drop ServerboundChatSessionUpdatePacket");
        // pre-void gate arm from the ServerGamePacketListenerImpl constructor; disconnect restore; locale hook
        assertTrue(b.contains("<init>"));
        assertTrue(b.contains("onConnectionCreated"));
        assertTrue(b.contains("onPreDisconnectRestore"));
        assertTrue(b.contains("onClientInformation"));
        assertTrue(b.contains("onLockedMove") && b.contains("onLockedLook"));
        // deny-by-default policy names all appear in the compiled mixin (static reflection parity)
        for (String denied : io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            assertTrue(b.contains(denied) || b.contains("$" + denied), "policy denies unknown packet " + denied);
        }
        // no superclass handlers injected from the ServerGamePacketListenerImpl mixin on 1.20.2
        assertFalse(b.contains("handlePong"));
        assertFalse(b.contains("handleResourcePackResponse"));
        // outbound filter lives on ServerCommonPacketListenerImpl in 1.20.2 and delegates to LockedPacketFilter.filterOutbound
        String c = classBytes("io/github/codfish789/unilogin/mixin/ServerCommonPacketListenerImplMixin");
        assertTrue(c.contains("net/minecraft/server/network/ServerCommonPacketListenerImpl"));
        assertTrue(c.contains("PacketSendListener"));
        assertTrue(c.contains("shouldFilterPreVoidOutbound"));
        assertTrue(c.contains("shouldFilterLockedInfo"));
        assertTrue(c.contains("isIsolationListSyncBypass"));
        assertTrue(c.contains("filterOutbound"));
        assertTrue(c.contains("extractPayload"));
        assertTrue(c.contains("dispatchServerPayload"));
        String f = classBytes("io/github/codfish789/unilogin/core/isolation/LockedPacketFilter");
        assertTrue(f.contains("shouldDropPreVoid"));
        assertTrue(f.contains("shouldDropLockedInfo"));
        assertTrue(f.contains("ClientboundBundlePacket"));
        assertTrue(f.contains("ClientboundPlayerInfoUpdatePacket"));
        assertTrue(f.contains("ClientboundPlayerInfoRemovePacket"));
        assertTrue(f.contains("isOtherPlayerJoinLeaveMessage"));
    }

    @Test
    void clientMovementFreezeUsesMovementInputUpdateAfterInputTick() throws Exception {
        String b = classBytes("io/github/codfish789/unilogin/client/ClientBootstrap");
        assertTrue(b.contains("isInteractionLocked"));
        // the event handler lives in the nested Events listener class registered on the game bus
        String ev = classBytes("io/github/codfish789/unilogin/client/ClientBootstrap$Events");
        assertTrue(ev.contains("net/neoforged/neoforge/client/event/MovementInputUpdateEvent"));
        assertTrue(ev.contains("onMovementInput"));
        assertTrue(ev.contains("shiftKeyDown") && ev.contains("forwardImpulse") && ev.contains("leftImpulse"));
        assertTrue(ev.contains("setDeltaMovement") && ev.contains("setSprinting"));
        assertTrue(ev.contains("getInput"));
        String cfg = resource("/unilogin.client.mixins.json");
        assertTrue(cfg.contains("MinecraftMixin") && cfg.contains("MultiPlayerGameModeMixin"));
        assertTrue(cfg.contains("ClientPacketListenerMixin"));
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
