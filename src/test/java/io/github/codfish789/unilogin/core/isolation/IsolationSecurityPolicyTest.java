package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * task-76/84/97: pure security lists for the P0 spectator-teleport bypass, P1 pre-void leak and
 * other-player info hiding, adapted to the Minecraft 26.4.1 packet class names (Mojang official
 * names; 26.x has no Yarn/intermediary). The reflection test resolves every policy name against the
 * real 26.4.1 packet classes so a stale 1.21.1 name (e.g. BossBarS2CPacket / TeamS2CPacket /
 * GameJoinS2CPacket) is caught at test time.
 */
class IsolationSecurityPolicyTest {

    @Test
    void preVoidOutboundDropCoversAllWorldDataButKeepsHandshakeAndUi() {
        String[] mustDrop = {
                "ClientboundLevelChunkWithLightPacket", "ClientboundChunksBiomesPacket",
                "ClientboundSectionBlocksUpdatePacket", "ClientboundSetChunkCacheCenterPacket",
                "ClientboundLightUpdatePacket", "ClientboundBlockUpdatePacket", "ClientboundBlockEventPacket",
                "ClientboundBlockEntityDataPacket", "ClientboundBlockDestructionPacket",
                "ClientboundLevelParticlesPacket", "ClientboundLevelEventPacket",
                "ClientboundAddEntityPacket", "ClientboundEntityPositionSyncPacket", "ClientboundMoveEntityPacket",
                "ClientboundSetEntityDataPacket", "ClientboundSetEquipmentPacket", "ClientboundSetEntityMotionPacket",
                "ClientboundEntityEventPacket", "ClientboundExplodePacket", "ClientboundPlayerPositionPacket",
                "ClientboundSetDefaultSpawnPositionPacket", "ClientboundSoundPacket", "ClientboundSoundEntityPacket",
                "ClientboundStopSoundPacket", "ClientboundMapItemDataPacket", "ClientboundForgetLevelChunkPacket",
                "ClientboundInitializeBorderPacket", "ClientboundSetBorderCenterPacket",
                "ClientboundSetBorderSizePacket", "ClientboundTagQueryPacket", "ClientboundOpenSignEditorPacket",
                "ClientboundSetCameraPacket", "ClientboundBundlePacket", "ClientboundMoveVehiclePacket",
                "ClientboundTrackedWaypointPacket", "ClientboundAddEntityMotionPacket",
                "ClientboundTeleportEntityPacket", "ClientboundPlayerRotationPacket"
        };
        for (String n : mustDrop) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must drop pre-void: " + n);
        }
        String[] mustKeep = {
                "ClientboundLoginPacket", "ClientboundRespawnPacket", "ClientboundCustomPayloadPacket",
                "ClientboundKeepAlivePacket", "ClientboundSystemChatPacket", "ClientboundSetTitleTextPacket",
                "ClientboundSetSubtitleTextPacket", "ClientboundSetTitlesAnimationPacket",
                "ClientboundClearTitlesPacket", "ClientboundSetActionBarTextPacket",
                "ClientboundPlayerInfoUpdatePacket", "ClientboundPlayerInfoRemovePacket",
                "ClientboundCommandsPacket", "ClientboundUpdateRecipesPacket",
                "ClientboundContainerSetContentPacket", "ClientboundPlayerAbilitiesPacket",
                "ClientboundGameEventPacket", "ClientboundServerDataPacket", "ClientboundSetHealthPacket",
                "ClientboundSetExperiencePacket", "ClientboundOpenScreenPacket", "ClientboundContainerClosePacket",
                "ClientboundChangeDifficultyPacket", "ClientboundResourcePackPushPacket",
                "ClientboundCooldownPacket", "ClientboundSetHeldSlotPacket"
        };
        for (String n : mustKeep) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must pass pre-void (needed for login/void/UI): " + n);
        }
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(null));
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop("SomethingUnrelatedS2CPacket"));
        assertTrue(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size() >= 50, "broad world-data deny set");
        // The drop set must not accidentally contain any login/UI/handshake packet.
        for (String keep : mustKeep) {
            assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains(keep), keep);
        }
    }

    @Test
    void lockedC2SDeniesEveryDangerousHandlerAndAllowsOnlyMinimalSafeSet() {
        String[] mustDeny = {
                "ServerboundSpectatorActionPacket", "ServerboundTeleportToEntityPacket",
                "ServerboundPlayerAbilitiesPacket", "ServerboundMoveVehiclePacket", "ServerboundPaddleBoatPacket",
                "ServerboundPlayerActionPacket", "ServerboundUseItemOnPacket", "ServerboundUseItemPacket",
                "ServerboundInteractPacket", "ServerboundPlayerInputPacket", "ServerboundMovePlayerPacket",
                "ServerboundSetCreativeModeSlotPacket", "ServerboundContainerClickPacket",
                "ServerboundContainerClosePacket", "ServerboundContainerButtonClickPacket",
                "ServerboundPlaceRecipePacket", "ServerboundPickItemFromBlockPacket",
                "ServerboundPickItemFromEntityPacket", "ServerboundSetCarriedItemPacket",
                "ServerboundRenameItemPacket", "ServerboundSetBeaconPacket", "ServerboundSignUpdatePacket",
                "ServerboundEditBookPacket", "ServerboundSelectTradePacket", "ServerboundEntityTagQueryPacket",
                "ServerboundBlockEntityTagQueryPacket", "ServerboundSeenAdvancementsPacket",
                "ServerboundRecipeBookSeenRecipePacket", "ServerboundRecipeBookChangeSettingsPacket",
                "ServerboundSetCommandBlockPacket", "ServerboundSetCommandMinecartPacket",
                "ServerboundSetStructureBlockPacket", "ServerboundSetJigsawBlockPacket",
                "ServerboundJigsawGeneratePacket", "ServerboundPlayerCommandPacket",
                "ServerboundClientCommandPacket", "ServerboundPunchPacket", "ServerboundAttackPacket",
                "ServerboundResourcePackPacket", "ServerboundPongPacket",
                "ServerboundChangeDifficultyPacket",
                "ServerboundLockDifficultyPacket", "ServerboundSetGameRulePacket", "ServerboundSetTestBlockPacket",
                "ServerboundTestInstanceBlockActionPacket", "ServerboundCustomClickActionPacket",
                "ServerboundContainerSlotStateChangedPacket", "ServerboundSelectBundleItemPacket",
                "ServerboundDebugSubscriptionRequestPacket", "ServerboundChangeGameModePacket"
        };
        for (String n : mustDeny) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), "locked player must be denied: " + n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(n), "denied packet must not be allow-listed: " + n);
        }
        assertEquals(Set.of(
                "ServerboundAcceptTeleportationPacket", "ServerboundChatCommandPacket",
                "ServerboundChatCommandSignedPacket", "ServerboundChatPacket",
                "ServerboundClientInformationPacket", "ServerboundCommandSuggestionPacket",
                "ServerboundCustomPayloadPacket", "ServerboundKeepAlivePacket"),
                IsolationSecurityPolicy.LOCKED_C2S_ALLOW, "minimal locked C2S allow-list");
        // H-01: chat ack / session update are harmless signature-state plumbing and must pass so
        // post-auth signed chat never desyncs.
        assertEquals(Set.of(
                "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket",
                "ServerboundChunkBatchReceivedPacket", "ServerboundClientTickEndPacket",
                "ServerboundConfigurationAcknowledgedPacket", "ServerboundCookieResponsePacket",
                "ServerboundPingRequestPacket", "ServerboundPlayerLoadedPacket"),
                IsolationSecurityPolicy.LOCKED_C2S_PLUMBING, "harmless connection/chat-session plumbing allow-list");
        // H-07: movement + 5 interaction/container packets pass shouldHandleMessage to their dedicated
        // server-thread HEAD cancel-and-resync guards.
        assertEquals(Set.of(
                "ServerboundMovePlayerPacket", "ServerboundPlayerActionPacket",
                "ServerboundUseItemOnPacket", "ServerboundUseItemPacket",
                "ServerboundContainerClickPacket", "ServerboundSetCreativeModeSlotPacket"),
                IsolationSecurityPolicy.LOCKED_C2S_GUARDED, "resync-guarded C2S packets");
        for (String guarded : IsolationSecurityPolicy.LOCKED_C2S_GUARDED) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SGuarded(guarded));
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(guarded), "guarded packet remains denied to vanilla gameplay");
        }
        for (String allow : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allow), "allow-list must not overlap deny: " + allow);
        }
        for (String plumb : IsolationSecurityPolicy.LOCKED_C2S_PLUMBING) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(plumb), "plumbing must not overlap deny: " + plumb);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(plumb), "plumbing is not part of the semantic allow-list");
        }
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundSpectatorActionPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundTeleportToEntityPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundBlockEntityTagQueryPacket"));
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_DENY.size() >= 48, "broad C2S deny set");
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SPlumbing(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SGuarded(null));
    }

    @Test
    void lockedInfoDropCoversOtherPlayerChannelsButLeavesEssentialUiAndPlayerListSync() {
        String[] drop = {
                "ClientboundBossEventPacket",
                "ClientboundCustomChatCompletionsPacket", "ClientboundPlayerCombatKillPacket",
                "ClientboundTabListPacket", "ClientboundDisguisedChatPacket",
                "ClientboundSetDisplayObjectivePacket", "ClientboundSetObjectivePacket",
                "ClientboundSetScorePacket", "ClientboundResetScorePacket", "ClientboundSetPlayerTeamPacket"
        };
        for (String n : drop) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(n), "locked void must drop other-info channel: " + n);
        }
        // H-01: ClientboundPlayerChatPacket is suppressed at sendPlayerChatMessage HEAD (before
        // nextChatIndex / LastSeenMessages mutation), NOT dropped post-state inside send().
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundPlayerChatPacket"),
                "signed player chat must be suppressed before send(), not in LOCKED_INFO_S2C_DROP");
        // player list / player remove are filtered entry-by-entry (self only) in the runtime filter,
        // never wholesale-dropped; essential login/UI/chat-command/self-state packets stay.
        String[] keep = {
                "ClientboundPlayerInfoUpdatePacket", "ClientboundPlayerInfoRemovePacket",
                "ClientboundSystemChatPacket", "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetTitlesAnimationPacket", "ClientboundClearTitlesPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundKeepAlivePacket",
                "ClientboundCustomPayloadPacket", "ClientboundServerDataPacket",
                "ClientboundChangeDifficultyPacket", "ClientboundSetHealthPacket",
                "ClientboundPlayerAbilitiesPacket", "ClientboundCommandsPacket",
                "ClientboundUpdateRecipesPacket", "ClientboundContainerSetContentPacket",
                "ClientboundSetHeldSlotPacket"
        };
        for (String n : keep) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(n), "essential packet must not be info-dropped: " + n);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundLevelChunkWithLightPacket"),
                "world data is handled by PRE_VOID_S2C_DROP, not info drop");
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(null));
    }

    /**
     * Every policy name must be a real Minecraft 26.4.1 packet class (reflection over the mapped
     * runtime classpath). Catches 1.21.1→26.4.1 class renames that the simple-name tables might
     * have missed (BossBar→BossEvent, Team→SetPlayerTeam, PlayerList→PlayerInfoUpdate, ...).
     */
    @Test
    void policyNamesResolveToReal2641PacketClasses() throws Exception {
        String[] prefixes = {
                "net.minecraft.network.protocol.game.",
                "net.minecraft.network.protocol.common.",
                "net.minecraft.network.protocol.ping.",
                "net.minecraft.network.protocol.cookie."
        };
        List<String> all = new ArrayList<>();
        all.addAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_PLUMBING);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_GUARDED);
        all.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        ClassLoader cl = IsolationSecurityPolicyTest.class.getClassLoader();
        Class<?> packetBase = Class.forName("net.minecraft.network.protocol.Packet", false, cl);
        for (String n : all) {
            Class<?> found = null;
            for (String p : prefixes) {
                try {
                    found = Class.forName(p + n, false, cl);
                    break;
                } catch (ClassNotFoundException ignored) {
                    // try next package
                }
            }
            assertNotNull(found, "26.4.1 packet class missing for policy entry: " + n);
            assertEquals(n, found.getSimpleName());
            assertTrue(packetBase.isAssignableFrom(found), n + " is not a Packet");
        }
        // 1.21.1-era names must be gone in 26.4.1 (a re-add would silently not match runtime classes).
        for (String gone : new String[]{"BlockUpdateS2CPacket", "BossBarS2CPacket", "TeamS2CPacket",
                "PlayerListS2CPacket", "GameJoinS2CPacket", "OverlayMessageS2CPacket",
                "ClientOptionsC2SPacket", "SpectatorTeleportC2SPacket", "ChunkDataS2CPacket"}) {
            boolean exists = false;
            for (String p : prefixes) {
                try {
                    Class.forName(p + gone, false, cl);
                    exists = true;
                } catch (ClassNotFoundException ignored) {
                    // expected
                }
            }
            assertFalse(exists, "26.4.1 no longer has 1.21.1 packet class (policy should use the new name): " + gone);
        }
        // no duplicate names across the mutually exclusive lists
        Set<String> disjoint = new HashSet<>(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        disjoint.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        assertEquals(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size() + IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size(),
                disjoint.size(), "pre-void drop set and info drop set must be disjoint");
    }
}
