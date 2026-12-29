package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** task-76: pure security lists for the P0 spectator-teleport bypass and P1 pre-void leak. */
class IsolationSecurityPolicyTest {

    @Test
    void preVoidOutboundDropCoversAllWorldDataButKeepsHandshakeAndUi() {
        String[] mustDrop = {
                "ChunkDataS2CPacket", "ChunkBiomeDataS2CPacket", "ChunkDeltaUpdateS2CPacket",
                "ChunkRenderDistanceCenterS2CPacket", "LightUpdateS2CPacket",
                "BlockUpdateS2CPacket", "BlockEventS2CPacket", "BlockEntityUpdateS2CPacket",
                "BlockBreakingProgressS2CPacket", "ParticleS2CPacket", "WorldEventS2CPacket",
                "EntitySpawnS2CPacket", "EntityPositionS2CPacket",
                "EntityS2CPacket", "EntityTrackerUpdateS2CPacket", "EntityEquipmentUpdateS2CPacket",
                "EntityVelocityUpdateS2CPacket", "EntityStatusS2CPacket", "ExplosionS2CPacket",
                "PlayerPositionLookS2CPacket", "PlayerSpawnPositionS2CPacket",
                "PlaySoundS2CPacket", "PlaySoundFromEntityS2CPacket", "StopSoundS2CPacket",
                "MapUpdateS2CPacket", "UnloadChunkS2CPacket", "WorldBorderInitializeS2CPacket",
                "WorldBorderCenterChangedS2CPacket", "WorldBorderSizeChangedS2CPacket",
                "NbtQueryResponseS2CPacket", "SignEditorOpenS2CPacket", "SetCameraEntityS2CPacket",
                "BundleS2CPacket", "VehicleMoveS2CPacket"
        };
        for (String n : mustDrop) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must drop pre-void: " + n);
        }
        String[] mustKeep = {
                "GameJoinS2CPacket", "PlayerRespawnS2CPacket", "CustomPayloadS2CPacket",
                "KeepAliveS2CPacket", "GameMessageS2CPacket", "TitleS2CPacket", "SubtitleS2CPacket",
                "TitleFadeS2CPacket", "ClearTitleS2CPacket", "OverlayMessageS2CPacket",
                "PlayerListS2CPacket", "PlayerRemoveS2CPacket", "CommandTreeS2CPacket",
                "SynchronizeRecipesS2CPacket", "InventoryS2CPacket", "PlayerAbilitiesS2CPacket",
                "GameStateChangeS2CPacket", "ServerMetadataS2CPacket", "HealthUpdateS2CPacket",
                "ExperienceBarUpdateS2CPacket", "OpenScreenS2CPacket", "CloseScreenS2CPacket",
                "DifficultyS2CPacket", "ResourcePackSendS2CPacket"
        };
        for (String n : mustKeep) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must pass pre-void (needed for login/void/UI): " + n);
        }
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(null));
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop("SomethingUnrelatedS2CPacket"));
        assertTrue(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size() >= 40, "broad world-data deny set");
        // The drop set must not accidentally contain any login/UI/handshake packet.
        for (String keep : mustKeep) {
            assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains(keep), keep);
        }
    }

    @Test
    void lockedC2SDeniesEveryDangerousHandlerAndAllowsOnlyMinimalSafeSet() {
        String[] mustDeny = {
                "SpectatorTeleportC2SPacket", // P0-1: vanilla spectator teleport to another player
                "UpdatePlayerAbilitiesC2SPacket", "VehicleMoveC2SPacket", "BoatPaddleStateC2SPacket",
                "PlayerActionC2SPacket", "PlayerInteractBlockC2SPacket", "PlayerInteractItemC2SPacket",
                "PlayerInteractEntityC2SPacket", "PlayerInputC2SPacket", "PlayerMoveC2SPacket",
                "CreativeInventoryActionC2SPacket", "ClickSlotC2SPacket", "CloseHandledScreenC2SPacket",
                "ButtonClickC2SPacket", "CraftRequestC2SPacket", "PickFromInventoryC2SPacket",
                "UpdateSelectedSlotC2SPacket", "RenameItemC2SPacket", "UpdateBeaconC2SPacket",
                "UpdateSignC2SPacket", "BookUpdateC2SPacket", "SelectMerchantTradeC2SPacket",
                "QueryEntityNbtC2SPacket", "QueryBlockNbtC2SPacket", "AdvancementTabC2SPacket",
                "RecipeBookDataC2SPacket", "RecipeCategoryOptionsC2SPacket",
                "UpdateCommandBlockC2SPacket", "UpdateCommandBlockMinecartC2SPacket",
                "UpdateStructureBlockC2SPacket", "UpdateJigsawC2SPacket", "JigsawGeneratingC2SPacket",
                "ClientCommandC2SPacket", "ClientStatusC2SPacket", "HandSwingC2SPacket",
                "ResourcePackStatusC2SPacket", "CommonPongC2SPacket",
                "UpdateDifficultyC2SPacket", "UpdateDifficultyLockC2SPacket"
        };
        for (String n : mustDeny) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), "locked player must be denied: " + n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(n), "denied packet must not be allow-listed: " + n);
        }
        assertEquals(Set.of(
                "ChatCommandSignedC2SPacket", "ChatMessageC2SPacket", "ClientOptionsC2SPacket",
                "CommandExecutionC2SPacket", "CustomPayloadC2SPacket", "KeepAliveC2SPacket",
                "MessageAcknowledgmentC2SPacket", "PlayerSessionC2SPacket",
                "RequestCommandCompletionsC2SPacket", "TeleportConfirmC2SPacket"),
                IsolationSecurityPolicy.LOCKED_C2S_ALLOW, "minimal locked C2S allow-list");
        for (String allow : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allow), "allow-list must not overlap deny: " + allow);
        }
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SpectatorTeleportC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("QueryBlockNbtC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(urlSafe("UpdatePlayerAbilitiesC2SPacket")));
        // no unknown / missing entries: deny list is exactly the mirrored set (39 handlers; H-01 allows session/ack)
        assertEquals(39, IsolationSecurityPolicy.LOCKED_C2S_DENY.size());
        Set<String> all = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        assertEquals(49, all.size(), "all locked C2S handlers are either denied/guarded or explicitly allow-listed");
    }

    @Test
    void lockedInfoDropCoversOtherPlayerChannelsButLeavesEssentialUiAndPlayerListSync() {
        String[] drop = {
                "BossBarS2CPacket", "ChatSuggestionsS2CPacket",
                "DeathMessageS2CPacket", "PlayerListHeaderS2CPacket",
                "ProfilelessChatMessageS2CPacket", "ScoreboardDisplayS2CPacket",
                "ScoreboardObjectiveUpdateS2CPacket", "ScoreboardScoreUpdateS2CPacket",
                "ScoreboardScoreResetS2CPacket", "TeamS2CPacket"
        };
        for (String n : drop) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(n), "locked void must drop other-info channel: " + n);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ChatMessageS2CPacket"),
                "H-01: ChatMessageS2CPacket suppressed at sendChatMessage HEAD, not dropped in send()");
        // player list / player remove are filtered entry-by-entry (self only) in the runtime filter,
        // never wholesale-dropped; essential login/UI/chat-command/self-state packets stay.
        String[] keep = {
                "PlayerListS2CPacket", "PlayerRemoveS2CPacket", "GameMessageS2CPacket",
                "TitleS2CPacket", "SubtitleS2CPacket", "TitleFadeS2CPacket", "ClearTitleS2CPacket",
                "OverlayMessageS2CPacket", "KeepAliveS2CPacket", "CustomPayloadS2CPacket",
                "ServerMetadataS2CPacket", "DifficultyS2CPacket", "HealthUpdateS2CPacket",
                "PlayerAbilitiesS2CPacket", "CommandTreeS2CPacket", "SynchronizeRecipesS2CPacket",
                "InventoryS2CPacket", "UpdateSelectedSlotS2CPacket"
        };
        for (String n : keep) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(n), "essential packet must not be info-dropped: " + n);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ChunkDataS2CPacket"), "world data is handled by PRE_VOID_S2C_DROP, not info drop");
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(null));
    }

    private static String urlSafe(String s) {
        return s;
    }

    /**
     * Task-84: every policy name must be a real Minecraft 1.21.1 packet class (reflection over the
     * mapped runtime classpath). Catches 1.20.1→1.21.1 class renames that the simple-name tables might
     * have missed (ClientOptions/CommonPong/ScoreboardScore*; removed PlayerSpawn/PlayPing S2C).
     */
    @Test
    void policyNamesResolveToReal1211PacketClasses() throws Exception {
        String[] prefixes = {
                "net.minecraft.network.packet.c2s.play.",
                "net.minecraft.network.packet.c2s.common.",
                "net.minecraft.network.packet.s2c.play.",
                "net.minecraft.network.packet.s2c.common."
        };
        List<String> all = new ArrayList<>();
        all.addAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        all.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        ClassLoader cl = IsolationSecurityPolicyTest.class.getClassLoader();
        Class<?> packetBase = Class.forName("net.minecraft.network.packet.Packet", false, cl);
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
            assertNotNull(found, "1.21.1 packet class missing for policy entry: " + n);
            assertEquals(n, found.getSimpleName());
            assertTrue(packetBase.isAssignableFrom(found), n + " is not a Packet");
        }
        // 1.21.1-specific exclusions/renames checked explicitly so a future re-add is caught.
        for (String gone : new String[]{"PlayerSpawnS2CPacket", "PlayPingS2CPacket", "PlayPongC2SPacket",
                "ClientSettingsC2SPacket", "ScoreboardPlayerUpdateS2CPacket"}) {
            boolean exists = false;
            for (String p : prefixes) {
                try {
                    Class.forName(p + gone, false, cl);
                    exists = true;
                } catch (ClassNotFoundException ignored) {
                    // expected
                }
            }
            assertFalse(exists, "1.21.1 no longer has packet class (policy should use the new name): " + gone);
        }
    }
}
