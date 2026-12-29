package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * task-78 security policy tables: the P0 spectator-teleport packet must be denied, the C2S
 * allow/deny sets must be disjoint and small, every named class must be a real 1.20.1 game packet,
 * and the pre-void S2C filter must cover world/entity/position data without dropping login,
 * respawn, chat/title/actionbar, keep-alive, custom payload or command-tree packets.
 */
class IsolationSecurityPolicyTest {
    private static Class<?> packetClass(String simpleName) throws Exception {
        return Class.forName("net.minecraft.network.protocol.game." + simpleName);
    }

    @Test
    void spectatorTeleportIsDeniedAndNotAllowed() {
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundTeleportToEntityPacket"),
                "P0: vanilla spectator teleport-to-entity must be denied while locked");
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundTeleportToEntityPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundBlockEntityTagQuery"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundEntityTagQuery"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundSetCreativeModeSlotPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundUseItemOnPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundPlayerActionPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundMovePlayerPacket"),
                "position packets are handled by the dedicated snap-back guard");
    }

    @Test
    void allowAndDenySetsAreDisjointAndMinimal() {
        Set<String> overlap = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        overlap.retainAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        assertTrue(overlap.isEmpty(), "allow/deny overlap: " + overlap);
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size() <= 10,
                "locked C2S allow-list stays minimal: " + IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        for (String allowed : new String[]{"ServerboundAcceptTeleportationPacket", "ServerboundKeepAlivePacket",
                "ServerboundClientInformationPacket", "ServerboundCustomPayloadPacket",
                "ServerboundChatCommandPacket", "ServerboundChatPacket", "ServerboundCommandSuggestionPacket",
                "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket"}) {
            assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.contains(allowed), "auth/chat-session plumbing allowed: " + allowed);
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allowed), "must not deny chat session plumbing: " + allowed);
        }
        // Interactive/creative/world-read/query packets are never in the allow-list.
        for (String denied : new String[]{"ServerboundSetCarriedItemPacket", "ServerboundEditBookPacket",
                "ServerboundSignUpdatePacket", "ServerboundSetBeaconPacket", "ServerboundSelectTradePacket",
                "ServerboundRenameItemPacket", "ServerboundPlaceRecipePacket", "ServerboundPaddleBoatPacket",
                "ServerboundMoveVehiclePacket", "ServerboundPlayerAbilitiesPacket", "ServerboundPlayerInputPacket",
                "ServerboundPlayerCommandPacket", "ServerboundClientCommandPacket", "ServerboundResourcePackPacket",
                "ServerboundContainerClickPacket", "ServerboundInteractPacket", "ServerboundUseItemPacket",
                "ServerboundSeenAdvancementsPacket", "ServerboundSetStructureBlockPacket",
                "ServerboundSetJigsawBlockPacket", "ServerboundJigsawGeneratePacket",
                "ServerboundSetCommandBlockPacket", "ServerboundSetCommandMinecartPacket",
                "ServerboundChangeDifficultyPacket", "ServerboundLockDifficultyPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(denied), "must deny " + denied);
        }
    }

    @Test
    void everyPolicyNameIsAReal1201GamePacket() throws Exception {
        Set<String> all = new HashSet<>();
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        all.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        int checked = 0;
        for (String name : all) {
            Class<?> c = packetClass(name);
            assertTrue(c != null && c.getSimpleName().equals(name), "not a real packet class: " + name);
            checked++;
        }
        assertTrue(checked >= 98, "policy covers C2S allow/deny + pre-void/info S2C sets: " + checked);
    }

    @Test
    void lockedInfoFilterCoversBossBarTeamScoreboardOtherChatAndHeader() {
        for (String drop : new String[]{"ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
                "ClientboundSetObjectivePacket", "ClientboundSetDisplayObjectivePacket",
                "ClientboundSetScorePacket", "ClientboundTabListPacket",
                "ClientboundDisguisedChatPacket", "ClientboundCustomChatCompletionsPacket",
                "ClientboundPlayerCombatKillPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(drop), "must drop while locked: " + drop);
        }
        // [H-01] Signed player chat is suppressed upstream at sendPlayerChatMessage HEAD (not send()).
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundPlayerChatPacket"),
                "signed player chat must be suppressed at sendPlayerChatMessage HEAD, not dropped in send()");
        // Own system chat + title/actionbar + gameplay/void packets must NOT be in the info drop set.
        for (String keep : new String[]{"ClientboundSystemChatPacket", "ClientboundSetTitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundClearTitlesPacket",
                "ClientboundLevelChunkWithLightPacket", "ClientboundPlayerPositionPacket",
                "ClientboundCustomPayloadPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(keep), "must keep during locked episode: " + keep);
        }
    }

    @Test
    void preVoidFilterCoversWorldDataButKeepsLoginRespawnChatAndReminderPackets() {
        for (String drop : new String[]{"ClientboundLevelChunkWithLightPacket", "ClientboundLightUpdatePacket",
                "ClientboundAddEntityPacket", "ClientboundAddPlayerPacket", "ClientboundPlayerPositionPacket",
                "ClientboundBlockUpdatePacket", "ClientboundSectionBlocksUpdatePacket",
                "ClientboundSetEntityDataPacket", "ClientboundTeleportEntityPacket", "ClientboundSetCameraPacket",
                "ClientboundTagQueryPacket", "ClientboundOpenSignEditorPacket", "ClientboundMapItemDataPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(drop), "must drop pre-void: " + drop);
        }
        for (String keep : new String[]{"ClientboundLoginPacket", "ClientboundRespawnPacket",
                "ClientboundCustomPayloadPacket", "ClientboundKeepAlivePacket",
                "ClientboundSystemChatPacket", "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundSetTitlesAnimationPacket",
                "ClientboundClearTitlesPacket", "ClientboundContainerSetContentPacket",
                "ClientboundContainerSetSlotPacket", "ClientboundCommandsPacket", "ClientboundPlayerAbilitiesPacket",
                "ClientboundSetHealthPacket", "ClientboundSetExperiencePacket", "ClientboundDisconnectPacket",
                "ClientboundSetCarriedItemPacket", "ClientboundSetTimePacket"}) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(keep), "must keep pre-void: " + keep);
        }
    }
}
