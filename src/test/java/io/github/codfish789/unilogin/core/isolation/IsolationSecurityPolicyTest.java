package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** task-80: pure security lists for the P0 spectator-teleport bypass and P1 pre-void leak (1.17.1). */
class IsolationSecurityPolicyTest {

    @Test
    void preVoidOutboundDropCoversAllWorldDataButKeepsHandshakeAndUi() {
        String[] mustDrop = {
                "ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket", "ChunkLoadDistanceS2CPacket",
                "ChunkRenderDistanceCenterS2CPacket", "LightUpdateS2CPacket", "UnloadChunkS2CPacket",
                "BlockUpdateS2CPacket", "BlockEventS2CPacket", "BlockEntityUpdateS2CPacket",
                "BlockBreakingProgressS2CPacket", "ParticleS2CPacket", "WorldEventS2CPacket",
                "EntitySpawnS2CPacket", "MobSpawnS2CPacket", "PaintingSpawnS2CPacket",
                "PlayerSpawnS2CPacket", "EntityPositionS2CPacket", "EntityS2CPacket",
                "EntityTrackerUpdateS2CPacket", "EntityEquipmentUpdateS2CPacket",
                "EntityVelocityUpdateS2CPacket", "EntityStatusS2CPacket", "ExplosionS2CPacket",
                "PlayerPositionLookS2CPacket", "PlayerSpawnPositionS2CPacket", "LookAtS2CPacket",
                "SetCameraEntityS2CPacket", "PlaySoundS2CPacket", "PlaySoundFromEntityS2CPacket",
                "PlaySoundIdS2CPacket", "StopSoundS2CPacket", "MapUpdateS2CPacket",
                "WorldBorderInitializeS2CPacket", "WorldBorderCenterChangedS2CPacket",
                "WorldBorderSizeChangedS2CPacket", "NbtQueryResponseS2CPacket",
                "SignEditorOpenS2CPacket", "VehicleMoveS2CPacket", "VibrationS2CPacket",
                "ExperienceOrbSpawnS2CPacket", "ItemPickupAnimationS2CPacket"
        };
        for (String n : mustDrop) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must drop pre-void: " + n);
        }
        String[] mustKeep = {
                "GameJoinS2CPacket", "PlayerRespawnS2CPacket", "CustomPayloadS2CPacket",
                "KeepAliveS2CPacket", "GameMessageS2CPacket", "TitleS2CPacket", "SubtitleS2CPacket",
                "TitleFadeS2CPacket", "ClearTitleS2CPacket", "OverlayMessageS2CPacket",
                "PlayerListS2CPacket", "PlayerListHeaderS2CPacket", "CommandTreeS2CPacket",
                "CommandSuggestionsS2CPacket", "SynchronizeRecipesS2CPacket", "UnlockRecipesS2CPacket",
                "InventoryS2CPacket", "ScreenHandlerSlotUpdateS2CPacket", "PlayerAbilitiesS2CPacket",
                "GameStateChangeS2CPacket", "HealthUpdateS2CPacket", "ExperienceBarUpdateS2CPacket",
                "OpenScreenS2CPacket", "CloseScreenS2CPacket", "DifficultyS2CPacket",
                "ResourcePackSendS2CPacket", "SynchronizeTagsS2CPacket", "WorldTimeUpdateS2CPacket",
                "ScoreboardDisplayS2CPacket", "BossBarS2CPacket", "AdvancementUpdateS2CPacket"
        };
        for (String n : mustKeep) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(n), "must pass pre-void (needed for login/void/UI): " + n);
            assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains(n), n);
        }
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(null));
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop("SomethingUnrelatedS2CPacket"));
        assertTrue(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size() >= 50, "broad world-data deny set");
        // P1-1 join-window essentials: no chunk / entity spawn / position / light may leak before void.
        for (String critical : new String[]{"ChunkDataS2CPacket", "LightUpdateS2CPacket",
                "EntitySpawnS2CPacket", "PlayerSpawnS2CPacket", "PlayerPositionLookS2CPacket",
                "PlayerSpawnPositionS2CPacket", "ChunkRenderDistanceCenterS2CPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(critical), critical);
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
                "ResourcePackStatusC2SPacket", "PlayPongC2SPacket",
                "UpdateDifficultyC2SPacket", "UpdateDifficultyLockC2SPacket"
        };
        for (String n : mustDeny) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), "locked player must be denied: " + n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(n), "denied packet must not be allow-listed: " + n);
        }
        // 1.17.1 has no separate CommandExecutionC2SPacket: chat + slash commands share ChatMessageC2SPacket.
        assertEquals(Set.of(
                "ChatMessageC2SPacket", "ClientSettingsC2SPacket", "CustomPayloadC2SPacket",
                "KeepAliveC2SPacket", "RequestCommandCompletionsC2SPacket",
                "TeleportConfirmC2SPacket"),
                IsolationSecurityPolicy.LOCKED_C2S_ALLOW, "minimal locked C2S allow-list");
        for (String allow : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allow), "allow-list must not overlap deny: " + allow);
        }
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SpectatorTeleportC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("QueryBlockNbtC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("PlayerMoveC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("UpdatePlayerAbilitiesC2SPacket"));
        // 39 denied/guarded handlers + 6 allow-listed = all 45 C2S handlers of 1.17.1 ServerPlayNetworkHandler.
        assertEquals(39, IsolationSecurityPolicy.LOCKED_C2S_DENY.size());
        Set<String> all = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        assertEquals(45, all.size(), "all 1.17.1 locked C2S handlers are either denied/guarded or explicitly allow-listed");
        // sanity: no null/unknown classification
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SomeFutureC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied("SomeFutureC2SPacket"));
    }

    @Test
    void lockedInfoDropCoversOtherPlayerMetadataButNotOwnChatOrPlayerList() {
        String[] mustDrop = {
                "BossBarS2CPacket", "DeathMessageS2CPacket", "PlayerListHeaderS2CPacket",
                "ScoreboardDisplayS2CPacket", "ScoreboardObjectiveUpdateS2CPacket",
                "ScoreboardPlayerUpdateS2CPacket", "TeamS2CPacket"
        };
        for (String n : mustDrop) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(n), "locked void player must not receive " + n);
        }
        assertEquals(7, IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size(), "1.17.1 locked-info drop set");
        // 1.17.1 has no clientbound ChatMessageS2CPacket / ProfilelessChatMessageS2CPacket /
        // ChatSuggestionsS2CPacket; GameMessageS2CPacket is filtered selectively (other-player chat
        // and vanilla join/leave only) so UniLogin's own zero-sender feedback still passes, and the
        // player list is rewritten entry-by-entry to self in the runtime mixin (never blanket dropped).
        for (String keep : new String[]{"GameMessageS2CPacket", "PlayerListS2CPacket", "TitleS2CPacket",
                "SubtitleS2CPacket", "TitleFadeS2CPacket", "ClearTitleS2CPacket", "OverlayMessageS2CPacket",
                "KeepAliveS2CPacket", "CustomPayloadS2CPacket", "GameJoinS2CPacket", "PlayerRespawnS2CPacket",
                "ChatMessageC2SPacket", "CommandSuggestionsS2CPacket", "PlayerAbilitiesS2CPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(keep), "must not be blanket-dropped while locked: " + keep);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(null));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("UnknownS2CPacket"));
        // the locked-info set is independent from the pre-void world-data set and the C2S sets
        for (String n : IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(n), n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(n), n);
        }
    }
}
