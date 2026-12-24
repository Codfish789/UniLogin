package io.github.codfish789.unilogin.core.isolation;

import io.github.codfish789.unilogin.core.util.J8;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** task-76/82 pure security lists for the 1.16.5 Fabric retrofit (spectator bypass, pre-void leak, info hiding). */
class IsolationSecurityPolicyTest {

    @Test
    void preVoidOutboundDropCoversWorldDataButKeepsHandshakeAndUi() {
        String[] mustDrop = {
                "ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket", "ChunkRenderDistanceCenterS2CPacket",
                "LightUpdateS2CPacket", "BlockUpdateS2CPacket", "BlockEventS2CPacket",
                "BlockEntityUpdateS2CPacket", "BlockBreakingProgressS2CPacket", "ParticleS2CPacket",
                "WorldEventS2CPacket", "EntitySpawnS2CPacket", "MobSpawnS2CPacket",
                "PaintingSpawnS2CPacket", "ExperienceOrbSpawnS2CPacket", "PlayerSpawnS2CPacket",
                "EntityPositionS2CPacket", "EntityS2CPacket", "EntityTrackerUpdateS2CPacket",
                "EntityEquipmentUpdateS2CPacket", "EntityVelocityUpdateS2CPacket",
                "EntityStatusS2CPacket", "ExplosionS2CPacket", "PlayerPositionLookS2CPacket",
                "PlayerSpawnPositionS2CPacket", "PlaySoundS2CPacket", "PlaySoundFromEntityS2CPacket",
                "PlaySoundIdS2CPacket", "StopSoundS2CPacket", "MapUpdateS2CPacket",
                "UnloadChunkS2CPacket", "WorldBorderS2CPacket", "NbtQueryResponseS2CPacket",
                "SignEditorOpenS2CPacket", "SetCameraEntityS2CPacket", "VehicleMoveS2CPacket",
                "CombatEventS2CPacket", "LookAtS2CPacket", "EntitiesDestroyS2CPacket"
        };
        for (String n : mustDrop) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must drop pre-void: " + n);
        }
        String[] mustKeep = {
                "GameJoinS2CPacket", "PlayerRespawnS2CPacket", "CustomPayloadS2CPacket",
                "KeepAliveS2CPacket", "GameMessageS2CPacket", "TitleS2CPacket",
                "PlayerListS2CPacket", "CommandTreeS2CPacket", "SynchronizeRecipesS2CPacket",
                "InventoryS2CPacket", "PlayerAbilitiesS2CPacket", "GameStateChangeS2CPacket",
                "HealthUpdateS2CPacket", "ExperienceBarUpdateS2CPacket", "OpenScreenS2CPacket",
                "CloseScreenS2CPacket", "DifficultyS2CPacket", "ResourcePackSendS2CPacket"
        };
        for (String n : mustKeep) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must pass pre-void (needed for login/void/UI): " + n);
        }
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(null));
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop("SomethingUnrelatedS2CPacket"));
        assertEquals(46, IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size(), "1.16.5 world-data drop set");
        for (String keep : mustKeep) {
            assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains(keep), keep);
        }
    }

    @Test
    void lockedC2SDeniesEveryDangerousHandlerAndAllowsOnlyMinimalSafeSet() {
        String[] mustDeny = {
                "SpectatorTeleportC2SPacket", // P0: vanilla spectator teleport to another player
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
                "ResourcePackStatusC2SPacket", "UpdateDifficultyC2SPacket",
                "UpdateDifficultyLockC2SPacket", "ConfirmScreenActionC2SPacket"
        };
        for (String n : mustDeny) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), "locked player must be denied: " + n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(n), "denied packet must not be allow-listed: " + n);
        }
        assertEquals(J8.set(
                "ChatMessageC2SPacket", "ClientSettingsC2SPacket", "CustomPayloadC2SPacket",
                "KeepAliveC2SPacket", "RequestCommandCompletionsC2SPacket", "TeleportConfirmC2SPacket"),
                IsolationSecurityPolicy.LOCKED_C2S_ALLOW, "minimal 1.16.5 locked C2S allow-list");
        for (String allow : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allow), "allow-list must not overlap deny: " + allow);
        }
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SpectatorTeleportC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("QueryBlockNbtC2SPacket"));
        assertEquals(39, IsolationSecurityPolicy.LOCKED_C2S_DENY.size());
        Set<String> all = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        assertEquals(45, all.size(), "all 1.16.5 C2S handlers are either denied/guarded or explicitly allow-listed");
    }

    @Test
    void lockedInfoDropCoversOtherPlayerChannelsButLeavesEssentialUi() {
        String[] drop = {
                "BossBarS2CPacket", "PlayerListHeaderS2CPacket", "PlayerSpawnPositionS2CPacket",
                "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
                "ScoreboardPlayerUpdateS2CPacket", "TeamS2CPacket", "WorldBorderS2CPacket"
        };
        for (String n : drop) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(n), "locked void must drop other-info channel: " + n);
        }
        assertEquals(8, IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size());
        // player list is filtered entry-by-entry to self (never wholesale dropped); GameMessage is
        // filtered by sender/join-leave/death keys so UniLogin's own system messages pass.
        String[] keep = {
                "PlayerListS2CPacket", "GameMessageS2CPacket", "TitleS2CPacket",
                "KeepAliveS2CPacket", "CustomPayloadS2CPacket", "DifficultyS2CPacket",
                "HealthUpdateS2CPacket", "PlayerAbilitiesS2CPacket", "CommandTreeS2CPacket",
                "SynchronizeRecipesS2CPacket", "InventoryS2CPacket", "UpdateSelectedSlotS2CPacket"
        };
        for (String n : keep) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(n), "essential packet must not be info-dropped: " + n);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ChunkDataS2CPacket"), "world data is handled by PRE_VOID_S2C_DROP");
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(null));
    }
}
