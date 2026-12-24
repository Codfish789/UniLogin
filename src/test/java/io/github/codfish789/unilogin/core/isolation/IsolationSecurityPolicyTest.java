package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * 1.18.2-Forge security policy tables (task-78/82/93/96/104):
 * the P0 spectator-teleport packet must be denied; the C2S allow/deny sets must be disjoint and
 * cover every real 1.18.2 serverbound play packet; every named class must be a real 1.18.2 game
 * packet; the pre-void S2C filter must cover world/entity/position data without dropping login,
 * respawn, chat/title/actionbar, keep-alive, custom payload or command-tree packets.
 *
 * <p>1.18.2 has no ServerboundChatCommandPacket, ChatAck or ChatSessionUpdate (commands and chat
 * share ServerboundChatPacket); 1.19+ secure-chat/player-chat/disguised-chat packet classes do not
 * exist. The Forge layer enforces the same lists with class literals in ForgeLockedPacketFilter.</p>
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
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundContainerClickPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundSetCommandBlockPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundPlayerAbilitiesPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundPlayerInputPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundMoveVehiclePacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundMovePlayerPacket"),
                "move packets are allowed only to reach the dedicated hard-freeze/deny handler");
        assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundMovePlayerPacket"));
    }

    @Test
    void allowAndDenySetsAreDisjointAndMinimal() {
        Set<String> overlap = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        overlap.retainAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        assertTrue(overlap.isEmpty(), "allow/deny overlap: " + overlap);
        assertEquals(11, IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size(),
                "1.18.2 locked C2S allow-list is exactly 11 packets: " + IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        for (String allowed : new String[]{"ServerboundAcceptTeleportationPacket", "ServerboundKeepAlivePacket",
                "ServerboundClientInformationPacket", "ServerboundCustomPayloadPacket",
                "ServerboundChatPacket", "ServerboundCommandSuggestionPacket",
                "ServerboundMovePlayerPacket", "ServerboundPlayerActionPacket",
                "ServerboundUseItemOnPacket", "ServerboundUseItemPacket", "ServerboundInteractPacket"}) {
            assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.contains(allowed), "allowed (handler-guarded): " + allowed);
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allowed));
        }
        // Interactive/creative/world-read/query packets are never in the allow-list.
        for (String denied : new String[]{"ServerboundSetCarriedItemPacket", "ServerboundEditBookPacket",
                "ServerboundSignUpdatePacket", "ServerboundSetBeaconPacket", "ServerboundSelectTradePacket",
                "ServerboundRenameItemPacket", "ServerboundPlaceRecipePacket", "ServerboundPaddleBoatPacket",
                "ServerboundMoveVehiclePacket", "ServerboundPlayerAbilitiesPacket", "ServerboundPlayerInputPacket",
                "ServerboundPlayerCommandPacket", "ServerboundClientCommandPacket", "ServerboundResourcePackPacket",
                "ServerboundContainerClickPacket", "ServerboundContainerButtonClickPacket",
                "ServerboundSetCreativeModeSlotPacket", "ServerboundBlockEntityTagQuery",
                "ServerboundEntityTagQuery", "ServerboundSeenAdvancementsPacket",
                "ServerboundSetStructureBlockPacket", "ServerboundSetJigsawBlockPacket",
                "ServerboundJigsawGeneratePacket", "ServerboundSetCommandBlockPacket",
                "ServerboundSetCommandMinecartPacket", "ServerboundChangeDifficultyPacket",
                "ServerboundLockDifficultyPacket", "ServerboundPongPacket", "ServerboundSwingPacket",
                "ServerboundPickItemPacket", "ServerboundContainerClosePacket",
                "ServerboundRecipeBookSeenRecipePacket", "ServerboundRecipeBookChangeSettingsPacket",
                "ServerboundTeleportToEntityPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(denied), "must deny " + denied);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(denied));
        }
    }

    @Test
    void everyPolicyNameIsAReal1182GamePacket() throws Exception {
        Set<String> all = new HashSet<>();
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        all.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        int checked = 0;
        for (String name : all) {
            Class<?> c = packetClass(name);
            assertTrue(c != null && c.getSimpleName().equals(name), "not a real 1.18.2 packet class: " + name);
            checked++;
        }
        assertTrue(checked >= 100, "policy covers C2S allow/deny + pre-void/info S2C sets: " + checked);
    }

    @Test
    void lockedInfoFilterCoversBossBarTeamScoreboardTabAndDeathScreen() {
        for (String drop : new String[]{"ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
                "ClientboundSetObjectivePacket", "ClientboundSetDisplayObjectivePacket",
                "ClientboundSetScorePacket", "ClientboundTabListPacket", "ClientboundPlayerCombatKillPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(drop), "must drop while locked: " + drop);
        }
        // Own chat / title/actionbar / gameplay/void packets must NOT be in the info drop set.
        for (String keep : new String[]{"ClientboundChatPacket", "ClientboundSetTitleTextPacket",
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
                "ClientboundTagQueryPacket", "ClientboundOpenSignEditorPacket", "ClientboundMapItemDataPacket",
                "ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
                "ClientboundSetDisplayObjectivePacket", "ClientboundSetScorePacket",
                "ClientboundBossEventPacket", "ClientboundSetTimePacket", "ClientboundSetSimulationDistancePacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(drop), "must drop pre-void: " + drop);
        }
        for (String keep : new String[]{"ClientboundLoginPacket", "ClientboundRespawnPacket",
                "ClientboundCustomPayloadPacket", "ClientboundKeepAlivePacket", "ClientboundChatPacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundSetTitlesAnimationPacket",
                "ClientboundClearTitlesPacket", "ClientboundContainerSetContentPacket",
                "ClientboundContainerSetSlotPacket", "ClientboundCommandsPacket",
                "ClientboundPlayerAbilitiesPacket", "ClientboundSetHealthPacket",
                "ClientboundSetExperiencePacket", "ClientboundDisconnectPacket",
                "ClientboundSetCarriedItemPacket", "ClientboundTabListPacket"}) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(keep), "must keep pre-void: " + keep);
        }
    }
}
