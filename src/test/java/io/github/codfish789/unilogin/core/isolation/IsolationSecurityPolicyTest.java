package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** task-76 pure security tables: C2S deny-by-default and S2C pre-void drop set for 1.17.1. */
class IsolationSecurityPolicyTest {
    @Test
    void spectatorTeleportAndAllDangerousC2SAreDeniedByDefault() {
        // P0-1: vanilla spectator teleport to entity is explicitly denied for locked players.
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundTeleportToEntityPacket"));
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_DENY.contains("ServerboundTeleportToEntityPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundTeleportToEntityPacket"));
        // A sample of the destructive/read-world C2S packets are denied.
        for (String name : new String[]{"ServerboundSetCreativeModeSlotPacket", "ServerboundContainerClickPacket",
                "ServerboundEntityTagQuery", "ServerboundBlockEntityTagQuery", "ServerboundPlayerAbilitiesPacket",
                "ServerboundSetCommandBlockPacket", "ServerboundSetStructureBlockPacket", "ServerboundSetJigsawBlockPacket",
                "ServerboundRecipeBookSeenRecipePacket", "ServerboundEditBookPacket", "ServerboundSignUpdatePacket",
                "ServerboundMoveVehiclePacket", "ServerboundPlayerCommandPacket", "ServerboundPlayerInputPacket",
                "ServerboundSetCarriedItemPacket", "ServerboundPickItemPacket", "ServerboundSeenAdvancementsPacket",
                "ServerboundClientCommandPacket", "ServerboundSwingPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(name), "denied: " + name);
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(name), "denied: " + name);
        }
        // Unknown/new serverbound packets are denied by default (deny-by-default, not a blocklist).
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundFuturePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(null));
    }

    @Test
    void minimalC2SAllowListKeepsAuthChatCommandsAndGuardedHandlersOnly() {
        for (String name : new String[]{"ServerboundCustomPayloadPacket", "ServerboundClientInformationPacket",
                "ServerboundKeepAlivePacket", "ServerboundAcceptTeleportationPacket", "ServerboundChatPacket",
                "ServerboundCommandSuggestionPacket", "ServerboundMovePlayerPacket", "ServerboundMovePlayerPacket$Pos",
                "ServerboundMovePlayerPacket$PosRot", "ServerboundMovePlayerPacket$Rot",
                "ServerboundMovePlayerPacket$StatusOnly", "ServerboundPlayerActionPacket",
                "ServerboundUseItemOnPacket", "ServerboundUseItemPacket", "ServerboundInteractPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed(name), "allowed: " + name);
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(name), "allowed: " + name);
        }
        Set<String> allowed = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        for (String n : IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            assertFalse(allowed.contains(n), "allow/deny must be disjoint: " + n);
        }
    }

    @Test
    void preVoidDropCoversWorldDataButKeepsLoginAndUiPackets() {
        // World data / entities / position / blocks / particles / sounds / border are dropped.
        for (String name : new String[]{"ClientboundLevelChunkPacket", "ClientboundLightUpdatePacket",
                "ClientboundForgetLevelChunkPacket", "ClientboundSetChunkCacheCenterPacket",
                "ClientboundBlockUpdatePacket", "ClientboundBlockEntityDataPacket", "ClientboundBlockEventPacket",
                "ClientboundSectionBlocksUpdatePacket", "ClientboundAddEntityPacket", "ClientboundAddMobPacket",
                "ClientboundAddPlayerPacket", "ClientboundRemoveEntitiesPacket", "ClientboundMoveEntityPacket$Pos",
                "ClientboundTeleportEntityPacket", "ClientboundSetEntityDataPacket", "ClientboundLevelParticlesPacket",
                "ClientboundSoundPacket", "ClientboundPlayerPositionPacket", "ClientboundSetDefaultSpawnPositionPacket",
                "ClientboundSetTimePacket", "ClientboundInitializeBorderPacket", "ClientboundSetCameraPacket",
                "ClientboundMapItemDataPacket", "ClientboundPingPacket", "ClientboundPlayerLookAtPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(name), "dropped pre-void: " + name);
        }
        // Login / respawn / auth / chat / title / actionbar / inventory / recipe / command tree pass.
        for (String name : new String[]{"ClientboundLoginPacket", "ClientboundRespawnPacket",
                "ClientboundCustomPayloadPacket", "ClientboundKeepAlivePacket", "ClientboundChatPacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetTitlesAnimationPacket", "ClientboundClearTitlesPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundPlayerAbilitiesPacket",
                "ClientboundChangeDifficultyPacket", "ClientboundSetCarriedItemPacket",
                "ClientboundContainerSetContentPacket", "ClientboundContainerSetSlotPacket",
                "ClientboundUpdateRecipesPacket", "ClientboundCommandsPacket", "ClientboundPlayerInfoPacket"}) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(name), "kept pre-void: " + name);
        }
        assertTrue(IsolationSecurityPolicy.isPlayerInfoPacket("ClientboundPlayerInfoPacket"));
        assertFalse(IsolationSecurityPolicy.isPlayerInfoPacket("ClientboundLevelChunkPacket"));
    }

    @Test
    void lockedInfoMetadataIsDroppedBothWhileLockedAndInThePreVoidWindow() {
        // task-96: Team / Scoreboard (sidebar) / BossBar metadata must not reach a locked player
        // (initial lock included) and must be cleared + re-synced around auth.
        for (String name : new String[]{"ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
                "ClientboundSetDisplayObjectivePacket", "ClientboundSetScorePacket", "ClientboundBossEventPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoS2CDrop(name), "locked info drop: " + name);
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(name), "pre-void drop: " + name);
        }
        for (String name : new String[]{"ClientboundLoginPacket", "ClientboundRespawnPacket",
                "ClientboundCustomPayloadPacket", "ClientboundKeepAlivePacket", "ClientboundChatPacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundClearTitlesPacket",
                "ClientboundPlayerInfoPacket", "ClientboundLevelChunkPacket", "ClientboundBlockUpdatePacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoS2CDrop(name), "not locked-info: " + name);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoS2CDrop(null));
    }

    @Test
    void task104LockedChatJoinLeaveDeathAndTabListPolicy() {
        // task-104: Tab header/footer + death screen join the unconditional locked-info drop set;
        // chat stays a selective ClientboundChatPacket classifier (see LockedInfoFilterTest).
        assertTrue(IsolationSecurityPolicy.isLockedInfoS2CDrop("ClientboundTabListPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoS2CDrop("ClientboundPlayerCombatKillPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoS2CDrop("ClientboundChatPacket"));
        assertEquals("ClientboundChatPacket", IsolationSecurityPolicy.CHAT_PACKET);
        for (String key : new String[]{"multiplayer.player.joined", "multiplayer.player.left",
                "multiplayer.player.joined.renamed"}) {
            assertTrue(IsolationSecurityPolicy.isJoinLeaveMessageKey(key), key);
        }
        assertFalse(IsolationSecurityPolicy.isJoinLeaveMessageKey("chat.type.text"));
        assertFalse(IsolationSecurityPolicy.isJoinLeaveMessageKey("death.attack.generic"));
        assertFalse(IsolationSecurityPolicy.isJoinLeaveMessageKey(null));
        for (String key : new String[]{"death.attack.generic", "death.attack.player", "death.fell.assist",
                "death.attack.outOfWorld"}) {
            assertTrue(IsolationSecurityPolicy.isDeathMessageKey(key), key);
        }
        assertFalse(IsolationSecurityPolicy.isDeathMessageKey("unilogin.error.invalid_password"));
        assertFalse(IsolationSecurityPolicy.isDeathMessageKey("multiplayer.player.joined"));
        assertFalse(IsolationSecurityPolicy.isDeathMessageKey(null));
    }
}
