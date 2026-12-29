package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-76/81/82 pure policy tests for the locked-player security tables (NeoForge 1.21.1
 * official packet/handler names). The runtime packet filter mirrors these tables with
 * {@code instanceof}; the server start logs a reflection self-check of the actual 1.21.1
 * handler methods against {@link IsolationSecurityPolicy#missingHandlers(Set)}.
 */
class IsolationSecurityPolicyTest {
    @Test
    void c2sTablesAreDisjointAndCoverTheDangerousHandlers() {
        Set<String> allow = IsolationSecurityPolicy.LOCKED_C2S_ALLOW;
        Set<String> deny = IsolationSecurityPolicy.LOCKED_C2S_DENY;
        assertFalse(allow.isEmpty());
        assertFalse(deny.isEmpty());
        Set<String> overlap = new HashSet<>(allow);
        overlap.retainAll(deny);
        assertTrue(overlap.isEmpty(), "allow/deny must be disjoint: " + overlap);
        // vanilla spectate teleport must be denied
        assertTrue(deny.contains("handleTeleportToEntityPacket"), "vanilla spectate packet must be denied for locked players");
        // Vanilla keep-alive / chat commands / commands / custom payload / locale / chat session update stay allowed (H-01)
        for (String a : List.of("handleKeepAlive", "handlePong", "handleCustomPayload", "handleChat",
                "handleChatCommand", "handleSignedChatCommand", "handleChatAck", "handleChatSessionUpdate",
                "handleClientInformation", "handleAcceptTeleportPacket",
                "handleChunkBatchReceived", "handleAcceptPlayerLoad", "handleClientTickEnd")) {
            assertTrue(allow.contains(a), "expected allow: " + a);
            assertFalse(deny.contains(a), "must not deny: " + a);
        }
        // movement is allowed only through the special look-only guard (not a blanket deny)
        assertTrue(allow.contains("handleMovePlayer"));
        assertFalse(deny.contains("handleMovePlayer"));
        // dangerous actions / queries / creative / commands
        for (String d : List.of("handlePlayerAction", "handleUseItemOn", "handleUseItem", "handleInteract",
                "handleContainerClick", "handleSetCreativeModeSlot", "handleContainerButtonClick",
                "handlePickItemFromBlock", "handlePickItemFromEntity",
                "handleSetCarriedItem", "handlePlayerCommand", "handlePlayerInput", "handleMoveVehicle",
                "handleSetCommandBlock", "handleSetCommandMinecart", "handleSetStructureBlock", "handleSetJigsawBlock",
                "handleJigsawGenerate", "handleEditBook", "handleEntityTagQuery", "handleBlockEntityTagQuery",
                "handleCustomCommandSuggestions", "handleSeenAdvancements", "handlePlayerAbilities",
                "handleChangeDifficulty", "handleLockDifficulty", "handleClientCommand",
                "handleRecipeBookSeenRecipePacket", "handleRecipeBookChangeSettingsPacket", "handleSignUpdate",
                "handleDebugSubscriptionRequest", "handlePaddleBoat", "handlePlaceRecipe",
                "handleBundleItemSelectedPacket", "handleChangeGameMode", "handleSetTestBlock",
                "handleTestInstanceBlockAction", "handleCookieResponse", "handleCustomClickAction",
                "handleResourcePackResponse")) {
            assertTrue(deny.contains(d), "expected deny: " + d);
        }
        assertEquals(allow.size() + deny.size(), IsolationSecurityPolicy.allC2SHandlers().size());
    }

    @Test
    void handlerVerificationDetectsMissingAndUnaccountedHandlers() {
        Set<String> all = new HashSet<>(IsolationSecurityPolicy.allC2SHandlers());
        assertTrue(IsolationSecurityPolicy.missingHandlers(all).isEmpty(), "full table must verify cleanly");
        Set<String> partial = new HashSet<>(all);
        partial.remove("handleTeleportToEntityPacket");
        partial.remove("handleMovePlayer");
        List<String> missing = IsolationSecurityPolicy.missingHandlers(partial);
        assertTrue(missing.contains("handleTeleportToEntityPacket"));
        assertTrue(missing.contains("handleMovePlayer"));
        assertEquals(2, missing.size());
        assertEquals(IsolationSecurityPolicy.allC2SHandlers().size(), IsolationSecurityPolicy.missingHandlers(null).size());

        Set<String> actual = new HashSet<>(all);
        actual.add("handleBrandNewVanillaPacket");
        List<String> unaccounted = IsolationSecurityPolicy.unaccountedHandlers(actual);
        assertEquals(List.of("handleBrandNewVanillaPacket"), unaccounted);
        assertTrue(IsolationSecurityPolicy.unaccountedHandlers(all).isEmpty());
    }

    @Test
    void preVoidOutboundTableDropsWorldDataButKeepsLoginFlowPackets() {
        Set<String> drop = IsolationSecurityPolicy.PRE_VOID_S2C_DROP;
        for (String c : List.of("ClientboundLevelChunkWithLightPacket", "ClientboundLightUpdatePacket",
                "ClientboundBlockUpdatePacket", "ClientboundSectionBlocksUpdatePacket",
                "ClientboundAddEntityPacket", "ClientboundPlayerPositionPacket",
                "ClientboundSetDefaultSpawnPositionPacket", "ClientboundSoundPacket",
                "ClientboundSetEntityDataPacket", "ClientboundForgetLevelChunkPacket")) {
            assertTrue(drop.contains(c), "pre-void drop must include " + c);
        }
        // packets required to complete login / show reminders / chat must never be dropped here
        for (String keep : List.of("ClientboundLoginPacket", "ClientboundRespawnPacket", "ClientboundKeepAlivePacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket", "ClientboundSetActionBarTextPacket",
                "ClientboundSetTitlesAnimationPacket", "ClientboundClearTitlesPacket", "ClientboundSystemChatPacket",
                "ClientboundPlayerInfoUpdatePacket", "ClientboundCustomPayloadPacket", "ClientboundCommandsPacket")) {
            assertFalse(drop.contains(keep), "pre-void filter must not drop " + keep);
        }
        assertFalse(drop.contains("ClientboundBossEventPacket"), "bossbar handled by locked-info table");
    }

    @Test
    void lockedInfoOutboundTableHidesOtherPlayerMetadata() {
        Set<String> hide = IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP;
        for (String c : List.of("ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
                "ClientboundSetObjectivePacket", "ClientboundSetScorePacket", "ClientboundSetDisplayObjectivePacket",
                "ClientboundResetScorePacket", "ClientboundTabListPacket",
                "ClientboundDisguisedChatPacket", "ClientboundPlayerCombatKillPacket")) {
            assertTrue(hide.contains(c), "locked-info hide must include " + c);
        }
        assertFalse(hide.contains("ClientboundPlayerChatPacket"),
                "H-01: signed chat must be intercepted at sendPlayerChatMessage HEAD, not dropped at packet layer");
        for (String keep : List.of("ClientboundLoginPacket", "ClientboundRespawnPacket", "ClientboundSetActionBarTextPacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket", "ClientboundSystemChatPacket",
                "ClientboundPlayerInfoUpdatePacket", "ClientboundPlayerInfoRemovePacket", "ClientboundKeepAlivePacket")) {
            assertFalse(hide.contains(keep), "locked-info table must keep " + keep + " (player_info is self-filtered)");
        }
    }
}
