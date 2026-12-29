package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * task-79 / task-76 security policy: the locked C2S deny list must include spectator teleport and
 * every movement/world-read/interact/create/query packet, must be disjoint from the minimal
 * allow-list, and the pre-void S2C allow/drop sets must never overlap.
 */
class IsolationSecurityPolicyTest {

    @Test
    void spectatorTeleportAndAllDangerousC2SHandlersAreDenied() {
        // P0-1 from the security audit: Fabric SpectatorTeleportC2SPacket == NeoForge ServerboundTeleportToEntityPacket
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundTeleportToEntityPacket"),
                "spectator teleport must be denied for locked void spectators");
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundTeleportToEntityPacket"));
        // movement / input / vehicle / abilities
        for (String n : new String[]{"ServerboundMovePlayerPacket", "ServerboundPlayerInputPacket",
                "ServerboundMoveVehiclePacket", "ServerboundPlayerAbilitiesPacket",
                "ServerboundPlayerCommandPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), n);
        }
        // interaction / creation / inventory / query / recipe / block editors
        for (String n : new String[]{"ServerboundPlayerActionPacket", "ServerboundUseItemPacket",
                "ServerboundUseItemOnPacket", "ServerboundInteractPacket", "ServerboundSetCreativeModeSlotPacket",
                "ServerboundContainerClickPacket", "ServerboundContainerButtonClickPacket",
                "ServerboundContainerClosePacket", "ServerboundPickItemPacket", "ServerboundSetCarriedItemPacket",
                "ServerboundEntityTagQuery", "ServerboundBlockEntityTagQuery", "ServerboundRecipeBookSeenRecipePacket",
                "ServerboundRecipeBookChangeSettingsPacket", "ServerboundPlaceRecipePacket",
                "ServerboundEditBookPacket", "ServerboundSignUpdatePacket", "ServerboundSetCommandBlockPacket",
                "ServerboundSetStructureBlockPacket", "ServerboundSetJigsawBlockPacket",
                "ServerboundSetBeaconPacket", "ServerboundRenameItemPacket", "ServerboundSelectTradePacket",
                "ServerboundClientCommandPacket",
                "ServerboundResourcePackPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), n);
        }
        // H-01: cryptographic chat session/ack packets must never be dropped.
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundChatSessionUpdatePacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundChatAckPacket"));
    }

    @Test
    void allowListIsMinimalAndDisjointFromDenyList() {
        Set<String> overlap = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        overlap.retainAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        assertTrue(overlap.isEmpty(), "allow/deny overlap: " + overlap);
        assertEquals(9, IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size(), "minimal allow-list + H-01 chat session/ack");
        for (String n : new String[]{"ServerboundAcceptTeleportationPacket", "ServerboundChatPacket",
                "ServerboundChatCommandPacket", "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket",
                "ServerboundClientInformationPacket",
                "ServerboundCustomPayloadPacket", "ServerboundKeepAlivePacket",
                "ServerboundCommandSuggestionPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed(n), n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(n), n);
        }
        // Everything outside both sets is denied by default at the handler layer (not in allow).
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundPongPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundResourcePackPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundTeleportToEntityPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(null));
    }

    @Test
    void preVoidS2CAllowAndDropSetsAreDisjoint() {
        Set<String> overlap = new HashSet<>(IsolationSecurityPolicy.PRE_VOID_S2C_ALLOW);
        overlap.retainAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP_SAMPLES);
        assertTrue(overlap.isEmpty(), "pre-void allow/drop overlap: " + overlap);
        // world data / entities / position / respawn / spawn / chunk center / borders must be dropped
        for (String n : new String[]{"ClientboundLevelChunkWithLightPacket", "ClientboundChunksBiomesPacket",
                "ClientboundLightUpdatePacket", "ClientboundForgetLevelChunkPacket", "ClientboundAddEntityPacket",
                "ClientboundAddPlayerPacket", "ClientboundAddExperienceOrbPacket", "ClientboundRemoveEntitiesPacket",
                "ClientboundSetEntityDataPacket", "ClientboundSetEquipmentPacket", "ClientboundSetEntityMotionPacket",
                "ClientboundMoveEntityPacket", "ClientboundTeleportEntityPacket", "ClientboundBlockUpdatePacket",
                "ClientboundBlockEntityDataPacket", "ClientboundLevelParticlesPacket", "ClientboundSoundPacket",
                "ClientboundMapItemDataPacket", "ClientboundOpenSignEditorPacket", "ClientboundSetCameraPacket",
                "ClientboundPlayerPositionPacket", "ClientboundRespawnPacket",
                "ClientboundSetDefaultSpawnPositionPacket", "ClientboundSetChunkCacheCenterPacket",
                "ClientboundSetBorderCenterPacket", "ClientboundInitializeBorderPacket",
                "ClientboundBundlePacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(n), n);
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CAllowed(n), n);
        }
        // login/auth/UI packets are explicitly allowed through the pre-void window
        for (String n : new String[]{"ClientboundLoginPacket", "ClientboundCustomPayloadPacket",
                "ClientboundKeepAlivePacket", "ClientboundSystemChatPacket", "ClientboundSetTitleTextPacket",
                "ClientboundSetSubtitleTextPacket", "ClientboundSetTitlesAnimationPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundPlayerInfoUpdatePacket",
                "ClientboundRecipePacket", "ClientboundUpdateTagsPacket", "ClientboundCommandsPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CAllowed(n), n);
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(n), n);
        }
    }
}
