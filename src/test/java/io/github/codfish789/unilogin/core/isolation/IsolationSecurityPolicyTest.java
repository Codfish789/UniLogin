package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * task-76/84 (1.21.11): pure security policy tables, verified against the REAL Minecraft 1.21.11
 * packet classes and handler methods by reflection, and against the compiled mixin source guards.
 */
class IsolationSecurityPolicyTest {

    private static final String[] C2S_PREFIXES = {
            "net.minecraft.network.packet.c2s.play.",
            "net.minecraft.network.packet.c2s.common."
    };
    private static final String[] S2C_PREFIXES = {
            "net.minecraft.network.packet.s2c.play.",
            "net.minecraft.network.packet.s2c.common."
    };

    @Test
    void preVoidOutboundDropCoversAllWorldDataButKeepsHandshakeAndUi() {
        String[] mustDrop = {
                "ChunkDataS2CPacket", "ChunkBiomeDataS2CPacket", "ChunkDeltaUpdateS2CPacket",
                "ChunkRenderDistanceCenterS2CPacket", "LightUpdateS2CPacket",
                "BlockUpdateS2CPacket", "BlockEventS2CPacket", "BlockEntityUpdateS2CPacket",
                "BlockBreakingProgressS2CPacket", "ParticleS2CPacket", "WorldEventS2CPacket",
                "EntitySpawnS2CPacket", "EntityPositionS2CPacket", "EntityPositionSyncS2CPacket",
                "EntityS2CPacket", "EntityTrackerUpdateS2CPacket", "EntityEquipmentUpdateS2CPacket",
                "EntityVelocityUpdateS2CPacket", "EntityStatusS2CPacket", "ExplosionS2CPacket",
                "PlayerPositionLookS2CPacket", "PlayerSpawnPositionS2CPacket",
                "PlaySoundS2CPacket", "PlaySoundFromEntityS2CPacket", "StopSoundS2CPacket",
                "MapUpdateS2CPacket", "UnloadChunkS2CPacket", "WorldBorderInitializeS2CPacket",
                "WorldBorderCenterChangedS2CPacket", "WorldBorderSizeChangedS2CPacket",
                "NbtQueryResponseS2CPacket", "SignEditorOpenS2CPacket", "SetCameraEntityS2CPacket",
                "BundleS2CPacket", "VehicleMoveS2CPacket",
                // 1.21.11 additions
                "WaypointS2CPacket", "WorldTimeUpdateS2CPacket", "ProjectilePowerS2CPacket",
                "MoveMinecartAlongTrackS2CPacket", "GameTestHighlightPosS2CPacket",
                "BlockValueDebugS2CPacket", "ChunkValueDebugS2CPacket", "EntityValueDebugS2CPacket",
                "EventDebugS2CPacket", "DebugSampleS2CPacket"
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
        assertTrue(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size() >= 55, "broad world-data deny set");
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
                "ButtonClickC2SPacket", "CraftRequestC2SPacket", "PickItemFromBlockC2SPacket",
                "PickItemFromEntityC2SPacket", "UpdateSelectedSlotC2SPacket", "RenameItemC2SPacket",
                "UpdateBeaconC2SPacket", "UpdateSignC2SPacket", "BookUpdateC2SPacket",
                "SelectMerchantTradeC2SPacket", "QueryEntityNbtC2SPacket", "QueryBlockNbtC2SPacket",
                "AdvancementTabC2SPacket", "RecipeBookDataC2SPacket", "RecipeCategoryOptionsC2SPacket",
                "UpdateCommandBlockC2SPacket", "UpdateCommandBlockMinecartC2SPacket",
                "UpdateStructureBlockC2SPacket", "UpdateJigsawC2SPacket", "JigsawGeneratingC2SPacket",
                "ClientCommandC2SPacket", "ClientStatusC2SPacket", "HandSwingC2SPacket",
                "ResourcePackStatusC2SPacket", "CommonPongC2SPacket",
                "UpdateDifficultyC2SPacket", "UpdateDifficultyLockC2SPacket",
                // 1.21.11 additions
                "ChangeGameModeC2SPacket", "BundleItemSelectedC2SPacket", "DebugSubscriptionRequestC2SPacket",
                "SetTestBlockC2SPacket", "SlotChangedStateC2SPacket", "TestInstanceBlockActionC2SPacket",
                "CustomClickActionC2SPacket", "CookieResponseC2SPacket"
        };
        for (String n : mustDeny) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(n), "locked player must be denied: " + n);
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(n), "denied packet must not be allow-listed: " + n);
        }
        assertEquals(Set.of(
                "AcknowledgeChunksC2SPacket", "AcknowledgeReconfigurationC2SPacket",
                "ChatCommandSignedC2SPacket", "ChatMessageC2SPacket", "ClientOptionsC2SPacket",
                "ClientTickEndC2SPacket", "CommandExecutionC2SPacket", "CustomPayloadC2SPacket",
                "KeepAliveC2SPacket", "MessageAcknowledgmentC2SPacket", "PlayerLoadedC2SPacket",
                "PlayerSessionC2SPacket", "RequestCommandCompletionsC2SPacket",
                "TeleportConfirmC2SPacket"),
                IsolationSecurityPolicy.LOCKED_C2S_ALLOW, "minimal locked C2S allow-list (H-01 allows chat session state)");
        for (String allow : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(allow), "allow-list must not overlap deny: " + allow);
        }
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("SpectatorTeleportC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("QueryBlockNbtC2SPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("UpdatePlayerAbilitiesC2SPacket"));
        assertEquals(48, IsolationSecurityPolicy.LOCKED_C2S_DENY.size());
        assertEquals(14, IsolationSecurityPolicy.LOCKED_C2S_ALLOW.size());
        Set<String> all = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        assertEquals(62, all.size(), "all real 1.21.11 play C2S handlers are either denied/guarded or explicitly allow-listed");
    }

    /**
     * Real 1.21.11 reflection over the packet handler methods: the union of ALLOW+DENY must equal
     * the set of C2S play/common packet handler method parameter types, and every denied handler
     * must have a matching {@code @Inject(method = "<handler>")} guard in one of the two mixins.
     */
    @Test
    void everyReal1211C2SHandlerIsClassifiedAndEveryDenyHasAnInjectGuard() throws Exception {
        Class<?> playHandler = Class.forName("net.minecraft.server.network.ServerPlayNetworkHandler");
        Class<?> commonHandler = Class.forName("net.minecraft.server.network.ServerCommonNetworkHandler");
        Set<String> handlers = new LinkedHashSet<>();
        for (Class<?> owner : new Class<?>[]{playHandler, commonHandler}) {
            for (Method m : owner.getMethods()) {
                if (!m.getName().startsWith("on") || m.getParameterCount() != 1) {
                    continue;
                }
                Class<?> p = m.getParameterTypes()[0];
                if (p.getName().startsWith("net.minecraft.network.packet.c2s.play.")
                        || p.getName().startsWith("net.minecraft.network.packet.c2s.common.")) {
                    handlers.add(p.getSimpleName());
                }
            }
        }
        Set<String> classified = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        classified.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        assertEquals(handlers, classified,
                "every real 1.21.11 C2S handler packet must be in exactly one of ALLOW or DENY");

        // Also check each policy class resolves and is a real Packet, and that the reflection list
        // covers the expected 1.21.11 packet set (guard against the handler list silently shrinking).
        assertEquals(62, handlers.size(), "real 1.21.11 C2S play/common handler packet count");
        String src = Files.readString(Path.of("src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerPlayNetworkHandlerMixin.java"), StandardCharsets.UTF_8);
        String commonSrc = Files.readString(Path.of("src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerCommonNetworkHandlerMixin.java"), StandardCharsets.UTF_8);
        String allGuards = src + "\n" + commonSrc;

        for (String simple : IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            String handlerMethod = findHandlerMethod(playHandler, commonHandler, simple);
            assertNotNull(handlerMethod, "no real 1.21.11 handler method for denied packet: " + simple);
            assertTrue(allGuards.contains("method = \"" + handlerMethod + "\""),
                    "denied packet " + simple + " has no @Inject guard for handler " + handlerMethod);
        }
        // P0-1 explicit: the spectator-teleport guard must be in the play-handler mixin.
        assertTrue(src.contains("method = \"onSpectatorTeleport\""), "spectate guard missing");
        assertTrue(src.contains("onSpectatorTeleport(SpectatorTeleportC2SPacket"), "spectate guard signature missing");
        // H-01 explicit: signed chat suppression at sendChatMessage HEAD and signed commands at handleCommandExecution.
        assertTrue(src.contains("method = \"sendChatMessage\""), "H-01 sendChatMessage HEAD guard missing");
        assertTrue(src.contains("method = \"handleCommandExecution\""), "H-01 handleCommandExecution guard missing");
    }

    private static String findHandlerMethod(Class<?> playHandler, Class<?> commonHandler, String packetSimpleName)
            throws Exception {
        for (Class<?> owner : new Class<?>[]{playHandler, commonHandler}) {
            for (Method m : owner.getMethods()) {
                if (m.getName().startsWith("on") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].getSimpleName().equals(packetSimpleName)) {
                    return m.getName();
                }
            }
        }
        return null;
    }

    @Test
    void lockedInfoDropCoversOtherPlayerChannelsButLeavesEssentialUiAndPlayerListSync() {
        String[] drop = {
                "BossBarS2CPacket", "ChatSuggestionsS2CPacket",
                "DeathMessageS2CPacket", "PlayerListHeaderS2CPacket",
                "ProfilelessChatMessageS2CPacket", "ScoreboardDisplayS2CPacket",
                "ScoreboardObjectiveUpdateS2CPacket", "ScoreboardScoreUpdateS2CPacket",
                "ScoreboardScoreResetS2CPacket", "TeamS2CPacket", "WaypointS2CPacket"
        };
        for (String n : drop) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoDrop(n), "locked void must drop other-info channel: " + n);
        }
        // H-01: ChatMessageS2CPacket is suppressed at ServerPlayNetworkHandler.sendChatMessage HEAD
        // (before nextChatIndex/lastSeenMessages mutation), never dropped after signature state mutation.
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ChatMessageS2CPacket"),
                "H-01: ChatMessageS2CPacket must not be dropped in low-level send()");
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

    /**
     * Every policy name must be a real Minecraft 1.21.11 packet class (reflection over the mapped
     * runtime classpath). Catches 1.21.1→1.21.11 class renames the simple-name tables might miss.
     */
    @Test
    void policyNamesResolveToReal1211PacketClasses() throws Exception {
        List<String> all = new ArrayList<>();
        all.addAll(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_DENY);
        all.addAll(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        all.addAll(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP);
        ClassLoader cl = IsolationSecurityPolicyTest.class.getClassLoader();
        Class<?> packetBase = Class.forName("net.minecraft.network.packet.Packet", false, cl);
        Set<String> seen = new HashSet<>();
        for (String n : all) {
            Class<?> found = null;
            for (String p : concat(C2S_PREFIXES, S2C_PREFIXES)) {
                try {
                    found = Class.forName(p + n, false, cl);
                    break;
                } catch (ClassNotFoundException ignored) {
                    // try next package
                }
            }
            assertNotNull(found, "1.21.11 packet class missing for policy entry: " + n);
            assertEquals(n, found.getSimpleName());
            assertTrue(packetBase.isAssignableFrom(found), n + " is not a Packet");
            // WaypointS2CPacket is intentionally in both S2C tables (pre-void world/position
            // suppression AND locked in-void info suppression); every other name is unique.
            if (!"WaypointS2CPacket".equals(n)) {
                assertTrue(seen.add(n), "packet listed in multiple policy sets: " + n);
            }
        }
        // 1.21.11-specific exclusions/renames checked explicitly so a future re-add is caught.
        for (String gone : new String[]{"PickFromInventoryC2SPacket", "ExperienceOrbSpawnS2CPacket",
                "PlayerSpawnS2CPacket", "PlayPingS2CPacket", "PlayPongC2SPacket",
                "ClientSettingsC2SPacket", "ScoreboardPlayerUpdateS2CPacket"}) {
            boolean exists = false;
            for (String p : concat(C2S_PREFIXES, S2C_PREFIXES)) {
                try {
                    Class.forName(p + gone, false, cl);
                    exists = true;
                } catch (ClassNotFoundException ignored) {
                    // expected
                }
            }
            assertFalse(exists, "1.21.11 no longer has packet class (policy should use the new name): " + gone);
            assertFalse(seen.contains(gone), "obsolete packet name still in policy: " + gone);
        }
    }

    /**
     * Drift guard between the pure policy tables (string names) and the runtime Fabric filter
     * ({@code Class} literals in LockedPacketFilter): the two sets must be identical after
     * reflecting the private static fields.
     */
    @Test
    @SuppressWarnings("unchecked")
    void runtimeLockedPacketFilterMirrorsPolicySets() throws Exception {
        Class<?> filter = Class.forName("io.github.codfish789.unilogin.fabric.LockedPacketFilter");
        Field pre = filter.getDeclaredField("PRE_VOID_DROP");
        Field info = filter.getDeclaredField("LOCKED_INFO_DROP");
        pre.setAccessible(true);
        info.setAccessible(true);
        Set<Class<?>> preSet = (Set<Class<?>>) pre.get(null);
        Set<Class<?>> infoSet = (Set<Class<?>>) info.get(null);
        Set<String> preNames = new HashSet<>();
        for (Class<?> c : preSet) {
            preNames.add(c.getSimpleName());
        }
        Set<String> infoNames = new HashSet<>();
        for (Class<?> c : infoSet) {
            infoNames.add(c.getSimpleName());
        }
        assertEquals(IsolationSecurityPolicy.PRE_VOID_S2C_DROP, preNames, "runtime pre-void filter drifted from policy");
        assertEquals(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP, infoNames, "runtime info filter drifted from policy");
        assertEquals(preSet.size(), filter.getMethod("preVoidDropClassCount").invoke(null));
        assertEquals(infoSet.size(), filter.getMethod("lockedInfoDropClassCount").invoke(null));
    }

    private static String[] concat(String[] a, String[] b) {
        String[] out = new String[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
