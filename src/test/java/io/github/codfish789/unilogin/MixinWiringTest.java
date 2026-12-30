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
 * classpath: mixin configs are split into logical server ({@code "mixins"}) and client-only
 * ({@code "client"}) lists, the refmap maps every compiled target to its SRG name, and the compiled
 * mixin bytecode declares the expected targets/handlers with no cross-side class references.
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

    private static void assertMappings(JsonObject ref, String mixinClass, String[][] expected) {
        for (String section : new String[]{"mappings", "searge"}) {
            JsonObject map = "searge".equals(section) ? ref.getAsJsonObject("data").getAsJsonObject(section)
                    : ref.getAsJsonObject(section);
            assertNotNull(map, "refmap section " + section);
            JsonObject entry = map.getAsJsonObject(mixinClass);
            assertNotNull(entry, section + ": missing mixin class " + mixinClass);
            for (String[] kv : expected) {
                assertEquals(kv[1], entry.get(kv[0]).getAsString(), section + ": " + kv[0] + " -> SRG");
            }
        }
    }

    @Test
    void logicalServerMixinsAlsoCoverLanAndClientMixinsStayClientOnly() throws Exception {
        JsonObject server = JsonParser.parseString(resource("/unilogin.mixins.json")).getAsJsonObject();
        assertTrue(server.get("required").getAsBoolean());
        assertEquals("0.8", server.get("minVersion").getAsString());
        assertEquals("JAVA_17", server.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.mixin", server.get("package").getAsString());
        assertEquals("unilogin.refmap.json", server.get("refmap").getAsString());
        assertEquals(1, server.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        assertFalse(server.has("server"), "physical server lists omit integrated LAN hosts");
        assertFalse(server.has("client"));
        String serverList = server.getAsJsonArray("mixins").toString();
        assertTrue(serverList.contains("ServerLoginPacketListenerImplMixin"), "login guard mixin (server list)");
        assertTrue(serverList.contains("ServerGamePacketListenerImplMixin"), "network guard mixin (server list)");
        assertEquals(2, server.getAsJsonArray("mixins").size());

        JsonObject client = JsonParser.parseString(resource("/unilogin.client.mixins.json")).getAsJsonObject();
        assertTrue(client.get("required").getAsBoolean());
        assertEquals("JAVA_17", client.get("compatibilityLevel").getAsString());
        assertEquals("io.github.codfish789.unilogin.client.mixin", client.get("package").getAsString());
        assertEquals("unilogin.refmap.json", client.get("refmap").getAsString());
        assertEquals(1, client.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        assertEquals(0, client.get("mixins") == null ? 0 : client.getAsJsonArray("mixins").size());
        String clientList = client.getAsJsonArray("client").toString();
        assertTrue(clientList.contains("MultiPlayerGameModeMixin"), "local interaction lock mixin");
        assertTrue(clientList.contains("CredentialCommandMixin"));
        assertEquals(2, client.getAsJsonArray("client").size());
        assertFalse(clientList.contains("Server"), "client config must not reference server mixins");
        assertFalse(clientList.contains("MinecraftMixin"), "Minecraft is already loaded when the client mixin config is prepared");
    }

    @Test
    void refmapCoversServerAndClientTargetsWithForge47SRGNames() throws Exception {
        JsonObject ref = JsonParser.parseString(resource("/unilogin.refmap.json")).getAsJsonObject();
        assertMappings(ref, "io/github/codfish789/unilogin/mixin/ServerLoginPacketListenerImplMixin", new String[][]{
                {"handleAcceptedLogin", "m_10055_"}
        });
        assertMappings(ref, "io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin", new String[][]{
                {"tick", "m_9933_"},
                {"handleCustomCommandSuggestions", "m_7741_"},
                {"handlePlayerAction", "m_7502_"},
                {"handleUseItemOn", "m_6371_"},
                {"handleUseItem", "m_5760_"},
                {"handleMovePlayer", "m_7185_"},
                {"handleInteract", "m_6946_"},
                {"handleContainerClick", "m_5914_"},
                {"handleContainerButtonClick", "m_6557_"},
                {"handleSetCreativeModeSlot", "m_5964_"},
                {"handlePickItem", "m_7965_"},
                {"handlePlayerCommand", "m_5681_"},
                {"onDisconnect", "m_7026_"},
                {"send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
                        "m_243119_(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V"},
                {"sendPlayerChatMessage", "m_245431_"},
                {"performChatCommand", "m_246958_"},
                {"Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)I",
                        "Lnet/minecraft/commands/Commands;m_242674_(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)I"},
                {"handleClientInformation", "m_5617_"},
                {"handleTeleportToEntityPacket", "m_6936_"},
                {"handlePlayerInput", "m_5918_"},
                {"handleMoveVehicle", "m_5659_"},
                {"handlePlayerAbilities", "m_6828_"},
                {"handleRecipeBookSeenRecipePacket", "m_7411_"},
                {"handleRecipeBookChangeSettingsPacket", "m_7982_"},
                {"handleSeenAdvancements", "m_6947_"},
                {"handleResourcePackResponse", "m_7529_"},
                {"handleAnimate", "m_7953_"},
                {"handleClientCommand", "m_6272_"},
                {"handleContainerClose", "m_7951_"},
                {"handlePlaceRecipe", "m_7191_"}
        });
        // task-79 deny-by-default audit + H-01/H-06 chat/bundle guards (handleChatAck & handleChatSessionUpdate removed).
        assertTrue(ref.getAsJsonObject("mappings")
                .getAsJsonObject("io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin")
                .size() >= 45, "refmap must map every compiled server guard target");
        assertMappings(ref, "io/github/codfish789/unilogin/client/mixin/CredentialCommandMixin", new String[][]{
                {"sendCommand", "m_246623_"}, {"sendUnsignedCommand", "m_246979_"}
        });
        assertMappings(ref, "io/github/codfish789/unilogin/client/mixin/MultiPlayerGameModeMixin", new String[][]{
                {"startDestroyBlock", "m_105269_"},
                {"continueDestroyBlock", "m_105283_"},
                {"destroyBlock", "m_105267_"},
                {"stopDestroyBlock", "m_105276_"},
                {"useItemOn", "m_233732_"},
                {"useItem", "m_233721_"},
                {"attack", "m_105223_"},
                {"interact", "m_105226_"},
                {"interactAt", "m_105230_"}
        });
    }

    @Test
    void mixinBytecodeDeclaresExpectedTargetsHandlersAndNoCrossSideReferences() throws Exception {
        String login = classAscii("/io/github/codfish789/unilogin/mixin/ServerLoginPacketListenerImplMixin.class");
        assertTrue(login.contains("net/minecraft/server/network/ServerLoginPacketListenerImpl"), "login target");
        assertTrue(login.contains("handleAcceptedLogin"), "login target method");
        assertTrue(login.contains("org/spongepowered/asm/mixin/Mixin"), "@Mixin present");
        assertTrue(login.contains("org/spongepowered/asm/mixin/injection/Inject"), "@Inject present");
        assertTrue(login.contains("HEAD"), "@At HEAD present");
        assertTrue(login.contains("cancellable"), "cancellable=true present");
        assertTrue(login.contains("unilogin$rejectDuplicateLogin"), "login handler method");
        assertFalse(login.contains("net/minecraft/client/"), "no client classes in login mixin");

        String server = classAscii("/io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin.class");
        for (String m : new String[]{"handleCustomCommandSuggestions", "handlePlayerAction", "handleUseItemOn",
                "handleUseItem", "handleMovePlayer", "handleInteract", "handleContainerClick",
                "handleContainerButtonClick", "handleSetCreativeModeSlot", "handlePickItem", "handlePlayerCommand",
                "onDisconnect", "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V",
                "sendPlayerChatMessage", "performChatCommand",
                "handleClientInformation", "handleTeleportToEntityPacket",
                "handlePlayerInput", "handlePlayerAbilities",
                "handleResourcePackResponse", "handleClientCommand", "handleAnimate"}) {
            assertTrue(server.contains(m), "server guard target " + m);
        }
        assertFalse(server.contains("handleChatSessionUpdate"), "H-01: must not drop ServerboundChatSessionUpdatePacket");
        assertFalse(server.contains("handleChatAck"), "H-01: must not drop ServerboundChatAckPacket");
        assertTrue(server.contains("org/spongepowered/asm/mixin/injection/Inject"), "@Inject present");
        assertTrue(server.contains("HEAD"), "@At HEAD present");
        assertTrue(server.contains("cancellable"), "cancellable=true present");
        assertTrue(server.contains("BlockResync"), "resync helper referenced");
        assertFalse(server.contains("net/minecraft/client/"), "no client classes in server mixin");

        String gameMode = classAscii("/io/github/codfish789/unilogin/client/mixin/MultiPlayerGameModeMixin.class");
        assertTrue(gameMode.contains("net/minecraft/client/multiplayer/MultiPlayerGameMode"), "client target game mode");
        for (String m : new String[]{"startDestroyBlock", "continueDestroyBlock", "destroyBlock", "stopDestroyBlock",
                "useItemOn", "useItem", "attack", "interact", "interactAt"}) {
            assertTrue(gameMode.contains(m), "client guard target " + m);
        }
        assertFalse(gameMode.contains("net/minecraft/server/"), "no server classes in client mixin");


        String connector = classAscii("/io/github/codfish789/unilogin/mixin/UniLoginMixinConnector.class");
        assertTrue(connector.contains("org/spongepowered/asm/mixin/connect/IMixinConnector"), "connector interface");
        assertTrue(connector.contains("unilogin.mixins.json"), "connector registers the server config");
        assertTrue(connector.contains("unilogin.client.mixins.json"), "connector registers the client config");
        assertFalse(connector.contains("DEDICATED_SERVER"), "logical server guards are required on both distributions");
        String mod = classAscii("/io/github/codfish789/unilogin/UniLoginMod.class");
        assertFalse(mod.contains("org/spongepowered/asm/mixin/Mixins"), "never register mixins late at mod construction");
    }
}
