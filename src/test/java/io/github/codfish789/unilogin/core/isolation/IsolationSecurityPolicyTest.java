package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** task-99 pure policy assertions for the locked-void C2S deny/allow and S2C info-hiding tables. */
class IsolationSecurityPolicyTest {

    @Test
    void spectatorTeleportAndAllWorldQueryInteractionHandlersAreDenied() {
        for (String p : new String[]{
                "SpectatorTeleportC2SPacket", "QueryBlockNbtC2SPacket", "QueryEntityNbtC2SPacket",
                "PlayerMoveC2SPacket", "PlayerActionC2SPacket", "PlayerInteractBlockC2SPacket",
                "PlayerInteractItemC2SPacket", "PlayerInteractEntityC2SPacket",
                "CreativeInventoryActionC2SPacket", "ClickSlotC2SPacket", "PickFromInventoryC2SPacket",
                "UpdateCommandBlockC2SPacket", "UpdateCommandBlockMinecartC2SPacket",
                "UpdateStructureBlockC2SPacket", "UpdateJigsawC2SPacket", "JigsawGeneratingC2SPacket",
                "UpdateDifficultyC2SPacket", "UpdateDifficultyLockC2SPacket",
                "UpdatePlayerAbilitiesC2SPacket", "RecipeBookDataC2SPacket",
                "RecipeCategoryOptionsC2SPacket", "AdvancementTabC2SPacket", "BookUpdateC2SPacket",
                "CloseHandledScreenC2SPacket", "BoatPaddleStateC2SPacket", "HandSwingC2SPacket",
                "VehicleMoveC2SPacket", "ClientCommandC2SPacket", "ClientStatusC2SPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(p), "must deny " + p);
        }
    }

    @Test
    void allowListIsMinimalAndDisjointFromDeny() {
        Set<String> both = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        both.retainAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        assertTrue(both.isEmpty(), "deny/allow must be disjoint: " + both);
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SpectatorTeleportC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("PlayerMoveC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("QueryBlockNbtC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("CreativeInventoryActionC2SPacket"));
        for (String p : new String[]{"ChatMessageC2SPacket", "ClientSettingsC2SPacket",
                "CustomPayloadC2SPacket", "KeepAliveC2SPacket", "TeleportConfirmC2SPacket",
                "RequestCommandCompletionsC2SPacket", "PlayPongC2SPacket", "ResourcePackStatusC2SPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed(p), "must allow " + p);
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(p), "must not deny " + p);
        }
        // the allow-list stays small: every allow entry is auth/connection plumbing or filtered chat
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size() <= 8,
                "allow-list must stay minimal, was " + IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size());
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_DENY.size() >= 35,
                "deny-list must cover the whole 1.18.2 C2S surface, was " + IsolationSecurityPolicy.LOCKED_C2S_DENY.size());
    }

    @Test
    void otherPlayerInfoChannelsAreHiddenWhileLocked() {
        for (String p : new String[]{"BossBarS2CPacket", "GameMessageS2CPacket",
                "PlayerListHeaderS2CPacket", "ScoreboardDisplayS2CPacket",
                "ScoreboardObjectiveUpdateS2CPacket", "ScoreboardPlayerUpdateS2CPacket",
                "TeamS2CPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(p), "must hide " + p);
        }
        // player-list packets are handled by entry filtering (self-only), not blindly dropped:
        // the player must still see their own entry and the auth resync must be able to re-add all.
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("PlayerListS2CPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("PlayerSpawnS2CPacket"));
    }

    @Test
    void preVoidDropCoversWorldEntityPositionAndSpawnData() {
        for (String p : new String[]{"ChunkDataS2CPacket", "ChunkDeltaUpdateS2CPacket",
                "UnloadChunkS2CPacket", "LightUpdateS2CPacket", "EntitySpawnS2CPacket",
                "MobSpawnS2CPacket", "PlayerSpawnS2CPacket", "ExperienceOrbSpawnS2CPacket",
                "PlayerPositionLookS2CPacket", "PlayerRespawnS2CPacket",
                "PlayerSpawnPositionS2CPacket", "BlockUpdateS2CPacket", "ParticleS2CPacket",
                "WorldEventS2CPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(p), "must drop pre-void " + p);
        }
        // required handshake/auth/UI packets must NOT be in the pre-void drop set
        for (String p : new String[]{"GameJoinS2CPacket", "CustomPayloadS2CPacket",
                "KeepAliveS2CPacket", "TitleS2CPacket", "SubtitleS2CPacket",
                "OverlayMessageS2CPacket", "CommandTreeS2CPacket", "PlayerListS2CPacket",
                "DifficultyS2CPacket", "GameStateChangeS2CPacket"}) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(p), "must keep " + p);
        }
    }

    @Test
    void nullAndUnknownNamesAreSafe() {
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(null));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop(null));
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(null));
        assertFalse(IsolationSecurityPolicy.isLockedC2SDenied("NotAPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("NotAPacket"));
        assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop("NotAPacket"));
    }
}
