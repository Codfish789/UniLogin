package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * task-85 security policy tables on real 1.21.1 packet classes: P0 spectator-teleport denied,
 * minimal disjoint C2S allow/deny, pre-void world-data drop covers chunks/entities/positions but
 * keeps login/respawn/chat/title/actionbar/keepalive/custom payload, and locked-info drop covers
 * bossbar/team/scoreboard/other chat/tab header.
 */
class IsolationSecurityPolicyTest {
    private static Class<?> packetClass(String simpleName) throws Exception {
        // initialize=false: packet classes may reference ItemStack/registry statics that need a
        // bootstrapped Minecraft; loading the class without static init still proves it exists.
        // 1.21.1 moved keep-alive / client-settings / custom-payload to the common protocol package.
        ClassNotFoundException last = null;
        for (String pkg : new String[]{"net.minecraft.network.protocol.game.", "net.minecraft.network.protocol.common."}) {
            try {
                return Class.forName(pkg + simpleName, false, IsolationSecurityPolicyTest.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                last = e;
            }
        }
        throw last;
    }

    @Test
    void spectatorTeleportIsDeniedAndAllowListIsMinimal() {
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundTeleportToEntityPacket"),
                "P0: vanilla spectator teleport-to-entity must be denied while locked");
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundTeleportToEntityPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundBlockEntityTagQueryPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundEntityTagQueryPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundSetCreativeModeSlotPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundUseItemOnPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundPlayerActionPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("ServerboundMovePlayerPacket"));
        Set<String> overlap = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        overlap.retainAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        assertTrue(overlap.isEmpty(), "allow/deny overlap: " + overlap);
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size() == 11,
                "locked C2S allow-list stays minimal: " + IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        for (String allowed : new String[]{"ServerboundAcceptTeleportationPacket", "ServerboundKeepAlivePacket",
                "ServerboundClientInformationPacket", "ServerboundCustomPayloadPacket",
                "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket", "ServerboundChatPacket",
                "ServerboundCommandSuggestionPacket", "ServerboundChunkBatchReceivedPacket",
                "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket"}) {
            assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.contains(allowed), "auth/plumbing allowed: " + allowed);
        }
    }

    @Test
    void everyPolicyNameIsAReal1211GamePacket() throws Exception {
        Set<String> all = new HashSet<>();
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        all.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        int checked = 0;
        for (String name : all) {
            Class<?> c = packetClass(name);
            assertTrue(c != null && c.getSimpleName().equals(name), "not a real 1.21.1 packet class: " + name);
            checked++;
        }
        assertTrue(checked >= 100, "policy covers C2S allow/deny + pre-void/info S2C sets: " + checked);
    }

    @Test
    void preVoidFilterCoversWorldDataButKeepsLoginRespawnChatAndReminderPackets() {
        for (String drop : new String[]{"ClientboundLevelChunkWithLightPacket", "ClientboundLightUpdatePacket",
                "ClientboundAddEntityPacket", "ClientboundPlayerPositionPacket", "ClientboundBlockUpdatePacket",
                "ClientboundSectionBlocksUpdatePacket", "ClientboundSetEntityDataPacket",
                "ClientboundTeleportEntityPacket", "ClientboundSetCameraPacket", "ClientboundTagQueryPacket",
                "ClientboundOpenSignEditorPacket", "ClientboundMapItemDataPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(drop), "must drop pre-void: " + drop);
        }
        for (String keep : new String[]{"ClientboundLoginPacket", "ClientboundRespawnPacket",
                "ClientboundCustomPayloadPacket", "ClientboundKeepAlivePacket", "ClientboundSystemChatPacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundSetTitlesAnimationPacket",
                "ClientboundClearTitlesPacket", "ClientboundContainerSetContentPacket",
                "ClientboundContainerSetSlotPacket", "ClientboundCommandsPacket", "ClientboundPlayerAbilitiesPacket",
                "ClientboundSetHealthPacket", "ClientboundSetExperiencePacket", "ClientboundDisconnectPacket",
                "ClientboundSetCarriedItemPacket", "ClientboundSetTimePacket",
                "ClientboundChunkBatchStartPacket", "ClientboundChunkBatchFinishedPacket"}) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(keep), "must keep pre-void: " + keep);
        }
    }

    @Test
    void lockedInfoFilterCoversBossBarTeamScoreboardOtherChatAndHeader() {
        for (String drop : new String[]{"ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
                "ClientboundSetObjectivePacket", "ClientboundSetDisplayObjectivePacket",
                "ClientboundSetScorePacket", "ClientboundResetScorePacket", "ClientboundTabListPacket",
                "ClientboundDisguisedChatPacket",
                "ClientboundCustomChatCompletionsPacket", "ClientboundPlayerCombatKillPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(drop), "must drop while locked: " + drop);
        }
        // Our own system chat + title/actionbar + gameplay/void packets are NOT in the info drop set.
        for (String keep : new String[]{"ClientboundPlayerChatPacket", "ClientboundSystemChatPacket", "ClientboundSetTitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundClearTitlesPacket", "ClientboundLevelChunkWithLightPacket",
                "ClientboundPlayerPositionPacket", "ClientboundCustomPayloadPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(keep), "must keep during locked episode: " + keep);
        }
    }
}
